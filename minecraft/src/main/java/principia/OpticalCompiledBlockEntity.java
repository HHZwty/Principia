package principia;

import industry.optics.Facing;
import industry.optics.OpticalPart;
import industry.optics.assembly.CompiledOpticalPart;
import industry.optics.assembly.OpticalAssembly;
import industry.optics.assembly.OpticalAssemblyIO;
import industry.optics.assembly.OpticalAssemblies;
import industry.optics.assembly.OpticalBlank;
import industry.optics.assembly.OpticalConstruction;
import java.io.IOException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** 保存组合构件的构造记录与编译快照；放置朝向变化时优先按构造重新编译，失败则回退快照。 */
final class OpticalCompiledBlockEntity extends BlockEntity {
    private OpticalConstruction construction;
    private CompiledOpticalPart compiled;
    private Facing cachedFace;
    private Facing cachedTurn;
    private boolean cacheValid;
    private OpticalPart cachedPart;

    OpticalCompiledBlockEntity(BlockPos pos, BlockState state) {
        super(Principia.OPTICAL_COMPONENT_ENTITY.get(), pos, state);
    }

    void setStored(OpticalConstruction construction, CompiledOpticalPart compiled) {
        this.construction = construction;
        this.compiled = compiled;
        cacheValid = false;
        setChanged();
        if (level instanceof ServerLevel server) {
            server.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    OpticalCompiledData.Stored stored() {
        return construction == null && compiled == null ? null
                : new OpticalCompiledData.Stored(construction, compiled);
    }

    OpticalPart partFor(BlockState state) {
        Direction facing = state.getValue(OpticalCompiledBlock.FACING);
        Facing face = OpticalComponent.facing(facing);
        Facing turn = null;
        OpticalBlank blank = null;
        if (construction != null) {
            try {
                blank = OpticalAssemblies.blank(construction.blankId());
                if (blank.kind() == OpticalPart.Kind.ABSORBER || blank.kind() == OpticalPart.Kind.PROCESSOR) {
                    face = null;
                } else if (blank.kind() == OpticalPart.Kind.MIRROR
                        || blank.kind() == OpticalPart.Kind.SPLITTER) {
                    Direction turnDir = OpticalComponent.turn(facing, state.getValue(OpticalCompiledBlock.TURN));
                    turn = OpticalComponent.facing(turnDir);
                }
            } catch (RuntimeException ignored) {
                face = null;
                turn = null;
            }
        }
        if (cacheValid && cachedFace == face && cachedTurn == turn) return cachedPart;
        OpticalPart result;
        boolean preserveOldSnapshot = compiled != null
                && compiled.compilerVersion() != OpticalAssemblies.COMPILER_VERSION;
        if (!preserveOldSnapshot && construction != null && blank != null) {
            try {
                OpticalAssembly assembly = OpticalAssemblies.reconstruct(construction);
                result = assembly.compile(face, turn).part();
            } catch (RuntimeException ignored) {
                // 旧目录/未知小原件/损坏构造：退回已保存的编译快照。
                result = compiled == null ? null : compiled.part();
            }
        } else {
            result = compiled == null ? null : compiled.part();
        }
        cachedFace = face;
        cachedTurn = turn;
        cachedPart = result;
        cacheValid = true;
        return result;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag, registries);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel server && getBlockState().getBlock() instanceof OpticalCompiledBlock) {
            OpticalData.of(server).sync(server, worldPosition, getBlockState());
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (construction != null) tag.put("construction", OpticalCompiledData.constructionTag(construction));
        if (compiled != null) {
            try {
                tag.putByteArray("snapshot", OpticalAssemblyIO.encode(compiled));
            } catch (IOException failure) {
                throw new IllegalStateException("无法保存组合构件快照", failure);
            }
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        construction = null;
        compiled = null;
        cacheValid = false;
        try {
            OpticalCompiledData.Stored stored = OpticalCompiledData.readTag(tag);
            if (stored != null) {
                construction = stored.construction();
                compiled = stored.compiled();
            }
        } catch (IOException ignored) {
            // 损坏的存档不阻止区块加载；该方块不会被登记进光路。
        }
    }
}
