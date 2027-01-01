package net.hl.lsp.api;

public interface RenameSupport {

    /**
     * @return the renamable range under the position, or null when nothing renamable is there.
     * @throws RenameException when the symbol is recognised but must not be renamed (library symbol...)
     */
    default PrepareRename prepareRename(TextDocument document, Position position) {
        return null;
    }

    /** @throws RenameException when the rename would be incorrect (name clash...) */
    WorkspaceEdit rename(TextDocument document, Position position, String newName);
}
