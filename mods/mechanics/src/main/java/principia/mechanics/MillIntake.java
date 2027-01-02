package principia.mechanics;

import industry.core.Lane;
import industry.core.Nip;
import industry.core.Workshop;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.items.IItemHandler;
import static principia.mechanics.FactoryData.*;

/** No inventory buffer: accept exactly one valid piece directly into an idle nip. */
final class MillIntake implements IItemHandler {
    private final ServerLevel level;
    private final BlockPos roll;
    private final Direction side;
    private MillIntake(ServerLevel level, BlockPos pos, Direction side) {
        this.level=level; roll=pos.immutable(); this.side=side;
    }
    static void register(RegisterCapabilitiesEvent event) {
        event.registerBlock(Capabilities.ItemHandler.BLOCK,(level,p,state,be,side) ->
                level instanceof ServerLevel server ? new MillIntake(server,p,side) : null,ComponentType.ROLL.block.get(),ComponentType.TOOTHED_ROLL.block.get(),ComponentType.BELT.block.get(),ComponentType.MECHANICAL_SHEAR.block.get(),ComponentType.SHEAR_FEED.block.get(),ComponentType.KNIFE_ROTOR.block.get());
    }
    static boolean accept(Workshop w,Nip nip,MillControl c,ItemStack stack,boolean simulate) {
        Steel input=Steel.read(stack);
        if (input==null || !c.ready(w,nip)) return false;
        Lane lane=Lane.of(nip);
        if (input.gauge()<=Math.round(w.gapM(lane).orElseThrow()*10000)) return false;
        return simulate || c.feed(w,nip,input);
    }
    static void scan(ServerLevel level,Workshop w,Nip nip,MillControl c) {
        if (!c.auto || !c.ready(w,nip)) return;
        BlockPos p=block(w.port(Lane.of(nip),-c.sign(w,nip)).pos());
        if (!level.hasChunkAt(p) || !level.isEmptyBlock(p)) return;
        for (ItemEntity e:level.getEntitiesOfClass(ItemEntity.class,new AABB(p),ItemEntity::isAlive)) {
            if (e.hasPickUpDelay() || !accept(w,nip,c,e.getItem(),false)) continue;
            if (e.getItem().getCount()==1) e.discard();
            else e.setItem(e.getItem().copyWithCount(e.getItem().getCount()-1));
            return;
        }
    }
    @Override public ItemStack insertItem(int slot,ItemStack stack,boolean simulate) {
        if (!isItemValid(slot,stack) || !level.hasChunkAt(roll)) return stack;
        FactoryData data=of(level);
        Workshop w=data.at(roll); w.commit();
        if (level.getBlockState(roll).getBlock() instanceof MachineBlock b && (b.type.horizontalFeed() || b.type.cutter())) {
            BlockPos feed=roll;
            if (b.type==ComponentType.KNIFE_ROTOR) {
                if (side!=Direction.UP || !level.getBlockState(roll.below()).is(ComponentType.SHEAR_FEED.block.get())) return stack;
                feed=roll.below();
            }
            if (!data.canReceive(pos(feed)) || !w.partsView().containsKey(pos(feed))) return stack;
            Lane lane=Conveyor.lane(w,pos(feed));
            if (side!=Direction.UP && side!=null && (!side.getAxis().name().equals(lane.axis().name())
                    || side.getAxisDirection().getStep()!=-Conveyor.sign(w,lane))) return stack;
            if (!Conveyor.accept(w,lane,stack,simulate)) return stack;
            if (!simulate) data.setDirty();
            return stack.copyWithCount(stack.getCount()-1);
        }
        if (!ComponentType.isRoll(level.getBlockState(roll))) return stack;
        // On a shared roll use the actual inlet face, not the first nip in scan order.
        Nip n=null;
        for (Nip candidate:w.nips()) {
            if (!MillTool.touches(candidate,roll)) continue;
            if (side==null && n==null) n=candidate;
            if (side!=null && side.getAxis().name().equals(candidate.feedAxis().name())
                    && side.getAxisDirection().getStep()==-data.control(candidate).sign(w,candidate)) {
                n=candidate;
                break;
            }
        }
        if (n==null) return stack;
        MillControl c=data.control(n);
        if (!c.auto || !accept(w,n,c,stack,simulate)) return stack;
        if (!simulate) data.setDirty();
        return stack.copyWithCount(stack.getCount()-1);
    }
    @Override public boolean isItemValid(int slot,ItemStack stack) { return slot==0 && Steel.gauge(stack)>0; }
    @Override public ItemStack extractItem(int slot,int amount,boolean simulate) { return ItemStack.EMPTY; }
    @Override public ItemStack getStackInSlot(int slot) { return ItemStack.EMPTY; }
    @Override public int getSlots() { return 1; }
    @Override public int getSlotLimit(int slot) { return 1; }
}
