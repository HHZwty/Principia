package industry.foundation;

import java.util.Objects;
import java.util.Set;

/** Host-supplied dependency data for one dimension. No world or solver references. */
public record MachineLayout(Set<Member> members, Set<Link> links) {
    public MachineLayout {
        members = Set.copyOf(members);
        links = Set.copyOf(links);
    }

    /** A solver participant and its required positions, including pending structural edits. */
    public record Member(String id, Set<Pos> positions) {
        public Member {
            positions = Set.copyOf(positions);
            if (id.isBlank() || positions.isEmpty()) throw new IllegalArgumentException("Empty member");
        }
    }

    /** STRONG is symmetric; the other links are directed from provider to consumer. */
    public enum Kind { STRONG, BUFFER, OBSERVE }

    public record Link(String from, String to, Kind kind) {
        public Link {
            Objects.requireNonNull(kind);
            if (from.isBlank() || to.isBlank() || from.equals(to))
                throw new IllegalArgumentException("Invalid link endpoints");
        }
    }
}
