package principia.mechanics;

import principia.Wrench;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;

/** No material is held by the screen. A cut commits only after both pieces fit. */
final class ShearMenu extends AbstractContainerMenu {
    private static final int GAUGE=0, LO=1, HI=2, SERIAL=3, FULL=4, TAIL=5;
    private static final int SHIFT=18; // 250000 mm maximum; remaining positive VarInt bits identify the preview.
    private final SimpleContainerData data=new SimpleContainerData(TAIL+1);
    private final Inventory inventory;
    private int slot;
    private ItemStack expected=ItemStack.EMPTY;

    private static boolean hasTool(Inventory inv) {
        return inv.items.stream().anyMatch(s -> s.is(Mechanics.SHEAR.get())) || inv.player.getOffhandItem().is(Mechanics.SHEAR.get());
    }
    static void open(Player player,ItemStack held) {
        Steel input=Steel.read(held);
        if (!player.isCreative()) Wrench.say(player,"试玩剪切仅限创造模式。");
        else if (input==null || input.gauge()>Steel.MAX) Wrench.say(player,"手动剪板器只接收厚度不超过 20 mm 的钢板。请先轧制钢坯。");
        else if (!hasTool(player.getInventory())) Wrench.say(player,"背包里需要一把手动剪板器。");
        else player.openMenu(new SimpleMenuProvider((id,inv,p) -> new ShearMenu(id,inv,held),Component.literal("手动定尺剪切")));
    }
    ShearMenu(int id,Inventory inv) { this(id,inv,ItemStack.EMPTY); }
    private ShearMenu(int id,Inventory inv,ItemStack held) {
        super(Mechanics.SHEAR_MENU.get(),id);
        inventory=inv;
        addDataSlots(data);
        if (!held.isEmpty()) select(inv.selected,Steel.read(held));
    }
    private void select(int index,Steel s) {
        slot=index;
        expected=inventory.getItem(index).copyWithCount(1);
        data.set(TAIL,s.remnant()?1:0);
        data.set(GAUGE,s.gauge()); data.set(LO,s.units()&32767); data.set(HI,s.units()>>>15);
    }
    Steel input() {
        int g=data.get(GAUGE), u=data.get(LO)+(data.get(HI)<<15);
        return g>=Steel.MIN && g<=Steel.MAX && u>0 && u<=Steel.FULL ? new Steel(g,u,data.get(TAIL)!=0) : null;
    }
    boolean full() { return data.get(FULL)!=0; }
    int command(int mm) { return (data.get(SERIAL)<<SHIFT) | mm; }
    record Parts(Steel head,Steel tail) {}
    Parts preview(int mm) {
        Steel s=input();
        if (s==null || mm<=0 || mm>Steel.FULL || mm*s.gauge()>=s.units()) return null;
        var cut=s.piece().shear(mm/1000.0).orElse(null);
        if (cut==null) return null;
        Steel a=Steel.from(cut.head()), b=Steel.from(cut.tail());
        if (a==null || b==null || a.units()+b.units()!=s.units()) return null;
        return new Parts(a,b);
    }
    @Override public boolean stillValid(Player p) {
        if (expected.isEmpty()) return p.level().isClientSide();
        return p==inventory.player && p.isCreative() && hasTool(inventory)
                && ItemStack.isSameItemSameComponents(expected,inventory.getItem(slot));
    }
    private static int put(List<ItemStack> items,ItemStack piece) {
        int empty=-1;
        for (int i=0;i<items.size();i++) {
            ItemStack there=items.get(i);
            if (there.isEmpty()) {
                if (empty<0) empty=i;
            } else if (ItemStack.isSameItemSameComponents(there,piece) && there.getCount()<there.getMaxStackSize()) {
                there.grow(1);
                return i;
            }
        }
        if (empty>=0) items.set(empty,piece);
        return empty;
    }
    @Override public boolean clickMenuButton(Player p,int id) {
        if (p.containerMenu!=this || p.level().isClientSide() || !stillValid(p) || id>>>SHIFT!=data.get(SERIAL)) return false;
        Parts cut=preview(id&((1<<SHIFT)-1));
        if (cut==null) return false;
        List<ItemStack> after=new ArrayList<>(inventory.items.size());
        for (ItemStack s:inventory.items) after.add(s.copy());
        after.get(slot).shrink(1);
        int tail;
        if (after.get(slot).isEmpty()) {
            after.set(slot,cut.tail.stack());
            tail=slot;
        } else tail=put(after,cut.tail.stack());
        int head=put(after,cut.head.stack());
        if (head<0 && tail==slot) {
            // The hand may be the only free slot while another stack can take the tail.
            after.set(slot,cut.head.stack());
            tail=put(after,cut.tail.stack());
            head=slot;
        }
        if (tail<0 || head<0) {
            data.set(FULL,1);
            broadcastChanges();
            return false;
        }
        for (int i=0;i<after.size();i++)
            if (!ItemStack.matches(inventory.getItem(i),after.get(i))) inventory.setItem(i,after.get(i));
        inventory.setChanged();
        select(tail,cut.tail);
        data.set(FULL,0);
        data.set(SERIAL,(data.get(SERIAL)+1)&8191);
        broadcastChanges();
        p.level().playSound(null,p.blockPosition(),SoundEvents.SHEEP_SHEAR,SoundSource.PLAYERS,.8f,.8f);
        return true;
    }
    @Override public ItemStack quickMoveStack(Player p,int i) { return ItemStack.EMPTY; }
}
