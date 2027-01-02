package principia;

import industry.core.Pos;
import industry.optics.Facing;
import industry.optics.OpticalPart;
import industry.optics.OpticalWorld;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * 每个区块一个独立光学世界，与 FactoryData 保持同样的区块边界。
 * 光束离开本区块就逸出，不读取相邻区块的光学构件，也不为光学强制加载区块。
 */
final class OpticalData extends SavedData {
    private static final Factory<OpticalData> FACTORY = new Factory<>(OpticalData::new, OpticalData::load);
    /** 非每刻扫描：外部方块回调会标记脏区块；另每 20 刻低频对账一次兜底。 */
    private static final int RECONCILE_INTERVAL_TICKS = 20;
    private final Map<Long, OpticalWorld> cells = new HashMap<>();
    private final Set<Long> dirtyChunks = new HashSet<>();

    static OpticalData of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, "principia_optics");
    }

    static Pos pos(BlockPos p) {
        return new Pos(p.getX(), p.getY(), p.getZ());
    }

    static BlockPos block(Pos p) {
        return new BlockPos(p.x(), p.y(), p.z());
    }

    static boolean isOpticalBlock(net.minecraft.world.level.block.Block block) {
        return block instanceof OpticalBlock || block instanceof OpticalCompiledBlock;
    }

    static OpticalPart partAt(ServerLevel level, BlockPos p, BlockState state) {
        if (state.getBlock() instanceof OpticalBlock block) return block.part(state);
        if (state.getBlock() instanceof OpticalCompiledBlock block) return block.part(level, p, state);
        return null;
    }

    static double sourceLevelAt(ServerLevel level, BlockPos p, BlockState state, OpticalPart part) {
        if (part.kind() != OpticalPart.Kind.SOURCE) return 0;
        if (state.getBlock() instanceof OpticalBlock block) return block.level(state);
        return 1;
    }

    OpticalWorld lookup(BlockPos p) {
        return cells.get(ChunkPos.asLong(p));
    }

    private OpticalWorld at(ServerLevel level, BlockPos p) {
        return cells.computeIfAbsent(ChunkPos.asLong(p), key -> {
            ChunkPos chunk = new ChunkPos(key);
            Pos min = new Pos(chunk.getMinBlockX(), level.getMinBuildHeight(), chunk.getMinBlockZ());
            Pos max = new Pos(chunk.getMaxBlockX(), level.getMaxBuildHeight() - 1, chunk.getMaxBlockZ());
            return new OpticalWorld(64, min, max);
        });
    }

    /** 根据方块状态登记或更新核心构件；相同的构件不会重置热量、剂量和采样状态。 */
    void sync(ServerLevel level, BlockPos p, BlockState state) {
        if (!isOpticalBlock(state.getBlock())) return;
        dirtyChunks.add(ChunkPos.asLong(p));
        OpticalWorld world = at(level, p);
        Pos pos = pos(p);
        OpticalPart part = partAt(level, p, state);
        if (part == null) {
            if (world.partsView().containsKey(pos)) {
                world.remove(pos);
                world.commit();
                setDirty();
            }
            return;
        }
        if (!part.equals(world.partsView().get(pos))) {
            world.place(pos, part);
            world.commit();
        }
        if (part.kind() == OpticalPart.Kind.SOURCE) {
            world.setSourceLevel(pos, sourceLevelAt(level, p, state, part));
        }
        setDirty();
    }

    /** 返回 1 表示已设置断点，2 表示已取消，0 表示该面不是有效出射连接。 */
    static int toggleBreakpoint(ServerLevel level, BlockPos p, Facing face) {
        BlockState state = level.getBlockState(p);
        if (!isOpticalBlock(state.getBlock())) return 0;
        OpticalData data = of(level);
        data.sync(level, p, state);
        OpticalWorld world = data.lookup(p);
        if (world == null) return 0;
        world.commit();
        Pos pos = pos(p);
        boolean enabled = !world.isBreakpoint(pos, face);
        if (!world.setBreakpoint(pos, face, enabled)) return 0;
        data.setDirty();
        return enabled ? 1 : 2;
    }

    void remove(BlockPos p) {
        dirtyChunks.add(ChunkPos.asLong(p));
        OpticalWorld world = cells.get(ChunkPos.asLong(p));
        if (world != null) {
            world.remove(pos(p));
            world.commit();
        }
        setDirty();
    }

    static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        OpticalData data = of(level);
        boolean periodic = level.getGameTime() % RECONCILE_INTERVAL_TICKS == 0;
        var iter = data.cells.entrySet().iterator();
        while (iter.hasNext()) {
            var entry = iter.next();
            long chunkKey = entry.getKey();
            ChunkPos chunkPos = new ChunkPos(chunkKey);
            LevelChunk chunk = level.getChunkSource().getChunkNow(chunkPos.x, chunkPos.z);
            if (chunk == null) continue;
            OpticalWorld world = entry.getValue();
            boolean dirty = data.dirtyChunks.remove(chunkKey);
            if (dirty || periodic) {
                // 仅对脏区块或低频兜底按实际方块对账；不把区块卸载当成拆机。
                reconcile(level, chunk, world);
            }
            world.tick();
            data.setDirty();
            if (world.partsView().isEmpty()) {
                iter.remove();
                data.dirtyChunks.remove(chunkKey);
            }
        }
    }

    private static void reconcile(ServerLevel level, LevelChunk chunk, OpticalWorld world) {
        for (Pos p : new ArrayList<>(world.partsView().keySet())) {
            BlockState state = chunk.getBlockState(block(p));
            OpticalPart expected = partAt(level, block(p), state);
            if (expected == null) {
                world.remove(p);
                continue;
            }
            if (!expected.equals(world.partsView().get(p))) world.place(p, expected);
        }
        world.commit();
        for (Pos p : new ArrayList<>(world.partsView().keySet())) {
            BlockState state = chunk.getBlockState(block(p));
            OpticalPart expected = world.partsView().get(p);
            if (expected != null && expected.kind() == OpticalPart.Kind.SOURCE) {
                world.setSourceLevel(p, sourceLevelAt(level, block(p), state, expected));
            }
        }
    }

    static String kindName(OpticalPart.Kind kind) {
        return switch (kind) {
            case SOURCE -> "光学光源";
            case MIRROR -> "反射镜";
            case SPLITTER -> "分光器";
            case FILTER -> "滤光片";
            case LENS -> "透镜";
            case SENSOR -> "光学传感器";
            case ABSORBER -> "光吸收体";
            case PROCESSOR -> "光学工艺头";
        };
    }

    static String stateName(OpticalWorld.State state) {
        return switch (state) {
            case OFF -> "关闭";
            case DARK -> "无光";
            case LIT -> "受光";
            case BELOW_CAPABILITY -> "功率不足";
            case UNSTABLE -> "光路失稳";
        };
    }

    static void report(ServerLevel level, BlockPos at, Player player) {
        OpticalData data = of(level);
        if (data.lookup(at) == null) {
            BlockState state = level.getBlockState(at);
            if (isOpticalBlock(state.getBlock())) data.sync(level, at, state);
        }
        OpticalWorld world = data.lookup(at);
        Pos pos = pos(at);
        OpticalPart part = world == null ? null : world.part(pos).orElse(null);
        if (world == null || part == null) {
            MillTool.say(player, "光学构件尚未登记，请确认所在区块已加载。");
            return;
        }
        OpticalWorld.Reading reading = world.read(pos).orElseThrow();
        MillTool.say(player, "%s · %s · 入射 %.2f W 出射 %.2f W 吸收 %.2f W 光斑 %.3f m",
                kindName(part.kind()), stateName(reading.state()),
                reading.incident().total(), reading.outgoing().total(),
                reading.absorbed().total(), reading.spotRadiusM());
        switch (part.kind()) {
            case SOURCE -> MillTool.say(player, "档位 %.0f%% · 额定 %s", world.sourceLevel(pos) * 100,
                    reading.outgoing().total() + " W");
            case MIRROR -> MillTool.say(player, "反射率 %.2f", part.coefficient());
            case SPLITTER -> MillTool.say(player, "反射比 %.2f · 透射比 %.2f", part.coefficient(), 1 - part.coefficient());
            case FILTER -> MillTool.say(player, "透射 %s", reading.outgoing().total() + " W");
            case LENS -> MillTool.say(player, "焦距 %.2f m", part.coefficient());
            case SENSOR -> reading.sample().ifPresentOrElse(
                    sample -> MillTool.say(player, "信号 %.2f W · %s", sample.measured().total(),
                            OpticalAssemblyText.sampleAgeText(world.ticks() - sample.tick())),
                    () -> MillTool.say(player, "等待下一次采样"));
            case ABSORBER -> MillTool.say(player, "储热 %.1f J · %.2f °C", reading.storedJ(), world.temperatureC(pos));
            case PROCESSOR -> MillTool.say(player, "剂量 %.1f / %.1f J · %s", reading.storedJ(),
                    part.capability().requiredDoseJ(), reading.ready() ? "能力就绪" : "剂量累积中");
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider lookup) {
        CompoundTag regions = new CompoundTag();
        try {
            for (var entry : cells.entrySet()) {
                regions.putByteArray(entry.getKey().toString(), entry.getValue().snapshot());
            }
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        tag.put("optical", regions);
        return tag;
    }

    private static OpticalData load(CompoundTag tag, HolderLookup.Provider lookup) {
        OpticalData data = new OpticalData();
        CompoundTag regions = tag.getCompound("optical");
        try {
            for (String key : regions.getAllKeys()) {
                long chunkKey = Long.parseLong(key);
                data.cells.put(chunkKey, OpticalWorld.restore(regions.getByteArray(key)));
                data.dirtyChunks.add(chunkKey);
            }
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        return data;
    }
}
