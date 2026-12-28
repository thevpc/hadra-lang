package net.hl.lsp.api;

import java.util.List;

public interface ReferenceSupport {
    List<Location> references(TextDocument document, Position position, boolean includeDeclaration);
}
