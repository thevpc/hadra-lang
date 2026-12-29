package net.hl.lsp.api;

/** A method or function in a call hierarchy. */
public record CallItem(String name, SymbolKind kind, String detail, String uri, Range range, Range selectionRange) {
}
