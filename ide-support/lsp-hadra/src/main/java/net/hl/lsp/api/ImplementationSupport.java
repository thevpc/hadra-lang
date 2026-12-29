package net.hl.lsp.api;

import java.util.List;

public interface ImplementationSupport {

    /** Subtypes of a type, or the methods overriding/implementing a method. */
    List<Location> implementations(TextDocument document, Position position);

    /** Declaration of the type of a variable, field, parameter or method result. */
    List<Location> typeDefinitions(TextDocument document, Position position);
}
