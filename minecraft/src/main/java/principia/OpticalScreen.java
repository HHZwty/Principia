package principia;

import industry.optics.Facing;
import industry.optics.OpticalPart;
import industry.optics.OpticalWorld;
import industry.optics.Spectrum;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

/** 光路面板：总览为完整物理网络，光路为断点分段后的二维原理图，断点页管理边界连接。 */
@EventBusSubscriber(modid = Principia.ID, value = Dist.CLIENT)
public final class OpticalScreen extends AbstractContainerScreen<OpticalMenu> {
    private static final int WHITE = 0xffedf6f4, DIM = 0xffa4b9c4, TEAL = 0xff71ece3, BRASS = 0xffffbd66;
    private static final int WARN = 0xffff8a7a;
    private static final int TABS = 3, BOUNDARY_ROWS = 6;
    private static final int CANVAS_X = 8, CANVAS_Y = 60, CANVAS_W = 286, CANVAS_H = 150;
    private static final int DETAIL_X = 300, DETAIL_Y = 60, DETAIL_W = 132, DETAIL_H = 150;
    private static final double MIN_ZOOM = 0.45, MAX_ZOOM = 1.75;
    private static final int NODE_W = 96, NODE_H = 42, COL_GAP = 44, ROW_GAP = 14;
    private static final String[] TAB_NAMES = {"总览", "光路", "断点"};

    private record NodeBox(BlockPos pos, int fullIndex, OpticalPanel.Row row, int x, int y) {}
    private record EdgeBox(NodeBox a, NodeBox b, OpticalPanel.LinkRow link, int sx, int sy, int ex, int ey) {}
    private record BoundaryBox(NodeBox node, OpticalPanel.LinkRow link, int sx, int sy, int ex, int ey) {}
    private record PortHit(int x, int y, int w, int h, int kind, int action, boolean pending,
                           boolean breakpoint) {}
    private record Pair(BlockPos a, BlockPos b) {}

    private OpticalPanel panel;
    private int tab, panX, panY;
    private double zoom = 1.0;
    private boolean layoutDirty = true;
    private boolean dragging;
    private double dragX, dragY;
    private int panStartX, panStartY;
    private BlockPos selected;
    private int boundaryPage;
    private final List<NodeBox> nodes = new ArrayList<>();
    private final List<EdgeBox> edges = new ArrayList<>();
    private final List<BoundaryBox> boundaries = new ArrayList<>();
    private final List<PortHit> ports = new ArrayList<>();
    private Button[] tabButtons;
    private Button settingButton, turnButton, refreshButton, applyButton, discardButton, prevButton, nextButton;
    private Button zoomOutButton, zoomInButton;
    private final Button[] boundaryButtons = new Button[BOUNDARY_ROWS];

    @SubscribeEvent
    public static void register(RegisterMenuScreensEvent event) {
        event.register(Principia.OPTICAL_MENU.get(), OpticalScreen::new);
    }

    private OpticalScreen(OpticalMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        imageWidth = 440;
        imageHeight = 250;
    }

