package industry.runtime;

import industry.foundation.Channel;
import industry.foundation.MachineLayout;
import industry.foundation.MachineLayout.Kind;
import industry.foundation.MachineLayout.Link;
import industry.foundation.MachineLayout.Member;
import industry.foundation.SignalFrame;
import industry.foundation.SimulationStep;

import java.io.IOException;
import java.util.*;
import java.util.function.Predicate;

/** Single writer, one instance per dimension. Replace at a committed layout boundary only. */
public final class MachineRuntime {
    public record Chunk(int x, int z) implements Comparable<Chunk> {
        @Override public int compareTo(Chunk other) {
            int dx = Integer.compare(x, other.x);
            return dx != 0 ? dx : Integer.compare(z, other.z);
        }
    }

    public record Group(List<String> ids, List<Chunk> chunks) {
        public Group {
            ids = List.copyOf(ids);
            chunks = List.copyOf(chunks);
        }
    }

    public enum State { RUNNING, MISSING_CHUNKS, STRUCTURE_CHANGED, FAILED }
    public record Status(State state, long tick, List<Chunk> missing, String detail) {
        public Status { missing = List.copyOf(missing); }
    }

    /** Only newly committed frames are visible outside a machine. Never reuse a paused sample. */
    public record Report(Map<String, Status> status, Map<Link, SignalFrame> observations,
                         Set<Link> enabledTransfers) {
        public Report {
            status = Map.copyOf(status);
            observations = Map.copyOf(observations);
            enabledTransfers = Set.copyOf(enabledTransfers);
        }
    }

    /** Linear graph walk in stable root order. Chunk sharing alone is never a connection. */
    public static List<Group> groups(MachineLayout layout) {
        var members = new TreeMap<String, Member>();
        var edges = new HashMap<String, List<String>>();
        for (Member member : layout.members()) {
            if (members.put(member.id(), member) != null)
                throw new IllegalArgumentException("Duplicate member: " + member.id());
            edges.put(member.id(), new ArrayList<>());
        }
        for (Link link : layout.links()) {
            if (!members.containsKey(link.from()) || !members.containsKey(link.to()))
                throw new IllegalArgumentException("Unknown endpoint: " + link);
            if (link.kind() == Kind.STRONG) {
                edges.get(link.from()).add(link.to());
                edges.get(link.to()).add(link.from());
            }
        }
        var result = new ArrayList<Group>();
        var visited = new HashSet<String>();
        for (String root : members.keySet()) {
            if (!visited.add(root)) continue;
            var ids = new ArrayList<String>();
            var chunks = new TreeSet<Chunk>();
            ids.add(root);
            for (int i = 0; i < ids.size(); i++) {
                String id = ids.get(i);
                for (var p : members.get(id).positions()) chunks.add(new Chunk(p.x() >> 4, p.z() >> 4));
                for (String next : edges.get(id)) if (visited.add(next)) ids.add(next);
            }
            Collections.sort(ids);
            result.add(new Group(ids, List.copyOf(chunks)));
        }
        return List.copyOf(result);
    }

    private final List<Group> groups;
    private final List<Chunk> chunks;
    private final Set<Link> links;
    private final Map<String, SimulationScheduler> owners = new HashMap<>();
    private final Set<Group> verified = new HashSet<>();
    private boolean advancing;

    /** Require exactly one atomic scheduler per strong component; never splice unrelated clocks. */
    public MachineRuntime(MachineLayout layout, Collection<SimulationScheduler> schedulers) {
        groups = groups(layout);
        links = layout.links();
        chunks = groups.stream().flatMap(g -> g.chunks().stream()).distinct().sorted().toList();
        for (var scheduler : schedulers)
            for (String id : scheduler.checkpoint().ids())
                if (owners.put(id, scheduler) != null) throw new IllegalArgumentException("Duplicate owner: " + id);
        if (owners.size() != layout.members().size()) throw new IllegalArgumentException("Wrong owner count");
        for (Group group : groups) {
            var scheduler = owners.get(group.ids().get(0));
            if (scheduler == null || !scheduler.checkpoint().ids().equals(Set.copyOf(group.ids())))
                throw new IllegalArgumentException("Wrong atomic group: " + group.ids());
        }
    }

    /** Call on structural edits or unload/reload events occurring entirely between two ticks. */
    public void invalidate(String member) {
        if (advancing) throw new IllegalStateException("Edit during machine tick");
        if (!owners.containsKey(member)) throw new IllegalArgumentException("Unknown member: " + member);
        verified.removeIf(group -> group.ids().contains(member));
    }

    /** Both probes must be read-only. Sample every chunk once before any input hook runs. */
    public Report tick(Predicate<Chunk> loaded, Predicate<Group> validate) {
        if (advancing) throw new IllegalStateException("Recursive machine tick");
        advancing = true;
        try {
            var absent = new HashSet<Chunk>();
            try {
                for (Chunk chunk : chunks) if (!loaded.test(chunk)) absent.add(chunk);
            } catch (RuntimeException failure) {
                verified.clear();
                throw failure;
            }
            var status = new TreeMap<String, Status>();
            var ready = new ArrayList<Group>();
            for (Group group : groups) {
                var scheduler = owners.get(group.ids().get(0));
                long tick = scheduler.frame().tick();
                var missing = group.chunks().stream().filter(absent::contains).toList();
                Status outcome;
                if (!missing.isEmpty()) {
                    verified.remove(group);
                    outcome = new Status(State.MISSING_CHUNKS, tick, missing, "");
                } else {
                    try {
                        if (verified.contains(group) || validate.test(group)) {
                            verified.add(group);
                            ready.add(group);
                            continue;
                        }
                        outcome = new Status(State.STRUCTURE_CHANGED, tick, List.of(), "");
                    } catch (RuntimeException failure) {
                        outcome = new Status(State.FAILED, tick, List.of(), failure.toString());
                    }
                }
                for (String id : group.ids()) status.put(id, outcome);
            }
            for (Group group : ready) {
                var scheduler = owners.get(group.ids().get(0));
                long tick = scheduler.frame().tick();
                Status outcome;
                try {
                    var frame = scheduler.advance(new SimulationStep(tick));
                    outcome = new Status(State.RUNNING, frame.tick(), List.of(), "");
                } catch (IOException | RuntimeException failure) {
                    verified.remove(group);
                    outcome = new Status(State.FAILED, tick, List.of(), failure.toString());
                }
                for (String id : group.ids()) status.put(id, outcome);
            }
            var observations = new HashMap<Link, SignalFrame>();
            var transfers = new HashSet<Link>();
            for (Link link : links) {
                if (status.get(link.from()).state() != State.RUNNING || status.get(link.to()).state() != State.RUNNING)
                    continue;
                if (link.kind() == Kind.BUFFER) transfers.add(link);
                if (link.kind() == Kind.OBSERVE) {
                    var frame = owners.get(link.from()).frame();
                    var samples = new HashMap<Channel, Double>();
                    frame.values().forEach((channel, value) -> {
                        if (channel.owner().equals(link.from())) samples.put(channel, value);
                    });
                    observations.put(link, new SignalFrame(frame.tick(), samples));
                }
            }
            return new Report(status, observations, transfers);
        } finally {
            advancing = false;
        }
    }
}
