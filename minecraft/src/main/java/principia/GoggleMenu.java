package principia;

import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import static principia.Goggles.*;

/** Fixed sockets. The real module stacks always live on the goggles or in the player's inventory. */
final class GoggleMenu extends AbstractContainerMenu {
    private final SimpleContainerData data=new SimpleContainerData(3);
    private final Inventory inventory;
    private final InteractionHand hand;
    private final ItemStack glasses;
    GoggleMenu(int id,Inventory inv) { this(id,inv,null); }
    GoggleMenu(int id,Inventory inv,InteractionHand hand) {
        super(Principia.GOGGLE_MENU.get(),id);
        inventory=inv;
        this.hand=hand;
        glasses=hand==null ? ItemStack.EMPTY : inv.player.getItemInHand(hand);
        addDataSlots(data);
        refresh();
    }
    int installed() { return data.get(0); }
    int available() { return data.get(1); }
    boolean full() { return data.get(2)!=0; }
    int command(Goggles.Module m) { return (installed()<<4)|m.ordinal(); }
    private int find(Goggles.Module m) {
        for (int i=0;i<inventory.items.size();i++)
            if (inventory.getItem(i).is(m.item.get())) return i;
        return -1;
    }
    private void refresh() {
        if (hand==null) return;
        data.set(0,mask(glasses));
        int has=0;
        for (var m:MODULES) if (find(m)>=0) has|=m.bit();
        data.set(1,has);
    }
    @Override public void broadcastChanges() { refresh(); super.broadcastChanges(); }
    @Override public boolean stillValid(Player p) {
        return hand==null ? p.level().isClientSide() : p==inventory.player && p.getItemInHand(hand)==glasses
                && glasses.getCount()==1 && glasses.is(Principia.GOGGLES.get()) && p.isAlive();
    }
    @Override public boolean clickMenuButton(Player p,int id) {
        if (p.level().isClientSide() || p.containerMenu!=this || !stillValid(p) || (id&15)>=MODULES.length
                || (id>>>4)!=mask(glasses)) return false;
        var m=MODULES[id&15];
        var parts=NonNullList.withSize(MODULES.length,ItemStack.EMPTY);
        var c=contents(glasses);
        if (c.getSlots()>parts.size()) return false;
        c.copyInto(parts);
        int slot=m.ordinal();
        var part=parts.get(slot);
        if (part.isEmpty()) {
            int source=find(m);
            if (source<0) return false;
            parts.set(slot,inventory.getItem(source).split(1));
        } else {
            if (!part.is(m.item.get()) || part.getCount()!=1) return false;
            int target=inventory.getSlotWithRemainingSpace(part);
            if (target<0) target=inventory.getFreeSlot();
            if (target<0) { data.set(2,1); broadcastChanges(); return false; }
            if (inventory.getItem(target).isEmpty()) inventory.setItem(target,part);
            else inventory.getItem(target).grow(1);
            parts.set(slot,ItemStack.EMPTY);
        }
        var after=ItemContainerContents.fromItems(parts);
        if (after.getSlots()==0) glasses.remove(DataComponents.CONTAINER);
        else glasses.set(DataComponents.CONTAINER,after);
        inventory.setChanged();
        // Only send socket data here. Vanilla ignores non-hotbar inventory slot updates
        // while another menu is open; leave them dirty for the first tick after close.
        data.set(2,0); broadcastChanges();
        return true;
    }
    @Override public ItemStack quickMoveStack(Player player,int index) { return ItemStack.EMPTY; }
}
