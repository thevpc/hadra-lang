package net.hl.compiler.parser;

/**
 * Layer L3 of a syntax pack (HL-SYNTAX-PACKS-DESIGN.md §2): a Java class that reads a form itself. A jar offers it through
 * {@link net.thevpc.nuts.ext.NServiceLoader} ({@code META-INF/services/net.hl.compiler.parser.HSyntaxHook}); a project enables it with
 * {@code @use syntax "<pack()>";}. It runs on the raw text, before the dialect rewrite, like the declarative forms.
 */
public interface HSyntaxHook {
    /** the pack name `@use syntax "name"` activates */
    String pack();

    /** the word that starts the form this hook reads (the hook is asked at every such word) */
    String trigger();

    /**
     * @param text  the whole source text
     * @param start offset of the trigger word
     * @return the part of the text the form covers and what it becomes, or null when the form is not here
     */
    Result expand(String text, int start);

    final class Result {
        public final int end;
        public final String replacement;

        public Result(int end, String replacement) {
            this.end = end;
            this.replacement = replacement;
        }
    }
}
