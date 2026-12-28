package net.hl.lsp.api;

import java.util.List;

/**
 * Semantic token type and modifier names shared by plugins and the host.
 */
public final class SemanticTokenLegend {

    public static final List<String> TOKEN_TYPES = List.of(
            "namespace", "type", "class", "enum", "interface", "struct", "typeParameter",
            "parameter", "variable", "property", "enumMember", "event", "function", "method",
            "macro", "keyword", "modifier", "comment", "string", "number", "regexp", "operator",
            "decorator", "annotation", "separator", "boolean", "null", "heading", "link",
            "emphasis", "strong", "markup", "tag", "attribute"
    );

    public static final List<String> TOKEN_MODIFIERS = List.of(
            "declaration", "definition", "readonly", "static", "deprecated", "abstract",
            "async", "modification", "documentation", "defaultLibrary"
    );

    private SemanticTokenLegend() {
    }
}
