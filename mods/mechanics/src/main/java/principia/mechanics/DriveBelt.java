package principia.mechanics;

import industry.core.Part;
import java.util.LinkedHashMap;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import static principia.mechanics.ComponentType.DRIVE_BELT;
import static principia.mechanics.MachineBlock.AXIS;
import static principia.Wrench.say;
import static principia.mechanics.PulleyBlock.LINKS;

/** A run is a series of open drives. Only loaded, collinear pulleys may be joined. */
final class DriveBelt extends Item {
    private static final String START="principia:belt_start";
    DriveBelt() { super(new Properties().stacksTo(1)); }
    @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.literal("依次右键两个带轮 · 再连一次拆带 · 潜行右键取消选点"));
        lines.add(Component.literal("同区块水平直线 · 同向传动 · 沿途带轮取力 · 不运料"));
        var tag=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        if (tag.contains(START)) lines.add(Component.literal("起点："+BlockPos.of(tag.getCompound(START).getLong("pos")).toShortString()));
    }
    @Override public InteractionResult useOn(UseOnContext ctx) {
        Player player=ctx.getPlayer();
        if (player==null) return InteractionResult.PASS;
        if (!(ctx.getLevel() instanceof ServerLevel level)) return InteractionResult.SUCCESS;
        ItemStack stack=ctx.getItemInHand();
        BlockPos p=ctx.getClickedPos();
        var tag=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        String dimension=level.dimension().location().toString();
        if (!player.isCreative()) say(player,"试玩工具仅供创造模式使用。");
        else if (player.isShiftKeyDown()) {
            CustomData.update(DataComponents.CUSTOM_DATA,stack,t -> t.remove(START));
            say(player,"已取消皮带选点。");
        } else if (!(level.getBlockState(p).getBlock() instanceof PulleyBlock)) {
            say(player,"请点带轮，不是传动轴或物料输送带。");
        } else if (!tag.contains(START)) {
            var start=new CompoundTag();
            start.putLong("pos",p.asLong()); start.putString("dimension",dimension);
            CustomData.update(DataComponents.CUSTOM_DATA,stack,t -> t.put(START,start));
            say(player,"起点 %s · 请选择同高度的平行带轮。",p.toShortString());
        } else {
            CompoundTag start=tag.getCompound(START);
            CustomData.update(DataComponents.CUSTOM_DATA,stack,t -> t.remove(START));
            if (!dimension.equals(start.getString("dimension"))) say(player,"不能跨维度连接。");
            else connect(level,player,BlockPos.of(start.getLong("pos")),p);
        }
        return InteractionResult.CONSUME;
    }

    static Direction along(Direction.Axis axis) { return axis==Direction.Axis.X ? Direction.SOUTH : Direction.EAST; }
    static boolean connect(ServerLevel level,Player player,BlockPos first,BlockPos last) {
        if (ChunkPos.asLong(first)!=ChunkPos.asLong(last) || !level.hasChunkAt(first)) {
            say(player,"请在同一个已加载区块内连接。F3 + G 查看边界。"); return false;
        }
        BlockState source=level.getBlockState(first), target=level.getBlockState(last);
        if (!(source.getBlock() instanceof PulleyBlock driver) || !(target.getBlock() instanceof PulleyBlock driven)) {
            say(player,"带轮已拆除，请重新选点。"); return false;
        }
        var axis=source.getValue(AXIS);
        Direction forward=along(axis);
        int length=first.distManhattan(last);
        if (axis.isVertical() || length==0 || length>15 ||
                !(first.relative(forward,length).equals(last) || last.relative(forward,length).equals(first))) {
            say(player,"两个带轮必须等高、并排，连线垂直于水平轴。"); return false;
        }
        BlockPos base=first.relative(forward,length).equals(last) ? first : last;
        var route=new LinkedHashMap<BlockPos,BlockState>();
        boolean remove=true;
        int wheels=0;
        for (int i=0;i<=length;i++) {
            BlockPos q=base.relative(forward,i);
            BlockState s=level.getBlockState(q);
            if (!level.isInWorldBounds(q) || !level.mayInteract(player,q)) {
                say(player,"无法在 %s 装拆皮带。",q.toShortString()); return false;
            }
            if (s.isAir()) {
                if (!level.isUnobstructed(null,Shapes.create(new AABB(q)))) {
                    say(player,"请让开皮带路径：%s",q.toShortString()); return false;
                }
                remove=false;
            } else if ((s.getBlock() instanceof PulleyBlock || s.is(DRIVE_BELT.block.get())) && s.getValue(AXIS)==axis) {
                if (s.getBlock() instanceof PulleyBlock) {
                    wheels++;
                    int mask=mask(i,length);
                    if ((s.getValue(LINKS)&mask)!=mask) remove=false;
                }
            } else {
                say(player,"有障碍或轴向不同：%s",q.toShortString()); return false;
            }
            route.put(q,s);
        }
        int i=0;
        for (var e:route.entrySet()) {
            BlockState s=e.getValue();
            int mask=mask(i++,length);
            BlockState next;
            if (s.getBlock() instanceof PulleyBlock) {
                int old=s.getValue(LINKS);
                next=s.setValue(LINKS,remove ? old & ~mask : old | mask);
            } else next=remove ? Blocks.AIR.defaultBlockState() : DRIVE_BELT.block.get().defaultBlockState().setValue(AXIS,axis);
            if (!update(level,e.getKey(),next)) {
                say(player,"装拆被阻止，检查 %s。",e.getKey().toShortString()); return false;
            }
        }
        if (remove) say(player,"已拆除所选区间的传动皮带。");
        else say(player,"已接 %d 个带轮 · 同向 · 末轮 / 首轮 ×%.3f",wheels,driver.part(source).radius()/driven.part(target).radius());
        return true;
    }
    private static int mask(int i,int length) {
        return i==0 ? Part.POSITIVE : i==length ? Part.NEGATIVE : Part.BOTH;
    }
    private static boolean update(ServerLevel level,BlockPos p,BlockState next) {
        if (level.getBlockState(p)==next) return true;
        if (!level.setBlockAndUpdate(p,next)) return false;
        if (next.getBlock() instanceof PulleyBlock wheel) FactoryData.of(level).place(p,wheel.part(next));
        return true;
    }
    // A removed span propagates through its two neighbours only, stopping at each
    // nearest wheel. onRemove sees the new state, so recursion is bounded by 14 cells.
    static void broken(ServerLevel level,BlockPos p,BlockState old) {
        var axis=old.getValue(AXIS);
        int links=old.hasProperty(LINKS) ? old.getValue(LINKS) : Part.BOTH;
        for (int side:new int[]{Part.NEGATIVE,Part.POSITIVE}) {
            if ((links&side)==0) continue;
            BlockPos q=p.relative(along(axis),side==Part.POSITIVE ? 1 : -1);
            if (ChunkPos.asLong(p)!=ChunkPos.asLong(q)) continue;
            BlockState s=level.getBlockState(q);
            if (!s.hasProperty(AXIS) || s.getValue(AXIS)!=axis) continue;
            if (s.is(DRIVE_BELT.block.get())) level.removeBlock(q,false);
            else if (s.getBlock() instanceof PulleyBlock) update(level,q,s.setValue(LINKS,s.getValue(LINKS)&side));
        }
    }
}
