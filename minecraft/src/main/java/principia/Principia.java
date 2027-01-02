package principia;

import industry.optics.assembly.OpticalAssemblies;
import industry.optics.assembly.OpticalBlank;
import industry.optics.assembly.OpticalModifier;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.registries.*;

@Mod(Principia.ID)
public final class Principia {
    public static final String ID = "principia";
    static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ID);
    static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, ID);
    static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, ID);
    static final DeferredRegister<net.minecraft.world.inventory.MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, ID);
    static final Supplier<net.minecraft.world.inventory.MenuType<MillMenu>> MILL_MENU = MENUS.register("mill", () ->
        new net.minecraft.world.inventory.MenuType<>(MillMenu::new, net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS));
    static final Supplier<net.minecraft.world.inventory.MenuType<CutterMenu>> CUTTER_MENU = MENUS.register("cutter", () ->
        new net.minecraft.world.inventory.MenuType<>(CutterMenu::new, net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS));
    static final Supplier<net.minecraft.world.inventory.MenuType<ShearMenu>> SHEAR_MENU = MENUS.register("shear", () ->
        new net.minecraft.world.inventory.MenuType<>(ShearMenu::new, net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS));
    static final Supplier<net.minecraft.world.inventory.MenuType<GoggleMenu>> GOGGLE_MENU = MENUS.register("goggles", () ->
        new net.minecraft.world.inventory.MenuType<>(GoggleMenu::new, net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS));
    static final Supplier<net.minecraft.world.inventory.MenuType<OpticalMenu>> OPTICAL_MENU = MENUS.register("optical", () ->
        new net.minecraft.world.inventory.MenuType<>(OpticalMenu::new, net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS));
    static final Supplier<net.minecraft.world.inventory.MenuType<OpticalAssemblyMenu>> OPTICAL_ASSEMBLY_MENU = MENUS.register("optical_assembly", () ->
        new net.minecraft.world.inventory.MenuType<>(OpticalAssemblyMenu::new, net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS));
    static final DeferredItem<Goggles> GOGGLES = ITEMS.register("engineer_goggles", () -> new Goggles());
    static final DeferredItem<OpticalBreakTool> OPTICAL_BREAK = ITEMS.register("optical_breakpoint", () -> new OpticalBreakTool());
    static final List<DeferredBlock<MachineBlock>> PARTS = new ArrayList<>();
    static final List<DeferredBlock<OpticalBlock>> OPTICAL_PARTS = new ArrayList<>();
    static final DeferredBlock<OpticalAssemblyTableBlock> OPTICAL_ASSEMBLY_TABLE = BLOCKS.register("optical_assembly_table", OpticalAssemblyTableBlock::new);
    static final DeferredItem<net.minecraft.world.item.BlockItem> OPTICAL_ASSEMBLY_TABLE_ITEM = ITEMS.register("optical_assembly_table", () ->
        new net.minecraft.world.item.BlockItem(OPTICAL_ASSEMBLY_TABLE.get(), new net.minecraft.world.item.Item.Properties()));
    static final DeferredBlock<OpticalCompiledBlock> OPTICAL_COMPONENT = BLOCKS.register("optical_component", OpticalCompiledBlock::new);
    static final DeferredItem<OpticalCompiledBlockItem> OPTICAL_COMPONENT_ITEM = ITEMS.register("optical_component", () ->
        new OpticalCompiledBlockItem(OPTICAL_COMPONENT.get(), new net.minecraft.world.item.Item.Properties()));
    static final DeferredItem<MillTool> PLAN = tool("mill_plan", MillTool.Mode.BUILD);
    static final Supplier<net.minecraft.world.inventory.MenuType<CvtMenu>> CVT_MENU = MENUS.register("cvt", () ->
        new net.minecraft.world.inventory.MenuType<>(CvtMenu::new, net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS));
    static final DeferredItem<MillTool> CVT_PLAN = tool("cvt_plan", MillTool.Mode.CVT_PLAN);
    static final DeferredItem<MillTool> TANDEM_PLAN = tool("tandem_plan", MillTool.Mode.TANDEM_PLAN);
    static final DeferredItem<DriveBelt> STRAP = ITEMS.register("transmission_belt", DriveBelt::new);
    static final DeferredItem<MillTool> ROTARY_PLAN = tool("rotary_shear_plan", MillTool.Mode.ROTARY_PLAN);
    static final DeferredItem<MillTool> WRENCH = tool("wrench", MillTool.Mode.INSPECT);
    static final DeferredItem<MillTool> BILLET = tool("hot_billet", MillTool.Mode.FEED);
    static final DeferredItem<MillTool> PLATE = tool("steel_plate_20mm", MillTool.Mode.FEED);
    static final DeferredItem<MillTool> THIN = tool("steel_plate_10mm", MillTool.Mode.FEED);
    static final DeferredItem<MillTool> SHEAR = tool("hand_shear", MillTool.Mode.SHEAR);
    static final DeferredItem<MillTool> CUT10 = tool("cut_steel_plate_10mm", MillTool.Mode.FEED);
    static final DeferredItem<MillTool> CUT20 = tool("cut_steel_plate_20mm", MillTool.Mode.FEED);
    static final DeferredItem<MillTool> LONG = tool("long_steel_plate", MillTool.Mode.FEED);
    static final DeferredItem<MillTool> WORKPIECE = tool("workpiece", MillTool.Mode.FEED);
    static final DeferredItem<MillTool> CUSTOM = tool("rolled_steel", MillTool.Mode.FEED);
    static final Supplier<BlockEntityType<Rotor>> ROTOR = ENTITIES.register("rotor", () ->
        BlockEntityType.Builder.of(Rotor::new, PARTS.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));
    static final Supplier<BlockEntityType<OpticalBlockEntity>> OPTICAL_ENTITY = ENTITIES.register("optical", () ->
        BlockEntityType.Builder.of(OpticalBlockEntity::new, OPTICAL_PARTS.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));
    static final Supplier<BlockEntityType<OpticalCompiledBlockEntity>> OPTICAL_COMPONENT_ENTITY = ENTITIES.register("optical_component", () ->
        BlockEntityType.Builder.of(OpticalCompiledBlockEntity::new, OPTICAL_COMPONENT.get()).build(null));

    private static DeferredItem<MillTool> tool(String name, MillTool.Mode mode) {
        return ITEMS.register(name, () -> new MillTool(mode));
    }

    public Principia(IEventBus bus) {
        for (ComponentType type : ComponentType.values()) {
            type.block = BLOCKS.register(type.id(), () -> type==ComponentType.CVT ? new CvtBlock() : type.pulley() ? new PulleyBlock(type) : new MachineBlock(type));
            PARTS.add(type.block);
            if (type!=ComponentType.DRIVE_BELT) ITEMS.registerSimpleBlockItem(type.block);
        }
        for (Meter.Mode mode : Meter.Mode.values()) ITEMS.register(mode.id,() -> new Meter(mode));
        for (OpticalComponent type : OpticalComponent.values()) {
            type.block = BLOCKS.register(type.id(), () -> new OpticalBlock(type));
            OPTICAL_PARTS.add(type.block);
            ITEMS.registerSimpleBlockItem(type.block);
        }
        for (Goggles.Module m : Goggles.MODULES) m.item=ITEMS.registerSimpleItem(m.id);
        for (OpticalBlank blank : OpticalAssemblies.blanks()) {
            String id = blank.id();
            ITEMS.register(OpticalAssemblyText.itemIdForBlank(id), () ->
                    new OpticalCatalogItem(OpticalCatalogItem.Category.BLANK, id));
        }
        for (OpticalModifier modifier : OpticalAssemblies.modifiers()) {
            String id = modifier.id();
            ITEMS.register(OpticalAssemblyText.itemIdForModifier(id), () ->
                    new OpticalCatalogItem(OpticalCatalogItem.Category.MODIFIER, id));
        }
        TABS.register("workshop", () -> CreativeModeTab.builder()
            .title(Component.translatable("tab.principia.workshop"))
            .icon(() -> WRENCH.get().getDefaultInstance())
            .displayItems((params,out) -> ITEMS.getEntries().stream().filter(i -> i.get()!=CUSTOM.get() && i.get()!=WORKPIECE.get() && i.get()!=LONG.get()).forEach(i -> out.accept(i.get()))).build());
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        TABS.register(bus);
        MENUS.register(bus);
        bus.addListener(MillIntake::register);
        bus.addListener(Observation::register);
        bus.addListener(CvtMenu.Command::register);
        bus.addListener(OpticalPanel::register);
        bus.addListener(OpticalAssemblyPanel::register);
        NeoForge.EVENT_BUS.addListener(Observation::tick);
        NeoForge.EVENT_BUS.addListener(FactoryData::tick);
        NeoForge.EVENT_BUS.addListener(OpticalData::tick);
    }
}
