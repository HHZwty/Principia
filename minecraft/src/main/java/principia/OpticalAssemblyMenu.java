package principia;

import industry.optics.assembly.CompiledOpticalPart;
import industry.optics.assembly.EdgeSocket;
import industry.optics.assembly.InterfaceDomain;
import industry.optics.assembly.InterfacePort;
import industry.optics.assembly.InterfaceProvision;
import industry.optics.assembly.InterfaceRequirement;
import industry.optics.assembly.OpticalAssemblies;
import industry.optics.assembly.OpticalAssembly;
import industry.optics.assembly.OpticalBlank;
import industry.optics.assembly.OpticalConstruction;
import industry.optics.assembly.OpticalModifier;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/** 装配台的服务端权威：目录选择、槽位网格和编译预览都在服务端校验。 */
final class OpticalAssemblyMenu extends AbstractContainerMenu {
    static final int PREV_BLANK = 0, NEXT_BLANK = 1, PREV_MODIFIER = 2, NEXT_MODIFIER = 3,
            ADD_SELECTED = 4, CLEAR = 5, COMPILE = 6;
    static final int GRID_BASE = 1000, GRID_STRIDE = 16, GRID_LIMIT = 256;
    static final int SELECT_MODIFIER_BASE = 2000;

    private final BlockPos table;
    private final ServerLevel server;
    private final Inventory inv;
    private final List<OpticalBlank> blanks = new ArrayList<>(OpticalAssemblies.blanks());
    private final List<OpticalModifier> modifiers = new ArrayList<>(OpticalAssemblies.modifiers());
    private final List<OpticalConstruction.PlacedModule> placements = new ArrayList<>();
    private int blankIndex;
    private int modifierIndex;
    private String message = "";
    private boolean dirty = true;
    private long lastSent = -1;

    static void open(ServerLevel level, BlockPos pos, Player player) {
        if (!player.isCreative()) {
            MillTool.say(player, "试玩装配台仅限创造模式。");
            return;
        }
        player.openMenu(new SimpleMenuProvider((id, inventory, owner) ->
                new OpticalAssemblyMenu(id, inventory, level, pos.immutable()),
                Component.literal("光学装配台")));
    }

    OpticalAssemblyMenu(int id, Inventory inv) {
        this(id, inv, null, null);
    }

    private OpticalAssemblyMenu(int id, Inventory inventory, ServerLevel level, BlockPos table) {
        super(Principia.OPTICAL_ASSEMBLY_MENU.get(), id);
        this.inv = inventory;
        this.server = level;
        this.table = table;
    }

    @Override
    public boolean stillValid(Player player) {
        if (server == null) return true;
        return player == inv.player && player.isCreative() && player.level() == server
                && server.hasChunkAt(table)
                && server.getBlockState(table).getBlock() instanceof OpticalAssemblyTableBlock
                && player.distanceToSqr(table.getX() + .5, table.getY() + .5, table.getZ() + .5) <= 64;
    }

    private OpticalBlank blank() {
        return blanks.get(blankIndex);
    }

    private OpticalModifier modifier() {
        return modifiers.get(modifierIndex);
    }

    private OpticalConstruction construction() {
        return new OpticalConstruction(blank().id(), List.copyOf(placements),
                blank().gridWidth(), blank().gridHeight());
    }

    private boolean fits(OpticalModifier candidate, int x, int y) {
        OpticalBlank blank = blank();
        if (!candidate.allowedKinds().contains(blank.kind())) return false;
        if (x < 0 || y < 0 || x + candidate.width() > blank.gridWidth()
                || y + candidate.height() > blank.gridHeight()) return false;
        for (OpticalConstruction.PlacedModule placed : placements) {
            OpticalModifier other = OpticalAssemblies.modifier(placed.modifierId());
            boolean overlap = x < placed.x() + other.width() && placed.x() < x + candidate.width()
                    && y < placed.y() + other.height() && placed.y() < y + candidate.height();
            if (overlap) return false;
        }
        return true;
    }

    private int occupant(int x, int y) {
        for (int i = 0; i < placements.size(); i++) {
            OpticalConstruction.PlacedModule placed = placements.get(i);
            OpticalModifier other = OpticalAssemblies.modifier(placed.modifierId());
            if (x >= placed.x() && x < placed.x() + other.width()
                    && y >= placed.y() && y < placed.y() + other.height()) return i;
        }
        return -1;
    }

