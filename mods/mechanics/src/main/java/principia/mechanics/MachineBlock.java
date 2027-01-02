package principia.mechanics;

import principia.Observation;
import principia.Wrench;
import industry.foundation.Axis;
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

class MachineBlock extends RotatedPillarBlock implements EntityBlock, Wrench.Target, Observation.Target {
    @Override public void inspect(ServerLevel level, net.minecraft.world.item.context.UseOnContext ctx) {
        var at = ctx.getClickedPos();
        var w = FactoryData.of(level).at(at);
        w.commit();
        MillTool.inspect(level, at, ctx.getPlayer(), level.getBlockState(at), w,
                MillTool.find(w, at, ctx.getClickLocation()));
    }
    @Override public boolean largeOverlay() { return type == ComponentType.GEAR_60; }
    @Override public Observation observe(ServerLevel level, BlockHitResult hit, int mask) {
        return MechanicalObservation.sample(level, hit, mask);
    }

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
        if (!type.pulley() && !type.horizontalFeed() && type!=ComponentType.KNIFE_ROTOR) return super.getStateForPlacement(ctx);
        // Top placement follows the sight line; a side click copies the axle face.
        Direction face=ctx.getClickedFace();
        Direction.Axis axle=face.getAxis().isVertical() ? ctx.getHorizontalDirection().getClockWise().getAxis() : face.getAxis();
        return defaultBlockState().setValue(AXIS,axle);
    }
    Part part(BlockState state) {
        return type.part(Axis.valueOf(state.getValue(AXIS).name()), type.pulley() ? state.getValue(PulleyBlock.LINKS) : state.getValue(POWER));
    }
    @Override public BlockEntity newBlockEntity(BlockPos p, BlockState state) { return new Rotor(p,state); }
    @Override protected net.minecraft.world.phys.shapes.VoxelShape getShape(BlockState state,
            net.minecraft.world.level.BlockGetter level,BlockPos p,net.minecraft.world.phys.shapes.CollisionContext context) {
        if (type==ComponentType.DRIVE_BELT) return state.getValue(AXIS)==Direction.Axis.X
                ? Block.box(5,1,0,11,15,16) : Block.box(0,1,5,16,15,11);
        return super.getShape(state,level,p,context);
    }
    @Override protected RenderShape getRenderShape(BlockState state) {
        if (type==ComponentType.DRIVE_BELT) return RenderShape.INVISIBLE; // drawn between the pulleys
        return type.moving() ? RenderShape.ENTITYBLOCK_ANIMATED : RenderShape.MODEL;
    }
    @Override protected void onPlace(BlockState state, Level level, BlockPos p, BlockState old, boolean moved) {
        super.onPlace(state,level,p,old,moved);
        if (level instanceof ServerLevel server) FactoryData.of(server).place(p,part(state));
    }
    @Override protected void onRemove(BlockState state, Level level, BlockPos p, BlockState next, boolean moved) {
        if (!next.is(this) && level instanceof ServerLevel server) {
            FactoryData.of(server).remove(p);
            if (type.pulley() || type==ComponentType.DRIVE_BELT) DriveBelt.broken(server,p,state);
        }
        super.onRemove(state,level,p,next,moved);
    }
    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos p, Player player, BlockHitResult hit) {
        if (!player.getMainHandItem().isEmpty()) return InteractionResult.PASS;
        if (level instanceof ServerLevel server) {
            if (type==ComponentType.LOAD_BENCH) LoadBench.use(server,p,state,player);
            else if (type==ComponentType.CVT) CvtMenu.open(server,p,player);
            else if (type.pulley() || type==ComponentType.DRIVE_BELT)
                Wrench.say(player,"用传动皮带依次点两个带轮，重复操作可拆带。这里不输送物料。");
            else if (type.roll() && !player.isShiftKeyDown()) MillMenu.open(server,p,player,hit.getLocation());
            else if (type.cutter()) CutterMenu.interact(server,p,player,type,net.minecraft.world.item.ItemStack.EMPTY);
            else MillTool.collect(server,p,player,hit.getLocation());
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
