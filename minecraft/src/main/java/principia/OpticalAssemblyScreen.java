package principia;

import industry.optics.OpticalPart;
import industry.optics.assembly.EdgeSide;
import industry.optics.assembly.InterfaceDirection;
import industry.optics.assembly.InterfaceDomain;
import industry.optics.assembly.InterfacePort;
import industry.optics.assembly.InterfaceProvision;
import industry.optics.assembly.InterfaceRequirement;
import industry.optics.assembly.InterfaceTransfer;
import industry.optics.assembly.OpticalAssemblies;
import industry.optics.assembly.OpticalBlank;
import industry.optics.assembly.OpticalModifier;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

/** 光学装配台：左侧槽位网格，右侧编译预览和构造记录；小原件通过可搜索浮层选择。 */
@EventBusSubscriber(modid = Principia.ID, value = Dist.CLIENT)
final class OpticalAssemblyScreen extends AbstractContainerScreen<OpticalAssemblyMenu> {
    private static final int WHITE = 0xffedf6f4, DIM = 0xffa4b9c4, TEAL = 0xff71ece3, BRASS = 0xffffbd66;
    private static final int MUTED = 0xff63737d, RED = 0xffff8a80, ROW_A = 0xff13232d, ROW_B = 0xff162833;
    private static final int GRID_X = 18, GRID_Y = 78, CELL = 18;
    private static final int SOCKET_W = 14, SOCKET_H = 12;
    private static final int PREVIEW_X = 108, PREVIEW_Y = 64, PREVIEW_W = 280, PREVIEW_H = 132;

    private static final int PICKER_X = 6, PICKER_Y = 6, PICKER_W = 388, PICKER_H = 220;
    private static final int CLOSE_X = 370, CLOSE_Y = 10, CLOSE_W = 16, CLOSE_H = 14;
    private static final int SEARCH_X = 14, SEARCH_Y = 28, SEARCH_W = 240, SEARCH_H = 18;
    private static final int COMPAT_X = 262, COMPAT_Y = 28, COMPAT_W = 120, COMPAT_H = 18;
    private static final int TAB_X = 14, TAB_Y = 50, TAB_W = 39, TAB_H = 14, TAB_GAP = 2;
    private static final int LIST_X = 14, LIST_Y = 68, LIST_W = 234, LIST_H = 128;
    private static final int ROW_H = 16, VISIBLE_ROWS = 8;
    private static final int SCROLL_X = 250, SCROLL_Y = 68, SCROLL_W = 6, SCROLL_H = 128;
    private static final int DETAIL_X = 262, DETAIL_Y = 68, DETAIL_W = 124, DETAIL_H = 128;
    private static final int FOOTER_Y = 204;
    private static final int RECENT_LIMIT = 10;

    private enum PickerCategory {
        ALL("全部"), OPTICAL("光学"), TRANSFER("转换"), ELECTRICAL("电气"),
        MECHANICAL("机械"), POWER("能量"), THERMAL("热"), SIGNAL("信号"), RECENT("最近");

        final String label;

        PickerCategory(String label) {
            this.label = label;
        }
    }

    private OpticalAssemblyPanel panel;
    private Button blankPrev, blankNext, modifierButton, addButton, clearButton, compileButton;
    private EditBox searchBox;

    private boolean pickerOpen;
    private PickerCategory pickerCategory = PickerCategory.ALL;
    private boolean compatibleOnly = true;
    private String searchQuery = "";
    private boolean syncingSearch;
    private static final List<String> recentModifiers = new ArrayList<>();
    private List<String> filteredIds = List.of();
    private int scrollRow;
    private int keyboardIndex = -1;
    private boolean draggingScrollbar;

    @SubscribeEvent
    public static void register(RegisterMenuScreensEvent event) {
        event.register(Principia.OPTICAL_ASSEMBLY_MENU.get(), OpticalAssemblyScreen::new);
    }

    private OpticalAssemblyScreen(OpticalAssemblyMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        imageWidth = 400;
        imageHeight = 232;
    }

