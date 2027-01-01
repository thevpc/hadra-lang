package net.hl.lsp.api;

import java.util.Objects;

/** Range of the symbol that would be renamed and the text to pre-fill the rename box with. */
public record PrepareRename(Range range, String placeholder) {

    public PrepareRename {
        Objects.requireNonNull(range, "range");
        Objects.requireNonNull(placeholder, "placeholder");
    }
}
