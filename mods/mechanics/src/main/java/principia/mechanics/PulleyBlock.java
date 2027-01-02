package principia.mechanics;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

final class PulleyBlock extends MachineBlock {
    // Negative / positive along the horizontal direction perpendicular to the axle.
    static final IntegerProperty LINKS=IntegerProperty.create("links",0,3);
    PulleyBlock(ComponentType type) {
        super(type);
        registerDefaultState(defaultBlockState().setValue(LINKS,0));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(LINKS);
    }
}
