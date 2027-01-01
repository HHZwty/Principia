package principia;

import industry.optics.assembly.CompiledOpticalPart;
import industry.optics.assembly.OpticalAssemblyIO;
import industry.optics.assembly.OpticalConstruction;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** 编译构件的存档/物品数据：同时携带构造记录和 OpticalAssemblyIO 快照。 */
final class OpticalCompiledData {
    private static final String CONSTRUCTION = "construction";
    private static final String SNAPSHOT = "snapshot";

    record Stored(OpticalConstruction construction, CompiledOpticalPart compiled) {}

    private OpticalCompiledData() {
    }

    static void write(CompoundTag target, OpticalConstruction construction, CompiledOpticalPart compiled)
            throws IOException {
        if (construction != null) target.put(CONSTRUCTION, constructionTag(construction));
        if (compiled != null) target.putByteArray(SNAPSHOT, OpticalAssemblyIO.encode(compiled));
    }

    static CompoundTag constructionTag(OpticalConstruction construction) {
        CompoundTag tag = new CompoundTag();
        tag.putString("blank", construction.blankId());
        tag.putInt("width", construction.gridWidth());
        tag.putInt("height", construction.gridHeight());
        ListTag modules = new ListTag();
        for (OpticalConstruction.PlacedModule module : construction.modules()) {
            CompoundTag entry = new CompoundTag();
            entry.putString("id", module.modifierId());
            entry.putInt("x", module.x());
            entry.putInt("y", module.y());
            modules.add(entry);
        }
        tag.put("modules", modules);
        ListTag bindings = new ListTag();
        for (OpticalConstruction.PortBinding binding : construction.bindings()) {
            CompoundTag entry = new CompoundTag();
            entry.putString("role", binding.role());
            entry.putString("socket", binding.socketId());
            entry.putString("source", binding.source());
            bindings.add(entry);
        }
        tag.put("bindings", bindings);
        return tag;
    }

    static OpticalConstruction readConstruction(CompoundTag source) throws IOException {
        if (!source.contains(CONSTRUCTION, Tag.TAG_COMPOUND)) return null;
        CompoundTag tag = source.getCompound(CONSTRUCTION);
        try {
            List<OpticalConstruction.PlacedModule> modules = new ArrayList<>();
            ListTag list = tag.getList("modules", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag entry = list.getCompound(i);
                modules.add(new OpticalConstruction.PlacedModule(entry.getString("id"),
                        entry.getInt("x"), entry.getInt("y")));
            }
            List<OpticalConstruction.PortBinding> bindings = new ArrayList<>();
            ListTag bindingList = tag.getList("bindings", Tag.TAG_COMPOUND);
            for (int i = 0; i < bindingList.size(); i++) {
                CompoundTag entry = bindingList.getCompound(i);
                bindings.add(new OpticalConstruction.PortBinding(entry.getString("role"),
                        entry.getString("socket"), entry.getString("source")));
            }
            return new OpticalConstruction(tag.getString("blank"), modules,
                    tag.getInt("width"), tag.getInt("height"), bindings);
        } catch (IllegalArgumentException invalid) {
            throw new IOException("构件构造记录无效", invalid);
        }
    }

    static CompiledOpticalPart readCompiled(CompoundTag source) throws IOException {
        if (!source.contains(SNAPSHOT, Tag.TAG_BYTE_ARRAY)) return null;
        return OpticalAssemblyIO.decode(source.getByteArray(SNAPSHOT));
    }

    static Stored readTag(CompoundTag source) throws IOException {
        OpticalConstruction construction = null;
        CompiledOpticalPart compiled = null;
        try {
            construction = readConstruction(source);
        } catch (IOException ignored) {
            // 损坏的构造记录不应丢掉仍然有效的旧编译结果。
        }
        try {
            compiled = readCompiled(source);
        } catch (IOException ignored) {
            // 损坏的快照仍可按构造重新编译；若构造也缺失则返回 null。
        }
        if (construction == null && compiled == null) return null;
        return new Stored(construction, compiled);
    }

    static void writeItem(ItemStack stack, OpticalConstruction construction, CompiledOpticalPart compiled)
            throws IOException {
        CompoundTag payload = new CompoundTag();
        write(payload, construction, compiled);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            tag.remove(CONSTRUCTION);
            tag.remove(SNAPSHOT);
            tag.merge(payload);
        });
    }

    static Stored readItem(ItemStack stack) {
        if (stack.isEmpty()) return null;
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        try {
            return readTag(tag);
        } catch (IOException invalid) {
            return null;
        }
    }
}
