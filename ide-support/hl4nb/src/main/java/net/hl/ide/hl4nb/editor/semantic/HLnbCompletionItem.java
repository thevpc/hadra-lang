package net.hl.ide.hl4nb.editor.semantic;

/**
 * Toolkit-independent completion description produced by {@link HLnbCompletionEngine}.
 */
public final class HLnbCompletionItem {

    public enum Kind {
        CLASS, INTERFACE, METHOD, CONSTRUCTOR, FIELD, VARIABLE, PARAMETER, KEYWORD, MODULE, PACKAGE, OTHER
    }

    public final String name;
    public final String insertPrefix;
    public final String sortText;
    public final String lhs;
    public final String rhs;
    public final String description;
    public final Kind kind;
    public final int anchorOffset;

    public HLnbCompletionItem(String name, String insertPrefix, String sortText, String lhs,
            String rhs, String description, Kind kind, int anchorOffset) {
        this.name = name == null ? "" : name;
        this.insertPrefix = insertPrefix == null ? this.name : insertPrefix;
        this.sortText = sortText == null ? "09_other:" + this.name : sortText;
        this.lhs = lhs == null ? this.name : lhs;
        this.rhs = rhs == null ? "" : rhs;
        this.description = description == null ? "" : description;
        this.kind = kind == null ? Kind.OTHER : kind;
        this.anchorOffset = anchorOffset;
    }

    public String key() {
        return kind + "|" + insertPrefix + "|" + lhs;
    }
}
