package net.hl.lsp.api;

/**
 * Zero-based range with an inclusive start and exclusive end.
 */
public record Range(Position start, Position end) {

    public Range {
        if (start == null || end == null) {
            throw new IllegalArgumentException("start and end are required");
        }
        if (end.compareTo(start) < 0) {
            throw new IllegalArgumentException("end must not precede start");
        }
    }

    public static Range of(Position start, Position end) {
        return new Range(start, end);
    }

    public static Range of(int startLine, int startCharacter, int endLine, int endCharacter) {
        return new Range(Position.of(startLine, startCharacter), Position.of(endLine, endCharacter));
    }

    public boolean contains(Position position) {
        return start.compareTo(position) <= 0 && position.compareTo(end) <= 0;
    }
}
