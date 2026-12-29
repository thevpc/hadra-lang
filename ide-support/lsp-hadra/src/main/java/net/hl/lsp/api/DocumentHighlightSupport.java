package net.hl.lsp.api;

import java.util.List;

public interface DocumentHighlightSupport {

    /** Ranges of the occurrences, in this document, of the symbol under the position. */
    List<Range> documentHighlights(TextDocument document, Position position);
}
