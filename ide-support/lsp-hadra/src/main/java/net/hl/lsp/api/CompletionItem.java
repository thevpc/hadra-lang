package net.hl.lsp.api;

import java.util.Objects;

public record CompletionItem(String label, String detail, String insertText, CompletionItemKind kind,
                             String documentation, TextEdit textEdit) {

    public CompletionItem {
        Objects.requireNonNull(label, "label");
    }

    public CompletionItem(String label, String detail, String insertText, CompletionItemKind kind,
                          String documentation) {
        this(label, detail, insertText, kind, documentation, null);
    }

    public static CompletionItem of(String label, CompletionItemKind kind) {
        return new CompletionItem(label, null, label, kind, null);
    }
}