    private boolean autoPlace() {
        OpticalModifier selected = modifier();
        for (int y = 0; y < blank().gridHeight(); y++) {
            for (int x = 0; x < blank().gridWidth(); x++) {
                if (fits(selected, x, y)) {
                    placements.add(new OpticalConstruction.PlacedModule(selected.id(), x, y));
                    message = "已放入 " + OpticalAssemblyText.modifierName(selected.id());
                    return true;
                }
            }
        }
        message = "没有足够空位放入 " + OpticalAssemblyText.modifierName(selected.id());
        return false;
    }

    private void gridClick(int x, int y) {
        if (x < 0 || y < 0 || x >= blank().gridWidth() || y >= blank().gridHeight()) {
            message = "槽位超出网格";
            return;
        }
        int occupant = occupant(x, y);
        if (occupant >= 0) {
            OpticalConstruction.PlacedModule removed = placements.remove(occupant);
            message = "已取下 " + OpticalAssemblyText.modifierName(removed.modifierId());
            return;
        }
        if (fits(modifier(), x, y)) {
            placements.add(new OpticalConstruction.PlacedModule(modifier().id(), x, y));
            message = "已放入 " + OpticalAssemblyText.modifierName(modifier().id());
        } else {
            OpticalModifier selected = modifier();
            if (!selected.allowedKinds().contains(blank().kind())) {
                message = OpticalAssemblyText.modifierName(selected.id()) + " 与当前粗胚不兼容";
            } else {
                message = "此处放不下，或与其他小原件重叠";
            }
        }
    }

    private List<OpticalAssemblyPanel.SocketView> socketViews(OpticalBlank blank,
            OpticalConstruction construction, CompiledOpticalPart compiled, OpticalModifier selected) {
        List<InterfacePort> ports = compiled != null ? compiled.interfaces() : blank.basePorts();
        Map<String, InterfacePort> baseBySocket = new HashMap<>();
        for (InterfacePort port : blank.basePorts()) baseBySocket.put(port.socketId(), port);
        Set<String> boundSockets = new HashSet<>();
        for (OpticalConstruction.PortBinding binding : construction.bindings()) {
            if (!"blank".equals(binding.source())) boundSockets.add(binding.socketId());
        }
        if (compiled != null) {
            for (InterfacePort port : compiled.interfaces()) boundSockets.add(port.socketId());
        }
        List<OpticalAssemblyPanel.SocketView> sockets = new ArrayList<>();
        for (EdgeSocket socket : blank.edgeSockets()) {
            InterfacePort boundPort = baseBySocket.get(socket.id());
            if (boundPort == null && compiled != null) {
                boundPort = compiled.interfaces().stream()
                        .filter(port -> port.socketId().equals(socket.id()))
                        .findFirst().orElse(null);
            }
            boolean base = baseBySocket.containsKey(socket.id());
            String state = base ? "base" : boundSockets.contains(socket.id()) ? "bound" : "free";
            boolean highlight = false;
            for (InterfaceRequirement requirement : selected.requires()) {
                for (InterfacePort port : ports) {
                    if (port.socketId().equals(socket.id()) && requirement.matches(port)) {
                        highlight = true;
                        break;
                    }
                }
                if (highlight) break;
            }
            if (!highlight) {
                for (InterfaceProvision provision : selected.provides()) {
                    boolean alreadyBoundHere = ports.stream().anyMatch(port ->
                            port.role().equals(provision.role()) && port.socketId().equals(socket.id()));
                    boolean roleBoundElsewhere = ports.stream()
                            .anyMatch(port -> port.role().equals(provision.role()) && !port.socketId().equals(socket.id()));
                    if (alreadyBoundHere) {
                        highlight = true;
                        break;
                    }
                    boolean sideMatches = provision.preferredSide() == null
                            || provision.preferredSide() == socket.side();
                    if (!roleBoundElsewhere && sideMatches && socket.accepts(provision.domain(), provision.grade())
                            && !base && !boundSockets.contains(socket.id())) {
                        highlight = true;
                        break;
                    }
                }
            }
            StringBuilder accepts = new StringBuilder();
            for (InterfaceDomain domain : InterfaceDomain.values()) {
                if (!socket.accepts().contains(domain)) continue;
                if (accepts.length() > 0) accepts.append('/');
                accepts.append(OpticalAssemblyText.domainName(domain));
            }
            sockets.add(new OpticalAssemblyPanel.SocketView(socket.id(), socket.side().ordinal(),
                    socket.offset(), socket.grade(), accepts.toString(), state, highlight));
        }
        return sockets;
    }

