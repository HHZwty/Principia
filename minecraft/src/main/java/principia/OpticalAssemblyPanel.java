package principia;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** 服务端发给装配台玩家的状态与编译预览。 */
record OpticalAssemblyPanel(int containerId, int blankIndex, int modifierIndex, int blankCount,
                            int modifierCount, String blankId, String modifierId,
                            List<String> modifierIds,
                            int gridWidth, int gridHeight, List<Entry> placements,
                            List<SocketView> sockets, List<String> lines, String message, boolean valid)
        implements CustomPacketPayload {
    record Entry(String modifierId, int x, int y) {}

    /** 边缘插槽的客户端绘制状态；side 使用 EdgeSide 序号，state 为 base/bound/free。 */
    record SocketView(String id, int side, int offset, int grade, String accepts, String state,
                      boolean highlight) {}

    private static final Type<OpticalAssemblyPanel> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Principia.ID, "optical_assembly_panel"));
    private static final int MAX_ENTRIES = 256;
    private static final int MAX_MODIFIER_IDS = 256;
    private static final int MAX_SOCKETS = 64;
    private static final int MAX_LINES = 96;

    static final StreamCodec<FriendlyByteBuf, OpticalAssemblyPanel> CODEC = StreamCodec.of((buf, panel) -> {
        buf.writeVarInt(panel.containerId);
        buf.writeVarInt(panel.blankIndex);
        buf.writeVarInt(panel.modifierIndex);
        buf.writeVarInt(panel.blankCount);
        buf.writeVarInt(panel.modifierCount);
        buf.writeUtf(panel.blankId, 128);
        buf.writeUtf(panel.modifierId, 128);
        buf.writeVarInt(panel.modifierIds.size());
        for (String id : panel.modifierIds) buf.writeUtf(id, 128);
        buf.writeVarInt(panel.gridWidth);
        buf.writeVarInt(panel.gridHeight);
        buf.writeVarInt(panel.placements.size());
        for (Entry entry : panel.placements) {
            buf.writeUtf(entry.modifierId(), 128);
            buf.writeVarInt(entry.x());
            buf.writeVarInt(entry.y());
        }
        buf.writeVarInt(panel.sockets.size());
        for (SocketView socket : panel.sockets) {
            buf.writeUtf(socket.id(), 64);
            buf.writeVarInt(socket.side());
            buf.writeVarInt(socket.offset());
            buf.writeVarInt(socket.grade());
            buf.writeUtf(socket.accepts(), 128);
            buf.writeUtf(socket.state(), 16);
            buf.writeBoolean(socket.highlight());
        }
        buf.writeVarInt(panel.lines.size());
        for (String line : panel.lines) buf.writeUtf(line, 512);
        buf.writeUtf(panel.message, 512);
        buf.writeBoolean(panel.valid);
    }, buf -> {
        int container = buf.readVarInt();
        int blankIndex = buf.readVarInt();
        int modifierIndex = buf.readVarInt();
        int blankCount = buf.readVarInt();
        int modifierCount = buf.readVarInt();
        String blankId = buf.readUtf(128);
        String modifierId = buf.readUtf(128);
        int idCount = buf.readVarInt();
        if (idCount < 0 || idCount > MAX_MODIFIER_IDS) throw new IllegalArgumentException("assembly modifier ids");
        List<String> modifierIds = new ArrayList<>(idCount);
        for (int i = 0; i < idCount; i++) modifierIds.add(buf.readUtf(128));
        int width = buf.readVarInt();
        int height = buf.readVarInt();
        int entryCount = buf.readVarInt();
        if (entryCount < 0 || entryCount > MAX_ENTRIES) throw new IllegalArgumentException("assembly entries");
        List<Entry> entries = new ArrayList<>(entryCount);
        for (int i = 0; i < entryCount; i++) {
            entries.add(new Entry(buf.readUtf(128), buf.readVarInt(), buf.readVarInt()));
        }
        int socketCount = buf.readVarInt();
        if (socketCount < 0 || socketCount > MAX_SOCKETS) throw new IllegalArgumentException("assembly sockets");
        List<SocketView> sockets = new ArrayList<>(socketCount);
        for (int i = 0; i < socketCount; i++) {
            sockets.add(new SocketView(buf.readUtf(64), buf.readVarInt(), buf.readVarInt(),
                    buf.readVarInt(), buf.readUtf(128), buf.readUtf(16), buf.readBoolean()));
        }
        int lineCount = buf.readVarInt();
        if (lineCount < 0 || lineCount > MAX_LINES) throw new IllegalArgumentException("assembly lines");
        List<String> lines = new ArrayList<>(lineCount);
        for (int i = 0; i < lineCount; i++) lines.add(buf.readUtf(512));
        String message = buf.readUtf(512);
        boolean valid = buf.readBoolean();
        return new OpticalAssemblyPanel(container, blankIndex, modifierIndex, blankCount, modifierCount,
                blankId, modifierId, List.copyOf(modifierIds), width, height, List.copyOf(entries),
                List.copyOf(sockets), List.copyOf(lines), message, valid);
    });

    private static volatile OpticalAssemblyPanel latest;

    static OpticalAssemblyPanel latest(int containerId) {
        OpticalAssemblyPanel panel = latest;
        return panel != null && panel.containerId == containerId ? panel : null;
    }

    static void clear(int containerId) {
        OpticalAssemblyPanel panel = latest;
        if (panel != null && panel.containerId == containerId) latest = null;
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(TYPE, CODEC, (panel, ctx) -> latest = panel);
    }

    @Override
    public Type<OpticalAssemblyPanel> type() {
        return TYPE;
    }
}
