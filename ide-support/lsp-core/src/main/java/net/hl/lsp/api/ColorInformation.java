package net.hl.lsp.api;

import java.util.Objects;

/**
 * A color literal found in a text document.
 */
public record ColorInformation(Range range, ColorValue color) {

    public ColorInformation {
        Objects.requireNonNull(range, "range");
        Objects.requireNonNull(color, "color");
    }
}