    private void sendPanel() {
        if (server == null) return;
        OpticalBlank blank = blank();
        OpticalModifier selected = modifier();
        OpticalConstruction construction = construction();
        OpticalAssembly assembly = null;
        CompiledOpticalPart compiled = null;
        boolean valid = false;
        String compileError = null;
        try {
            assembly = OpticalAssemblies.reconstruct(construction);
            compiled = assembly.compile(OpticalAssemblies.defaultFace(blank),
                    OpticalAssemblies.defaultTurn(blank));
            construction = compiled.construction();
            valid = true;
        } catch (RuntimeException failure) {
            compileError = failure.getMessage() == null ? "编译失败" : failure.getMessage();
            if (assembly != null) {
                try {
                    construction = assembly.construction();
                } catch (RuntimeException ignored) {
                    // 接口解析本身就失败时保留当前槽位记录，错误消息会显示在预览中。
                }
            }
        }
        List<String> previewLines = new ArrayList<>();
        previewLines.addAll(OpticalAssemblyText.modifierInterfaceLines(selected));
        previewLines.addAll(OpticalAssemblyText.preview(construction, compiled));
        if (previewLines.size() > 80) previewLines = new ArrayList<>(previewLines.subList(0, 80));
        List<String> lines = new ArrayList<>(previewLines);
        if (compileError != null) lines.add("编译错误: " + compileError);
        if (!message.isEmpty()) lines.add("状态: " + message);
        if (lines.size() > 92) lines = new ArrayList<>(lines.subList(0, 92));
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).length() > 160) lines.set(i, lines.get(i).substring(0, 159) + "…");
        }
        List<OpticalAssemblyPanel.Entry> entries = new ArrayList<>();
        for (OpticalConstruction.PlacedModule module : construction.modules()) {
            entries.add(new OpticalAssemblyPanel.Entry(module.modifierId(), module.x(), module.y()));
        }
        List<String> modifierIds = new ArrayList<>(Math.min(256, modifiers.size()));
        for (int i = 0; i < modifiers.size() && i < 256; i++) modifierIds.add(modifiers.get(i).id());
        List<OpticalAssemblyPanel.SocketView> sockets = socketViews(blank, construction, compiled, selected);
        OpticalAssemblyPanel panel = new OpticalAssemblyPanel(containerId, blankIndex, modifierIndex,
                blanks.size(), modifiers.size(), blank.id(), selected.id(), List.copyOf(modifierIds),
                blank.gridWidth(), blank.gridHeight(), List.copyOf(entries), List.copyOf(sockets),
                List.copyOf(lines), message, valid);
        if (inv.player instanceof ServerPlayer player) PacketDistributor.sendToPlayer(player, panel);
        dirty = false;
        lastSent = server.getGameTime();
    }

    @Override
    public void broadcastChanges() {
        if (server != null && stillValid(inv.player) && (dirty || server.getGameTime() - lastSent >= 4)) {
            sendPanel();
        }
        super.broadcastChanges();
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (server == null || player.containerMenu != this || !stillValid(player)) return false;
        if (id == PREV_BLANK || id == NEXT_BLANK) {
            blankIndex = Math.floorMod(blankIndex + (id == NEXT_BLANK ? 1 : -1), blanks.size());
            placements.clear();
            message = "已切换粗胚，槽位已清空";
        } else if (id == PREV_MODIFIER || id == NEXT_MODIFIER) {
            modifierIndex = Math.floorMod(modifierIndex + (id == NEXT_MODIFIER ? 1 : -1), modifiers.size());
            message = "";
            dirty = true;
        } else if (id >= SELECT_MODIFIER_BASE && id < SELECT_MODIFIER_BASE + modifiers.size()) {
            modifierIndex = id - SELECT_MODIFIER_BASE;
            message = "";
            dirty = true;
        } else if (id == ADD_SELECTED) {
            autoPlace();
        } else if (id == CLEAR) {
            placements.clear();
            message = "槽位已清空";
        } else if (id == COMPILE) {
            try {
                OpticalAssembly assembly = OpticalAssemblies.reconstruct(construction());
                CompiledOpticalPart compiled = assembly.compile(OpticalAssemblies.defaultFace(assembly.blank()),
                        OpticalAssemblies.defaultTurn(assembly.blank()));
                ItemStack stack = new ItemStack(Principia.OPTICAL_COMPONENT_ITEM.get());
                OpticalCompiledData.writeItem(stack, compiled.construction(), compiled);
                if (!player.getInventory().add(stack)) player.drop(stack, false);
                message = "已生成组合构件物品（构造记录 + 编译快照）";
            } catch (RuntimeException | IOException failure) {
                message = "编译失败: " + (failure.getMessage() == null ? failure.getClass().getSimpleName()
                        : failure.getMessage());
            }
        } else if (id >= GRID_BASE && id < GRID_BASE + GRID_LIMIT) {
            int code = id - GRID_BASE;
            gridClick(code % GRID_STRIDE, code / GRID_STRIDE);
        } else {
            return false;
        }
        sendPanel();
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}
