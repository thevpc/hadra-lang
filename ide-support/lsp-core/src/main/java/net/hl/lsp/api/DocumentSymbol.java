package net.hl.lsp.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public record DocumentSymbol(String name, String detail, SymbolKind kind, Range range, Range selectionRange,
                             List<DocumentSymbol> children) {

    public DocumentSymbol {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(range, "range");
        Objects.requireNonNull(selectionRange, "selectionRange");
        children = children == null || children.isEmpty()
                ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(children));
    }

    public DocumentSymbol(String name, String detail, SymbolKind kind, Range range, Range selectionRange) {
        this(name, detail, kind, range, selectionRange, Collections.emptyList());
    }
}
