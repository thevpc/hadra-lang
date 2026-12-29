package net.hl.lsp.api;

import java.util.List;

public interface FoldingSupport {
    List<FoldingRangeInfo> foldingRanges(TextDocument document);
}
