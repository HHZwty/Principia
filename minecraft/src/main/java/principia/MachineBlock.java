package principia;

import industry.core.Axis;
import industry.core.Part;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;

final class MachineBlock extends RotatedPillarBlock implements EntityBlock {
    static final IntegerProperty POWER = IntegerProperty.create("power_setting",0,2);
    final ComponentType type;
    MachineBlock(ComponentType type) {
        super(Properties.of().strength(2.5f).sound(SoundType.METAL).noOcclusion().pushReaction(PushReaction.BLOCK));
        this.type = type;
        registerDefaultState(defaultBlockState().setValue(AXIS, Direction.Axis.X).setValue(POWER, 0));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b) {
        super.createBlockStateDefinition(b);
        b.add(POWER);
    }
    @Override public BlockState getStateForPlacement(net.minecraft.world.item.context.BlockPlaceContext ctx) {
        if (!type.horizontalFeed() && type!=ComponentType.KNIFE_ROTOR) return super.getStateForPlacement(ctx);
        // Top placement follows the sight line; a side click copies the axle face.
        Direction face=ctx.getClickedFace();
        Direction.Axis axle=face.getAxis().isVertical() ? ctx.getHorizontalDirection().getClockWise().getAxis() : face.getAxis();
        return defaultBlockState().setValue(AXIS,axle);
    }
    Part part(BlockState state) {
        return type.part(Axis.valueOf(state.getValue(AXIS).name()), state.getValue(POWER));
    }
    @Override public BlockEntity newBlockEntity(BlockPos p, BlockState state) { return new Rotor(p,state); }
    @Override protected RenderShape getRenderShape(BlockState state) {
        return type.moving() ? RenderShape.ENTITYBLOCK_ANIMATED : RenderShape.MODEL;
    }
    @Override protected void onPlace(BlockState state, Level level, BlockPos p, BlockState old, boolean moved) {
        super.onPlace(state,level,p,old,moved);
        if (level instanceof ServerLevel server) FactoryData.of(server).place(p,part(state));
    }
    @Override protected void onRemove(BlockState state, Level level, BlockPos p, BlockState next, boolean moved) {
        if (!next.is(this) && level instanceof ServerLevel server) FactoryData.of(server).remove(p);
        super.onRemove(state,level,p,next,moved);
    }
    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos p, Player player, BlockHitResult hit) {
        if (!player.getMainHandItem().isEmpty()) return InteractionResult.PASS;
        if (level instanceof ServerLevel server) {
            if (type == ComponentType.ROLL && !player.isShiftKeyDown()) MillMenu.open(server,p,player,hit.getLocation());
            else if (type.cutter()) CutterMenu.interact(server,p,player,type,net.minecraft.world.item.ItemStack.EMPTY);
            else MillTool.collect(server,p,player,hit.getLocation());
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
