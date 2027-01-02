package principia.mechanics;

import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

final class CvtBlock extends MachineBlock {
    static final BooleanProperty POSITIVE=BooleanProperty.create("positive");
    CvtBlock() {
        super(ComponentType.CVT);
        registerDefaultState(defaultBlockState().setValue(POSITIVE,true));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(POSITIVE);
    }
    private static BlockState point(BlockState state,Direction out) {
        return state.setValue(AXIS,out.getAxis()).setValue(POSITIVE,out.getAxisDirection()==Direction.AxisDirection.POSITIVE);
    }
    static Direction output(BlockState state) {
        return Direction.fromAxisAndDirection(state.getValue(AXIS),state.getValue(POSITIVE)
                ? Direction.AxisDirection.POSITIVE : Direction.AxisDirection.NEGATIVE);
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return point(defaultBlockState(),ctx.getClickedFace());
    }
    @Override public BlockState rotate(BlockState state,Rotation rotation) { return point(state,rotation.rotate(output(state))); }
    @Override public BlockState mirror(BlockState state,Mirror mirror) { return point(state,mirror.mirror(output(state))); }
    @Override industry.core.Part part(BlockState state) {
        return type.part(industry.foundation.Axis.valueOf(state.getValue(AXIS).name()),state.getValue(POSITIVE)?0:1);
    }
}
