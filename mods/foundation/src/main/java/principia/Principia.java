package principia;

import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.registries.*;

@Mod(Principia.ID)
public final class Principia {
    public static final String ID = "principia";
    static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, ID);
    static final DeferredRegister<net.minecraft.world.inventory.MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, ID);
    static final Supplier<net.minecraft.world.inventory.MenuType<GoggleMenu>> GOGGLE_MENU = MENUS.register("goggles", () ->
        new net.minecraft.world.inventory.MenuType<>(GoggleMenu::new, net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS));
    static final DeferredItem<Goggles> GOGGLES = ITEMS.register("engineer_goggles", () -> new Goggles());
    public static final DeferredItem<Wrench> WRENCH = ITEMS.register("wrench", Wrench::new);
    public static final net.minecraft.resources.ResourceKey<CreativeModeTab> WORKSHOP =
            net.minecraft.resources.ResourceKey.create(Registries.CREATIVE_MODE_TAB,
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(ID, "workshop"));

    public Principia(IEventBus bus) {
        for (Goggles.Module m : Goggles.MODULES) m.item=ITEMS.registerSimpleItem(m.id);
        TABS.register("workshop", () -> CreativeModeTab.builder()
            .title(Component.translatable("tab.principia.workshop"))
            .icon(() -> WRENCH.get().getDefaultInstance())
            .displayItems((params,out) -> ITEMS.getEntries().forEach(i -> out.accept(i.get()))).build());
        ITEMS.register(bus);
        TABS.register(bus);
        MENUS.register(bus);
        bus.addListener(Observation::register);
        NeoForge.EVENT_BUS.addListener(Observation::tick);
    }
}
