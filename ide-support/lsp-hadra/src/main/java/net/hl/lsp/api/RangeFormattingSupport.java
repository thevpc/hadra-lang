package net.hl.lsp.api;

import java.util.List;

public interface RangeFormattingSupport {

    /** Formatting edits that touch only the lines of {@code range}. */
    List<TextEdit> formatRange(TextDocument document, Range range, FormattingOptions options);
}
