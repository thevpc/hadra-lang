package net.hl.lsp.api;

import java.util.List;

public interface DefinitionSupport {
    List<Location> definition(TextDocument document, Position position);
}
