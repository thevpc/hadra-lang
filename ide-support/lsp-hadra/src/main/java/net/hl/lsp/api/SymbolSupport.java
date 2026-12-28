package net.hl.lsp.api;

import java.util.List;

public interface SymbolSupport {
    List<DocumentSymbol> documentSymbols(TextDocument document);
}
