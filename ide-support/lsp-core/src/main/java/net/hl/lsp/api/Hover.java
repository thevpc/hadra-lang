package net.hl.lsp.api;

/**
 * Hover result with markdown contents and an optional highlight range.
 */
public record Hover(String contents, Range range) {

    public Hover(String contents) {
        this(contents, null);
    }
}
