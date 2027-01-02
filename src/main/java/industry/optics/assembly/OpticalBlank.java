package industry.optics.assembly;

import industry.optics.Facing;
import industry.optics.OpticalCapability;
import industry.optics.OpticalPart;
import industry.optics.Spectrum;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 机械加工得到的粗胚：声明构件种类、槽位网格、固定边缘接口和空闲边缘插槽。
 * 边缘插槽不占内部格子，但数量有限；小原件只能在兼容的空闲插槽上提供新接口。
 */
public record OpticalBlank(String id, OpticalPart.Kind kind, int gridWidth, int gridHeight,
                           double baseCoefficient, Spectrum baseResponse, Spectrum baseEmission,
                           double baseHeatCapacity, int baseSamplePeriod,
                           OpticalCapability baseCapability, double baseBeamRadius,
                           List<EdgeSocket> edgeSockets, List<InterfacePort> basePorts) {
    public static final int MAX_GRID = 16;
    public static final int MAX_EDGE_SOCKETS = 64;

    public OpticalBlank {
        Objects.requireNonNull(kind);
        if (id == null || id.isBlank()) throw new IllegalArgumentException("粗胚需要非空 id");
        if (gridWidth < 1 || gridHeight < 1 || gridWidth > MAX_GRID || gridHeight > MAX_GRID) {
            throw new IllegalArgumentException("粗胚槽位网格须在 1.." + MAX_GRID + " 之间");
        }
        if (!Double.isFinite(baseCoefficient) || baseCoefficient < 0) {
            throw new IllegalArgumentException("粗胚系数必须是非负有限数");
        }
        if (!Double.isFinite(baseHeatCapacity) || baseHeatCapacity < 0) {
            throw new IllegalArgumentException("粗胚热容必须是非负有限数");
        }
        if (baseSamplePeriod < 0) throw new IllegalArgumentException("粗胚采样周期不能为负");
        if (!Double.isFinite(baseBeamRadius) || baseBeamRadius < 0) {
            throw new IllegalArgumentException("粗胚光束半宽必须是非负有限数");
        }
        Objects.requireNonNull(baseResponse, "baseResponse");
        Objects.requireNonNull(baseEmission, "baseEmission");
        Objects.requireNonNull(edgeSockets, "edgeSockets");
        Objects.requireNonNull(basePorts, "basePorts");
        edgeSockets = List.copyOf(edgeSockets);
        basePorts = List.copyOf(basePorts);
        if (edgeSockets.size() > MAX_EDGE_SOCKETS || basePorts.size() > MAX_EDGE_SOCKETS) {
            throw new IllegalArgumentException("粗胚边缘插槽/固定接口数量超过上限 " + MAX_EDGE_SOCKETS);
        }
        Set<String> socketIds = new HashSet<>();
        Set<String> socketPositions = new HashSet<>();
        for (EdgeSocket socket : edgeSockets) {
            if (!socketIds.add(socket.id())) throw new IllegalArgumentException("粗胚边缘插槽 id 重复: " + socket.id());
            if (!socketPositions.add(socket.side() + ":" + socket.offset())) {
                throw new IllegalArgumentException("粗胚边缘插槽坐标重复: " + socket.side() + ":" + socket.offset());
            }
            int limit = switch (socket.side()) {
                case NORTH, SOUTH -> gridWidth;
                case EAST, WEST -> gridHeight;
            };
            if (socket.offset() >= limit) {
                throw new IllegalArgumentException("粗胚边缘插槽 " + socket.id() + " 超出边缘长度");
            }
        }
        Set<String> roles = new HashSet<>();
        Set<String> occupied = new HashSet<>();
        for (InterfacePort port : basePorts) {
            if (!roles.add(port.role())) throw new IllegalArgumentException("粗胚固定接口 role 重复: " + port.role());
            EdgeSocket socket = edgeSockets.stream()
                    .filter(candidate -> candidate.id().equals(port.socketId()))
                    .findFirst().orElse(null);
            if (socket == null) throw new IllegalArgumentException("粗胚固定接口引用了不存在的插槽: " + port.socketId());
            if (!occupied.add(socket.id())) throw new IllegalArgumentException("粗胚多个固定接口占用同一插槽: " + socket.id());
            if (!socket.accepts(port.domain(), port.grade())) {
                throw new IllegalArgumentException("粗胚固定接口 " + port.role() + " 与插槽 " + socket.id() + " 不兼容");
            }
            if (socket.side() != port.side() || socket.offset() != port.offset()) {
                throw new IllegalArgumentException("粗胚固定接口 " + port.role() + " 的插槽位置不一致");
            }
        }
    }

    public OpticalBlank(String id, OpticalPart.Kind kind, int gridWidth, int gridHeight,
                        double baseCoefficient, Spectrum baseResponse, Spectrum baseEmission,
                        double baseHeatCapacity, int baseSamplePeriod,
                        OpticalCapability baseCapability, double baseBeamRadius) {
        this(id, kind, gridWidth, gridHeight, baseCoefficient, baseResponse, baseEmission,
                baseHeatCapacity, baseSamplePeriod, baseCapability, baseBeamRadius, List.of(), List.of());
    }

    /** 以指定世界朝向把粗胚实例化为未加装小原件的基体。 */
    public OpticalPart basePart(Facing face, Facing turn) {
        return new OpticalPart(kind, face, turn, baseCoefficient, baseResponse, baseEmission,
                baseHeatCapacity, baseSamplePeriod, baseCapability, baseBeamRadius);
    }
}
