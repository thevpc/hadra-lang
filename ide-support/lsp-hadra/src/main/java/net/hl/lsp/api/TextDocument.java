package net.hl.lsp.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Immutable document snapshot passed to language plugins.
 */
public final class TextDocument {

    private final String uri;
    private final String languageId;
    private final int version;
    private final String text;
    private final int[] lineStarts;

    public TextDocument(String uri, String languageId, int version, String text) {
        this.uri = Objects.requireNonNull(uri, "uri");
        this.languageId = languageId == null ? "" : languageId;
        this.version = version;
        this.text = text == null ? "" : text;
        this.lineStarts = computeLineStarts(this.text);
    }

    public static TextDocument of(String uri, String languageId, String text) {
        return new TextDocument(uri, languageId, 0, text);
    }

    private static int[] computeLineStarts(String text) {
        List<Integer> starts = new ArrayList<>();
        starts.add(0);
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                starts.add(i + 1);
            }
        }
        int[] result = new int[starts.size()];
        for (int i = 0; i < result.length; i++) {
            result[i] = starts.get(i);
        }
        return result;
    }

    public String uri() {
        return uri;
    }

    public String languageId() {
        return languageId;
    }

    public int version() {
        return version;
    }

    public String text() {
        return text;
    }

    public int length() {
        return text.length();
    }

    public int lineCount() {
        return lineStarts.length;
    }

    public int lineStartOffset(int line) {
        return lineStarts[clampLine(line)];
    }

    /**
     * End offset of the line, excluding the line terminator.
     */
    public int lineEndOffset(int line) {
        int index = clampLine(line);
        if (index + 1 < lineStarts.length) {
            int end = lineStarts[index + 1] - 1;
            if (end > lineStarts[index] && text.charAt(end - 1) == '\r') {
                return end - 1;
            }
            return end;
        }
        int end = text.length();
        if (end > lineStarts[index] && text.charAt(end - 1) == '\r') {
            return end - 1;
        }
        return end;
    }

    public String lineText(int line) {
        int start = lineStartOffset(line);
        int end = lineEndOffset(line);
        return text.substring(start, end);
    }

    public Position positionAt(int offset) {
        int clamped = Math.max(0, Math.min(offset, text.length()));
        int lo = 0;
        int hi = lineStarts.length - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (lineStarts[mid] <= clamped) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        return Position.of(lo, clamped - lineStarts[lo]);
    }

    public int offsetAt(Position position) {
        Objects.requireNonNull(position, "position");
        int line = position.line();
        if (line < 0) {
            return 0;
        }
        if (line >= lineStarts.length) {
            return text.length();
        }
        int lineStart = lineStarts[line];
        int lineEnd = lineEndOffset(line);
        int offset = lineStart + position.character();
        return Math.max(lineStart, Math.min(offset, lineEnd));
    }

    public Range range(int startOffset, int endOffset) {
        int s = Math.max(0, Math.min(startOffset, text.length()));
        int e = Math.max(s, Math.min(endOffset, text.length()));
        return new Range(positionAt(s), positionAt(e));
    }

    public Range lineRange(int line) {
        int index = clampLine(line);
        return new Range(Position.of(index, 0), positionAt(lineEndOffset(index)));
    }

    private int clampLine(int line) {
        if (line < 0) {
            return 0;
        }
        return Math.min(line, lineStarts.length - 1);
    }
}