    private void send(int id) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }
    }

    private Button button(String label, int x, int y, int width, Runnable action) {
        return addRenderableWidget(Button.builder(Component.literal(label), b -> action.run())
                .bounds(leftPos + x, topPos + y, width, 18).build());
    }

    @Override
    protected void init() {
        super.init();
        tabButtons = new Button[TABS];
        for (int i = 0; i < TABS; i++) {
            int index = i;
            tabButtons[i] = button(TAB_NAMES[i], 12 + i * 104, 24, 96, () -> {
                tab = index;
                boundaryPage = 0;
                layoutDirty = true;
                refresh(false);
            });
        }
        settingButton = button("调档", 304, 188, 58, () -> {
            int index = selectedIndex();
            if (index >= 0) send(OpticalMenu.SETTING + index);
        });
        turnButton = button("转向", 366, 188, 58, () -> {
            int index = selectedIndex();
            if (index >= 0) send(OpticalMenu.TURN + index);
        });
        refreshButton = button("刷新", 12, 216, 56, () -> send(OpticalMenu.REFRESH));
        zoomOutButton = button("-", 74, 216, 28, () -> zoomAtCanvasCenter(1 / 1.2));
        zoomInButton = button("+", 106, 216, 28, () -> zoomAtCanvasCenter(1.2));
        prevButton = button("上页", 74, 216, 44, () -> {
            if (boundaryPage > 0) boundaryPage--;
            updateControls();
        });
        nextButton = button("下页", 122, 216, 44, () -> {
            if (boundaryPage + 1 < boundaryPages()) boundaryPage++;
            updateControls();
        });
        applyButton = button("保存应用", 282, 216, 74, () -> send(OpticalMenu.BREAK_APPLY));
        discardButton = button("放弃", 362, 216, 70, () -> send(OpticalMenu.BREAK_DISCARD));
        for (int i = 0; i < BOUNDARY_ROWS; i++) {
            int row = i;
            boundaryButtons[i] = addRenderableWidget(Button.builder(Component.literal("取消断点"), b -> {
                int index = boundaryPage * BOUNDARY_ROWS + row;
                if (panel != null && index < panel.boundaries().size()) {
                    int action = panel.boundaries().get(index).actionIndex();
                    if (action >= 0) send(OpticalMenu.BOUNDARY_STAGE + action);
                }
            }).bounds(leftPos + 360, topPos + 64 + i * 24, 70, 18).build());
        }
        refresh(true);
    }

    private void refresh(boolean force) {
        OpticalPanel fresh = OpticalPanel.latest(menu.containerId);
        if (fresh != null && (force || fresh != panel)) {
            panel = fresh;
            layoutDirty = true;
        }
        if (panel != null && layoutDirty) {
            rebuildLayout();
            layoutDirty = false;
        }
        validateSelection();
        updateControls();
    }

    private void validateSelection() {
        if (selected == null || panel == null) return;
        if (tab == 0) {
            if (!hasRow(selected)) selected = null;
        } else if (tab == 1) {
            if (!panel.segmentMembers().contains(selected)) selected = null;
        } else selected = null;
    }

    private boolean hasRow(BlockPos pos) {
        if (panel == null) return false;
        for (OpticalPanel.Row row : panel.rows()) if (row.pos().equals(pos)) return true;
        return false;
    }

    private OpticalPanel.Row rowAt(BlockPos pos) {
        if (panel == null || pos == null) return null;
        for (OpticalPanel.Row row : panel.rows()) if (row.pos().equals(pos)) return row;
        return null;
    }

    private int selectedIndex() {
        if (panel == null || selected == null) return -1;
        for (int i = 0; i < panel.rows().size(); i++) if (panel.rows().get(i).pos().equals(selected)) return i;
        return -1;
    }

    private List<OpticalPanel.Row> visibleRows() {
        if (panel == null) return List.of();
        if (tab == 0) return panel.rows();
        Set<BlockPos> set = new HashSet<>(panel.segmentMembers());
        List<OpticalPanel.Row> result = new ArrayList<>();
        for (OpticalPanel.Row row : panel.rows()) if (set.contains(row.pos())) result.add(row);
        return result;
    }

    private List<OpticalPanel.LinkRow> viewLinks() {
        if (panel == null) return List.of();
        return tab == 0 ? panel.links() : panel.segmentLinks();
    }

    private int boundaryPages() {
        if (panel == null) return 1;
        return Math.max(1, (panel.boundaries().size() + BOUNDARY_ROWS - 1) / BOUNDARY_ROWS);
    }

    private void rebuildLayout() {
        nodes.clear();
        edges.clear();
        boundaries.clear();
        ports.clear();
        if (panel == null || tab == 2) return;
        List<OpticalPanel.Row> rows = visibleRows();
        if (rows.isEmpty()) return;
        Map<BlockPos, OpticalPanel.Row> byPos = new LinkedHashMap<>();
        for (OpticalPanel.Row row : rows) byPos.put(row.pos(), row);
        List<OpticalPanel.LinkRow> links = viewLinks();

        Map<BlockPos, Set<BlockPos>> adjacency = new HashMap<>();
        Map<BlockPos, Integer> incoming = new HashMap<>();
        for (OpticalPanel.LinkRow link : links) {
            if (link.outcome() != OpticalWorld.Outcome.TRANSMITTED.ordinal() || link.hit().isEmpty()) continue;
            BlockPos from = link.from(), to = link.hit().get();
            if (!byPos.containsKey(from) || !byPos.containsKey(to) || from.equals(to)) continue;
            adjacency.computeIfAbsent(from, key -> new LinkedHashSet<>()).add(to);
            adjacency.computeIfAbsent(to, key -> new LinkedHashSet<>()).add(from);
            incoming.merge(to, 1, Integer::sum);
        }

        LinkedHashSet<BlockPos> roots = new LinkedHashSet<>();
        for (OpticalPanel.Row row : rows) {
            if (OpticalPart.Kind.values()[row.kind()] == OpticalPart.Kind.SOURCE) roots.add(row.pos());
        }
        if (roots.isEmpty()) {
            for (OpticalPanel.Row row : rows) if (!incoming.containsKey(row.pos())) roots.add(row.pos());
        }
        if (roots.isEmpty()) roots.add(rows.get(0).pos());

        Map<BlockPos, Integer> layer = new HashMap<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        for (BlockPos root : roots) {
            layer.put(root, 0);
            queue.add(root);
        }
        while (!queue.isEmpty()) {
            BlockPos current = queue.removeFirst();
            int next = layer.get(current) + 1;
            for (BlockPos neighbor : adjacency.getOrDefault(current, Set.of())) {
                if (layer.containsKey(neighbor)) continue;
                layer.put(neighbor, next);
                queue.add(neighbor);
            }
        }
        for (OpticalPanel.Row row : rows) {
            if (!layer.containsKey(row.pos())) {
                layer.put(row.pos(), 0);
                queue.add(row.pos());
                while (!queue.isEmpty()) {
                    BlockPos current = queue.removeFirst();
                    int next = layer.get(current) + 1;
                    for (BlockPos neighbor : adjacency.getOrDefault(current, Set.of())) {
                        if (layer.containsKey(neighbor)) continue;
                        layer.put(neighbor, next);
                        queue.add(neighbor);
                    }
                }
            }
        }

        Map<Integer, List<OpticalPanel.Row>> columns = new java.util.TreeMap<>();
        for (OpticalPanel.Row row : rows) {
            columns.computeIfAbsent(layer.getOrDefault(row.pos(), 0), key -> new ArrayList<>()).add(row);
        }
        int maxRows = 1;
        for (List<OpticalPanel.Row> column : columns.values()) maxRows = Math.max(maxRows, column.size());
        Map<BlockPos, NodeBox> boxes = new HashMap<>();
        for (var entry : columns.entrySet()) {
            List<OpticalPanel.Row> column = entry.getValue();
            for (int i = 0; i < column.size(); i++) {
                OpticalPanel.Row row = column.get(i);
                int rawX = entry.getKey() * (NODE_W + COL_GAP) + 8;
                int rawY = i * (NODE_H + ROW_GAP) + 8
                        + (maxRows - column.size()) * (NODE_H + ROW_GAP) / 2;
                NodeBox box = new NodeBox(row.pos(), indexOf(row.pos()), row, rawX, rawY);
                boxes.put(row.pos(), box);
                nodes.add(box);
            }
        }

        Map<Pair, OpticalPanel.LinkRow> representatives = new LinkedHashMap<>();
        for (OpticalPanel.LinkRow link : links) {
            if (link.outcome() != OpticalWorld.Outcome.TRANSMITTED.ordinal() || link.hit().isEmpty()) continue;
            BlockPos from = link.from(), to = link.hit().get();
            if (!boxes.containsKey(from) || !boxes.containsKey(to) || from.equals(to)) continue;
            Pair key = from.compareTo(to) <= 0 ? new Pair(from, to) : new Pair(to, from);
            OpticalPanel.LinkRow previous = representatives.get(key);
            if (previous == null || link.flux() > previous.flux()) representatives.put(key, link);
        }

        for (OpticalPanel.LinkRow link : representatives.values()) {
            NodeBox a = boxes.get(link.from()), b = boxes.get(link.hit().orElseThrow());
            NodeBox left = a.x() <= b.x() ? a : b;
            NodeBox right = left == a ? b : a;
            int sx = left.x() + NODE_W, sy = left.y() + NODE_H / 2;
            int ex = right.x(), ey = right.y() + NODE_H / 2;
            edges.add(new EdgeBox(a, b, link, sx, sy, ex, ey));
            if (tab == 1 && link.actionIndex() >= 0) {
                ports.add(new PortHit(sx - 4, sy - 4, 8, 8, 0, link.actionIndex(),
                        link.pending(), link.breakpoint()));
                ports.add(new PortHit(ex - 4, ey - 4, 8, 8, 0, link.actionIndex(),
                        link.pending(), link.breakpoint()));
            }
        }

        if (tab == 1) {
            for (OpticalPanel.LinkRow boundary : panel.boundaries()) {
                NodeBox inside;
                int side;
                if (boxes.containsKey(boundary.from())) {
                    inside = boxes.get(boundary.from());
                    side = 1;
                } else if (boundary.hit().isPresent() && boxes.containsKey(boundary.hit().get())) {
                    inside = boxes.get(boundary.hit().get());
                    side = -1;
                } else continue;
                int sx = side > 0 ? inside.x() + NODE_W : inside.x();
                int sy = inside.y() + NODE_H / 2;
                int ex = sx + side * 18;
                boundaries.add(new BoundaryBox(inside, boundary, sx, sy, ex, sy));
                ports.add(new PortHit(ex - 4, sy - 4, 8, 8, 1, boundary.actionIndex(),
                        boundary.pending(), true));
            }
        }
    }

    private int indexOf(BlockPos pos) {
        if (panel == null) return -1;
        for (int i = 0; i < panel.rows().size(); i++) if (panel.rows().get(i).pos().equals(pos)) return i;
        return -1;
    }

    private void updateControls() {
        if (panel == null) {
            for (Button b : tabButtons) b.active = false;
            settingButton.visible = false;
            turnButton.visible = false;
            refreshButton.active = false;
            applyButton.active = false;
            discardButton.active = false;
            prevButton.visible = false;
            nextButton.visible = false;
            zoomOutButton.visible = false;
            zoomInButton.visible = false;
            for (Button b : boundaryButtons) b.visible = false;
            return;
        }
        for (Button b : tabButtons) b.active = true;
        OpticalPanel.Row selectedRow = selected == null ? null : rowAt(selected);
        boolean hasSelection = selectedRow != null && tab != 2;
        settingButton.visible = hasSelection;
        settingButton.active = hasSelection;
        boolean turn = hasSelection && usesTurn(OpticalPart.Kind.values()[selectedRow.kind()]);
        turnButton.visible = turn;
        turnButton.active = turn;
        refreshButton.active = true;
        int pending = 0;
        for (OpticalPanel.LinkRow link : panel.segmentLinks()) if (link.pending()) pending++;
        for (OpticalPanel.LinkRow boundary : panel.boundaries()) if (boundary.pending()) pending++;
        applyButton.active = pending > 0;
        discardButton.active = pending > 0;
        applyButton.setMessage(Component.literal(pending > 0 ? "保存应用(" + pending + ")" : "保存应用"));
        boundaryPage = Math.clamp(boundaryPage, 0, boundaryPages() - 1);
        zoomOutButton.visible = tab != 2;
        zoomInButton.visible = tab != 2;
        zoomOutButton.active = tab != 2 && zoom > MIN_ZOOM + 1e-6;
        zoomInButton.active = tab != 2 && zoom < MAX_ZOOM - 1e-6;
        prevButton.visible = tab == 2;
        nextButton.visible = tab == 2;
        prevButton.active = tab == 2 && boundaryPage > 0;
        nextButton.active = tab == 2 && boundaryPage + 1 < boundaryPages();
        for (int i = 0; i < BOUNDARY_ROWS; i++) {
            int index = boundaryPage * BOUNDARY_ROWS + i;
            boolean show = tab == 2 && index < panel.boundaries().size();
            boundaryButtons[i].visible = show;
            boundaryButtons[i].active = show;
            if (show) {
                OpticalPanel.LinkRow boundary = panel.boundaries().get(index);
                boundaryButtons[i].setMessage(Component.literal(
                        boundary.pending() ? "撤销" : "取消断点"));
            }
        }
    }

    @Override
    protected void containerTick() {
        refresh(false);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partial, int mouseX, int mouseY) {
        int x = leftPos, y = topPos;
        g.fill(x, y, x + 440, y + 250, 0xff0e171f);
        g.fill(x + 1, y + 1, x + 439, y + 249, 0xff546d78);
        g.fill(x + 2, y + 2, x + 438, y + 248, 0xff1b2a35);
        g.fill(x + 2, y + 2, x + 438, y + 22, 0xff24464d);
        g.fill(x + 2, y + 22, x + 438, y + 24, 0xffc28944);
        g.fill(x + 10, y + 44, x + 430, y + 58, 0xff101d27);
        g.fill(x + CANVAS_X, y + CANVAS_Y, x + CANVAS_X + CANVAS_W, y + CANVAS_Y + CANVAS_H, 0xff101d27);
        g.fill(x + DETAIL_X, y + DETAIL_Y, x + DETAIL_X + DETAIL_W, y + DETAIL_Y + DETAIL_H, 0xff15242f);
        g.fill(x + CANVAS_X, y + CANVAS_Y, x + CANVAS_X + CANVAS_W, y + CANVAS_Y + 1, 0xff344855);
        g.fill(x + CANVAS_X, y + CANVAS_Y + CANVAS_H - 1, x + CANVAS_X + CANVAS_W, y + CANVAS_Y + CANVAS_H, 0xff344855);
        g.fill(x + DETAIL_X, y + DETAIL_Y, x + DETAIL_X + 1, y + DETAIL_Y + DETAIL_H, 0xff344855);
        g.fill(x + 10, y + 212, x + 430, y + 213, 0xff344855);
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

    private static String kindName(int ordinal) {
        return OpticalData.kindName(OpticalPart.Kind.values()[ordinal]);
    }

    private static String stateName(int ordinal) {
        return switch (OpticalWorld.State.values()[ordinal]) {
            case OFF -> "关闭";
            case DARK -> "无光";
            case LIT -> "受光";
            case BELOW_CAPABILITY -> "功率不足";
            case UNSTABLE -> "光路失稳";
        };
    }

    private static String bandName(int index) {
        return switch (index) {
            case 0 -> "UV";
            case 1 -> "可见";
            case 2 -> "近红外";
            default -> "中红外";
        };
    }

    private static String bands(Spectrum spectrum) {
        StringBuilder builder = new StringBuilder();
        int count = 0;
        for (int i = 0; i < Spectrum.BANDS; i++) {
            if (spectrum.band(i) > 1e-9) {
                if (count++ > 0) builder.append('/');
                builder.append(bandName(i));
            }
        }
        if (count == 0) return "无";
        if (count == Spectrum.BANDS) return "全通";
        return builder.toString();
    }

    private static String direction(int ordinal) {
        if (ordinal < 0 || ordinal >= Facing.values().length) return "—";
        return switch (Facing.values()[ordinal]) {
            case POS_X -> "东";
            case NEG_X -> "西";
            case POS_Y -> "上";
            case NEG_Y -> "下";
            case POS_Z -> "南";
            case NEG_Z -> "北";
        };
    }

    private static String property(OpticalPanel.Row row) {
        OpticalPart.Kind kind = OpticalPart.Kind.values()[row.kind()];
        return switch (kind) {
            case SOURCE -> String.format(Locale.ROOT, "档位 %.0f%% · 光谱 %s",
                    row.level() * 100, bands(row.emission()));
            case MIRROR -> String.format(Locale.ROOT, "反射 %.0f%% · 主面 %s · 转向 %s",
                    row.coefficient() * 100, direction(row.face()), direction(row.turn()));
            case SPLITTER -> String.format(Locale.ROOT, "反射 %.0f%% / 透射 %.0f%% · 转向 %s",
                    row.coefficient() * 100, (1 - row.coefficient()) * 100, direction(row.turn()));
            case FILTER -> String.format(Locale.ROOT, "通带 %s · 透射 %.0f%%",
                    bands(row.response()), row.response().total() * 25);
            case LENS -> String.format(Locale.ROOT, "焦距 %.2f m · 透射 %s",
                    row.coefficient(), bands(row.response()));
            case SENSOR -> String.format(Locale.ROOT, "耦合 %s · 每 %d 刻采样",
                    bands(row.response()), row.samplePeriod());
            case ABSORBER -> String.format(Locale.ROOT, "热容 %.0f J/K", row.heatCapacity());
            case PROCESSOR -> String.format(Locale.ROOT, "能力 %s · 门槛 %.0f W / %.0f J",
                    row.capability().isEmpty() ? "—" : row.capability(), row.capPower(), row.capDose());
        };
    }

    private static boolean usesTurn(OpticalPart.Kind kind) {
        return kind == OpticalPart.Kind.MIRROR || kind == OpticalPart.Kind.SPLITTER;
    }

    private String kindFor(BlockPos pos) {
        OpticalPanel.Row row = rowAt(pos);
        return row == null ? "—" : kindName(row.kind());
    }

    private void drawGraph(GuiGraphics g) {
        for (EdgeBox edge : edges) drawEdge(g, edge);
        for (BoundaryBox boundary : boundaries) drawBoundary(g, boundary);
        for (NodeBox node : nodes) drawNode(g, node);
        for (PortHit port : ports) drawPort(g, port);
    }

    private void drawEdge(GuiGraphics g, EdgeBox edge) {
        OpticalPanel.LinkRow link = edge.link();
        boolean marked = tab == 1 && (link.breakpoint() || link.pending());
        int color = marked ? BRASS : link.flux() > 1e-6 ? TEAL : 0xff4a6570;
        int x1 = edge.sx(), y1 = edge.sy(), x2 = edge.ex(), y2 = edge.ey();
        int midX = (x1 + x2) / 2;
        g.fill(Math.min(x1, midX), y1, Math.max(x1, midX), y1 + 1, color);
        g.fill(midX, Math.min(y1, y2), midX + 1, Math.max(y1, y2), color);
        g.fill(Math.min(midX, x2), y2, Math.max(midX, x2), y2 + 1, color);
        if (link.flux() > 0.5) {
            text(g, String.format(Locale.ROOT, "%.0fW", link.flux()), x1 + 2, y1 - 10, color, 40);
        }
    }

    private void drawBoundary(GuiGraphics g, BoundaryBox boundary) {
        int color = boundary.link().pending() ? BRASS : 0xffd59b55;
        g.fill(Math.min(boundary.sx(), boundary.ex()), boundary.sy(),
                Math.max(boundary.sx(), boundary.ex()), boundary.sy() + 1, color);
        g.fill(boundary.ex(), boundary.sy() - 3, boundary.ex() + 1, boundary.sy() + 4, color);
        if (boundary.link().flux() > 0.5) {
            text(g, String.format(Locale.ROOT, "%.0fW", boundary.link().flux()),
                    Math.min(boundary.sx(), boundary.ex()) + 2, boundary.sy() - 10, color, 40);
        }
    }

    private void drawNode(GuiGraphics g, NodeBox node) {
        OpticalPanel.Row row = node.row();
        boolean active = selected != null && selected.equals(node.pos());
        int border = active ? TEAL : 0xff4d6a76;
        g.fill(node.x(), node.y(), node.x() + NODE_W, node.y() + NODE_H, 0xff182a35);
        g.fill(node.x(), node.y(), node.x() + NODE_W, node.y() + 1, border);
        g.fill(node.x(), node.y() + NODE_H - 1, node.x() + NODE_W, node.y() + NODE_H, border);
        g.fill(node.x(), node.y(), node.x() + 1, node.y() + NODE_H, border);
        g.fill(node.x() + NODE_W - 1, node.y(), node.x() + NODE_W, node.y() + NODE_H, border);
        OpticalWorld.State state = OpticalWorld.State.values()[row.state()];
        int stateColor = state == OpticalWorld.State.LIT ? TEAL
                : state == OpticalWorld.State.UNSTABLE || state == OpticalWorld.State.BELOW_CAPABILITY
                ? WARN : DIM;
        text(g, kindName(row.kind()) + " · " + stateName(row.state()), node.x() + 4, node.y() + 3,
                stateColor, NODE_W - 8);
        text(g, property(row), node.x() + 4, node.y() + 14, DIM, NODE_W - 8);
        text(g, String.format(Locale.ROOT, "入%.0f 出%.0f 吸%.0f", row.incident(), row.outgoing(),
                row.absorbed()), node.x() + 4, node.y() + 27, WHITE, NODE_W - 8);
    }

    private void drawPort(GuiGraphics g, PortHit port) {
        int color = port.pending() || port.breakpoint() ? BRASS : TEAL;
        g.fill(port.x() + 1, port.y() + 1, port.x() + 6, port.y() + 6, 0xff0b1319);
        g.fill(port.x() + 2, port.y() + 2, port.x() + 5, port.y() + 5, color);
    }

    private void drawDetail(GuiGraphics g, int mouseX, int mouseY) {
        int x = DETAIL_X + 6, width = DETAIL_W - 12;
        OpticalPanel.Row row = selected == null || tab == 2 ? null : rowAt(selected);
        List<String> lines = new ArrayList<>();
        if (row == null) {
            lines.add("点击图中元件查看/编辑配置");
            lines.add("光路页：点击接口上的亮点可暂存或取消断点");
            lines.add("空白处拖动可平移原理图");
        } else {
            lines.add("[" + kindName(row.kind()) + "] " + stateName(row.state()));
            lines.addAll(wrap(property(row), width));
            lines.add(String.format(Locale.ROOT, "入 %.2f 出 %.2f 吸 %.2f W",
                    row.incident(), row.outgoing(), row.absorbed()));
            lines.add(String.format(Locale.ROOT, "光斑 %.3f m", row.spotRadius()));
            OpticalPart.Kind kind = OpticalPart.Kind.values()[row.kind()];
            switch (kind) {
                case ABSORBER -> lines.add(String.format(Locale.ROOT, "储热 %.1f J · %.2f °C",
                        row.storedJ(), 20 + row.storedJ() / Math.max(1e-9, row.heatCapacity())));
                case PROCESSOR -> lines.add(String.format(Locale.ROOT, "剂量 %.1f / %.1f J · %s",
                        row.storedJ(), row.capDose(), row.ready() ? "就绪" : "累积中"));
                case SENSOR -> lines.add(row.hasSample()
                        ? String.format(Locale.ROOT, "信号 %.2f W @ 第 %d 刻", row.samplePower(), row.sampleTick())
                        : "等待下一次采样");
                default -> { }
            }
            if (tab == 1) {
                for (OpticalPanel.LinkRow boundary : panel.boundaries()) {
                    boolean outgoing = boundary.from().equals(selected);
                    boolean incoming = boundary.hit().isPresent() && boundary.hit().get().equals(selected);
                    if (!outgoing && !incoming) continue;
                    String other = outgoing ? kindFor(boundary.hit().orElse(selected))
                            : kindFor(boundary.from());
                    String label = outgoing ? "断点出" : "断点入";
                    String arrow = outgoing ? " → " : " ← ";
                    lines.add(String.format(Locale.ROOT, "%s(%s)%s%s · %.2f W", label,
                            direction(boundary.direction()), arrow, other, boundary.flux()));
                }
                for (OpticalPanel.LinkRow link : panel.segmentLinks()) {
                    if (!link.breakpoint() || !link.from().equals(selected) || link.hit().isEmpty()) continue;
                    if (!panel.segmentMembers().contains(link.hit().get())) continue;
                    lines.add(String.format(Locale.ROOT, "段内断点(%s) → %s · %.2f W",
                            direction(link.direction()), kindFor(link.hit().get()), link.flux()));
                }
            }
        }
        int y = DETAIL_Y + 4;
        for (String line : lines) {
            if (y > DETAIL_Y + DETAIL_H - 30) break;
            text(g, line, x, y, row == null ? DIM : WHITE, width);
            y += 9;
        }
    }

    private void drawBoundaryTab(GuiGraphics g) {
        int start = boundaryPage * BOUNDARY_ROWS;
        for (int i = 0; i < BOUNDARY_ROWS && start + i < panel.boundaries().size(); i++) {
            OpticalPanel.LinkRow boundary = panel.boundaries().get(start + i);
            int y = 64 + i * 24;
            String from = kindFor(boundary.from());
            String target = boundary.hit().map(this::kindFor).orElse("逸出");
            String mark = boundary.pending() ? " [待取消]" : " [断点]";
            String line = "[" + from + "] " + direction(boundary.direction()) + " → [" + target + "]"
                    + mark + String.format(Locale.ROOT, " · 通量 %.2f W", boundary.flux());
            text(g, line, 14, y + 4, BRASS, 336);
        }
        if (panel.boundaries().isEmpty()) text(g, "当前分段没有断点边界", 14, 68, DIM, 380);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        OpticalPanel current = panel;
        text(g, "光路网络", 12, 8, WHITE, 90);
        if (current == null) {
            text(g, "等待服务端同步…", 14, 72, DIM, 300);
            return;
        }
        boolean full = tab == 0;
        int state = full ? current.fullState() : current.segmentState();
        boolean unstable = full ? current.fullUnstable() : current.segmentUnstable();
        int stateOrdinal = state;
        text(g, stateName(state), 112, 8,
                unstable ? WARN : stateOrdinal == OpticalWorld.State.LIT.ordinal() ? TEAL : DIM, 90);
        List<OpticalPanel.Row> rows = visibleRows();
        int sources = 0, sinks = 0;
        for (OpticalPanel.Row row : rows) {
            OpticalPart.Kind kind = OpticalPart.Kind.values()[row.kind()];
            if (kind == OpticalPart.Kind.SOURCE) sources++;
            if (kind == OpticalPart.Kind.ABSORBER || kind == OpticalPart.Kind.PROCESSOR
                    || kind == OpticalPart.Kind.SENSOR) sinks++;
        }
        String count = rows.size() + " 元件 · " + sources + " 源 · " + sinks + " 输出";
        text(g, count, 432 - font.width(count), 8, DIM, 220);
        String summary;
        if (full) {
            summary = String.format(Locale.ROOT, "完整网络 · 源 %.1f → 吸 %.1f 挡 %.1f 逸 %.1f",
                    current.fullEmitted(), current.fullAbsorbed(), current.fullBlocked(),
                    current.fullEscaped());
            if (current.fullUnstable()) summary += String.format(Locale.ROOT, " · 失稳 %.1f",
                    current.fullUnstableW());
        } else {
            summary = String.format(Locale.ROOT, "当前分段 · 源 %.1f + 界入 %.1f → 吸 %.1f 挡 %.1f 逸 %.1f 界出 %.1f",
                    current.segEmitted(), current.segInflow(), current.segAbsorbed(),
                    current.segBlocked(), current.segEscaped(), current.segOutflow());
            if (current.segmentUnstable()) summary += String.format(Locale.ROOT, " · 失稳 %.1f",
                    current.segUnstableW());
        }
        text(g, summary, 14, 48, full ? WHITE : unstable ? BRASS : TEAL, 410);
        if (tab == 2) {
            drawBoundaryTab(g);
            String page = (boundaryPage + 1) + " / " + boundaryPages();
            text(g, page, 172, 220, DIM, 50);
        } else {
            g.enableScissor(leftPos + CANVAS_X, topPos + CANVAS_Y,
                    leftPos + CANVAS_X + CANVAS_W, topPos + CANVAS_Y + CANVAS_H);
            g.pose().pushPose();
            g.pose().translate(CANVAS_X + panX, CANVAS_Y + panY, 0);
            g.pose().scale((float) zoom, (float) zoom, 1.0f);
            drawGraph(g);
            g.pose().popPose();
            g.disableScissor();
            drawDetail(g, mouseX, mouseY);
            text(g, String.format(Locale.ROOT, "%.0f%%", zoom * 100), 140, 220, DIM, 36);
        }
        text(g, "拖动平移 · 滚轮或 +/- 缩放 · 点击元件编辑 · 光路页点击接口亮点设界 · 应用后刷新",
                12, 240, BRASS, 416);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        if (panel == null || tab == 2) return false;
        double mx = mouseX - leftPos, my = mouseY - topPos;
        if (mx < CANVAS_X || my < CANVAS_Y || mx >= CANVAS_X + CANVAS_W || my >= CANVAS_Y + CANVAS_H) {
            return false;
        }
        double wx = (mx - CANVAS_X - panX) / zoom;
        double wy = (my - CANVAS_Y - panY) / zoom;
        for (PortHit port : ports) {
            if (wx >= port.x() && wy >= port.y() && wx < port.x() + port.w()
                    && wy < port.y() + port.h()) {
                if (port.action() >= 0) {
                    if (port.kind() == 0) send(OpticalMenu.BREAK_STAGE + port.action());
                    else send(OpticalMenu.BOUNDARY_STAGE + port.action());
                }
                return true;
            }
        }
        for (int i = nodes.size() - 1; i >= 0; i--) {
            NodeBox node = nodes.get(i);
            if (wx >= node.x() && wy >= node.y() && wx < node.x() + NODE_W
                    && wy < node.y() + NODE_H) {
                selected = selected != null && selected.equals(node.pos()) ? null : node.pos();
                updateControls();
                return true;
            }
        }
        dragging = true;
        dragX = mouseX;
        dragY = mouseY;
        panStartX = panX;
        panStartY = panY;
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (dragging) {
            panX = panStartX + (int) Math.round(mouseX - this.dragX);
            panY = panStartY + (int) Math.round(mouseY - this.dragY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (panel != null && tab != 2 && scrollY != 0) {
            double mx = mouseX - leftPos, my = mouseY - topPos;
            if (mx >= CANVAS_X && my >= CANVAS_Y && mx < CANVAS_X + CANVAS_W
                    && my < CANVAS_Y + CANVAS_H) {
                zoomAt(mx, my, scrollY > 0 ? 1.15 : 1 / 1.15);
                updateControls();
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void zoomAtCanvasCenter(double factor) {
        zoomAt(CANVAS_X + CANVAS_W / 2.0, CANVAS_Y + CANVAS_H / 2.0, factor);
        updateControls();
    }

    private void zoomAt(double mx, double my, double factor) {
        double next = Math.clamp(zoom * factor, MIN_ZOOM, MAX_ZOOM);
        if (Math.abs(next - zoom) < 1e-9) return;
        double wx = (mx - CANVAS_X - panX) / zoom;
        double wy = (my - CANVAS_Y - panY) / zoom;
        zoom = next;
        panX = (int) Math.round(mx - CANVAS_X - wx * zoom);
        panY = (int) Math.round(my - CANVAS_Y - wy * zoom);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        dragging = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }
}
