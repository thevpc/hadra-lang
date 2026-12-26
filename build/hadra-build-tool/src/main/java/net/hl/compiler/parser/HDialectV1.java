package net.hl.compiler.parser;

import net.hl.compiler.module.HModuleBlock;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * First slice of Standard Dialect v1 (doc/spec/HL-GRAMMAR.md), read by rewriting the source text into the dialect the compiler
 * implements, before parsing. A file is v1 when it starts with a `def module` block or declares {@code @dialect prelude;} (HL-GRAMMAR §2.1, §2.3); any other text is untouched.
 *
 * <pre>
 * type class A(..) : B { }      =>  class A(..) : B { }          (also type interface, type enum)
 * fun this(Int x) -> this(x,0); =>  init(int x) { this(x,0); }    (a constructor; also with a block body)
 * var Int b = 4, c = 5;         =>  int b = 4, c = 5;            (var, then a type, then a name)
 * var Customer ana("c1");       =>  Customer ana("c1");
 * Int, Long, Bool, Double ...   =>  int, long, boolean, double   (Integer, Long, Boolean ... as a type argument)
 * String? name                  =>  String name                  (nullability is not checked yet)
 * </pre>
 *
 * Replacements keep the line structure (a keyword that goes away is replaced by blanks), so messages point at the right line.
 * Not read yet: {@code def op}, {@code def lexicon}, {@code @value}, {@code type alias}, {@code type enum +=}, patterns, roles and contracts.
 */
public final class HDialectV1 {
    private HDialectV1() {
    }

    private static final class Tok {
        final int start;
        final int end;
        final String text;
        final boolean word;

        Tok(int start, int end, String text, boolean word) {
            this.start = start;
            this.end = end;
            this.text = text;
            this.word = word;
        }
    }

    private static final Map<String, String> PRIMITIVE = new HashMap<>();
    private static final Map<String, String> BOXED = new HashMap<>();

    static {
        String[][] p = {{"Int", "int", "Integer"}, {"Long", "long", "Long"}, {"Bool", "boolean", "Boolean"}, {"Double", "double", "Double"},
            {"Float", "float", "Float"}, {"Char", "char", "Character"}, {"Byte", "byte", "Byte"}, {"Short", "short", "Short"},
            {"Void", "void", "Void"}};
        for (String[] a : p) {
            PRIMITIVE.put(a[0], a[1]);
            BOXED.put(a[0], a[2]);
        }
    }

