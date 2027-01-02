package principia.optics;

import principia.Principia;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.registries.*;

@Mod(Optics.MOD_ID)
public final class Optics {
    public static final String MOD_ID = "principia_optics";
    private static final String ID = Principia.ID;
    static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ID);
    static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, ID);
    static final DeferredRegister<net.minecraft.world.inventory.MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, ID);
    static final Supplier<net.minecraft.world.inventory.MenuType<OpticalMenu>> OPTICAL_MENU = MENUS.register("optical", () ->
        new net.minecraft.world.inventory.MenuType<>(OpticalMenu::new, net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS));
    static final DeferredItem<OpticalBreakTool> OPTICAL_BREAK = ITEMS.register("optical_breakpoint", () -> new OpticalBreakTool());
    static final List<DeferredBlock<OpticalBlock>> OPTICAL_PARTS = new ArrayList<>();
    static final Supplier<BlockEntityType<OpticalBlockEntity>> OPTICAL_ENTITY = ENTITIES.register("optical", () ->
        BlockEntityType.Builder.of(OpticalBlockEntity::new, OPTICAL_PARTS.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    public Optics(IEventBus bus) {
        for (OpticalComponent type : OpticalComponent.values()) {
            type.block = BLOCKS.register(type.id(), () -> new OpticalBlock(type));
            OPTICAL_PARTS.add(type.block);
            ITEMS.registerSimpleBlockItem(type.block);
        }
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        MENUS.register(bus);
        bus.addListener(OpticalPanel::register);
        NeoForge.EVENT_BUS.addListener(OpticalData::tick);
        bus.addListener(this::addItems);
    }

    private void addItems(net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent event) {
        if (!Principia.WORKSHOP.equals(event.getTabKey())) return;
        for (var item : ITEMS.getEntries()) {
            event.accept(item.get());
        }
    }
}
