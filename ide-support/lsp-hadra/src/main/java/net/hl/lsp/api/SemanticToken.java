package net.hl.lsp.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public record SemanticToken(Range range, String type, List<String> modifiers) {

    public SemanticToken {
        Objects.requireNonNull(range, "range");
        Objects.requireNonNull(type, "type");
        modifiers = modifiers == null || modifiers.isEmpty()
                ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(modifiers));
    }

    public SemanticToken(Range range, String type) {
        this(range, type, Collections.emptyList());
    }
}
