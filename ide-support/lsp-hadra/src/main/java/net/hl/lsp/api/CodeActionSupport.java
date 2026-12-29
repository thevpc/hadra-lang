package net.hl.lsp.api;

import java.util.List;

public interface CodeActionSupport {

    /** @param diagnostics the diagnostics of the document that overlap the range */
    List<CodeActionItem> codeActions(TextDocument document, Range range, List<Diagnostic> diagnostics);
}
