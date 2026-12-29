package net.hl.lsp.api;

import java.util.Objects;

/** A quick fix or source action. {@code kind} is an LSP code action kind such as {@code quickfix}. */
public record CodeActionItem(String title, String kind, WorkspaceEdit edit, Diagnostic diagnostic) {

    public CodeActionItem {
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(edit, "edit");
    }
}
