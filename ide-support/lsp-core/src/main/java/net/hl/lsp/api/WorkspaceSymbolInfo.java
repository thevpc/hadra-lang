package net.hl.lsp.api;

import java.util.Objects;

/** A symbol of the whole project (workspace/symbol). */
public record WorkspaceSymbolInfo(String name, SymbolKind kind, String containerName, Location location) {

    public WorkspaceSymbolInfo {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(location, "location");
    }
}
