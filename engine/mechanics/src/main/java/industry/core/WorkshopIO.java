package industry.core;

import industry.foundation.Axis;
import industry.foundation.Pos;

import java.io.*;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.CRC32;
import static industry.core.ProductCatalog.*;

/** M1 文件格式。只持久化可复原数据，不反序列化 Java 对象或缓存。 */
final class WorkshopIO {
    private static final int MAGIC = 0x50524350;
    private static final int VERSION = 2;
    private WorkshopIO() {}

    static byte[] encode(Workshop world) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (Writer out = new Writer(bytes)) {
            out.writeInt(MAGIC);
            out.writeInt(VERSION);
            world.writeTo(out);
            CRC32 checksum = new CRC32();
            bytes.writeTo(new java.util.zip.CheckedOutputStream(OutputStream.nullOutputStream(), checksum));
            out.writeInt((int)checksum.getValue());
        }
        return bytes.toByteArray();
    }

    static Workshop decode(byte[] data) throws IOException {
        if (data.length < 12) throw new EOFException("Incomplete workshop");
        CRC32 checksum = new CRC32();
        checksum.update(data,0,data.length-4);
        try (Reader in = new Reader(data)) {
            if (in.readInt()!=MAGIC || !in.readVersion()) throw new IOException("Unknown workshop format");
            if (java.nio.ByteBuffer.wrap(data,data.length-4,4).getInt()!=(int)checksum.getValue())
                throw new IOException("Workshop checksum mismatch");
            Workshop world = Workshop.readFrom(in);
            if (in.available()!=4) throw new IOException("Unexpected trailing data");
            return world;
        } catch (IllegalArgumentException | IllegalStateException bad) {
            throw new IOException("Invalid workshop data",bad);
        }
    }

    static final class Writer extends DataOutputStream {
        Writer(OutputStream out) { super(out); }
        void pos(Pos p) throws IOException { writeInt(p.x()); writeInt(p.y()); writeInt(p.z()); }
        void lane(Lane l) throws IOException { pos(l.pos()); writeUTF(l.axis().name()); }
        void piece(Workpiece p) throws IOException {
            writeUTF(p.material().name()); writeDouble(p.width()); writeDouble(p.thickness());
            writeDouble(p.length()); writeDouble(p.temperatureC()); writeBoolean(p.remnant());
        }
        void part(Part p) throws IOException {
            writeUTF(p.kind().name()); writeUTF(p.axis().name()); writeDouble(p.inertia());
            // Keep the v1 layout: the integer slot is specific to the part kind.
            writeDouble(p.drag()); writeInt(p.kind()==Kind.PULLEY ? p.beltLinks() : p.teeth()); writeDouble(p.radius());
            writeDouble(p.targetSpeed()); writeDouble(p.maxTorque());
            if (p.kind()==Kind.CVT) {
                Cvt box=p.cvt();
                writeBoolean(box.positiveOutput()); writeDouble(box.ratio());
                writeDouble(box.target()); writeBoolean(box.locked());
            }
        }
        void catalog(ProductCatalog c) throws IOException {
            writeInt(c.rules().size());
            for (Spec rule : c.rules()) {
                writeUTF(rule.itemId()); writeUTF(rule.material().name());
                writeInt(rule.limits().size());
                for (var entry : new TreeMap<>(rule.limits()).entrySet()) {
                    Range range = entry.getValue();
                    writeUTF(entry.getKey().name()); writeDouble(range.min());
                    writeDouble(range.max()); writeBoolean(range.includeMax());
                }
            }
            writeInt(c.standards().size());
            for (var entry : new TreeMap<>(c.standards()).entrySet()) {
                Standard unit = entry.getValue();
                writeUTF(entry.getKey()); writeUTF(unit.material().name()); writeLong(unit.unitMg());
                writeDouble(unit.widthM()); writeDouble(unit.thicknessM());
            }
        }
        void station(Station.Snapshot s) throws IOException {
            writeDouble(s.settingM());
            // The alpha.15 state already implies one span. A waiting head alone
            // implies none, so a waiting chain also needs an explicit count.
            if (s.spans()>1 || s.spans()==1 && s.state()==Workshop.State.STRIP_WAIT) {
                writeUTF("STRIP_CHAIN"); writeInt(s.spans());
            }
            writeUTF(s.state().name());
            if (s.piece()!=null) {
                piece(s.piece()); writeInt(s.direction()); writeDouble(s.distance());
            }
        }
    }

    static final class Reader extends DataInputStream {
        private int version;
        Reader(byte[] data) { super(new ByteArrayInputStream(data)); }
        boolean readVersion() throws IOException {
            version=readInt();
            return version==1 || version==VERSION;
        }
        int count() throws IOException {
            int n = readInt();
            if (n<0 || n>available()) throw new IOException("Invalid collection length");
            return n;
        }
        Pos pos() throws IOException { return new Pos(readInt(),readInt(),readInt()); }
        Lane lane() throws IOException { return new Lane(pos(),Axis.valueOf(readUTF())); }
        Workpiece.Material material() throws IOException { return Workpiece.Material.valueOf(readUTF()); }
        Workpiece piece() throws IOException {
            return new Workpiece(material(),readDouble(),readDouble(),readDouble(),readDouble(),version>=2 && readBoolean());
        }
        Part part() throws IOException {
            Kind kind=Kind.valueOf(readUTF());
            Axis axis=Axis.valueOf(readUTF());
            double inertia=readDouble(), drag=readDouble();
            int config=readInt();
            return new Part(kind,axis,inertia,drag,kind==Kind.PULLEY ? 0 : config,
                    readDouble(),readDouble(),readDouble(),kind==Kind.PULLEY ? config : 0,
                    kind==Kind.CVT ? new Cvt(readBoolean(),readDouble(),readDouble(),readBoolean()) : null);
        }
        ProductCatalog catalog() throws IOException {
            var rules = new ArrayList<Spec>();
            for (int i=count(); i>0; i--) {
                String id = readUTF();
                var mat = material();
                var limits = new EnumMap<Property,Range>(Property.class);
                for (int j=count(); j>0; j--) {
                    Property key = Property.valueOf(readUTF());
                    if (limits.put(key,new Range(readDouble(),readDouble(),readBoolean()))!=null)
                        throw new IOException("Duplicate limit");
                }
                rules.add(new Spec(id,mat,limits));
            }
            Map<String,Standard> units = new TreeMap<>();
            for (int i=count(); i>0; i--) {
                if (units.put(readUTF(),new Standard(material(),readLong(),readDouble(),readDouble()))!=null)
                    throw new IOException("Duplicate standard");
            }
            return new ProductCatalog(rules,units);
        }
        Station.Snapshot station() throws IOException {
            double gap = readDouble();
            String key=readUTF();
            boolean chain=key.equals("STRIP_CHAIN");
            int links=chain ? count() : 0;
            var state=Workshop.State.valueOf(chain ? readUTF() : key);
            boolean engaged=switch (state) {
                case DUAL, PILEUP, TENSION, STRIP_STOPPED -> true;
                default -> false;
            };
            if (chain && (links==0 || !engaged && state!=Workshop.State.STRIP_WAIT))
                throw new IOException("Invalid strip state");
            if (!chain && engaged) links=1;
            return state == Workshop.State.EMPTY ? new Station.Snapshot(gap,state,null,0,0,0)
                    : new Station.Snapshot(gap,state,piece(),readInt(),readDouble(),links);
        }
    }
}
