package principia.mechanics;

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

@Mod(Mechanics.MOD_ID)
public final class Mechanics {
    public static final String MOD_ID = "principia_mechanics";
    private static final String ID = Principia.ID;
    static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ID);
    static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, ID);
    static final DeferredRegister<net.minecraft.world.inventory.MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, ID);
    static final Supplier<net.minecraft.world.inventory.MenuType<MillMenu>> MILL_MENU = MENUS.register("mill", () ->
        new net.minecraft.world.inventory.MenuType<>(MillMenu::new, net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS));
    static final Supplier<net.minecraft.world.inventory.MenuType<CutterMenu>> CUTTER_MENU = MENUS.register("cutter", () ->
        new net.minecraft.world.inventory.MenuType<>(CutterMenu::new, net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS));
    static final Supplier<net.minecraft.world.inventory.MenuType<ShearMenu>> SHEAR_MENU = MENUS.register("shear", () ->
        new net.minecraft.world.inventory.MenuType<>(ShearMenu::new, net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS));
    static final List<DeferredBlock<MachineBlock>> PARTS = new ArrayList<>();
    static final DeferredItem<MillTool> PLAN = tool("mill_plan", MillTool.Mode.BUILD);
    static final Supplier<net.minecraft.world.inventory.MenuType<CvtMenu>> CVT_MENU = MENUS.register("cvt", () ->
        new net.minecraft.world.inventory.MenuType<>(CvtMenu::new, net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS));
    static final DeferredItem<MillTool> CVT_PLAN = tool("cvt_plan", MillTool.Mode.CVT_PLAN);
    static final DeferredItem<MillTool> TANDEM_PLAN = tool("tandem_plan", MillTool.Mode.TANDEM_PLAN);
    static final DeferredItem<DriveBelt> STRAP = ITEMS.register("transmission_belt", DriveBelt::new);
    static final DeferredItem<MillTool> ROTARY_PLAN = tool("rotary_shear_plan", MillTool.Mode.ROTARY_PLAN);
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

    private static DeferredItem<MillTool> tool(String name, MillTool.Mode mode) {
        return ITEMS.register(name, () -> new MillTool(mode));
    }

    public Mechanics(IEventBus bus) {
        for (ComponentType type : ComponentType.values()) {
            type.block = BLOCKS.register(type.id(), () -> type==ComponentType.CVT ? new CvtBlock() : type.pulley() ? new PulleyBlock(type) : new MachineBlock(type));
            PARTS.add(type.block);
            if (type!=ComponentType.DRIVE_BELT) ITEMS.registerSimpleBlockItem(type.block);
        }
        for (Meter.Mode mode : Meter.Mode.values()) ITEMS.register(mode.id,() -> new Meter(mode));
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        MENUS.register(bus);
        bus.addListener(MillIntake::register);
        bus.addListener(CvtMenu.Command::register);
        NeoForge.EVENT_BUS.addListener(FactoryData::tick);
        bus.addListener(this::addItems);
    }

    private void addItems(net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent event) {
        if (!Principia.WORKSHOP.equals(event.getTabKey())) return;
        for (var item : ITEMS.getEntries()) {
            if (item == CUSTOM || item == WORKPIECE || item == LONG) continue;
            event.accept(item.get());
        }
    }
}
