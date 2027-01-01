package net.hl.lsp.api;

import java.util.List;

public interface InlayHintSupport {
    List<InlayHintInfo> inlayHints(TextDocument document, Range range);
}
