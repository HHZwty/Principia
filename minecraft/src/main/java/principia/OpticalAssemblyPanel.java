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
                            int gridWidth, int gridHeight, List<Entry> placements,
                            List<String> lines, String message, boolean valid)
        implements CustomPacketPayload {
    record Entry(String modifierId, int x, int y) {}

    private static final Type<OpticalAssemblyPanel> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Principia.ID, "optical_assembly_panel"));
    private static final int MAX_ENTRIES = 256;
    private static final int MAX_LINES = 64;

    static final StreamCodec<FriendlyByteBuf, OpticalAssemblyPanel> CODEC = StreamCodec.of((buf, panel) -> {
        buf.writeVarInt(panel.containerId);
        buf.writeVarInt(panel.blankIndex);
        buf.writeVarInt(panel.modifierIndex);
        buf.writeVarInt(panel.blankCount);
        buf.writeVarInt(panel.modifierCount);
        buf.writeUtf(panel.blankId, 128);
        buf.writeUtf(panel.modifierId, 128);
        buf.writeVarInt(panel.gridWidth);
        buf.writeVarInt(panel.gridHeight);
        buf.writeVarInt(panel.placements.size());
        for (Entry entry : panel.placements) {
            buf.writeUtf(entry.modifierId(), 128);
            buf.writeVarInt(entry.x());
            buf.writeVarInt(entry.y());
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
        int width = buf.readVarInt();
        int height = buf.readVarInt();
        int entryCount = buf.readVarInt();
        if (entryCount < 0 || entryCount > MAX_ENTRIES) throw new IllegalArgumentException("assembly entries");
        List<Entry> entries = new ArrayList<>(entryCount);
        for (int i = 0; i < entryCount; i++) {
            entries.add(new Entry(buf.readUtf(128), buf.readVarInt(), buf.readVarInt()));
        }
        int lineCount = buf.readVarInt();
        if (lineCount < 0 || lineCount > MAX_LINES) throw new IllegalArgumentException("assembly lines");
        List<String> lines = new ArrayList<>(lineCount);
        for (int i = 0; i < lineCount; i++) lines.add(buf.readUtf(512));
        String message = buf.readUtf(512);
        boolean valid = buf.readBoolean();
        return new OpticalAssemblyPanel(container, blankIndex, modifierIndex, blankCount, modifierCount,
                blankId, modifierId, width, height, List.copyOf(entries), List.copyOf(lines), message, valid);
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
