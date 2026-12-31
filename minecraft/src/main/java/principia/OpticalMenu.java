package principia;

import industry.core.Pos;
import industry.optics.OpticalPart;
import industry.optics.OpticalWorld;

import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;

/** 光学网络面板的服务端权威：只按锚点所在网络解析，不接收客户端坐标。 */
final class OpticalMenu extends AbstractContainerMenu {
    static final int SETTING = 1000, TURN = 2000, BREAK = 3000, ACTION_LIMIT = 512;
    private final BlockPos seed;
    private final Inventory inv;
    private final ServerLevel server;
    private long lastSent = -1;

    static void open(ServerLevel level, BlockPos p, Player player) {
        if (!player.isCreative()) {
            MillTool.say(player, "试玩面板仅限创造模式。");
            return;
        }
        OpticalData.of(level).sync(level, p, level.getBlockState(p));
        player.openMenu(new SimpleMenuProvider((id, inventory, owner) ->
                new OpticalMenu(id, inventory, level, p.immutable()), Component.literal("光路网络")));
    }

    OpticalMenu(int id, Inventory inv) {
        this(id, inv, null, null);
    }

    private OpticalMenu(int id, Inventory inventory, ServerLevel level, BlockPos seed) {
        super(Principia.OPTICAL_MENU.get(), id);
        this.inv = inventory;
        this.server = level;
        this.seed = seed;
    }

    @Override
    public boolean stillValid(Player player) {
        if (server == null) return true;
        return player == inv.player && player.isCreative() && player.level() == server
                && server.hasChunkAt(seed)
                && server.getBlockState(seed).getBlock() instanceof OpticalBlock
                && player.distanceToSqr(seed.getX() + .5, seed.getY() + .5, seed.getZ() + .5) <= 64;
    }

    private void sendPanel() {
        if (server == null) return;
        OpticalWorld world = OpticalData.of(server).lookup(seed);
        if (world == null) return;
        world.commit();
        Optional<OpticalWorld.Segment> segment = world.segmentAt(OpticalData.pos(seed));
        if (segment.isEmpty()) return;
        OpticalPanel panel = OpticalPanel.of(containerId, world, segment.get());
        if (inv.player instanceof ServerPlayer player) PacketDistributor.sendToPlayer(player, panel);
        lastSent = server.getGameTime();
    }

    @Override
    public void broadcastChanges() {
        if (server != null && stillValid(inv.player) && server.getGameTime() - lastSent >= 4) sendPanel();
        super.broadcastChanges();
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (server == null || player.containerMenu != this || !stillValid(player)) return false;
        OpticalWorld world = OpticalData.of(server).lookup(seed);
        if (world == null) return false;
        world.commit();
        Optional<OpticalWorld.Segment> segment = world.segmentAt(OpticalData.pos(seed));
        if (segment.isEmpty()) return false;
        if (id >= BREAK && id < BREAK + ACTION_LIMIT) {
            int linkIndex = id - BREAK;
            List<OpticalWorld.Link> links = segment.get().links();
            if (linkIndex < 0 || linkIndex >= links.size()) return false;
            OpticalWorld.Link link = links.get(linkIndex);
            if (link.outcome() != OpticalWorld.Outcome.TRANSMITTED) return false;
            boolean enabled = !world.isBreakpoint(link.from(), link.direction());
            if (!world.setBreakpoint(link.from(), link.direction(), enabled)) return false;
            OpticalData data = OpticalData.of(server);
            data.setDirty();
            lastSent = -1;
            sendPanel();
            return true;
        }
        boolean turn;
        int index;
        if (id >= TURN && id < TURN + ACTION_LIMIT) {
            turn = true;
            index = id - TURN;
        } else if (id >= SETTING && id < SETTING + ACTION_LIMIT) {
            turn = false;
            index = id - SETTING;
        } else return false;
        List<OpticalWorld.Member> members = segment.get().members();
        if (index < 0 || index >= members.size()) return false;
        Pos pos = members.get(index).pos();
        BlockPos at = OpticalData.block(pos);
        BlockState state = server.getBlockState(at);
        if (!(state.getBlock() instanceof OpticalBlock block)) return false;
        BlockState next;
        if (turn) {
            if (!block.type.usesTurn()) return false;
            next = state.setValue(OpticalBlock.TURN,
                    OpticalBlock.nextTurn(state.getValue(OpticalBlock.FACING), state.getValue(OpticalBlock.TURN)));
        } else {
            next = state.setValue(OpticalBlock.SETTING, (state.getValue(OpticalBlock.SETTING) + 1) % 3);
        }
        if (!server.setBlockAndUpdate(at, next)) return false;
        OpticalData data = OpticalData.of(server);
        data.sync(server, at, next);
        data.setDirty();
        lastSent = -1;
        sendPanel();
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}
