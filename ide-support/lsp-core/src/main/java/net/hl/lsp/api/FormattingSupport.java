package net.hl.lsp.api;

import java.util.List;

public interface FormattingSupport {
    List<TextEdit> format(TextDocument document, FormattingOptions options);
}
