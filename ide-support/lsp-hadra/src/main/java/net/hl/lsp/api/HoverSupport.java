package net.hl.lsp.api;

public interface HoverSupport {
    Hover hover(TextDocument document, Position position);
}
