package industry.optics.assembly;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** 构件组装的构造记录：只用于展示、蓝图分享、升级/重编译与存档迁移，不参与光路求解。 */
public record OpticalConstruction(String blankId, List<PlacedModule> modules,
                                  int gridWidth, int gridHeight,
                                  List<PortBinding> bindings) {
    public record PlacedModule(String modifierId, int x, int y) {
        public PlacedModule {
            if (modifierId == null || modifierId.isBlank()) throw new IllegalArgumentException("小原件 id 不可为空");
            if (x < 0 || y < 0) throw new IllegalArgumentException("小原件槽位坐标不可为负");
        }
    }

    /** 一个最终接口绑定到哪个边缘插槽，以及它来自粗胚还是哪个小原件。 */
    public record PortBinding(String role, String socketId, String source) {
        public PortBinding {
            if (role == null || role.isBlank()) throw new IllegalArgumentException("接口 role 不可为空");
            if (socketId == null || socketId.isBlank()) throw new IllegalArgumentException("插槽 id 不可为空");
            if (source == null || source.isBlank()) throw new IllegalArgumentException("接口来源不可为空");
        }
    }

    public static final int MAX_MODULES = 256;

    public OpticalConstruction {
        if (blankId == null || blankId.isBlank()) throw new IllegalArgumentException("粗胚 id 不可为空");
        Objects.requireNonNull(modules, "modules");
        modules = List.copyOf(modules);
        if (gridWidth < 1 || gridHeight < 1 || gridWidth > OpticalBlank.MAX_GRID
                || gridHeight > OpticalBlank.MAX_GRID) {
            throw new IllegalArgumentException("槽位网格须在 1.." + OpticalBlank.MAX_GRID + " 之间");
        }
        if (modules.size() > MAX_MODULES) throw new IllegalArgumentException("构造记录小原件数量过多");
        Set<Long> positions = new HashSet<>();
        for (PlacedModule module : modules) {
            if (module.x() >= gridWidth || module.y() >= gridHeight) {
                throw new IllegalArgumentException("构造记录中小原件超出槽位网格");
            }
            long key = ((long) module.x() << 32) | (module.y() & 0xffffffffL);
            if (!positions.add(key)) throw new IllegalArgumentException("构造记录中小原件位置重复");
        }
        Objects.requireNonNull(bindings, "bindings");
        bindings = List.copyOf(bindings);
        Set<String> roles = new HashSet<>();
        Set<String> sockets = new HashSet<>();
        for (PortBinding binding : bindings) {
            if (!roles.add(binding.role())) throw new IllegalArgumentException("构造记录的接口 role 重复");
            if (!sockets.add(binding.socketId())) throw new IllegalArgumentException("构造记录的插槽绑定重复");
        }
    }

    public OpticalConstruction(String blankId, List<PlacedModule> modules, int gridWidth, int gridHeight) {
        this(blankId, modules, gridWidth, gridHeight, List.of());
    }
}
