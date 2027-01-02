package principia.mechanics;

import principia.Principia;
import industry.foundation.Axis;
import industry.core.Lane;
import java.util.LinkedHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import static principia.mechanics.ComponentType.*;
import static principia.mechanics.FactoryData.*;
import static principia.Wrench.say;

/** Three ordinary stands. No hidden motor, custom recipe or blueprint-only tick path. */
final class TandemPlan {
    private TandemPlan() {}
    static void build(ServerLevel level, BlockPos floor, Player player,boolean strip) {
        boolean multi=strip && player.getOffhandItem().is(Mechanics.THIN.get());
        int wheels=strip ? 3 : 2;
        int east=wheels+1;
        var chunk=new ChunkPos(floor);
        var root=new BlockPos(Math.clamp(floor.getX(),chunk.getMinBlockX()+2,chunk.getMaxBlockX()-east),
                floor.getY()+1,Math.clamp(floor.getZ(),chunk.getMinBlockZ()+1,chunk.getMaxBlockZ()-5));
        var plan=new LinkedHashMap<BlockPos,ComponentType>();
        for (int z=0;z<=4;z++) {
            BlockPos base=root.south(z);
            plan.put(base.east(wheels),PULLEY);
            if (strip) plan.put(base.east(2),z==4 || multi && z==2 ? CVT : SHAFT);
            if (z%2!=0) {
                plan.put(base,BELT);
                plan.put(base.east(),SHAFT);
                continue;
            }
            for (int y=0;y<=1;y++) {
                var row=base.above(y);
                plan.put(row,ROLL);
                plan.put(row.west(2),GEAR_40);
                for (int side:new int[]{-1,1}) {
                    var bearing=row.offset(side,0,0);
                    plan.put(bearing,BEARING);
                    plan.put(y==0 ? bearing.below() : bearing.above(),FRAME);
                }
            }
        }
        plan.put(root.east(east),MOTOR);
        for (int z=-1;z<=5;z++) plan.put(root.south(z).below(),FRAME);
        for (int x=-2;x<=east;x++) for (int y=-1;y<=2;y++) for (int z=-1;z<=5;z++) {
            var p=root.offset(x,y,z);
            if (!level.isInWorldBounds(p) || !level.hasChunkAt(p) || !level.mayInteract(player,p)
                    || !level.isEmptyBlock(p) || (plan.containsKey(p) && !level.isUnobstructed(null,Shapes.create(new AABB(p))))) {
                say(player,"需要 %d × 7 × 4 格空地，请避开玩家和障碍。检查 %s。",east+3,p.toShortString()); return;
            }
        }
        for (var entry:plan.entrySet()) {
            ComponentType type=entry.getValue();
            var state=type.block.get().defaultBlockState().setValue(MachineBlock.AXIS,Direction.Axis.X);
            if (type==CVT) state=state.setValue(CvtBlock.POSITIVE,false);
            if (type==MOTOR) state=state.setValue(MachineBlock.POWER,2);
            if (!level.setBlockAndUpdate(entry.getKey(),state)) {
                say(player,"搭建被阻止，请检查 %s。",entry.getKey().toShortString()); return;
            }
        }
        if (!DriveBelt.connect(level,player,root.east(wheels),root.east(wheels).south(4))) return;
        var data=of(level);
        // NeoForge can defer onPlace until the item-use event returns. Project the
        // actual final states (including strap links) before commissioning the gaps.
        for (var p:plan.keySet()) {
            var state=level.getBlockState(p);
            if (state.getBlock() instanceof MachineBlock block) data.place(p,block.part(state));
        }
        var w=data.at(root);
        w.commit();
        int[] gaps=multi ? new int[]{6,5,4} : strip ? new int[]{15,10,8} : new int[]{20,15,10};
        for (int step=0;step<3;step++) {
            var lane=new Lane(pos(root.south(2*step)),Axis.Z);
            var nip=w.nips().stream().filter(n -> Lane.of(n).equals(lane)).findFirst().orElse(null);
            if (nip==null || !w.setGapM(lane,gaps[step]/1000.0)) {
                say(player,"第 %d 架调隙失败，请检查邻近轧辊。",step+1); return;
            }
            data.control(nip).auto=true;
        }
        data.setDirty();
        for (Item item:new Item[]{Mechanics.BILLET.get(),Principia.WRENCH.get(),Mechanics.STRAP.get()}) {
            var stack=new ItemStack(item);
            if (!player.getInventory().contains(stack) && player.getInventory().getFreeSlot()>=0)
                player.getInventory().add(stack.copyWithCount(item==Mechanics.BILLET.get() ? 8 : 1));
        }
        if (multi) say(player,"三架同咬 · 10 → 6 → 5 → 4 mm。北端 %s 投长钢板，第二架调 5/3，第三架调 2。",root.north().toShortString());
        else if (strip) say(player,"连轧试车 · 25 → 15 → 10 → 8 mm。北端 %s 投一块热钢坯，堆钢时将末架东侧变速箱调至 3/2。",root.north().toShortString());
        else say(player,"三架自动 · 25 → 20 → 15 → 10 mm。北端 %s 投热钢坯，南端收整张长钢板。",root.north().toShortString());
    }
}
