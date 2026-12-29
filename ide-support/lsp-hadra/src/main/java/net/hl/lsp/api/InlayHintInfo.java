package net.hl.lsp.api;

/** @param kind "parameter" (label {@code name:} before an argument) or "type" (label {@code : Type} after a name) */
public record InlayHintInfo(Position position, String label, String kind) {
}
