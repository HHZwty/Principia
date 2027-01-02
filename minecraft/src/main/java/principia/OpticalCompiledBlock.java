package principia;

import industry.optics.Facing;
import industry.optics.OpticalPart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.LevelReader;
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
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;

/** 装配台产出的组合构件：外观是带朝向的光学方块，性质来自 BE 的构造/编译快照。 */
final class OpticalCompiledBlock extends Block implements EntityBlock {
    static final DirectionProperty FACING = OpticalBlock.FACING;
    static final DirectionProperty TURN = OpticalBlock.TURN;

    OpticalCompiledBlock() {
        super(Properties.of().strength(2.5f).sound(SoundType.METAL).noOcclusion().pushReaction(PushReaction.BLOCK));
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(TURN, Direction.UP));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, TURN);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        Direction face = ctx.getClickedFace();
        Direction preferred = face.getAxis().isVertical() ? ctx.getHorizontalDirection() : Direction.UP;
        return defaultBlockState().setValue(FACING, face).setValue(TURN, OpticalComponent.turn(face, preferred));
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new OpticalCompiledBlockEntity(pos, state);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    OpticalPart part(ServerLevel level, BlockPos pos, BlockState state) {
        if (level.getBlockEntity(pos) instanceof OpticalCompiledBlockEntity be) return be.partFor(state);
        return null;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (level instanceof ServerLevel server && !old.equals(state)) {
            OpticalData.of(server).sync(server, pos, state);
        }
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!(level instanceof ServerLevel server)) return;
        if (server.getBlockEntity(pos) instanceof OpticalCompiledBlockEntity be) {
            OpticalCompiledData.Stored stored = OpticalCompiledData.readItem(stack);
            if (stored != null) be.setStored(stored.construction(), stored.compiled());
        }
        OpticalData.of(server).sync(server, pos, state);
    }

    @Override
    public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state) {
        if (level.getBlockEntity(pos) instanceof OpticalCompiledBlockEntity be) {
            ItemStack stack = new ItemStack(Principia.OPTICAL_COMPONENT_ITEM.get());
            OpticalCompiledData.Stored stored = be.stored();
            if (stored != null) {
                try {
                    OpticalCompiledData.writeItem(stack, stored.construction(), stored.compiled());
                } catch (java.io.IOException | RuntimeException ignored) {
                    // 损坏的构造/快照不阻止拾取，物品会提示缺少数据。
                }
            }
            return stack;
        }
        return super.getCloneItemStack(level, pos, state);
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (level instanceof ServerLevel server && !player.isCreative()
                && server.getBlockEntity(pos) instanceof OpticalCompiledBlockEntity be) {
            OpticalCompiledData.Stored stored = be.stored();
            if (stored != null) {
                ItemStack stack = new ItemStack(Principia.OPTICAL_COMPONENT_ITEM.get());
                try {
                    OpticalCompiledData.writeItem(stack, stored.construction(), stored.compiled());
                    popResource(server, pos, stack);
                } catch (java.io.IOException | RuntimeException ignored) {
                    // 无法恢复的损坏数据不生成物品。
                }
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        if (!next.is(this) && level instanceof ServerLevel server) OpticalData.of(server).remove(pos);
        super.onRemove(state, level, pos, next, moved);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (level instanceof ServerLevel server) {
            OpticalData.of(server).sync(server, pos, state);
            OpticalMenu.open(server, pos, player);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