    /**
     * A file is read as Standard Dialect v1 when it starts with a module block (`def module …`, HL-GRAMMAR §2.3) or declares
     * `@dialect prelude;` (§2.1). Any other file is the dialect the compiler implemented before.
     */
    public static boolean isV1(String text) {
        String t = HTemplateExpander.mask(text);
        int i = 0;
        while (i < t.length() && Character.isWhitespace(t.charAt(i))) {
            i++;
        }
        if (t.startsWith("def", i)) {
            int j = i + 3;
            while (j < t.length() && Character.isWhitespace(t.charAt(j))) {
                j++;
            }
            if (t.startsWith("module", j) && (j + 6 >= t.length() || !Character.isJavaIdentifierPart(t.charAt(j + 6)))) {
                return true;
            }
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("@dialect\\s+prelude\\s*;").matcher(t);
        return m.find();
    }

    /**
     * The text after the rewrite, with the maps between offsets of the rewritten text and offsets of the original (an editor shows the original).
     * Rebuilt after an edit of mine removed the first version of this class: {@code rewrittenToOriginal[i]} is the original offset of rewritten
     * offset {@code i}, {@code originalToRewritten[j]} the rewritten offset of original offset {@code j}; both are clamped.
     */
    public static final class MappedText {
        public final String text;
        private final int[] rewrittenToOriginal;
        private final int[] originalToRewritten;

        MappedText(String text, int[] rewrittenToOriginal, int[] originalToRewritten) {
            this.text = text;
            this.rewrittenToOriginal = rewrittenToOriginal;
            this.originalToRewritten = originalToRewritten;
        }

        public static MappedText identity(String text) {
            int n = text == null ? 0 : text.length();
            int[] m = new int[n + 1];
            for (int i = 0; i <= n; i++) {
                m[i] = i;
            }
            return new MappedText(text == null ? "" : text, m, m.clone());
        }

        public int toOriginal(int rewrittenOffset) {
            int i = Math.max(0, Math.min(rewrittenOffset, rewrittenToOriginal.length - 1));
            return rewrittenToOriginal[i];
        }

        public int toRewritten(int originalOffset) {
            int i = Math.max(0, Math.min(originalOffset, originalToRewritten.length - 1));
            return originalToRewritten[i];
        }
    }

    private static final java.util.Set<String> MODIFIERS = new java.util.HashSet<>(java.util.Arrays.asList(
            "public", "private", "protected", "static", "final", "abstract", "synchronized", "volatile", "transient", "native"));

    private static final String PKG_MARK = "/*v1pkg*/";
    private static final String MOD_MARK = "/*v1mod*/";

    /**
     * The files of a package each declare it (`package a.b;`), the backend knows one package header per project: the header written for the module block
     * is kept (else the first one) and the others are blanked. Applied to all the texts of a project, after each was rewritten.
     */
    public static List<String> unifyPackages(List<String> rewritten) {
        int keeper = -1;
        for (int i = 0; i < rewritten.size() && keeper < 0; i++) {
            if (rewritten.get(i).contains(MOD_MARK)) {
                keeper = i;
            }
        }
        for (int i = 0; i < rewritten.size() && keeper < 0; i++) {
            if (rewritten.get(i).contains(PKG_MARK)) {
                keeper = i;
            }
        }
        List<String> out = new ArrayList<>();
        for (int i = 0; i < rewritten.size(); i++) {
            String t = rewritten.get(i);
            if (i != keeper && (t.contains(PKG_MARK) || t.contains(MOD_MARK))) {
                t = blankHeader(t, PKG_MARK);
                t = blankHeader(t, MOD_MARK);
            }
            out.add(t);
        }
        return out;
    }

    private static String blankHeader(String t, String mark) {
        int m = t.indexOf(mark);
        if (m < 0) {
            return t;
        }
        int start = t.lastIndexOf("package ", m);
        if (start < 0) {
            return t.replace(mark, "");
        }
        StringBuilder sb = new StringBuilder(t.substring(0, start));
        for (int k = start; k < m + mark.length(); k++) {
            sb.append(t.charAt(k) == '\n' ? '\n' : ' ');
        }
        return sb.append(t.substring(m + mark.length())).toString();
    }

    public static String rewrite(String text) {
        return rewriteWithMap(text).text;
    }

    public static MappedText rewriteWithMap(String text) {
        return rewriteWithMap(text, false);
    }

    /**
     * {@code force}: the project is v1 (one of its files starts with a module block or declares `@dialect prelude;`), so this file is too, whatever
     * it starts with: the files of a module share a dialect.
     */
    public static MappedText rewriteWithMap(String text, boolean force) {
        if (!force && !isV1(text)) {
            return MappedText.identity(text);
        }
        List<Tok> toks = lex(text);
        List<String[]> headerEdits = new ArrayList<>();
        int headerEnd = moduleHeader(text, toks, headerEdits);
        char[] out = text.toCharArray();
        List<String[]> edits = new ArrayList<>(headerEdits);// start, end, replacement (as strings)
        int angle = 0;
        // `[@export] type alias Name = Type;` : the backend has no alias, so the declaration goes and every use of the name is the target type
        Map<String, String> aliases = new HashMap<>();
        List<int[]> aliasRanges = new ArrayList<>();
        for (int i = 0; i + 3 < toks.size(); i++) {
            Tok t = toks.get(i);
            if (t.start >= headerEnd && t.word && t.text.equals("type") && toks.get(i + 1).text.equals("alias")
                    && toks.get(i + 2).word && toks.get(i + 3).text.equals("=")) {
                int semi = i + 4;
                while (semi < toks.size() && !toks.get(semi).text.equals(";")) {
                    semi++;
                }
                if (semi >= toks.size() || semi == i + 4) {
                    continue;
                }
                int from = t.start;
                if (i >= 2 && toks.get(i - 1).text.equals("export") && toks.get(i - 2).text.equals("@")) {
                    from = toks.get(i - 2).start;
                }
                aliases.put(toks.get(i + 2).text, text.substring(toks.get(i + 4).start, toks.get(semi - 1).end));
                aliasRanges.add(new int[]{from, toks.get(semi).end});
                edit(edits, from, toks.get(semi).end, "");
                i = semi;
            }
        }
        valueClasses(toks, headerEnd, text, edits);
        for (int i = 0; i < toks.size(); i++) {
            Tok t = toks.get(i);
            Tok prev = i > 0 ? toks.get(i - 1) : null;
            Tok next = i + 1 < toks.size() ? toks.get(i + 1) : null;
            if (t.start < headerEnd && insideEdit(headerEdits, t.start)) {
                continue;// the module block and the package statement were rewritten as a whole
            }
            boolean inAlias = false;
            for (int[] r : aliasRanges) {
                inAlias |= t.start >= r[0] && t.start < r[1];
            }
            if (inAlias) {
                continue;
            }
            if (t.word && aliases.containsKey(t.text) && (prev == null || !prev.text.equals("."))) {
                edit(edits, t.start, t.end, aliases.get(t.text));
                continue;
            }
            if (t.text.equals("@") && next != null && next.text.equals("dialect")) {
                // `@dialect prelude;`
                int j = i;
                while (j < toks.size() && !toks.get(j).text.equals(";")) {
                    j++;
                }
                if (j < toks.size()) {
                    edit(edits, t.start, toks.get(j).end, "");
                    i = j;
                }
                continue;
            }
            // directives that carry no meaning for the compiler yet: `@use syntax "…";`, `@nullsafety on;`, `@locale("en");`, `@allow(…)` waivers
            // Java's modifiers exist only as annotations in v1 (`@static fun`, `@abstract type class`, `@(private final) var`): the backend reads them as words
            if (t.text.equals("@") && next != null && next.word && MODIFIERS.contains(next.text)
                    && !(i + 2 < toks.size() && toks.get(i + 2).text.equals("("))) {
                edit(edits, t.start, t.end, "");
                continue;
            }
            if (t.text.equals("@") && next != null && next.text.equals("override") && !(i + 2 < toks.size() && toks.get(i + 2).text.equals("("))) {
                edit(edits, t.start, next.end, "");// optional in v1: the backend does not check it
                i++;
                continue;
            }
            if (t.text.equals("@") && next != null && next.text.equals("(")) {
                int close = matching(toks, i + 1);
                boolean allModifiers = close > i + 2;
                for (int k = i + 2; k < close && allModifiers; k++) {
                    allModifiers = toks.get(k).word && MODIFIERS.contains(toks.get(k).text);
                }
                if (allModifiers) {
                    edit(edits, t.start, next.end, "");
                    edit(edits, toks.get(close).start, toks.get(close).end, "");
                    continue;
                }
            }
            if (t.text.equals("@") && next != null && next.word
                    && (next.text.equals("use") || next.text.equals("nullsafety") || next.text.equals("locale") || next.text.equals("allow"))) {
                int j = i + 2;
                if (next.text.equals("use") || next.text.equals("nullsafety")) {
                    while (j < toks.size() && !toks.get(j).text.equals(";")) {
                        j++;
                    }
                    if (j < toks.size()) {
                        edit(edits, t.start, toks.get(j).end, "");
                        i = j;
                        continue;
                    }
                } else if (j < toks.size() && toks.get(j).text.equals("(")) {
                    int close = matching(toks, j);
                    if (close > 0) {
                        int end = close;
                        if (next.text.equals("locale") && close + 1 < toks.size() && toks.get(close + 1).text.equals(";")) {
                            end = close + 1;
                        }
                        edit(edits, t.start, toks.get(end).end, "");
                        i = end;
                        continue;
                    }
                }
            }
            if (t.word && t.text.equals("type") && next != null && next.text.equals("enum") && (prev == null || !prev.text.equals("."))) {
                // `enum X` is only a statement-start sugar: after an annotation (`@open type enum`) the explicit form is needed
                edit(edits, t.start, t.end, "@enum class");
                edit(edits, next.start, next.end, "");
                i++;
                continue;
            }
            if (t.word && t.text.equals("type") && next != null && (next.text.equals("class") || next.text.equals("interface"))
                    && (prev == null || !prev.text.equals("."))) {
                edit(edits, t.start, t.end, "");
                continue;
            }
            if (t.word && t.text.equals("def") && next != null && next.text.equals("op")) {
                int resume = operator(toks, i, text, edits);
                if (resume > i) {
                    i = resume;
                    continue;
                }
            }
            if (t.word && t.text.equals("fun") && (prev == null || !prev.text.equals(".")) && next != null && !next.text.equals("this")) {
                int resume = extensionFunction(toks, i, text, edits);
                if (resume > i) {
                    i = resume;
                    continue;
                }
            }
            if (t.word && t.text.equals("fun") && next != null && next.text.equals("this")) {
                i = constructor(toks, i, edits);
                continue;
            }
            if (t.word && t.text.equals("var") && (prev == null || !prev.text.equals("."))) {
                int typeEnd = typeEnd(toks, i + 1);
                if (typeEnd > i + 1 && typeEnd < toks.size() && toks.get(typeEnd).word) {
                    Tok after = typeEnd + 1 < toks.size() ? toks.get(typeEnd + 1) : null;
                    if (after != null && (after.text.equals("=") || after.text.equals("(") || after.text.equals(";") || after.text.equals(","))) {
                        edit(edits, t.start, t.end, "");// `var T x ...` is `T x ...`
                        // `var T a = 1, b = 2;` declares two variables of the same type: each gets its own statement
                        String typeText = text.substring(toks.get(i + 1).start, toks.get(typeEnd - 1).end);
                        int depth = 0;
                        for (int k = typeEnd + 1; k < toks.size(); k++) {
                            String x = toks.get(k).text;
                            if (x.equals("(") || x.equals("[") || x.equals("{")) {
                                depth++;
                            } else if (x.equals(")") || x.equals("]") || x.equals("}")) {
                                depth--;
                            } else if (x.equals(";") && depth <= 0) {
                                break;
                            } else if (x.equals(",") && depth == 0 && k + 1 < toks.size() && toks.get(k + 1).word) {
                                edit(edits, toks.get(k).start, toks.get(k).end, "; " + typeText);
                            }
                        }
                    }
                }
                continue;
            }
            // angle brackets of a type argument list
            if (t.text.equals("<") && prev != null && prev.word && Character.isUpperCase(prev.text.charAt(0)) && prev.end == t.start) {
                angle++;
            } else if (t.text.equals(">") && angle > 0) {
                angle--;
            }
            if (t.word && PRIMITIVE.containsKey(t.text) && (prev == null || !prev.text.equals("."))) {
                // `Double.parseDouble(s)`, `Int.MAX_VALUE`: a type used as a qualifier is the class
                boolean qualifier = next != null && next.text.equals(".");
                edit(edits, t.start, t.end, angle > 0 || qualifier ? BOXED.get(t.text) : PRIMITIVE.get(t.text));
                continue;
            }
            if (t.text.equals("?") && prev != null && prev.end == t.start && (prev.word && Character.isUpperCase(prev.text.charAt(0))
                    || prev.text.equals(">") || prev.text.equals("]"))
                    && next != null && !next.text.equals(".") && !next.text.equals("?") && !next.text.equals(":")) {
                edit(edits, t.start, t.end, "");// `String? s`: nullability is not checked yet
            }
        }
        ternaries(toks, edits);
        return applyMapped(text, edits);
    }

    /**
     * The module block and the `package a.b;` statement become the single header the backend knows, `package a.b:artifact#version { import package g:a#v for scope; }`:
     * the Java package is the statement's (else the group), the artifact and version those of the block. Without a block, `package a.b;` is `package a.b:b;`.
     * Returns the offset up to which the main pass must not touch the text.
     */
    private static int moduleHeader(String text, List<Tok> toks, List<String[]> edits) {
        HModuleBlock block = HModuleBlock.parseHeader(text);
        // `package a.b;` (not `import package`)
        int pkgIndex = -1;
        int pkgEnd = -1;
        for (int i = 0; i < toks.size(); i++) {
            Tok t = toks.get(i);
            if (t.word && t.text.equals("package") && (i == 0 || !toks.get(i - 1).text.equals("import"))) {
                int j = i + 1;
                while (j < toks.size() && !toks.get(j).text.equals(";") && !toks.get(j).text.equals("{")) {
                    j++;
                }
                if (j < toks.size() && toks.get(j).text.equals(";")) {
                    pkgIndex = i;
                    pkgEnd = j;
                }
                break;
            }
        }
        String pkg = null;
        if (pkgIndex >= 0) {
            pkg = text.substring(toks.get(pkgIndex + 1).start, toks.get(pkgEnd).start).replaceAll("\\s+", "");
        }
        if (block == null || block.identity == null) {
            if (pkg != null) {
                String last = pkg.substring(pkg.lastIndexOf('.') + 1);
                edit(edits, toks.get(pkgIndex).start, toks.get(pkgEnd).end, "package " + pkg + ":" + last + ";" + PKG_MARK);
                return toks.get(pkgEnd).end;
            }
            return block == null ? 0 : block.end;
        }
        // a dependency whose version comes from the workspace's `versions` is not resolved by the single module the backend sees; with
        // -Dhl.skipDeps=true (offline builds, tests) none is imported
        List<HModuleBlock.Dep> imported = new ArrayList<>();
        if (!Boolean.getBoolean("hl.skipDeps")) {
            for (HModuleBlock.Dep d : block.deps) {
                if (d.coordinate.version != null) {
                    imported.add(d);
                }
            }
        }
        StringBuilder h = new StringBuilder("package ").append(pkg != null ? pkg : block.identity.group).append(":").append(block.identity.artifact);
        if (block.identity.version != null) {
            h.append("#").append(block.identity.version);
        }
        h.append(imported.isEmpty() ? ";" : " {");
        for (HModuleBlock.Dep d : imported) {
            h.append(" import package ").append(d.coordinate.group).append(":").append(d.coordinate.artifact).append("#").append(d.coordinate.version);
            if (d.optional || !d.scope.equals("compile")) {
                h.append(" for ");
                if (d.optional) {
                    h.append("optional ");
                }
                h.append(d.scope.equals("provided") || d.scope.equals("compile") ? "compile" : d.scope);
            }
            h.append(";");
        }
        if (!imported.isEmpty()) {
            h.append(" }");
        }
        h.append(MOD_MARK);
        edit(edits, block.start, block.end, h.toString());
        int end = block.end;
        if (pkgIndex >= 0) {
            edit(edits, toks.get(pkgIndex).start, toks.get(pkgEnd).end, "");
            end = Math.max(end, toks.get(pkgEnd).end);
        }
        return end;
    }

    /** a type written in the dialect, in the implemented one: Int => int, List<Int> => List<Integer>, String? => String */
    private static String typeText(String t) {
        StringBuilder out = new StringBuilder();
        int angle = 0;
        int i = 0;
        while (i < t.length()) {
            char c = t.charAt(i);
            if (Character.isJavaIdentifierStart(c)) {
                int j = i + 1;
                while (j < t.length() && Character.isJavaIdentifierPart(t.charAt(j))) {
                    j++;
                }
                String w = t.substring(i, j);
                boolean qualified = i > 0 && t.charAt(i - 1) == '.';
                out.append(!qualified && PRIMITIVE.containsKey(w) ? (angle > 0 ? BOXED.get(w) : PRIMITIVE.get(w)) : w);
                i = j;
            } else {
                if (c == '<') {
                    angle++;
                } else if (c == '>') {
                    angle--;
                }
                if (c != '?' || angle > 0 && i > 0 && t.charAt(i - 1) == ' ') {
                    out.append(c);
                }
                i++;
            }
        }
        return out.toString();
    }

    /**
     * `fun Bool String.isBlank() -> length() == 0;` (an extension function) => `fun boolean isBlank(String $this) -> length() == 0;` with `this` in the
     * body written `$this`: the receiver is the first parameter, which is how calls `s.isBlank()` find it; the compiler lets the unqualified members
     * of the body (`length()`) fall back to that parameter.
     */
    private static int extensionFunction(List<Tok> toks, int from, String text, List<String[]> edits) {
        int i = from + 1;
        int generics = -1;
        if (toks.get(i).text.equals("<")) {
            int depth = 0;
            int k = i;
            while (k < toks.size()) {
                if (toks.get(k).text.equals("<")) {
                    depth++;
                } else if (toks.get(k).text.equals(">")) {
                    depth--;
                    if (depth == 0) {
                        break;
                    }
                }
                k++;
            }
            if (k >= toks.size()) {
                return from;
            }
            generics = k;
            i = k + 1;
        }
        int firstEnd = typeEnd(toks, i);
        if (firstEnd == i) {
            return from;
        }
        int retStart = -1;
        int retEnd = -1;
        int recvStart;
        int recvEnd;
        int nameIndex;
        int open;
        if (firstEnd < toks.size() && toks.get(firstEnd).text.equals("(") && firstEnd - 2 > i && toks.get(firstEnd - 2).text.equals(".")
                && toks.get(firstEnd - 1).word && !toks.get(firstEnd - 1).text.equals("this")) {
            // `fun String.cap() -> …`: the receiver alone (the result type is inferred); the last dotted word is the name
            recvStart = i;
            recvEnd = firstEnd - 2;
            nameIndex = firstEnd - 1;
            open = firstEnd;
        } else {
            int secondEnd = typeEnd(toks, firstEnd);
            if (secondEnd == firstEnd || secondEnd >= toks.size() || !toks.get(secondEnd).text.equals("(") || secondEnd - 2 <= firstEnd
                    || !toks.get(secondEnd - 2).text.equals(".") || !toks.get(secondEnd - 1).word) {
                return from;
            }
            retStart = i;
            retEnd = firstEnd;
            recvStart = firstEnd;
            recvEnd = secondEnd - 2;
            nameIndex = secondEnd - 1;
            open = secondEnd;
        }
        Tok nameTok = toks.get(nameIndex);
        int close = matching(toks, open);
        if (close < 0) {
            return from;
        }
        String receiver = typeText(text.substring(toks.get(recvStart).start, toks.get(recvEnd - 1).end));
        // header: `fun <T> Ret name(Recv $this, …`
        StringBuilder head = new StringBuilder("fun ");
        if (generics > 0) {
            head.append(text, toks.get(from + 1).start, toks.get(generics).end).append(" ");
        }
        if (retStart >= 0) {
            head.append(typeText(text.substring(toks.get(retStart).start, toks.get(retEnd - 1).end))).append(" ");
        }
        head.append(nameTok.text).append("(").append(receiver).append(" $this").append(close > open + 1 ? ", " : "");
        edit(edits, toks.get(from).start, toks.get(open).end, head.toString());
        // the body: every `this` is the receiver
        int k = close + 1;
        int end = k;
        if (k < toks.size() && toks.get(k).text.equals("{")) {
            end = matchingBrace(toks, k);
        } else {
            int depth = 0;
            while (end < toks.size()) {
                String x = toks.get(end).text;
                if (x.equals("(") || x.equals("[") || x.equals("{")) {
                    depth++;
                } else if (x.equals(")") || x.equals("]") || x.equals("}")) {
                    depth--;
                } else if (x.equals(";") && depth <= 0) {
                    break;
                }
                end++;
            }
        }
        if (end < 0 || end >= toks.size()) {
            return from;
        }
        for (int b = k; b <= end; b++) {
            Tok bt = toks.get(b);
            if (bt.word && bt.text.equals("this") && (b == 0 || !toks.get(b - 1).text.equals("."))) {
                edit(edits, bt.start, bt.end, "$this");
            }
        }
        return from;// the body is rewritten by the same pass for types and operators: continue after the header only
    }

    /**
     * `X ? A : B` => `(if (X) A else B)`: the conditional expression of the dialect, written as the if-expression the compiler has. The condition
     * extends to the left to the nearest boundary at the same nesting (an opening bracket, `,`, `;`, `=`, `->`, `:`, `return`…), the else part to the right likewise;
     * a `?` with a blank before it is the operator (`T?` and `a?.b` are not), and the pieces are inserted at points so that nested conditionals compose.
     */
    private static void ternaries(List<Tok> toks, List<String[]> edits) {
        for (int q = 1; q < toks.size() - 1; q++) {
            Tok qt = toks.get(q);
            if (!qt.text.equals("?") || !isTernaryMark(toks, q)) {
                continue;
            }
            int colon = matchingColon(toks, q);
            if (colon < 0) {
                continue;
            }
            int condStart = q;
            int depth = 0;
            for (int k = q - 1; k >= 0; k--) {
                String x = toks.get(k).text;
                if (x.equals(")") || x.equals("]") || x.equals("}")) {
                    depth++;
                } else if (x.equals("(") || x.equals("[") || x.equals("{")) {
                    if (depth == 0) {
                        break;
                    }
                    depth--;
                } else if (depth == 0 && (x.equals(",") || x.equals(";") || x.equals(":") && !isDoubleColon(toks, k)
                        || x.equals("=") && !isComparisonPart(toks, k) || x.equals("return") || x.equals("throw") || x.equals("yield")
                        || x.equals(">") && k > 0 && toks.get(k - 1).text.equals("-") && toks.get(k - 1).end == toks.get(k).start
                        || x.equals("?") && isTernaryMark(toks, k))) {
                    break;
                }
                condStart = k;
            }
            int elseEnd = colon;
            depth = 0;
            int nestedInElse = 0;
            for (int k = colon + 1; k < toks.size(); k++) {
                String x = toks.get(k).text;
                if (x.equals("(") || x.equals("[") || x.equals("{")) {
                    depth++;
                } else if (x.equals(")") || x.equals("]") || x.equals("}")) {
                    if (depth == 0) {
                        break;
                    }
                    depth--;
                } else if (depth == 0 && x.equals("?") && isTernaryMark(toks, k)) {
                    nestedInElse++;
                } else if (depth == 0 && x.equals(":") && !isDoubleColon(toks, k)) {
                    if (nestedInElse == 0) {
                        break;
                    }
                    nestedInElse--;
                } else if (depth == 0 && (x.equals(",") || x.equals(";"))) {
                    break;
                }
                elseEnd = k;
            }
            if (condStart == q || elseEnd == colon) {
                continue;
            }
            edit(edits, toks.get(condStart).start, toks.get(condStart).start, "(if (");
            edit(edits, qt.start, qt.end, ") ");
            edit(edits, toks.get(colon).start, toks.get(colon).end, " else ");
            edit(edits, toks.get(elseEnd).end, toks.get(elseEnd).end, ")");
        }
    }

    private static boolean isTernaryMark(List<Tok> toks, int q) {
        Tok t = toks.get(q);
        Tok prev = q > 0 ? toks.get(q - 1) : null;
        Tok next = q + 1 < toks.size() ? toks.get(q + 1) : null;
        return t.text.equals("?") && prev != null && next != null && prev.end < t.start
                && !next.text.equals(".") && !next.text.equals("?") && !next.text.equals(":") && !prev.text.equals("?");
    }

    private static boolean isDoubleColon(List<Tok> toks, int k) {
        return k > 0 && toks.get(k - 1).text.equals(":") && toks.get(k - 1).end == toks.get(k).start
                || k + 1 < toks.size() && toks.get(k + 1).text.equals(":") && toks.get(k + 1).start == toks.get(k).end;
    }

    /** an `=` that is part of `==`, `<=`, `>=`, `!=` is not an assignment */
    private static boolean isComparisonPart(List<Tok> toks, int k) {
        String p = k > 0 && toks.get(k - 1).end == toks.get(k).start ? toks.get(k - 1).text : "";
        String n = k + 1 < toks.size() && toks.get(k + 1).start == toks.get(k).end ? toks.get(k + 1).text : "";
        return p.equals("=") || p.equals("<") || p.equals(">") || p.equals("!") || n.equals("=");
    }

    private static int matchingColon(List<Tok> toks, int q) {
        int nested = 0;
        int depth = 0;
        for (int k = q + 1; k < toks.size(); k++) {
            String x = toks.get(k).text;
            if (x.equals("(") || x.equals("[") || x.equals("{")) {
                depth++;
            } else if (x.equals(")") || x.equals("]") || x.equals("}")) {
                if (depth == 0) {
                    return -1;
                }
                depth--;
            } else if (depth == 0 && x.equals(";")) {
                return -1;
            } else if (depth == 0 && x.equals("?") && isTernaryMark(toks, k)) {
                nested++;
            } else if (depth == 0 && x.equals(":") && !isDoubleColon(toks, k)) {
                if (nested == 0) {
                    return k;
                }
                nested--;
            }
        }
        return -1;
    }

    private static final Map<String, String> OPERATOR_METHODS = new HashMap<>();

    static {
        String[][] m = {{"+", "plus"}, {"-", "minus"}, {"*", "mul"}, {"/", "div"}, {"%", "rem"}, {"<", "lt"}, {">", "gt"},
            {"<=", "le"}, {">=", "ge"}, {"^", "pow"}, {"&", "amp"}, {"|", "pipe"}};
        for (String[] a : m) {
            OPERATOR_METHODS.put(a[0], a[1]);
        }
    }

    /**
     * `def op Money (this + Money other) body` => `fun Money plus(Money other) body`: a binary operator whose left operand is the
     * receiver is the method of that operator's name (an unnamed operand is `value`); `def op Money (-this)` => `fun Money minus()`.
     * Other fixities (left operand of another type, postfix, around, mixfix) are not read yet and are left as they are.
     * Returns the index of the last token consumed, or {@code from} when the declaration is not of a shape handled here.
     */
    private static int operator(List<Tok> toks, int from, String text, List<String[]> edits) {
        int i = from + 2;
        int retEnd = typeEnd(toks, i);
        if (retEnd == i || retEnd >= toks.size() || !toks.get(retEnd).text.equals("(")) {
            return from;
        }
        int open = retEnd;
        int close = matching(toks, open);
        if (close < 0) {
            return from;
        }
        List<Tok> p = toks.subList(open + 1, close);
        String name = null;
        String paramType = null;
        String paramName = "value";
        if (p.size() == 2 && p.get(0).text.equals("-") && p.get(1).text.equals("this")) {
            name = "minus";
        } else if (p.size() >= 3 && p.get(0).text.equals("this")) {
            StringBuilder op = new StringBuilder();
            int k = 1;
            while (k < p.size() && !p.get(k).word) {
                op.append(p.get(k).text);
                k++;
            }
            name = OPERATOR_METHODS.get(op.toString());
            int typeStart = open + 1 + k;
            int typeStop = typeEnd(toks, typeStart);
            if (name == null || typeStop == typeStart || typeStop > close) {
                return from;
            }
            paramType = typeText(text.substring(toks.get(typeStart).start, toks.get(typeStop - 1).end));
            if (typeStop < close && toks.get(typeStop).word) {
                paramName = toks.get(typeStop).text;
            }
        } else if (p.size() >= 3 && !p.get(0).text.equals("this") && p.get(0).word && p.get(p.size() - 1).text.equals("this")) {
            // `(Int * this)`: the left operand is another type, so it is the right operand's `_reverse_` method: 3 * m is m._reverse_mul(3)
            int typeStart = open + 1;
            int typeStop = typeEnd(toks, typeStart);
            if (typeStop == typeStart || typeStop >= close) {
                return from;
            }
            int opAt = typeStop;
            if (toks.get(opAt).word) {
                paramName = toks.get(opAt).text;// a named left operand
                opAt++;
            }
            StringBuilder op = new StringBuilder();
            while (opAt < close - 1 && !toks.get(opAt).word) {
                op.append(toks.get(opAt).text);
                opAt++;
            }
            String base = OPERATOR_METHODS.get(op.toString());
            if (base == null || opAt != close - 1) {
                return from;
            }
            name = "_reverse_" + base;
            paramType = typeText(text.substring(toks.get(typeStart).start, toks.get(typeStop - 1).end));
        } else {
            return from;
        }
        Tok def = toks.get(from);
        String returnType = typeText(text.substring(toks.get(i).start, toks.get(retEnd - 1).end));
        edit(edits, def.start, toks.get(close).end, "fun " + returnType + " " + name + "(" + (paramType == null ? "" : paramType + " " + paramName) + ")");
        return close;
    }

    /** `fun this(params) -> this(args);` / `fun this(params) { … }` => `init(params) { this(args); }` / `init(params) { … }`; returns the index to resume at */
    private static int constructor(List<Tok> toks, int i, List<String[]> edits) {
        Tok fun = toks.get(i);
        Tok thisTok = toks.get(i + 1);
        edit(edits, fun.start, fun.end, "");
        edit(edits, thisTok.start, thisTok.end, "init");
        int open = i + 2;
        if (open >= toks.size() || !toks.get(open).text.equals("(")) {
            return i + 1;
        }
        int close = matching(toks, open);
        if (close < 0) {
            return i + 1;
        }
        if (close + 1 < toks.size() && toks.get(close + 1).text.equals("-") && close + 2 < toks.size() && toks.get(close + 2).text.equals(">")) {
            // arrow form: delegation to another constructor
            Tok arrow = toks.get(close + 1);
            Tok gt = toks.get(close + 2);
            edit(edits, arrow.start, gt.end, "{");
            int semi = close + 3;
            while (semi < toks.size() && !toks.get(semi).text.equals(";")) {
                semi++;
            }
            if (semi < toks.size()) {
                edit(edits, toks.get(semi).start, toks.get(semi).end, "; }");
                return semi;
            }
        }
        return close;
    }

    /** index just after a type starting at {@code from}: Name(.Name)*, optional <...>, optional ?, optional [] pairs; {@code from} when there is none */
    private static int typeEnd(List<Tok> toks, int from) {
        int i = from;
        if (i >= toks.size() || !toks.get(i).word) {
            return from;
        }
        i++;
        while (i + 1 < toks.size() && toks.get(i).text.equals(".") && toks.get(i + 1).word) {
            i += 2;
        }
        if (i < toks.size() && toks.get(i).text.equals("<")) {
            int depth = 0;
            while (i < toks.size()) {
                String x = toks.get(i).text;
                if (x.equals("<")) {
                    depth++;
                } else if (x.equals(">")) {
                    depth--;
                    if (depth == 0) {
                        i++;
                        break;
                    }
                } else if (x.equals(";") || x.equals("{") || x.equals("=")) {
                    return from;
                }
                i++;
            }
        }
        if (i < toks.size() && toks.get(i).text.equals("?")) {
            i++;
        }
        while (i + 1 < toks.size() && toks.get(i).text.equals("[") && (toks.get(i + 1).text.equals("]") || isDim(toks, i))) {
            int close = i;
            while (close < toks.size() && !toks.get(close).text.equals("]")) {
                close++;
            }
            if (close >= toks.size()) {
                return from;
            }
            i = close + 1;
        }
        return i;
    }

    private static boolean isDim(List<Tok> toks, int i) {
        return i + 2 < toks.size() && !toks.get(i + 1).text.equals("]");
    }

    private static int matchingBrace(List<Tok> toks, int open) {
        int depth = 0;
        for (int i = open; i < toks.size(); i++) {
            if (toks.get(i).text.equals("{")) {
                depth++;
            } else if (toks.get(i).text.equals("}")) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static int matching(List<Tok> toks, int open) {
        int depth = 0;
        for (int i = open; i < toks.size(); i++) {
            if (toks.get(i).text.equals("(")) {
                depth++;
            } else if (toks.get(i).text.equals(")")) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    /**
     * `@value type class N(T a, U b) {…}` has no identity: `==` compares fields (D7.15). The backend gets the generated `equals`/`hashCode`
     * over the constructor fields, inserted at the start of the body.
     */
    private static void valueClasses(List<Tok> toks, int headerEnd, String text, List<String[]> edits) {
        for (int i = 0; i + 3 < toks.size(); i++) {
            Tok t = toks.get(i);
            if (t.start < headerEnd || !t.text.equals("@") || !toks.get(i + 1).text.equals("value")
                    || (i + 2 < toks.size() && toks.get(i + 2).text.equals("("))) {
                continue;
            }
            int c = i + 2;
            while (c < toks.size() && !toks.get(c).text.equals("class") && !toks.get(c).text.equals("{") && !toks.get(c).text.equals(";")) {
                c++;
            }
            if (c + 2 >= toks.size() || !toks.get(c).text.equals("class") || !toks.get(c + 1).word || !toks.get(c + 2).text.equals("(")) {
                continue;
            }
            String name = toks.get(c + 1).text;
            int close = matching(toks, c + 2);
            if (close < 0) {
                continue;
            }
            List<String> fields = new ArrayList<>();
            int angle = 0;
            String last = null;
            boolean skip = false;
            for (int k = c + 3; k <= close; k++) {
                String x = toks.get(k).text;
                if (x.equals("<")) {
                    angle++;
                } else if (x.equals(">")) {
                    angle--;
                } else if ((x.equals(",") && angle == 0) || k == close) {
                    if (last != null) {
                        fields.add(last);
                    }
                    last = null;
                    skip = false;
                } else if (x.equals("=")) {
                    skip = true;
                } else if (toks.get(k).word && !skip && angle == 0) {
                    last = x;
                }
            }
            int b = close + 1;
            while (b < toks.size() && !toks.get(b).text.equals("{") && !toks.get(b).text.equals(";")) {
                b++;
            }
            if (b >= toks.size() || fields.isEmpty()) {
                continue;
            }
            StringBuilder eq = new StringBuilder("boolean equals(Object o) { if (!(o is " + name + ")) { return false; } " + name + " $o = (" + name + ") o; return true");
            StringBuilder hc = new StringBuilder("int hashCode() { return java.util.Objects.hash(");
            for (int k = 0; k < fields.size(); k++) {
                eq.append(" && java.util.Objects.equals(").append(fields.get(k)).append(", $o.").append(fields.get(k)).append(")");
                hc.append(k > 0 ? ", " : "").append(fields.get(k));
            }
            String code = "fun " + eq + "; } fun " + hc + "); } ";
            boolean semi = toks.get(b).text.equals(";");
            edit(edits, toks.get(b).start, toks.get(b).end, "{ " + code + (semi ? "}" : ""));
        }
    }

    private static boolean insideEdit(List<String[]> edits, int offset) {
        for (String[] e : edits) {
            if (offset >= Integer.parseInt(e[0]) && offset < Integer.parseInt(e[1])) {
                return true;
            }
        }
        return false;
    }

    private static void edit(List<String[]> edits, int start, int end, String replacement) {
        edits.add(new String[]{String.valueOf(start), String.valueOf(end), replacement});
    }

    /** applies the edits; a removed span becomes blanks (newlines kept) so columns and lines of the rest do not move more than needed */
    private static MappedText applyMapped(String text, List<String[]> edits) {
        edits.sort((a, b) -> Integer.compare(Integer.parseInt(a[0]), Integer.parseInt(b[0])));// rules add them out of order
        StringBuilder sb = new StringBuilder();
        ArrayList<Integer> r2o = new ArrayList<>();
        r2o.add(0);
        int[] o2r = new int[text.length() + 1];
        Arrays.fill(o2r, -1);
        o2r[0] = 0;
        int pos = 0;
        for (String[] e : edits) {
            int s = Integer.parseInt(e[0]);
            int en = Integer.parseInt(e[1]);
            if (s < pos || s < 0 || en < s || en > text.length()) {
                continue;
            }
            while (pos < s) {
                char c = text.charAt(pos);
                sb.append(c);
                pos++;
                r2o.add(pos);
                o2r[pos] = sb.length();
            }
            String replacement = e[2];
            String original = text.substring(s, en);
            if (replacement.isEmpty()) {
                for (int k = 0; k < original.length(); k++) {
                    sb.append(original.charAt(k) == '\n' ? '\n' : ' ');
                }
                for (int k = 1; k <= original.length(); k++) {
                    r2o.add(s + k);
                    o2r[s + k] = sb.length();
                }
                if (o2r[s] < 0) {
                    o2r[s] = sb.length() - original.length();
                }
            } else {
                int outStart = sb.length();
                int span = en - s;
                int relLen = replacement.length();
                if (span == 0) {
                    o2r[s] = outStart + relLen;
                } else if (o2r[s] < 0) {
                    o2r[s] = outStart;
                }
                int interiorBoundary = 0;
                for (int k = 0; k < relLen; k++) {
                    sb.append(replacement.charAt(k));
                    int b = k + 1;
                    int origBoundary;
                    if (b == relLen) {
                        origBoundary = en;
                    } else if (span == 0) {
                        origBoundary = s;
                    } else {
                        origBoundary = s + (int) Math.round((double) b * span / relLen);
                    }
                    r2o.add(origBoundary);
                    if (span > 0 && b < relLen) {
                        int origAt = Math.max(s + 1, Math.min(en - 1, origBoundary));
                        if (origAt > interiorBoundary) {
                            for (int t = interiorBoundary + 1; t <= origAt; t++) {
                                if (o2r[t] < 0) {
                                    o2r[t] = outStart + b;
                                }
                            }
                            interiorBoundary = origAt;
                        }
                    }
                }
                for (int t = s + 1; t < en; t++) {
                    if (o2r[t] < 0) {
                        o2r[t] = outStart + (int) Math.round((double) (t - s) * relLen / span);
                    }
                }
                if (span > 0) {
                    o2r[en] = sb.length();
                }
                for (int k = 0; k < original.length(); k++) {
                    if (original.charAt(k) == '\n') {
                        sb.append('\n');// keep the number of lines of a replaced span
                        r2o.add(s + k + 1);
                    }
                }
            }
            pos = en;
        }
        while (pos < text.length()) {
            char c = text.charAt(pos);
            sb.append(c);
            pos++;
            r2o.add(pos);
            o2r[pos] = sb.length();
        }
        for (int i = 0; i < o2r.length; i++) {
            if (o2r[i] < 0) {
                o2r[i] = sb.length();
            }
        }
        int[] rewrittenToOriginal = new int[r2o.size()];
        for (int i = 0; i < rewrittenToOriginal.length; i++) {
            rewrittenToOriginal[i] = r2o.get(i);
        }
        return new MappedText(sb.toString(), rewrittenToOriginal, o2r);
    }

    /** tokens of the source: comments are skipped, a string or char literal is one token (not a word), so ranges of expressions are exact */
    private static List<Tok> lex(String text) {
        List<Tok> out = new ArrayList<>();
        int i = 0;
        int n = text.length();
        while (i < n) {
            char c = text.charAt(i);
            if (c == '/' && i + 1 < n && text.charAt(i + 1) == '/') {
                while (i < n && text.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && i + 1 < n && text.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < n && !(text.charAt(i) == '*' && text.charAt(i + 1) == '/')) {
                    i++;
                }
                i = Math.min(n, i + 2);
            } else if (c == '"' || c == '\'') {
                int j = i + 1;
                while (j < n && text.charAt(j) != c) {
                    if (text.charAt(j) == '\\') {
                        j++;
                    }
                    j++;
                }
                j = Math.min(n, j + 1);
                out.add(new Tok(i, j, text.substring(i, j), false));
                i = j;
            } else if (Character.isWhitespace(c)) {
                i++;
            } else if (Character.isJavaIdentifierStart(c)) {
                int j = i + 1;
                while (j < n && Character.isJavaIdentifierPart(text.charAt(j))) {
                    j++;
                }
                out.add(new Tok(i, j, text.substring(i, j), true));
                i = j;
            } else if (Character.isDigit(c)) {
                int j = i + 1;
                while (j < n && (Character.isLetterOrDigit(text.charAt(j)) || text.charAt(j) == '.')) {
                    j++;
                }
                out.add(new Tok(i, j, text.substring(i, j), false));
                i = j;
            } else {
                out.add(new Tok(i, i + 1, String.valueOf(c), false));
                i++;
            }
        }
        return out;
    }
}
