package principia.optics;

import principia.Observation;
import principia.Wrench;
import industry.optics.OpticalPart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;

/** 光学方块只是核心 OpticalPart 的游戏外壳；服务端真值在 OpticalData。 */
final class OpticalBlock extends Block implements EntityBlock, Wrench.Target, Observation.Target {
    @Override public void inspect(ServerLevel level, net.minecraft.world.item.context.UseOnContext ctx) {
        optical(level, ctx.getClickedPos(), ctx.getPlayer(), level.getBlockState(ctx.getClickedPos()));
    }
    @Override public Observation observe(ServerLevel level, BlockHitResult hit, int mask) {
        return OpticalObservation.opticalSample(level, hit.getBlockPos(), mask);
    }
    /** 扳手右键读取光学构件；潜行右键切换可调档位或反射镜/分光器的转向面。 */
    private static void optical(ServerLevel level, BlockPos p, Player player, BlockState state) {
        OpticalBlock block=(OpticalBlock)state.getBlock();
        if (player.isShiftKeyDown()) {
            BlockState next;
            if (block.type.usesTurn()) {
                Direction facing=state.getValue(OpticalBlock.FACING);
                Direction current=state.getValue(OpticalBlock.TURN);
                Direction nextTurn=current;
                Direction[] directions=Direction.values();
                for (int i=1;i<=directions.length;i++) {
                    Direction candidate=directions[(current.ordinal()+i)%directions.length];
                    if (candidate.getAxis()!=facing.getAxis()) { nextTurn=candidate; break; }
                }
                next=state.setValue(OpticalBlock.TURN,nextTurn);
            } else {
                next=state.setValue(OpticalBlock.SETTING,(state.getValue(OpticalBlock.SETTING)+1)%3);
            }
            if (level.setBlockAndUpdate(p,next)) {
                OpticalData.of(level).sync(level,p,next);
                if (block.type.usesTurn()) Wrench.say(player,"转向面 → %s",next.getValue(OpticalBlock.TURN));
                else Wrench.say(player,"%s",block.type.settingName(next.getValue(OpticalBlock.SETTING)));
            }
            return;
        }
        OpticalData.report(level,p,player);
    }

    static final DirectionProperty FACING = BlockStateProperties.FACING;
    static final DirectionProperty TURN = DirectionProperty.create("turn", Direction.values());
    static final IntegerProperty SETTING = IntegerProperty.create("setting", 0, 2);
    final OpticalComponent type;

    OpticalBlock(OpticalComponent type) {
        super(Properties.of().strength(2.5f).sound(SoundType.METAL).noOcclusion().pushReaction(PushReaction.BLOCK));
        this.type = type;
        registerDefaultState(defaultBlockState()
                .setValue(FACING, Direction.NORTH)
                .setValue(TURN, Direction.UP)
                .setValue(SETTING, type.defaultSetting()));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, TURN, SETTING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        Direction face = ctx.getClickedFace();
        Direction preferred = face.getAxis().isVertical() ? ctx.getHorizontalDirection() : Direction.UP;
        return defaultBlockState()
                .setValue(FACING, face)
                .setValue(TURN, OpticalComponent.turn(face, preferred))
                .setValue(SETTING, type.defaultSetting());
    }

    OpticalPart part(BlockState state) {
        return type.part(state.getValue(FACING), state.getValue(TURN), state.getValue(SETTING));
    }

    double level(BlockState state) {
        return type.level(state.getValue(SETTING));
    }

    /** 在垂直于主面的四个方向间循环转向面。 */
    static Direction nextTurn(Direction facing, Direction current) {
        Direction[] directions = Direction.values();
        for (int i = 1; i <= directions.length; i++) {
            Direction candidate = directions[(current.ordinal() + i) % directions.length];
            if (candidate.getAxis() != facing.getAxis()) return candidate;
        }
        return current;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new OpticalBlockEntity(pos, state);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (level instanceof ServerLevel server && !old.is(this)) OpticalData.of(server).sync(server, pos, state);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        if (!next.is(this) && level instanceof ServerLevel server) OpticalData.of(server).remove(pos);
        super.onRemove(state, level, pos, next, moved);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level instanceof ServerLevel server) {
            OpticalData.of(server).sync(server, pos, state);
            OpticalMenu.open(server, pos, player);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
