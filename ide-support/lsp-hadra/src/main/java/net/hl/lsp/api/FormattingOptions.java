package net.hl.lsp.api;

public record FormattingOptions(int tabSize, boolean insertSpaces) {

    public static FormattingOptions defaults() {
        return new FormattingOptions(4, true);
    }
}
