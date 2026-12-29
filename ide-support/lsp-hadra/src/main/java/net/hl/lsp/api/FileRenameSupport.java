package net.hl.lsp.api;

import java.util.List;
import java.util.Map;

public interface FileRenameSupport {

    /**
     * Edits to apply before files are renamed or moved (old uri to new uri); edits refer to the old uris.
     * @param anchors documents open in the editor
     */
    WorkspaceEdit willRenameFiles(Map<String, String> renames, List<TextDocument> anchors);
}
