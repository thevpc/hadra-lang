package net.hl.lsp.api;

/**
 * Zero-based line and character position. Character counts UTF-16 code units,
 * matching the Language Server Protocol.
 */
public record Position(int line, int character) implements Comparable<Position> {

    public Position {
        if (line < 0) {
            throw new IllegalArgumentException("line must be >= 0");
        }
        if (character < 0) {
            throw new IllegalArgumentException("character must be >= 0");
        }
    }

    public static Position of(int line, int character) {
        return new Position(line, character);
    }

    @Override
    public int compareTo(Position other) {
        int c = Integer.compare(line, other.line);
        return c != 0 ? c : Integer.compare(character, other.character);
    }
}
