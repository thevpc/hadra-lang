package net.hl.lsp.api;

import java.util.List;

public interface WorkspaceSymbolSupport {

    /** @param anchors open documents, used to find the projects to search */
    List<WorkspaceSymbolInfo> workspaceSymbols(String query, List<TextDocument> anchors);
}
