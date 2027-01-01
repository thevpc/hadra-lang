package net.hl.lsp.api;

/** Lines startLine..endLine (0-based, inclusive) can be folded; kind is comment, imports or region. */
public record FoldingRangeInfo(int startLine, int endLine, String kind) {
}
