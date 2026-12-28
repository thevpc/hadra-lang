package net.hl.lsp.api;

public interface RenameSupport {
    WorkspaceEdit rename(TextDocument document, Position position, String newName);
}
