package principia;

import industry.optics.assembly.EdgeSide;
import industry.optics.assembly.OpticalModifier;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

/** 光学装配台：左侧槽位网格，右侧编译预览和构造记录。 */
@EventBusSubscriber(modid = Principia.ID, value = Dist.CLIENT)
final class OpticalAssemblyScreen extends AbstractContainerScreen<OpticalAssemblyMenu> {
    private static final int WHITE = 0xffedf6f4, DIM = 0xffa4b9c4, TEAL = 0xff71ece3, BRASS = 0xffffbd66;
    private static final int GRID_X = 18, GRID_Y = 78, CELL = 18;
    private static final int SOCKET_W = 14, SOCKET_H = 12;
    private static final int PREVIEW_X = 108, PREVIEW_Y = 64, PREVIEW_W = 280, PREVIEW_H = 132;
    private OpticalAssemblyPanel panel;
    private Button blankPrev, blankNext, modifierPrev, modifierNext, addButton, clearButton, compileButton;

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
        modifierPrev = button("◀", 12, 44, 18, 18, () -> send(OpticalAssemblyMenu.PREV_MODIFIER));
        modifierNext = button("▶", 190, 44, 18, 18, () -> send(OpticalAssemblyMenu.NEXT_MODIFIER));
        addButton = button("放入", 12, 198, 42, 18, () -> send(OpticalAssemblyMenu.ADD_SELECTED));
        clearButton = button("清空", 58, 198, 42, 18, () -> send(OpticalAssemblyMenu.CLEAR));
        compileButton = button("编译构件", 300, 198, 84, 18, () -> send(OpticalAssemblyMenu.COMPILE));
        refresh();
    }

    private void refresh() {
        OpticalAssemblyPanel fresh = OpticalAssemblyPanel.latest(menu.containerId);
        if (fresh != null) panel = fresh;
        if (panel == null) {
            for (Button button : new Button[]{blankPrev, blankNext, modifierPrev, modifierNext,
                    addButton, clearButton, compileButton}) button.active = false;
            return;
        }
        blankPrev.active = true;
        blankNext.active = true;
        modifierPrev.active = true;
        modifierNext.active = true;
        addButton.active = true;
        clearButton.active = panel.placements().size() > 0;
        compileButton.active = panel.valid();
    }

    @Override
    protected void containerTick() {
        refresh();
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

    private static int palette(int index) {
        int[] colors = {0xff3b7d87, 0xff8a6a3d, 0xff5b648f, 0xff7b4d77, 0xff3f7651, 0xff8b4e4e, 0xff4d6f8a};
        return colors[Math.floorMod(index, colors.length)];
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
        OpticalAssemblyPanel current = panel;
        text(g, "光学装配台", 12, 8, WHITE, 100);
        text(g, "创造模式 · 装配结果以编译快照为准", 112, 8, DIM, 220);
        if (current == null) {
            text(g, "等待服务端同步…", 14, 72, DIM, 300);
            return;
        }
        text(g, "粗胚 " + (current.blankIndex() + 1) + "/" + current.blankCount() + ": "
                + OpticalAssemblyText.blankName(current.blankId()), 36, 29, WHITE, 150);
        text(g, "小原件 " + (current.modifierIndex() + 1) + "/" + current.modifierCount() + ": "
                + OpticalAssemblyText.modifierName(current.modifierId()), 36, 49, WHITE, 150);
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
            OpticalModifier modifier = industry.optics.assembly.OpticalAssemblies.modifier(entry.modifierId());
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
        text(g, "点击格子放置/取下 · ◀▶ 切换粗胚与小原件 · 编译后获得组合构件物品",
                12, 216, BRASS, 376);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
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
        return super.mouseClicked(mouseX, mouseY, button);
    }
}