    private void send(int id) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }
    }

    private Button button(String label, int x, int y, int width, int height, Runnable action) {
        return addRenderableWidget(Button.builder(Component.literal(label), b -> action.run())
                .bounds(leftPos + x, topPos + y, width, height).build());
    }

    @Override
    protected void init() {
        super.init();
        blankPrev = button("◀", 12, 24, 18, 18, () -> send(OpticalAssemblyMenu.PREV_BLANK));
        blankNext = button("▶", 190, 24, 18, 18, () -> send(OpticalAssemblyMenu.NEXT_BLANK));
        modifierButton = button("小原件: ▼", 12, 42, 196, 18, this::openPicker);
        addButton = button("放入", 12, 198, 42, 18, () -> send(OpticalAssemblyMenu.ADD_SELECTED));
        clearButton = button("清空", 58, 198, 42, 18, () -> send(OpticalAssemblyMenu.CLEAR));
        compileButton = button("编译构件", 300, 198, 84, 18, () -> send(OpticalAssemblyMenu.COMPILE));
        searchBox = new EditBox(font, leftPos + SEARCH_X, topPos + SEARCH_Y, SEARCH_W, SEARCH_H,
                Component.literal("搜索小原件"));
        searchBox.setHint(Component.literal("搜索名称 / id / 接口 / 转换"));
        searchBox.setMaxLength(48);
        searchBox.setTextColor(WHITE);
        searchBox.setTextColorUneditable(DIM);
        searchBox.setBordered(true);
        searchBox.setResponder(this::onSearchChanged);
        searchBox.setVisible(false);
        searchBox.active = false;
        addRenderableWidget(searchBox);
        if (pickerOpen) {
            setBaseControlsVisible(false);
            syncingSearch = true;
            searchBox.setValue(searchQuery);
            syncingSearch = false;
            searchBox.setVisible(true);
            searchBox.active = true;
            rebuildFilter(false);
            setFocused(searchBox);
        }
        refresh();
    }

    private void refresh() {
        OpticalAssemblyPanel fresh = OpticalAssemblyPanel.latest(menu.containerId);
        if (fresh != null) panel = fresh;
        if (panel == null) {
            for (Button button : new Button[]{blankPrev, blankNext, modifierButton, addButton,
                    clearButton, compileButton}) {
                if (button != null) button.active = false;
            }
            return;
        }
        blankPrev.active = true;
        blankNext.active = true;
        modifierButton.active = true;
        modifierButton.setMessage(Component.literal("小原件: "
                + OpticalAssemblyText.modifierName(panel.modifierId()) + " ▼"));
        addButton.active = true;
        clearButton.active = panel.placements().size() > 0;
        compileButton.active = panel.valid();
        // containerTick 只刷新底层状态与按钮文字，不触碰浮层的搜索/分类/滚动位置。
    }

    @Override
    protected void containerTick() {
        refresh();
        if (pickerOpen && searchBox != null && getFocused() != searchBox) {
            setFocused(searchBox);
        }
    }

    @Override
    protected void renderBg(GuiGraphics g, float partial, int mouseX, int mouseY) {
        int x = leftPos, y = topPos;
        g.fill(x, y, x + 400, y + 232, 0xff0e171f);
        g.fill(x + 1, y + 1, x + 399, y + 231, 0xff546d78);
        g.fill(x + 2, y + 2, x + 398, y + 230, 0xff1b2a35);
        g.fill(x + 2, y + 2, x + 398, y + 22, 0xff24464d);
        g.fill(x + 2, y + 22, x + 398, y + 24, 0xffc28944);
        int gridWidth = panel == null ? 4 : panel.gridWidth();
        int gridHeight = panel == null ? 4 : panel.gridHeight();
        g.fill(x + GRID_X - 2, y + GRID_Y - 2, x + GRID_X + gridWidth * CELL + 2,
                y + GRID_Y + gridHeight * CELL + 2, 0xff101d27);
        g.fill(x + PREVIEW_X, y + PREVIEW_Y, x + PREVIEW_X + PREVIEW_W,
                y + PREVIEW_Y + PREVIEW_H, 0xff15242f);
        g.fill(x + PREVIEW_X, y + PREVIEW_Y, x + PREVIEW_X + PREVIEW_W, y + PREVIEW_Y + 1, 0xff344855);
        g.fill(x + PREVIEW_X, y + PREVIEW_Y + PREVIEW_H - 1, x + PREVIEW_X + PREVIEW_W,
                y + PREVIEW_Y + PREVIEW_H, 0xff344855);
        g.fill(x + 10, y + 196, x + 390, y + 197, 0xff344855);
    }

    private void text(GuiGraphics g, String value, int x, int y, int color, int width) {
        g.drawString(font, font.plainSubstrByWidth(value, width), x, y, color, false);
    }

    private List<String> wrap(String value, int width) {
        List<String> lines = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            String candidate = current.toString() + c;
            if (font.width(candidate) > width && current.length() > 0) {
                lines.add(current.toString());
                current.setLength(0);
            }
            current.append(c);
        }
        if (current.length() > 0) lines.add(current.toString());
        return lines;
    }

    private int drawWrapped(GuiGraphics g, String value, int x, int y, int width, int maxY, int color) {
        for (String line : wrap(value, width)) {
            if (y > maxY) break;
            text(g, line, x, y, color, width);
            y += 9;
        }
        return y;
    }

    private static int palette(int index) {
        int[] colors = {0xff3b7d87, 0xff8a6a3d, 0xff5b648f, 0xff7b4d77, 0xff3f7651, 0xff8b4e4e, 0xff4d6f8a};
        return colors[Math.floorMod(index, colors.length)];
    }

    private static int clamp(int value, int min, int max) {
        if (max < min) return min;
        return Math.max(min, Math.min(max, value));
    }

    private static boolean inRect(double x, double y, int rx, int ry, int rw, int rh) {
        return x >= rx && y >= ry && x < rx + rw && y < ry + rh;
    }

    private void drawSockets(GuiGraphics g, OpticalAssemblyPanel current) {
        for (OpticalAssemblyPanel.SocketView socket : current.sockets()) {
            EdgeSide side = EdgeSide.values()[Math.floorMod(socket.side(), EdgeSide.values().length)];
            int x;
            int y;
            switch (side) {
                case NORTH -> {
                    x = GRID_X + socket.offset() * CELL + (CELL - SOCKET_W) / 2;
                    y = GRID_Y - SOCKET_H - 2;
                }
                case SOUTH -> {
                    x = GRID_X + socket.offset() * CELL + (CELL - SOCKET_W) / 2;
                    y = GRID_Y + current.gridHeight() * CELL + 2;
                }
                case WEST -> {
                    x = GRID_X - SOCKET_W - 2;
                    y = GRID_Y + socket.offset() * CELL + (CELL - SOCKET_H) / 2;
                }
                default -> {
                    x = GRID_X + current.gridWidth() * CELL + 2;
                    y = GRID_Y + socket.offset() * CELL + (CELL - SOCKET_H) / 2;
                }
            }
            int fill;
            int border;
            int label;
            switch (socket.state()) {
                case "base" -> {
                    fill = 0xff214e58;
                    border = 0xff71ece3;
                    label = 0xffb9f7f2;
                }
                case "bound" -> {
                    fill = 0xff254b33;
                    border = 0xff7bd88f;
                    label = 0xffc9f5d4;
                }
                default -> {
                    fill = 0xff1f2c35;
                    border = 0xff51626d;
                    label = DIM;
                }
            }
            int edge = socket.highlight() ? BRASS : border;
            g.fill(x, y, x + SOCKET_W, y + SOCKET_H, fill);
            g.fill(x, y, x + SOCKET_W, y + 1, edge);
            g.fill(x, y + SOCKET_H - 1, x + SOCKET_W, y + SOCKET_H, edge);
            g.fill(x, y, x + 1, y + SOCKET_H, edge);
            g.fill(x + SOCKET_W - 1, y, x + SOCKET_W, y + SOCKET_H, edge);
            text(g, socket.id(), x + 1, y + 2, socket.highlight() ? BRASS : label, SOCKET_W - 1);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        if (pickerOpen) return;
        OpticalAssemblyPanel current = panel;
        text(g, "光学装配台", 12, 8, WHITE, 100);
        text(g, "创造模式 · 装配结果以编译快照为准", 112, 8, DIM, 220);
        if (current == null) {
            text(g, "等待服务端同步…", 14, 72, DIM, 300);
            return;
        }
        text(g, "粗胚 " + (current.blankIndex() + 1) + "/" + current.blankCount() + ": "
                + OpticalAssemblyText.blankName(current.blankId()), 36, 29, WHITE, 150);
        text(g, current.gridWidth() + "×" + current.gridHeight() + " 槽位", 212, 29, DIM, 80);
        text(g, "已装 " + current.placements().size() + " 件", 212, 49, DIM, 80);

        for (int y = 0; y < current.gridHeight(); y++) {
            for (int x = 0; x < current.gridWidth(); x++) {
                int color = ((x + y) & 1) == 0 ? 0xff162a34 : 0xff1a2f3a;
                g.fill(GRID_X + x * CELL, GRID_Y + y * CELL,
                        GRID_X + (x + 1) * CELL, GRID_Y + (y + 1) * CELL, color);
            }
        }
        for (int i = 0; i < current.placements().size(); i++) {
            OpticalAssemblyPanel.Entry entry = current.placements().get(i);
            OpticalModifier modifier = OpticalAssemblies.modifier(entry.modifierId());
            int x = GRID_X + entry.x() * CELL, y = GRID_Y + entry.y() * CELL;
            int w = modifier.width() * CELL, h = modifier.height() * CELL;
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, palette(i));
            g.fill(x + 1, y + 1, x + w - 1, y + 2, TEAL);
            g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, TEAL);
            g.fill(x + 1, y + 1, x + 2, y + h - 1, TEAL);
            g.fill(x + w - 2, y + 1, x + w - 1, y + h - 1, TEAL);
            String label = OpticalAssemblyText.modifierName(entry.modifierId());
            text(g, label, x + 2, y + 3, WHITE, w - 4);
        }
        drawSockets(g, current);
        text(g, "点击空格放入", 14, 170, DIM, 88);
        text(g, "点击原件取下", 14, 182, DIM, 88);

        int y = PREVIEW_Y + 4;
        for (String line : current.lines()) {
            for (String wrapped : wrap(line, PREVIEW_W - 10)) {
                if (y > PREVIEW_Y + PREVIEW_H - 10) break;
                text(g, wrapped, PREVIEW_X + 5, y, line.startsWith("编译错误") ? BRASS : WHITE,
                        PREVIEW_W - 10);
                y += 9;
            }
            if (y > PREVIEW_Y + PREVIEW_H - 10) break;
        }
        text(g, "点击格子放置/取下 · ◀▶ 切换粗胚 · 点击小原件栏搜索 · 编译后获得组合构件",
                12, 216, BRASS, 376);
    }

    // ---------------------------------------------------------------------
    // Picker state / filtering
    // ---------------------------------------------------------------------

    private void setBaseControlsVisible(boolean visible) {
        for (Button button : new Button[]{blankPrev, blankNext, modifierButton, addButton,
                clearButton, compileButton}) {
            if (button != null) button.visible = visible;
        }
    }

    private void openPicker() {
        if (panel == null) return;
        pickerOpen = true;
        pickerCategory = PickerCategory.ALL;
        compatibleOnly = true;
        searchQuery = "";
        syncingSearch = true;
        searchBox.setValue("");
        syncingSearch = false;
        rememberRecent(panel.modifierId());
        scrollRow = 0;
        keyboardIndex = 0;
        rebuildFilter(true);
        setBaseControlsVisible(false);
        searchBox.setVisible(true);
        searchBox.active = true;
        setFocused(searchBox);
    }

    private void closePicker() {
        pickerOpen = false;
        draggingScrollbar = false;
        if (searchBox != null) {
            searchBox.setVisible(false);
            searchBox.active = false;
        }
        setFocused(null);
        setBaseControlsVisible(true);
        if (panel != null) refresh();
    }

    private void onSearchChanged(String value) {
        if (syncingSearch) return;
        searchQuery = value == null ? "" : value;
        scrollRow = 0;
        keyboardIndex = 0;
        rebuildFilter(false);
    }

    private void rememberRecent(String id) {
        if (id == null || id.isBlank()) return;
        recentModifiers.remove(id);
        recentModifiers.add(0, id);
        while (recentModifiers.size() > RECENT_LIMIT) {
            recentModifiers.remove(recentModifiers.size() - 1);
        }
    }

    private OpticalBlank currentBlank() {
        if (panel == null) return null;
        try {
            return OpticalAssemblies.blank(panel.blankId());
        } catch (RuntimeException failure) {
            return null;
        }
    }

    private static OpticalModifier modifierById(String id) {
        try {
            return OpticalAssemblies.modifier(id);
        } catch (RuntimeException failure) {
            return null;
        }
    }

    private List<String> serverModifierIds() {
        if (panel != null && !panel.modifierIds().isEmpty()) return panel.modifierIds();
        List<String> ids = new ArrayList<>();
        for (OpticalModifier modifier : OpticalAssemblies.modifiers()) ids.add(modifier.id());
        return ids;
    }

    private boolean isCompatible(OpticalModifier modifier, OpticalBlank blank) {
        return blank == null || modifier.allowedKinds().contains(blank.kind());
    }

    private String allowedKindsText(OpticalModifier modifier) {
        StringBuilder builder = new StringBuilder();
        for (OpticalPart.Kind kind : OpticalPart.Kind.values()) {
            if (!modifier.allowedKinds().contains(kind)) continue;
            if (builder.length() > 0) builder.append('/');
            builder.append(OpticalData.kindName(kind));
        }
        return builder.toString();
    }

    private String incompatibleReason(OpticalModifier modifier, OpticalBlank blank) {
        if (blank == null) return "当前粗胚未知，无法确认兼容性";
        return "当前粗胚为 " + OpticalData.kindName(blank.kind()) + "，仅适用 " + allowedKindsText(modifier);
    }

    private static String domainWord(InterfaceDomain domain) {
        return switch (domain) {
            case OPTICAL -> "光学";
            case ELECTRICAL -> "电气";
            case MECHANICAL -> "机械";
            case POWER -> "能量";
            case THERMAL -> "热";
            case SIGNAL -> "信号";
        };
    }

    private static String directionWord(InterfaceDirection direction) {
        return switch (direction) {
            case INPUT -> "输入";
            case OUTPUT -> "输出";
            case BIDIRECTIONAL -> "双向";
        };
    }

    private static String normalizeSearch(String value) {
        if (value == null || value.isEmpty()) return "";
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isWhitespace(c) || c == '_' || c == '-' || c == '/' || c == '·'
                    || c == '|' || c == ':' || c == '(' || c == ')' || c == '[' || c == ']') {
                continue;
            }
            out.append(Character.toLowerCase(c));
        }
        return out.toString();
    }

    private static void appendSearch(StringBuilder builder, String value) {
        if (value == null || value.isEmpty()) return;
        builder.append(value).append('|');
    }

    private static void appendDomainSearch(StringBuilder builder, InterfaceDomain domain) {
        appendSearch(builder, domain.name());
        appendSearch(builder, OpticalAssemblyText.domainName(domain));
        appendSearch(builder, domainWord(domain));
        switch (domain) {
            case OPTICAL -> {
                appendSearch(builder, "光");
                appendSearch(builder, "光信号");
            }
            case ELECTRICAL -> {
                appendSearch(builder, "电");
                appendSearch(builder, "电信号");
            }
            case MECHANICAL -> {
                appendSearch(builder, "轴");
                appendSearch(builder, "扭矩");
            }
            case POWER -> {
                appendSearch(builder, "电源");
                appendSearch(builder, "功率");
                appendSearch(builder, "供能");
            }
            case THERMAL -> appendSearch(builder, "热能");
            case SIGNAL -> appendSearch(builder, "控制");
        }
    }

    private static void appendPortSearch(StringBuilder builder, String role, InterfaceDomain domain,
                                         InterfaceDirection direction) {
        appendSearch(builder, role);
        appendDomainSearch(builder, domain);
        appendSearch(builder, direction.name());
        appendSearch(builder, OpticalAssemblyText.directionName(direction));
        appendSearch(builder, directionWord(direction));
        appendSearch(builder, OpticalAssemblyText.domainName(domain) + directionWord(direction));
        appendSearch(builder, domainWord(domain) + directionWord(direction));
        appendSearch(builder, OpticalAssemblyText.domainName(domain) + OpticalAssemblyText.directionName(direction));
        appendSearch(builder, domainWord(domain) + OpticalAssemblyText.directionName(direction));
    }

    private boolean matchesSearch(String id, OpticalModifier modifier, String query) {
        if (query.isEmpty()) return true;
        StringBuilder haystack = new StringBuilder();
        appendSearch(haystack, id);
        appendSearch(haystack, OpticalAssemblyText.modifierName(id));
        ItemStack stack = iconFor(id);
        if (!stack.isEmpty()) appendSearch(haystack, stack.getHoverName().getString());
        for (OpticalPart.Kind kind : modifier.allowedKinds()) {
            appendSearch(haystack, OpticalData.kindName(kind));
            appendSearch(haystack, kind.name());
        }
        EnumSet<InterfaceDomain> categories = domainsOf(modifier);
        if (categories.isEmpty()) {
            appendSearch(haystack, "光学");
        } else {
            for (InterfaceDomain domain : categories) appendDomainSearch(haystack, domain);
        }
        Map<String, InterfaceDomain> roleDomains = new HashMap<>();
        OpticalBlank blank = currentBlank();
        if (blank != null) {
            for (InterfacePort port : blank.basePorts()) roleDomains.put(port.role(), port.domain());
        }
        for (InterfaceRequirement requirement : modifier.requires()) {
            roleDomains.put(requirement.role(), requirement.domain());
            appendPortSearch(haystack, requirement.role(), requirement.domain(), requirement.direction());
        }
        for (InterfaceProvision provision : modifier.provides()) {
            roleDomains.put(provision.role(), provision.domain());
            appendPortSearch(haystack, provision.role(), provision.domain(), provision.direction());
        }
        for (InterfaceTransfer transfer : modifier.transfers()) {
            appendSearch(haystack, "转换");
            appendSearch(haystack, transfer.id());
            appendSearch(haystack, transfer.kind());
            appendSearch(haystack, transfer.kind().replace('_', ' '));
            appendSearch(haystack, transfer.function());
            for (String role : transfer.inputRoles()) {
                appendSearch(haystack, role);
                InterfaceDomain domain = roleDomains.get(role);
                if (domain != null) appendDomainSearch(haystack, domain);
            }
            for (String role : transfer.outputRoles()) {
                appendSearch(haystack, role);
                InterfaceDomain domain = roleDomains.get(role);
                if (domain != null) appendDomainSearch(haystack, domain);
            }
            if (transfer.energyRole() != null) {
                appendSearch(haystack, transfer.energyRole());
                InterfaceDomain domain = roleDomains.get(transfer.energyRole());
                if (domain != null) appendDomainSearch(haystack, domain);
                else appendSearch(haystack, "能量");
            }
        }
        return normalizeSearch(haystack.toString()).contains(query);
    }

    private EnumSet<InterfaceDomain> domainsOf(OpticalModifier modifier) {
        EnumSet<InterfaceDomain> domains = EnumSet.noneOf(InterfaceDomain.class);
        Map<String, InterfaceDomain> roleDomains = new HashMap<>();
        OpticalBlank blank = currentBlank();
        if (blank != null) {
            for (InterfacePort port : blank.basePorts()) roleDomains.put(port.role(), port.domain());
        }
        for (InterfaceRequirement requirement : modifier.requires()) {
            domains.add(requirement.domain());
            roleDomains.put(requirement.role(), requirement.domain());
        }
        for (InterfaceProvision provision : modifier.provides()) {
            domains.add(provision.domain());
            roleDomains.put(provision.role(), provision.domain());
        }
        for (InterfaceTransfer transfer : modifier.transfers()) {
            for (String role : transfer.inputRoles()) {
                InterfaceDomain domain = roleDomains.get(role);
                if (domain != null) domains.add(domain);
            }
            for (String role : transfer.outputRoles()) {
                InterfaceDomain domain = roleDomains.get(role);
                if (domain != null) domains.add(domain);
            }
            if (transfer.energyRole() != null) {
                InterfaceDomain domain = roleDomains.get(transfer.energyRole());
                domains.add(domain == null ? InterfaceDomain.POWER : domain);
            }
        }
        return domains;
    }

    private boolean matchesCategory(OpticalModifier modifier, PickerCategory category) {
        if (category == PickerCategory.ALL || category == PickerCategory.RECENT) return true;
        if (category == PickerCategory.TRANSFER) return !modifier.transfers().isEmpty();
        EnumSet<InterfaceDomain> domains = domainsOf(modifier);
        return switch (category) {
            case OPTICAL -> domains.isEmpty() || domains.contains(InterfaceDomain.OPTICAL);
            case ELECTRICAL -> domains.contains(InterfaceDomain.ELECTRICAL);
            case MECHANICAL -> domains.contains(InterfaceDomain.MECHANICAL);
            case POWER -> domains.contains(InterfaceDomain.POWER);
            case THERMAL -> domains.contains(InterfaceDomain.THERMAL);
            case SIGNAL -> domains.contains(InterfaceDomain.SIGNAL);
            default -> true;
        };
    }

    private String shortDomains(OpticalModifier modifier) {
        StringBuilder builder = new StringBuilder();
        for (InterfaceDomain domain : domainsOf(modifier)) {
            if (builder.length() > 0) builder.append('/');
            builder.append(OpticalAssemblyText.domainName(domain));
        }
        return builder.toString();
    }

    private String rowTags(OpticalModifier modifier) {
        StringBuilder builder = new StringBuilder();
        builder.append(modifier.width()).append('×').append(modifier.height());
        if (!modifier.transfers().isEmpty()) builder.append(" 转换");
        String domains = shortDomains(modifier);
        if (!domains.isEmpty()) builder.append(' ').append(domains);
        else builder.append(" 光学");
        return builder.toString();
    }

    private static ItemStack iconFor(String id) {
        ResourceLocation key = ResourceLocation.fromNamespaceAndPath(Principia.ID,
                OpticalAssemblyText.itemIdForModifier(id));
        Item item = BuiltInRegistries.ITEM.get(key);
        return item == null ? ItemStack.EMPTY : new ItemStack(item);
    }

    private void rebuildFilter(boolean revealSelected) {
        List<String> ids = serverModifierIds();
        OpticalBlank blank = currentBlank();
        String query = normalizeSearch(searchQuery);
        List<String> result = new ArrayList<>();
        if (pickerCategory == PickerCategory.RECENT) {
            for (String id : recentModifiers) {
                if (!ids.contains(id)) continue;
                OpticalModifier modifier = modifierById(id);
                if (modifier == null) continue;
                if (compatibleOnly && !isCompatible(modifier, blank)) continue;
                if (!matchesSearch(id, modifier, query)) continue;
                result.add(id);
            }
        } else {
            for (String id : ids) {
                OpticalModifier modifier = modifierById(id);
                if (modifier == null) continue;
                if (compatibleOnly && !isCompatible(modifier, blank)) continue;
                if (!matchesCategory(modifier, pickerCategory)) continue;
                if (!matchesSearch(id, modifier, query)) continue;
                result.add(id);
            }
        }
        filteredIds = List.copyOf(result);
        int maxScroll = Math.max(0, filteredIds.size() - VISIBLE_ROWS);
        int selectedRow = panel == null ? -1 : filteredIds.indexOf(panel.modifierId());
        if (revealSelected) {
            if (selectedRow >= 0) {
                keyboardIndex = selectedRow;
                scrollRow = clamp(selectedRow - VISIBLE_ROWS / 2, 0, maxScroll);
            } else {
                scrollRow = 0;
                keyboardIndex = filteredIds.isEmpty() ? -1 : 0;
            }
        } else {
            scrollRow = clamp(scrollRow, 0, maxScroll);
            if (filteredIds.isEmpty()) {
                keyboardIndex = -1;
            } else if (keyboardIndex < 0) {
                keyboardIndex = selectedRow >= 0 ? selectedRow : 0;
            } else {
                keyboardIndex = clamp(keyboardIndex, 0, filteredIds.size() - 1);
            }
        }
    }

    private void selectModifier(String id) {
        if (panel == null) return;
        int index = panel.modifierIds().indexOf(id);
        if (index < 0) {
            List<String> fallback = serverModifierIds();
            index = fallback.indexOf(id);
        }
        if (index < 0) return;
        rememberRecent(id);
        closePicker();
        send(OpticalAssemblyMenu.SELECT_MODIFIER_BASE + index);
    }

    private void scrollBy(int rows) {
        int maxScroll = Math.max(0, filteredIds.size() - VISIBLE_ROWS);
        scrollRow = clamp(scrollRow + rows, 0, maxScroll);
        if (filteredIds.isEmpty()) {
            keyboardIndex = -1;
        } else {
            keyboardIndex = clamp(keyboardIndex < 0 ? scrollRow : keyboardIndex, scrollRow,
                    Math.min(filteredIds.size() - 1, scrollRow + VISIBLE_ROWS - 1));
        }
    }

    private void moveHighlight(int delta) {
        if (filteredIds.isEmpty()) {
            keyboardIndex = -1;
            return;
        }
        keyboardIndex = clamp((keyboardIndex < 0 ? 0 : keyboardIndex) + delta, 0, filteredIds.size() - 1);
        if (keyboardIndex < scrollRow) scrollRow = keyboardIndex;
        if (keyboardIndex >= scrollRow + VISIBLE_ROWS) scrollRow = keyboardIndex - VISIBLE_ROWS + 1;
        int maxScroll = Math.max(0, filteredIds.size() - VISIBLE_ROWS);
        scrollRow = clamp(scrollRow, 0, maxScroll);
    }

    private int hoverRow(double mouseX, double mouseY) {
        double mx = mouseX - leftPos;
        double my = mouseY - topPos;
        if (!inRect(mx, my, LIST_X, LIST_Y, LIST_W, LIST_H)) return -1;
        int row = scrollRow + (int) ((my - LIST_Y) / ROW_H);
        return row >= 0 && row < filteredIds.size() ? row : -1;
    }

    private int scrollRowFromMouse(double mouseY) {
        int maxScroll = Math.max(0, filteredIds.size() - VISIBLE_ROWS);
        if (maxScroll <= 0) return 0;
        double my = mouseY - topPos;
        int thumbHeight = thumbHeight();
        double track = SCROLL_H - thumbHeight;
        if (track <= 0) return 0;
        double ratio = (my - LIST_Y - thumbHeight / 2.0) / track;
        return clamp((int) Math.round(ratio * maxScroll), 0, maxScroll);
    }

    private void clampKeyboardToView() {
        if (filteredIds.isEmpty()) {
            keyboardIndex = -1;
            return;
        }
        int maxScroll = Math.max(0, filteredIds.size() - VISIBLE_ROWS);
        scrollRow = clamp(scrollRow, 0, maxScroll);
        keyboardIndex = clamp(keyboardIndex < 0 ? scrollRow : keyboardIndex, scrollRow,
                Math.min(filteredIds.size() - 1, scrollRow + VISIBLE_ROWS - 1));
    }

    private int thumbHeight() {
        int total = filteredIds.size();
        if (total <= VISIBLE_ROWS) return SCROLL_H;
        return Math.max(18, SCROLL_H * VISIBLE_ROWS / Math.max(1, total));
    }

    private void onPickerClick(double mouseX, double mouseY, int button) {
        double mx = mouseX - leftPos;
        double my = mouseY - topPos;
        if (button != 0) return;
        if (inRect(mx, my, CLOSE_X, CLOSE_Y, CLOSE_W, CLOSE_H)) {
            closePicker();
            return;
        }
        if (inRect(mx, my, SEARCH_X, SEARCH_Y, SEARCH_W, SEARCH_H)) {
            setFocused(searchBox);
            searchBox.mouseClicked(mouseX, mouseY, button);
            return;
        }
        if (inRect(mx, my, COMPAT_X, COMPAT_Y, COMPAT_W, COMPAT_H)) {
            compatibleOnly = !compatibleOnly;
            setFocused(searchBox);
            rebuildFilter(true);
            return;
        }
        PickerCategory[] categories = PickerCategory.values();
        for (int i = 0; i < categories.length; i++) {
            int tx = TAB_X + i * (TAB_W + TAB_GAP);
            if (inRect(mx, my, tx, TAB_Y, TAB_W, TAB_H)) {
                pickerCategory = categories[i];
                scrollRow = 0;
                keyboardIndex = 0;
                setFocused(searchBox);
                rebuildFilter(false);
                return;
            }
        }
        if (inRect(mx, my, SCROLL_X - 2, SCROLL_Y, SCROLL_W + 4, SCROLL_H)) {
            draggingScrollbar = true;
            scrollRow = scrollRowFromMouse(mouseY);
            clampKeyboardToView();
            setFocused(searchBox);
            return;
        }
        if (inRect(mx, my, LIST_X, LIST_Y, LIST_W, LIST_H)) {
            int row = scrollRow + (int) ((my - LIST_Y) / ROW_H);
            if (row >= 0 && row < filteredIds.size()) {
                String id = filteredIds.get(row);
                OpticalModifier modifier = modifierById(id);
                if (modifier != null && isCompatible(modifier, currentBlank())) {
                    selectModifier(id);
                    return;
                }
                keyboardIndex = row;
            }
            setFocused(searchBox);
            return;
        }
        setFocused(searchBox);
    }

    // ---------------------------------------------------------------------
    // Picker rendering
    // ---------------------------------------------------------------------

    private void renderPicker(GuiGraphics g, int mouseX, int mouseY) {
        if (panel == null || searchBox == null) return;
        g.pose().pushPose();
        g.pose().translate(leftPos, topPos, 0);
        double mx = mouseX - leftPos;
        double my = mouseY - topPos;

        g.fill(PICKER_X, PICKER_Y, PICKER_X + PICKER_W, PICKER_Y + PICKER_H, 0xff0b131a);
        g.fill(PICKER_X, PICKER_Y, PICKER_X + PICKER_W, PICKER_Y + 1, 0xff546d78);
        g.fill(PICKER_X, PICKER_Y + PICKER_H - 1, PICKER_X + PICKER_W, PICKER_Y + PICKER_H, 0xff546d78);
        g.fill(PICKER_X, PICKER_Y, PICKER_X + 1, PICKER_Y + PICKER_H, 0xff546d78);
        g.fill(PICKER_X + PICKER_W - 1, PICKER_Y, PICKER_X + PICKER_W, PICKER_Y + PICKER_H, 0xff546d78);
        g.fill(PICKER_X + 1, PICKER_Y + 1, PICKER_X + PICKER_W - 1, PICKER_Y + 22, 0xff162d37);
        g.fill(PICKER_X + 1, PICKER_Y + 22, PICKER_X + PICKER_W - 1, PICKER_Y + 23, 0xffc28944);
        text(g, "选择小原件", 14, 11, WHITE, 200);

        boolean closeHover = inRect(mx, my, CLOSE_X, CLOSE_Y, CLOSE_W, CLOSE_H);
        g.fill(CLOSE_X, CLOSE_Y, CLOSE_X + CLOSE_W, CLOSE_Y + CLOSE_H, closeHover ? 0xff7a3a3a : 0xff1d3440);
        g.fill(CLOSE_X, CLOSE_Y, CLOSE_X + CLOSE_W, CLOSE_Y + 1, closeHover ? BRASS : 0xff344855);
        g.fill(CLOSE_X, CLOSE_Y + CLOSE_H - 1, CLOSE_X + CLOSE_W, CLOSE_Y + CLOSE_H, closeHover ? BRASS : 0xff344855);
        g.fill(CLOSE_X, CLOSE_Y, CLOSE_X + 1, CLOSE_Y + CLOSE_H, closeHover ? BRASS : 0xff344855);
        g.fill(CLOSE_X + CLOSE_W - 1, CLOSE_Y, CLOSE_X + CLOSE_W, CLOSE_Y + CLOSE_H, closeHover ? BRASS : 0xff344855);
        int closeTextW = font.width("×");
        text(g, "×", CLOSE_X + (CLOSE_W - closeTextW) / 2, CLOSE_Y + 3, closeHover ? WHITE : DIM, CLOSE_W);

        // 搜索框底色；实际 EditBox 在浮层之后重绘到最上层。
        g.fill(SEARCH_X - 1, SEARCH_Y - 1, SEARCH_X + SEARCH_W + 1, SEARCH_Y + SEARCH_H + 1, 0xff20323d);

        boolean compatHover = inRect(mx, my, COMPAT_X, COMPAT_Y, COMPAT_W, COMPAT_H);
        g.fill(COMPAT_X, COMPAT_Y, COMPAT_X + COMPAT_W, COMPAT_Y + COMPAT_H,
                compatHover ? 0xff1d3440 : (compatibleOnly ? 0xff1b333b : 0xff13232d));
        g.fill(COMPAT_X, COMPAT_Y, COMPAT_X + COMPAT_W, COMPAT_Y + 1, compatHover ? TEAL : 0xff344855);
        g.fill(COMPAT_X, COMPAT_Y + COMPAT_H - 1, COMPAT_X + COMPAT_W, COMPAT_Y + COMPAT_H,
                compatHover ? TEAL : 0xff344855);
        int boxX = COMPAT_X + 4, boxY = COMPAT_Y + 4;
        g.fill(boxX, boxY, boxX + 10, boxY + 10, compatibleOnly ? TEAL : 0xff0e171f);
        g.fill(boxX, boxY, boxX + 10, boxY + 1, compatibleOnly ? WHITE : 0xff51626d);
        g.fill(boxX, boxY + 9, boxX + 10, boxY + 10, compatibleOnly ? WHITE : 0xff51626d);
        g.fill(boxX, boxY, boxX + 1, boxY + 10, compatibleOnly ? WHITE : 0xff51626d);
        g.fill(boxX + 9, boxY, boxX + 10, boxY + 10, compatibleOnly ? WHITE : 0xff51626d);
        if (compatibleOnly) g.fill(boxX + 3, boxY + 3, boxX + 7, boxY + 7, 0xff0e171f);
        text(g, "仅适用当前粗胚", COMPAT_X + 18, COMPAT_Y + 5, compatibleOnly ? TEAL : DIM, COMPAT_W - 20);

        PickerCategory[] categories = PickerCategory.values();
        for (int i = 0; i < categories.length; i++) {
            PickerCategory category = categories[i];
            int tx = TAB_X + i * (TAB_W + TAB_GAP);
            boolean selected = category == pickerCategory;
            boolean hover = inRect(mx, my, tx, TAB_Y, TAB_W, TAB_H);
            g.fill(tx, TAB_Y, tx + TAB_W, TAB_Y + TAB_H,
                    selected ? 0xff24464d : hover ? 0xff1d3440 : 0xff13232d);
            if (selected) {
                g.fill(tx, TAB_Y + TAB_H - 2, tx + TAB_W, TAB_Y + TAB_H, TEAL);
            } else if (hover) {
                g.fill(tx, TAB_Y + TAB_H - 1, tx + TAB_W, TAB_Y + TAB_H, 0xff3f6d7a);
            }
            int labelW = font.width(category.label);
            text(g, category.label, tx + (TAB_W - labelW) / 2, TAB_Y + 3,
                    selected ? WHITE : hover ? TEAL : DIM, TAB_W - 2);
        }

        int maxScroll = Math.max(0, filteredIds.size() - VISIBLE_ROWS);
        scrollRow = clamp(scrollRow, 0, maxScroll);
        int hoverRow = hoverRow(mouseX, mouseY);
        if (hoverRow >= 0) keyboardIndex = hoverRow;
        String detailId = null;
        if (hoverRow >= 0) {
            detailId = filteredIds.get(hoverRow);
        } else if (keyboardIndex >= 0 && keyboardIndex < filteredIds.size()) {
            detailId = filteredIds.get(keyboardIndex);
        } else if (filteredIds.contains(panel.modifierId())) {
            detailId = panel.modifierId();
        }

        OpticalBlank blank = currentBlank();
        g.fill(LIST_X, LIST_Y, LIST_X + LIST_W, LIST_Y + LIST_H, 0xff0d1820);
        for (int i = 0; i < VISIBLE_ROWS; i++) {
            int row = scrollRow + i;
            if (row >= filteredIds.size()) break;
            String id = filteredIds.get(row);
            OpticalModifier modifier = modifierById(id);
            if (modifier == null) continue;
            boolean compatible = isCompatible(modifier, blank);
            boolean selected = id.equals(panel.modifierId());
            boolean hovered = row == hoverRow;
            int rowY = LIST_Y + i * ROW_H;
            int bg = selected ? 0xff24464d : hovered ? 0xff1d3440 : ((row & 1) == 0 ? ROW_A : ROW_B);
            g.fill(LIST_X, rowY, LIST_X + LIST_W, rowY + ROW_H, bg);
            if (selected) {
                g.fill(LIST_X, rowY, LIST_X + 2, rowY + ROW_H, TEAL);
                g.fill(LIST_X, rowY, LIST_X + LIST_W, rowY + 1, 0xff3f6d7a);
                g.fill(LIST_X, rowY + ROW_H - 1, LIST_X + LIST_W, rowY + ROW_H, 0xff3f6d7a);
            } else if (hovered) {
                g.fill(LIST_X, rowY, LIST_X + LIST_W, rowY + 1, 0xff3f6d7a);
                g.fill(LIST_X, rowY + ROW_H - 1, LIST_X + LIST_W, rowY + ROW_H, 0xff3f6d7a);
            }
            ItemStack icon = iconFor(id);
            int iconX = LIST_X + 3;
            if (!icon.isEmpty()) {
                g.renderItem(icon, iconX, rowY);
                if (!compatible) {
                    g.fill(iconX, rowY, iconX + 16, rowY + 16, 0xaa0d151b);
                }
            } else {
                g.fill(iconX + 2, rowY + 2, iconX + 14, rowY + 14,
                        compatible ? palette(row) : 0xff3a4650);
                String initial = OpticalAssemblyText.modifierName(id);
                if (!initial.isEmpty()) {
                    text(g, initial.substring(0, 1), iconX + 5, rowY + 3,
                            compatible ? WHITE : MUTED, 10);
                }
            }
            String name = OpticalAssemblyText.modifierName(id);
            String tags = rowTags(modifier);
            int tagW = font.width(tags);
            int nameX = LIST_X + 23;
            int nameMax = LIST_X + LIST_W - 4 - tagW - nameX;
            if (nameMax < 28) nameMax = Math.max(20, nameMax);
            int nameColor = !compatible ? MUTED : selected ? WHITE : hovered ? WHITE : 0xffd7e6e9;
            text(g, name, nameX, rowY + 4, nameColor, nameMax);
            if (nameMax >= 28) {
                text(g, tags, LIST_X + LIST_W - 4 - tagW, rowY + 4, compatible ? DIM : MUTED, tagW + 2);
            }
        }

        if (filteredIds.isEmpty()) {
            String first = "没有匹配的小原件";
            String second = "调整搜索词、分类或兼容筛选";
            text(g, first, LIST_X + (LIST_W - font.width(first)) / 2, LIST_Y + 42, DIM, LIST_W - 8);
            text(g, second, LIST_X + (LIST_W - font.width(second)) / 2, LIST_Y + 56, MUTED, LIST_W - 8);
            if (compatibleOnly) {
                String third = "可关闭“仅适用当前粗胚”查看全部";
                text(g, third, LIST_X + (LIST_W - font.width(third)) / 2, LIST_Y + 70, BRASS, LIST_W - 8);
            }
        }

        g.fill(SCROLL_X, SCROLL_Y, SCROLL_X + SCROLL_W, SCROLL_Y + SCROLL_H, 0xff0a141b);
        if (filteredIds.size() > VISIBLE_ROWS) {
            int thumbH = thumbHeight();
            int thumbY = SCROLL_Y + (SCROLL_H - thumbH) * scrollRow / Math.max(1, maxScroll);
            boolean scrollHover = inRect(mx, my, SCROLL_X - 2, SCROLL_Y, SCROLL_W + 4, SCROLL_H);
            g.fill(SCROLL_X + 1, thumbY, SCROLL_X + SCROLL_W - 1, thumbY + thumbH,
                    (scrollHover || draggingScrollbar) ? TEAL : DIM);
        } else {
            g.fill(SCROLL_X + 1, SCROLL_Y, SCROLL_X + SCROLL_W - 1, SCROLL_Y + SCROLL_H, 0xff263640);
        }

        g.fill(DETAIL_X, DETAIL_Y, DETAIL_X + DETAIL_W, DETAIL_Y + DETAIL_H, 0xff0d1820);
        g.fill(DETAIL_X, DETAIL_Y, DETAIL_X + DETAIL_W, DETAIL_Y + 1, 0xff344855);
        g.fill(DETAIL_X, DETAIL_Y + DETAIL_H - 1, DETAIL_X + DETAIL_W, DETAIL_Y + DETAIL_H, 0xff344855);
        int dy = DETAIL_Y + 4;
        if (detailId == null) {
            drawWrapped(g, "无选中项", DETAIL_X + 4, dy, DETAIL_W - 8, DETAIL_Y + DETAIL_H - 6, MUTED);
        } else {
            OpticalModifier detail = modifierById(detailId);
            if (detail == null) {
                drawWrapped(g, "未知小原件", DETAIL_X + 4, dy, DETAIL_W - 8, DETAIL_Y + DETAIL_H - 6, MUTED);
            } else {
                boolean compatible = isCompatible(detail, blank);
                boolean selected = detailId.equals(panel.modifierId());
                dy = drawWrapped(g, OpticalAssemblyText.modifierName(detailId)
                        + " · " + detail.width() + "×" + detail.height(), DETAIL_X + 4, dy,
                        DETAIL_W - 8, DETAIL_Y + DETAIL_H - 6, selected ? BRASS : WHITE);
                if (!compatible) {
                    dy = drawWrapped(g, incompatibleReason(detail, blank), DETAIL_X + 4, dy,
                            DETAIL_W - 8, DETAIL_Y + DETAIL_H - 6, RED);
                    dy = drawWrapped(g, "仅适用: " + allowedKindsText(detail), DETAIL_X + 4, dy,
                            DETAIL_W - 8, DETAIL_Y + DETAIL_H - 6, DIM);
                } else {
                    dy = drawWrapped(g, "适用: " + allowedKindsText(detail), DETAIL_X + 4, dy,
                            DETAIL_W - 8, DETAIL_Y + DETAIL_H - 6, DIM);
                }
                List<String> interfaceLines = detailInterfaceLines(detail);
                if (interfaceLines.isEmpty()) {
                    drawWrapped(g, "无边缘接口声明", DETAIL_X + 4, dy, DETAIL_W - 8,
                            DETAIL_Y + DETAIL_H - 6, MUTED);
                } else {
                    for (String interfaceLine : interfaceLines) {
                        int color = interfaceLine.startsWith("转换") ? BRASS : 0xffc7d7db;
                        dy = drawWrapped(g, interfaceLine, DETAIL_X + 4, dy, DETAIL_W - 8,
                                DETAIL_Y + DETAIL_H - 6, color);
                        if (dy > DETAIL_Y + DETAIL_H - 8) break;
                    }
                }
            }
        }

        String hint = "滚轮/拖动滚动条 · ↑↓ 选择 · Enter 确认 · ESC 关闭";
        String count = "显示 " + filteredIds.size() + "/" + serverModifierIds().size();
        text(g, hint, 14, FOOTER_Y, DIM, PICKER_W - 100);
        int countW = font.width(count);
        text(g, count, PICKER_X + PICKER_W - 8 - countW, FOOTER_Y, DIM, countW + 2);
        g.pose().popPose();
    }

    private List<String> detailInterfaceLines(OpticalModifier modifier) {
        List<String> lines = new ArrayList<>();
        if (!modifier.requires().isEmpty()) {
            StringBuilder builder = new StringBuilder("需要: ");
            for (int i = 0; i < modifier.requires().size(); i++) {
                InterfaceRequirement requirement = modifier.requires().get(i);
                if (i > 0) builder.append("; ");
                builder.append(requirement.role()).append('(')
                        .append(OpticalAssemblyText.domainName(requirement.domain())).append('/')
                        .append(OpticalAssemblyText.directionName(requirement.direction())).append("≥")
                        .append(requirement.minGrade()).append(')');
            }
            lines.add(builder.toString());
        }
        if (!modifier.provides().isEmpty()) {
            StringBuilder builder = new StringBuilder("提供: ");
            for (int i = 0; i < modifier.provides().size(); i++) {
                InterfaceProvision provision = modifier.provides().get(i);
                if (i > 0) builder.append("; ");
                builder.append(provision.role()).append('(')
                        .append(OpticalAssemblyText.domainName(provision.domain())).append('/')
                        .append(OpticalAssemblyText.directionName(provision.direction()))
                        .append(provision.grade());
                if (provision.preferredSide() != null) {
                    builder.append(' ').append(OpticalAssemblyText.sideName(provision.preferredSide()));
                }
                builder.append(')');
            }
            lines.add(builder.toString());
        }
        for (InterfaceTransfer transfer : modifier.transfers()) {
            StringBuilder builder = new StringBuilder("转换: ");
            builder.append(transfer.kind()).append(' ')
                    .append(String.join(",", transfer.inputRoles())).append("→")
                    .append(String.join(",", transfer.outputRoles()));
            if (transfer.energyRole() != null) builder.append(" 能量 ").append(transfer.energyRole());
            builder.append(' ').append(Math.round(transfer.efficiency() * 100)).append("% ")
                    .append(transfer.function());
            lines.add(builder.toString());
        }
        return lines;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        if (pickerOpen) {
            if (searchBox != null && getFocused() != searchBox) setFocused(searchBox);
            renderPicker(g, mouseX, mouseY);
            if (searchBox != null) {
                searchBox.render(g, mouseX, mouseY, partialTick);
                if (searchBox.getValue().isEmpty()) {
                    g.drawString(font, "搜索名称 / id / 接口 / 转换",
                            leftPos + SEARCH_X + 5, topPos + SEARCH_Y + 5, MUTED, false);
                }
            }
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (pickerOpen) {
            if (keyCode == 256) {
                closePicker();
                return true;
            }
            if (keyCode == 265) {
                moveHighlight(-1);
                return true;
            }
            if (keyCode == 264) {
                moveHighlight(1);
                return true;
            }
            if (keyCode == 266) {
                scrollBy(-VISIBLE_ROWS);
                return true;
            }
            if (keyCode == 267) {
                scrollBy(VISIBLE_ROWS);
                return true;
            }
            if (keyCode == 257 || keyCode == 335) {
                if (keyboardIndex >= 0 && keyboardIndex < filteredIds.size()) {
                    String id = filteredIds.get(keyboardIndex);
                    OpticalModifier modifier = modifierById(id);
                    if (modifier != null && isCompatible(modifier, currentBlank())) {
                        selectModifier(id);
                    }
                }
                return true;
            }
            if (searchBox != null && searchBox.keyPressed(keyCode, scanCode, modifiers)) return true;
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (pickerOpen) {
            return searchBox != null && searchBox.charTyped(codePoint, modifiers);
        }
        return super.charTyped(codePoint, modifiers);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (pickerOpen) {
            onPickerClick(mouseX, mouseY, button);
            return true;
        }
        OpticalAssemblyPanel current = panel;
        if (current != null) {
            double mx = mouseX - leftPos, my = mouseY - topPos;
            if (mx >= GRID_X && my >= GRID_Y
                    && mx < GRID_X + current.gridWidth() * CELL
                    && my < GRID_Y + current.gridHeight() * CELL) {
                int cellX = (int) ((mx - GRID_X) / CELL);
                int cellY = (int) ((my - GRID_Y) / CELL);
                send(OpticalAssemblyMenu.GRID_BASE + cellY * OpticalAssemblyMenu.GRID_STRIDE + cellX);
                return true;
            }
        }
        boolean handled = super.mouseClicked(mouseX, mouseY, button);
        if (pickerOpen && searchBox != null && getFocused() != searchBox) setFocused(searchBox);
        return handled;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (pickerOpen) {
            if (draggingScrollbar && button == 0) {
                scrollRow = scrollRowFromMouse(mouseY);
                clampKeyboardToView();
            }
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (pickerOpen) {
            draggingScrollbar = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (pickerOpen) {
            if (scrollY != 0) scrollBy(scrollY < 0 ? 1 : -1);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }
}
