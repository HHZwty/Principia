package principia.mechanics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Presentation only: no per-part tick or simulation state in the chunk. */
final class Rotor extends BlockEntity {
    private double angle, speed;
    private long sample;
    // Visible at the nip: sign = side, magnitude = billet / custom / standard plate icon.
    int indicator;
    Rotor(BlockPos pos, BlockState state) { super(Mechanics.ROTOR.get(),pos,state); }

    @Override public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel server && getBlockState().getBlock() instanceof MachineBlock b)
            FactoryData.of(server).loaded(worldPosition,b.part(getBlockState()));
    }
    void publish(double phase, double omega, int next) {
        long now = level.getGameTime();
        phase %= 2*Math.PI;
        if (indicator == next) {
            if ((speed == 0) == (omega == 0) && now - sample < 10 && Math.abs(speed - omega) < .05) return;
            if (phase == angle && omega == 0 && speed == 0) return;
        }
        indicator = next;
        angle = phase;
        speed = omega;
        sample = now;
        BlockState state = getBlockState();
        level.sendBlockUpdated(worldPosition,state,state,2);
    }
    double phase(float partial) {
        return angle + speed * Math.clamp(level.getGameTime()-sample+partial,0f,15f) / 20;
    }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider lookup) {
        CompoundTag t = new CompoundTag();
        t.putInt("indicator",indicator);
        t.putDouble("angle",angle); t.putDouble("omega",speed); t.putLong("sample",sample);
        return t;
    }
    @Override protected void loadAdditional(CompoundTag t, HolderLookup.Provider lookup) {
        super.loadAdditional(t,lookup);
        indicator = t.getInt("indicator");
        angle = t.getDouble("angle"); speed = t.getDouble("omega"); sample = t.getLong("sample");
    }
}
