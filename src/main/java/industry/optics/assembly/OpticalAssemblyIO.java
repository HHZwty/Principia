package industry.optics.assembly;

import industry.optics.Facing;
import industry.optics.OpticalCapability;
import industry.optics.OpticalPart;
import industry.optics.Spectrum;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * 已编译构件的二进制快照：保存构造记录（含接口绑定）和编译结果本身（含边缘接口与转换描述），
 * 读取时不需要重新查目录或重算。格式版本 2 读取时兼容 v1 旧快照（无边缘接口）。
 */
public final class OpticalAssemblyIO {
    public static final int FORMAT_VERSION = 2;
    private static final int MAX_MODULES = 256;
    private static final int MAX_MODULATIONS = 64;
    private static final int MAX_PORTS = 64;
    private static final int MAX_TRANSFERS = 64;
    private static final int MAX_ID_LENGTH = 128;

    private OpticalAssemblyIO() {
    }

    public static byte[] encode(CompiledOpticalPart compiled) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeInt(FORMAT_VERSION);
            out.writeInt(compiled.compilerVersion());
            OpticalPart part = compiled.part();
            out.writeInt(part.kind().ordinal());
            writeFacing(out, part.face());
            writeFacing(out, part.turn());
            out.writeDouble(part.coefficient());
            writeSpectrum(out, part.response());
            writeSpectrum(out, part.emission());
            out.writeDouble(part.heatCapacityJPerK());
            out.writeInt(part.samplePeriodTicks());
            out.writeBoolean(part.capability() != null);
            if (part.capability() != null) {
                writeString(out, part.capability().name());
                out.writeDouble(part.capability().requiredPowerW());
                out.writeDouble(part.capability().requiredDoseJ());
            }
            out.writeDouble(part.beamRadiusM());
            out.writeInt(compiled.modulations().size());
            for (ResponseModulation modulation : compiled.modulations()) {
                writeSpectrum(out, modulation.amplitude());
                out.writeInt(modulation.periodTicks());
                out.writeInt(modulation.phaseTicks());
            }
            OpticalConstruction construction = compiled.construction();
            writeString(out, construction.blankId());
            out.writeInt(construction.gridWidth());
            out.writeInt(construction.gridHeight());
            out.writeInt(construction.modules().size());
            for (OpticalConstruction.PlacedModule module : construction.modules()) {
                writeString(out, module.modifierId());
                out.writeInt(module.x());
                out.writeInt(module.y());
            }
            out.writeInt(compiled.interfaces().size());
            for (InterfacePort port : compiled.interfaces()) {
                writeString(out, port.role());
                out.writeInt(port.domain().ordinal());
                out.writeInt(port.direction().ordinal());
                out.writeInt(port.grade());
                writeString(out, port.socketId());
                out.writeInt(port.side().ordinal());
                out.writeInt(port.offset());
            }
            out.writeInt(compiled.transfers().size());
            for (InterfaceTransfer transfer : compiled.transfers()) {
                writeString(out, transfer.id());
                writeString(out, transfer.kind());
                out.writeInt(transfer.inputRoles().size());
                for (String role : transfer.inputRoles()) writeString(out, role);
                out.writeInt(transfer.outputRoles().size());
                for (String role : transfer.outputRoles()) writeString(out, role);
                out.writeBoolean(transfer.energyRole() != null);
                if (transfer.energyRole() != null) writeString(out, transfer.energyRole());
                out.writeDouble(transfer.efficiency());
                writeString(out, transfer.function());
            }
            out.writeInt(construction.bindings().size());
            for (OpticalConstruction.PortBinding binding : construction.bindings()) {
                writeString(out, binding.role());
                writeString(out, binding.socketId());
                writeString(out, binding.source());
            }
        }
        return bytes.toByteArray();
    }

    public static CompiledOpticalPart decode(byte[] data) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(data))) {
            int format = in.readInt();
            if (format != 1 && format != FORMAT_VERSION) {
                throw new IOException("不支持的构件快照版本: " + format);
            }
            int compilerVersion = in.readInt();
            int kindOrdinal = in.readInt();
            OpticalPart.Kind[] kinds = OpticalPart.Kind.values();
            if (kindOrdinal < 0 || kindOrdinal >= kinds.length) throw new IOException("构件种类无效");
            Facing face = readFacing(in);
            Facing turn = readFacing(in);
            double coefficient = in.readDouble();
            Spectrum response = readSpectrum(in);
            Spectrum emission = readSpectrum(in);
            double heat = in.readDouble();
            int period = in.readInt();
            OpticalCapability capability = null;
            if (in.readBoolean()) {
                String name = readString(in);
                capability = new OpticalCapability(name, in.readDouble(), in.readDouble());
            }
            double beamRadius = in.readDouble();
            int modulationCount = in.readInt();
            if (modulationCount < 0 || modulationCount > MAX_MODULATIONS) {
                throw new IOException("调制数量无效");
            }
            List<ResponseModulation> modulations = new ArrayList<>(modulationCount);
            for (int i = 0; i < modulationCount; i++) {
                modulations.add(new ResponseModulation(readSpectrum(in), in.readInt(), in.readInt()));
            }
            String blankId = readString(in);
            int gridWidth = in.readInt();
            int gridHeight = in.readInt();
            int moduleCount = in.readInt();
            if (moduleCount < 0 || moduleCount > MAX_MODULES) throw new IOException("小原件数量无效");
            List<OpticalConstruction.PlacedModule> modules = new ArrayList<>(moduleCount);
            for (int i = 0; i < moduleCount; i++) {
                modules.add(new OpticalConstruction.PlacedModule(readString(in), in.readInt(), in.readInt()));
            }
            List<InterfacePort> interfaces = new ArrayList<>();
            List<InterfaceTransfer> transfers = new ArrayList<>();
            List<OpticalConstruction.PortBinding> bindings = new ArrayList<>();
            if (format == FORMAT_VERSION) {
                int interfaceCount = in.readInt();
                if (interfaceCount < 0 || interfaceCount > MAX_PORTS) throw new IOException("接口数量无效");
                for (int i = 0; i < interfaceCount; i++) {
                    String role = readString(in);
                    InterfaceDomain domain = enumValue(InterfaceDomain.values(), in.readInt(), "接口域");
                    InterfaceDirection direction = enumValue(InterfaceDirection.values(), in.readInt(), "接口方向");
                    int grade = in.readInt();
                    String socketId = readString(in);
                    EdgeSide side = enumValue(EdgeSide.values(), in.readInt(), "边缘");
                    int offset = in.readInt();
                    interfaces.add(new InterfacePort(role, domain, direction, grade, socketId, side, offset));
                }
                int transferCount = in.readInt();
                if (transferCount < 0 || transferCount > MAX_TRANSFERS) throw new IOException("转换数量无效");
                for (int i = 0; i < transferCount; i++) {
                    String id = readString(in);
                    String kind = readString(in);
                    int inputCount = readCount(in, MAX_PORTS);
                    List<String> inputs = new ArrayList<>(inputCount);
                    for (int j = 0; j < inputCount; j++) inputs.add(readString(in));
                    int outputCount = readCount(in, MAX_PORTS);
                    List<String> outputs = new ArrayList<>(outputCount);
                    for (int j = 0; j < outputCount; j++) outputs.add(readString(in));
                    String energyRole = in.readBoolean() ? readString(in) : null;
                    double efficiency = in.readDouble();
                    String function = readString(in);
                    transfers.add(new InterfaceTransfer(id, kind, inputs, outputs, energyRole, efficiency, function));
                }
                int bindingCount = in.readInt();
                if (bindingCount < 0 || bindingCount > MAX_PORTS) throw new IOException("接口绑定数量无效");
                for (int i = 0; i < bindingCount; i++) {
                    bindings.add(new OpticalConstruction.PortBinding(readString(in), readString(in), readString(in)));
                }
            }
            if (in.available() != 0) throw new IOException("构件快照有多余数据");
            OpticalPart part = new OpticalPart(kinds[kindOrdinal], face, turn, coefficient, response,
                    emission, heat, period, capability, beamRadius);
            OpticalConstruction construction = new OpticalConstruction(blankId, modules,
                    gridWidth, gridHeight, bindings);
            return new CompiledOpticalPart(part, modulations, interfaces, transfers, construction, compilerVersion);
        } catch (IllegalArgumentException invalid) {
            throw new IOException("构件快照数据无效", invalid);
        }
    }

    private static int readCount(DataInputStream in, int max) throws IOException {
        int count = in.readInt();
        if (count < 0 || count > max) throw new IOException("快照列表数量无效");
        return count;
    }

    private static <T> T enumValue(T[] values, int ordinal, String label) throws IOException {
        if (ordinal < 0 || ordinal >= values.length) throw new IOException(label + "无效");
        return values[ordinal];
    }

    private static void writeFacing(DataOutputStream out, Facing facing) throws IOException {
        out.writeInt(facing == null ? -1 : facing.ordinal());
    }

    private static Facing readFacing(DataInputStream in) throws IOException {
        int ordinal = in.readInt();
        if (ordinal == -1) return null;
        Facing[] values = Facing.values();
        if (ordinal < 0 || ordinal >= values.length) throw new IOException("朝向无效");
        return values[ordinal];
    }

    private static void writeSpectrum(DataOutputStream out, Spectrum spectrum) throws IOException {
        for (int band = 0; band < Spectrum.BANDS; band++) out.writeDouble(spectrum.band(band));
    }

    private static Spectrum readSpectrum(DataInputStream in) throws IOException {
        return new Spectrum(in.readDouble(), in.readDouble(), in.readDouble(), in.readDouble());
    }

    private static void writeString(DataOutputStream out, String value) throws IOException {
        if (value.length() > MAX_ID_LENGTH) throw new IOException("标识过长");
        out.writeUTF(value);
    }

    private static String readString(DataInputStream in) throws IOException {
        String value = in.readUTF();
        if (value.length() > MAX_ID_LENGTH) throw new IOException("标识过长");
        return value;
    }
}
