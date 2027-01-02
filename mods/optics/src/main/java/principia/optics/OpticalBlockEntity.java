package principia.optics;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** 只为区块加载时把方块状态重新登记进本区块的光学世界；不保存额外运行状态。 */
final class OpticalBlockEntity extends BlockEntity {
    OpticalBlockEntity(BlockPos pos, BlockState state) {
        super(Optics.OPTICAL_ENTITY.get(), pos, state);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel server && getBlockState().getBlock() instanceof OpticalBlock) {
            OpticalData.of(server).sync(server, worldPosition, getBlockState());
        }
    }
}
