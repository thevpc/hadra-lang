package net.hl.compiler.parser;

import net.hl.compiler.module.HModuleBlock;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * First slice of Standard Dialect v1 (doc/spec/HL-GRAMMAR.md), read by rewriting the source text into the dialect the compiler
 * implements, before parsing. A file is v1 when it starts with a `def module` block or declares {@code @dialect prelude;} (HL-GRAMMAR §2.1, §2.3); any other text is untouched.
 *
 * <pre>
 * type A(..) : B { }          =>  class A(..) : B { }          (kinds are annotations: @interface type, @enum type, @record type)
 * def package a.b;            =>  package a.b;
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
    private static int tuplePatterns = 0;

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
        if (t.startsWith("@auto", i)) {
            i += 5;
            while (i < t.length() && Character.isWhitespace(t.charAt(i))) {
                i++;
            }
        }
        if (t.startsWith("def", i)) {
            int j = i + 3;
            while (j < t.length() && Character.isWhitespace(t.charAt(j))) {
                j++;
            }
            for (String head : new String[]{"module", "deps", "package", "import"}) {
                if (t.startsWith(head, j) && (j + head.length() >= t.length() || !Character.isJavaIdentifierPart(t.charAt(j + head.length())))) {
                    return true;
                }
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

        /** {@code inner}: raw text to expanded text (syntax forms), {@code this}: expanded text to rewritten text; the result maps rewritten text to raw text */
        public MappedText composeWith(MappedText inner) {
            int[] r2o = new int[rewrittenToOriginal.length];
            for (int i = 0; i < r2o.length; i++) {
                r2o[i] = inner.toOriginal(rewrittenToOriginal[i]);
            }
            int[] o2r = new int[inner.originalToRewritten.length];
            for (int j = 0; j < o2r.length; j++) {
                o2r[j] = toRewritten(inner.originalToRewritten[j]);
            }
            return new MappedText(text, r2o, o2r);
        }

        /** Returns a mapping adjusted after {@code length} characters were inserted at {@code at}. */
        public MappedText withInsertion(String newText, int at, int length) {
            int oldLen = text.length();
            int newLen = newText == null ? oldLen + length : newText.length();
            int clampedAt = Math.max(0, Math.min(at, oldLen));
            int[] r2o = new int[newLen + 1];
            for (int i = 0; i <= newLen; i++) {
                int oldOffset;
                if (i <= clampedAt) {
                    oldOffset = i;
                } else if (i <= clampedAt + length) {
                    oldOffset = clampedAt;
                } else {
                    oldOffset = i - length;
                }
                oldOffset = Math.max(0, Math.min(oldOffset, oldLen));
                r2o[i] = rewrittenToOriginal[oldOffset];
            }
            int[] o2r = new int[originalToRewritten.length];
            for (int j = 0; j < o2r.length; j++) {
                int r = originalToRewritten[j];
                o2r[j] = r >= clampedAt ? Math.min(newLen, r + length) : r;
            }
            return new MappedText(newText == null ? text : newText, r2o, o2r);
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
        return unifyPackages(rewritten, null);
    }

    /**
     * Same as {@link #unifyPackages(List)} while adjusting the dialect offset
     * mappings for the self-package import inserted into non-keeper files.
     */
    public static List<String> unifyPackages(List<String> rewritten, List<MappedText> mappings) {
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
        // a package is importable only when some file of it declares a type (an import of an empty package is an error)
        java.util.Set<String> withTypes = new java.util.HashSet<>();
        for (int i = 0; i < rewritten.size(); i++) {
            String t = rewritten.get(i);
            int start = t.indexOf(PKG_MARK);
            if (i != keeper && start >= 0 && java.util.regex.Pattern.compile("(?m)^\\s*(@\\w+\\s+)*(public\\s+|abstract\\s+|final\\s+)*(class|interface|enum|record)\\s").matcher(t).find()) {
                int ps = t.lastIndexOf("package ", start);
                String header = ps < 0 ? "" : t.substring(ps + 8, start);
                withTypes.add(header.contains(":") ? header.substring(0, header.indexOf(':')).trim() : header.trim());
            }
        }
        List<String> out = new ArrayList<>();
        for (int i = 0; i < rewritten.size(); i++) {
            String t = rewritten.get(i);
            if (i != keeper && (t.contains(PKG_MARK) || t.contains(MOD_MARK))) {
                java.util.List<int[]> insertions = new ArrayList<>();
                t = blankHeader(t, PKG_MARK, true, withTypes, insertions);
                t = blankHeader(t, MOD_MARK, false, withTypes, insertions);
                if (mappings != null && i < mappings.size() && !insertions.isEmpty()) {
                    MappedText adjusted = mappings.get(i);
                    for (int[] ins : insertions) {
                        adjusted = adjusted.withInsertion(t, ins[0], ins[1]);
                    }
                    mappings.set(i, adjusted);
                }
            }
            out.add(t);
        }
        return out;
    }

    /** what a file that declares its own package leaves in place of the header the backend cannot take: a `v1pkg` comment tag (see HStage03Indexer) */
    public static final String PKG_TAG = "/*@v1pkg ";

    /** the package a blanked header declared, or null: {@link #PKG_TAG} at the start of a source text */
    public static String declaredPackage(String text) {
        int a = text.indexOf(PKG_TAG);
        if (a < 0) {
            return null;
        }
        int b = text.indexOf("*/", a);
        return b < 0 ? null : text.substring(a + PKG_TAG.length(), b).trim();
    }

    private static String blankHeader(String t, String mark, boolean keepPackage, java.util.Set<String> withTypes) {
        return blankHeader(t, mark, keepPackage, withTypes, null);
    }

    private static String blankHeader(String t, String mark, boolean keepPackage, java.util.Set<String> withTypes,
                                      java.util.List<int[]> insertions) {
        int m = t.indexOf(mark);
        if (m < 0) {
            return t;
        }
        int start = t.lastIndexOf("package ", m);
        if (start < 0) {
            return t.replace(mark, "");
        }
        StringBuilder blank = new StringBuilder();
        for (int k = start; k < m + mark.length(); k++) {
            blank.append(t.charAt(k) == '\n' ? '\n' : ' ');
        }
        if (keepPackage) {
            // `package a.b:b;/*v1pkg*/` -> `/*@v1pkg a.b*/` padded with blanks (same length, so the dialect maps stay valid)
            String header = t.substring(start, m);
            int colon = header.indexOf(':');
            String pkg = header.substring("package ".length(), colon < 0 ? header.length() : colon).trim();
            String tag = PKG_TAG + pkg + "*/";
            if (!pkg.isEmpty() && tag.length() <= blank.length() && blank.substring(0, tag.length()).indexOf("\n") < 0) {
                blank.replace(0, tag.length(), tag);
                // the types of a package see each other without an import (as in Java); the declarations of the file live in the module class,
                // which is in another package, so the file imports its own (same line: the line numbers stay valid)
                String selfImport = withTypes.contains(pkg) ? " import " + pkg + ".*;" : "";
                if (!selfImport.isEmpty() && insertions != null) {
                    insertions.add(new int[]{start + blank.length(), selfImport.length()});
                }
                return t.substring(0, start) + blank + selfImport + t.substring(m + mark.length());
            }
        }
        return t.substring(0, start) + blank + t.substring(m + mark.length());
    }

    /** the class a construction of an interface type builds, `var List<Int> xs();` (SPEC §12.8 rule 7) */
    private static final Map<String, String> DEFAULT_IMPLEMENTATIONS = new HashMap<>();

    static {
        String[][] d = {{"Map", "HashMap"}, {"List", "ArrayList"}, {"Set", "HashSet"}, {"Collection", "ArrayList"}, {"Iterable", "ArrayList"},
            {"Queue", "ArrayDeque"}, {"Deque", "ArrayDeque"}, {"SortedMap", "TreeMap"}, {"NavigableMap", "TreeMap"}, {"SortedSet", "TreeSet"},
            {"NavigableSet", "TreeSet"}, {"ConcurrentMap", "java.util.concurrent.ConcurrentHashMap"}};
        for (String[] e : d) {
            DEFAULT_IMPLEMENTATIONS.put(e[0], e[1]);
        }
    }

    /** the last identifier of the (possibly qualified) type name that starts at {@code from}, ignoring its type arguments */
    private static String simpleTypeName(List<Tok> toks, int from, int to) {
        String name = "";
        for (int k = from; k < to; k++) {
            Tok x = toks.get(k);
            if (x.text.equals("<") || x.text.equals("[")) {
                break;
            }
            if (x.word) {
                name = x.text;
            }
        }
        return name;
    }

    /** what `def import a.b.*;` becomes in the normalised text: a comment the project pass reads */
    static final String IMPORT_MARK = "/*@defimport ";
    private static final java.util.regex.Pattern IMPORT_MARK_PATTERN = java.util.regex.Pattern.compile("/\\*@defimport (.*?) \\*/");
    private static final java.util.regex.Pattern PACKAGE_PATTERN = java.util.regex.Pattern.compile("(?m)^\\s*package\\s+([A-Za-z_][\\w.]*)");

    /** package -> the imports its `package.hl` brings with it (`def import`); read from all the files of the project */
    private static final ThreadLocal<Map<String, List<String>>> PACKAGE_IMPORTS = new ThreadLocal<>();
    /** factory target type name -> the static constructor function it was lowered to, for explicit `Type.of(...)` calls */
    private static final ThreadLocal<Map<String, String>> PROJECT_FACTORIES = new ThreadLocal<>();
    /** the imports of the default environment of the `@auto` dependencies: every file of the project gets them */
    private static final ThreadLocal<List<String>> IMPLICIT_IMPORTS = new ThreadLocal<>();
    private static final ThreadLocal<List<String>> IMPLICIT_SYNTAX = new ThreadLocal<>();

    public static void setImplicitEnvironment(List<String> imports, List<String> syntaxPacks) {
        if (imports == null || imports.isEmpty()) {
            IMPLICIT_IMPORTS.remove();
        } else {
            IMPLICIT_IMPORTS.set(new ArrayList<>(imports));
        }
        if (syntaxPacks == null || syntaxPacks.isEmpty()) {
            IMPLICIT_SYNTAX.remove();
        } else {
            IMPLICIT_SYNTAX.set(new ArrayList<>(syntaxPacks));
        }
    }

    public static List<String> implicitSyntax() {
        List<String> l = IMPLICIT_SYNTAX.get();
        return l == null ? java.util.Collections.<String>emptyList() : l;
    }

    /** the `def import` and `def syntax` lines of a module file (the environment its jar carries): one per line, as written */
    public static List<String> environmentLines(String moduleText) {
        List<String> out = new ArrayList<>();
        if (moduleText == null) {
            return out;
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^\\s*(def\\s+(?:import|syntax)\\s+[^;{]+;)").matcher(HTemplateExpander.mask(moduleText));
        while (m.find()) {
            out.add(m.group(1).trim().replaceAll("\\s+", " "));
        }
        return out;
    }

    private static final Set<String> OLD_KIND_WORDS = new HashSet<>(Arrays.asList("class", "interface", "enum", "alias"));

    /**
     * The surface of Standard Dialect v1 (HL-SPEC D13 to D15) is turned into the spellings the passes below read, before anything else looks at the text:
     * <pre>
     * def package a.b;          =>  package a.b;
     * type X(..) : B { }        =>  type class X(..) : B { }
     * &#64;interface type X { }     =>  type interface X { }
     * &#64;enum type X { }          =>  type enum X { }          (also {@code @enum type X += { … }})
     * &#64;record type P(..)        =>  &#64;value type class P(..)
     * type X = T;               =>  type alias X = T;       (the annotations of an alias go: it has no class)
     * </pre>
     * The old kind words after {@code type} are not syntax any more: they are reported as an error by the main pass.
     */
    public static MappedText normalize(String text) {
        return normalize(text, false);
    }

    /** {@code strict}: the text is what the user wrote, so a spelling that is not syntax any more is an error (`HL-E-OLD-SYNTAX`) */
    public static MappedText normalize(String text, boolean strict) {
        if (text == null || !(text.contains("type") || text.contains("package") || text.contains("@use") || text.contains("import"))) {
            return MappedText.identity(text);
        }
        List<Tok> toks = lex(text);
        List<String[]> edits = new ArrayList<>();
        for (int i = 0; i < toks.size(); i++) {
            Tok t = toks.get(i);
            if (!t.word) {
                continue;
            }
            Tok prev = i > 0 ? toks.get(i - 1) : null;
            Tok next = i + 1 < toks.size() ? toks.get(i + 1) : null;
            if (prev != null && prev.text.equals(".")) {
                continue;
            }
            if (strict) {
                rejectOldSyntax(text, toks, i);
            }
            if (t.text.equals("def") && next != null && next.text.equals("package") && i + 2 < toks.size() && toks.get(i + 2).word) {
                edit(edits, t.start, next.start, "");
                i++;
                continue;
            }
            if (t.text.equals("def") && next != null && next.text.equals("import") && i + 2 < toks.size()) {
                // `def import a.b.*;` (a package.hl or the module file): what comes with the package or the module, kept as a marker for the project pass
                int semi = i + 2;
                while (semi < toks.size() && !toks.get(semi).text.equals(";")) {
                    semi++;
                }
                if (semi < toks.size() && semi > i + 2) {
                    String target = text.substring(toks.get(i + 2).start, toks.get(semi - 1).end).replaceAll("\\s+", "");
                    edit(edits, t.start, toks.get(semi).end, IMPORT_MARK + target + " */");
                    i = semi;
                    continue;
                }
            }
            if (!t.text.equals("type") || next == null || !next.word || OLD_KIND_WORDS.contains(next.text)) {
                continue;
            }
            int chain = declarationChain(toks, i);
            if (chain < 0) {
                continue;// `type` is an ordinary name here (`String type`, `x.type`, a parameter)
            }
            // alias: `type Name = Type;`
            if (i + 2 < toks.size() && toks.get(i + 2).text.equals("=") && !(i + 3 < toks.size() && toks.get(i + 3).text.equals("="))) {
                if (chain < i) {
                    edit(edits, toks.get(chain).start, t.start, "");
                }
                edit(edits, t.start, t.end, "type alias");
                continue;
            }
            String kind = "class";
            int j = chain;
            while (j < i) {
                Tok a = toks.get(j);
                if (a.text.equals("@") && j + 1 < i) {
                    int end = j + 2;
                    if (toks.get(j + 1).text.equals("(")) {
                        int close = matching(toks, j + 1);
                        end = close < 0 ? j + 2 : close + 1;
                    } else if (end < i && toks.get(end).text.equals("(")) {
                        int close = matching(toks, end);
                        end = close < 0 ? end : close + 1;
                    }
                    String name = toks.get(j + 1).text;
                    if (name.equals("enum") || name.equals("interface")) {
                        kind = name;
                        edit(edits, a.start, toks.get(end - 1).end, "");
                    } else if (name.equals("record")) {
                        edit(edits, a.start, toks.get(j + 1).end, "@value");
                    }
                    j = end;
                } else {
                    j++;
                }
            }
            edit(edits, t.start, t.end, "type " + kind);
        }
        return edits.isEmpty() ? MappedText.identity(text) : applyMapped(text, edits);
    }

    /** a spelling that Standard Dialect v1 dropped (SPEC D13, D15): the message says what to write instead */
    private static void rejectOldSyntax(String text, List<Tok> toks, int i) {
        Tok t = toks.get(i);
        Tok prev = i > 0 ? toks.get(i - 1) : null;
        Tok next = i + 1 < toks.size() ? toks.get(i + 1) : null;
        String problem = null;
        if (t.text.equals("type") && next != null && next.word && OLD_KIND_WORDS.contains(next.text) && declarationChain(toks, i) >= 0
                && i + 2 < toks.size() && (toks.get(i + 2).word || next.text.equals("alias"))) {
            switch (next.text) {
                case "class":
                    problem = "`type class X` is not syntax: a class is `type X`";
                    break;
                case "interface":
                    problem = "`type interface X` is not syntax: write `@interface type X`";
                    break;
                case "enum":
                    problem = "`type enum X` is not syntax: write `@enum type X`";
                    break;
                default:
                    problem = "`type alias X = T` is not syntax: write `type X = T`";
            }
        } else if (t.text.equals("package") && (prev == null || !prev.text.equals("def")) && next != null && (next.word || next.text.equals(":"))
                && (prev == null || prev.text.equals(";") || prev.text.equals("}") || prev.text.equals("{") || prev.text.equals("import"))) {
            problem = prev != null && prev.text.equals("import")
                    ? "`import package g:a#v` is not syntax: declare dependencies with `def deps \"g:a#v\";`"
                    : "`package` is not a keyword: write `def package a.b;`";
        } else if (t.text.equals("use") && prev != null && prev.text.equals("@") && next != null && next.text.equals("syntax")) {
            problem = "`@use syntax` is not syntax: write `def syntax X;`";
        }
        if (problem != null) {
            int line = 1;
            for (int k = 0; k < t.start; k++) {
                if (text.charAt(k) == '\n') {
                    line++;
                }
            }
            throw new IllegalStateException("HL-E-OLD-SYNTAX: line " + line + ": " + problem);
        }
    }

    /**
     * The index of the first token of the annotations and modifiers that precede the `type` at {@code i}, or {@code i} itself when there are none; -1 when
     * the `type` is not at the start of a declaration (it follows `;`, `{`, `}` or the start of the file, after its annotations).
     */
    private static int declarationChain(List<Tok> toks, int i) {
        int j = i - 1;
        int first = i;
        while (j >= 0) {
            Tok x = toks.get(j);
            if (x.text.equals(")")) {
                int open = j;
                int depth = 0;
                for (int k = j; k >= 0; k--) {
                    if (toks.get(k).text.equals(")")) {
                        depth++;
                    } else if (toks.get(k).text.equals("(")) {
                        depth--;
                        if (depth == 0) {
                            open = k;
                            break;
                        }
                    }
                }
                if (open > 0 && toks.get(open - 1).text.equals("@")) {
                    first = open - 1;
                    j = open - 2;
                    continue;
                }
                if (open > 1 && toks.get(open - 1).word && toks.get(open - 2).text.equals("@")) {
                    first = open - 2;
                    j = open - 3;
                    continue;
                }
                return -1;
            }
            if (x.word && j > 0 && toks.get(j - 1).text.equals("@")) {
                first = j - 1;
                j -= 2;
                continue;
            }
            if (x.word && MODIFIERS.contains(x.text)) {
                first = j;
                j--;
                continue;
            }
            break;
        }
        if (j < 0) {
            return first;
        }
        String before = toks.get(j).text;
        return before.equals(";") || before.equals("{") || before.equals("}") ? first : -1;
    }

    /** {@link #normalize} and then the rewrite; the map goes from the rewritten text to the text the caller passed */
    private static MappedText rewriteNormalized(String text, boolean force) {
        boolean v1 = force || isV1(text == null ? "" : text);// on the text as written: `def package` is what marks a file, not `package`
        MappedText norm = v1 ? normalize(text) : MappedText.identity(text);
        if (v1) {
            // the extensions (`@data`, `@builder`, …) add their members to the declarations, as the source they would have been written as
            List<String[]> extEdits = net.hl.compiler.ext.engine.HExtPass.edits(norm.text, 0);
            if (!extEdits.isEmpty()) {
                MappedText ext = applyMapped(norm.text, extEdits);
                norm = norm.text == text ? ext : ext.composeWith(norm);
            }
        }
        MappedText m = rewriteWithMapNormalized(norm.text, v1);
        return norm.text == text ? m : m.composeWith(norm);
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
        return rewriteNormalized(text, force);
    }

    private static MappedText rewriteWithMapNormalized(String text, boolean force) {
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
        if (PROJECT_ALIASES.get() != null) {
            aliases.putAll(PROJECT_ALIASES.get());// declared in another file of the project
        }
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
        importSelectors(toks, headerEnd, edits);
        implicitImports(toks, headerEnd, edits);
        valueClasses(toks, headerEnd, text, edits);
        emptyBodies(toks, headerEnd, edits);
        primaryParameters(toks, headerEnd, edits);
        defaultParameters(toks, headerEnd, text, edits);
        methodReferences(toks, headerEnd, text, edits);
        dynamicCalls(toks, headerEnd, text, edits);
        textBlocks(toks, headerEnd, edits);
        forIn(toks, headerEnd, edits);
        throwsClauses(toks, headerEnd, edits);
        doWhileLoops(toks, headerEnd, text, edits);
        labeledLoops(toks, headerEnd, edits);
        binaryLiterals(toks, headerEnd, edits);
        nonNullAssertions(toks, headerEnd, edits);
        qualifiedConstructors(toks, headerEnd, edits);
        callStyleAnonymousClasses(toks, headerEnd, edits);
        javaArrayCreation(toks, headerEnd, text, edits);
        arrayDeclarators(toks, headerEnd, text, edits);
        javaPatterns(toks, headerEnd, edits);
        matrixLiterals(toks, headerEnd, edits);
        mapLiterals(toks, headerEnd, edits);
        immutabilityAnnotations(toks, headerEnd, edits);
        swapStatements(toks, headerEnd, text, edits);
        newExpressions(toks, headerEnd, text, edits);
        factories(toks, headerEnd, text, edits);
        factoryCalls(toks, headerEnd, edits);
        genericConstruction(toks, headerEnd, text, edits);
        rangeModifiers(toks, headerEnd, edits);
        indexPlaceholders(toks, headerEnd, text, edits);
        tupleTypes(toks, headerEnd, text, edits);
        userOperators(toks, headerEnd, text, edits);
        standardInput(toks, headerEnd, edits);
        immutableTypes(toks, headerEnd, text);
        deepConst(toks, headerEnd);
        nullSafety(toks, headerEnd, text);
        lowercasePrimitives(toks, headerEnd, text);
        cStyleArrayDeclarators(toks, headerEnd, text);
        privatePackageDirectives(toks, headerEnd, edits);
        receiverLambdas(toks, headerEnd, text, edits);
        quantifierGlyphs(toks, headerEnd, edits);
        forExpressionLastExpression(toks, headerEnd, edits);
        String projectLocale = PROJECT_LOCALE.get();
        if (projectLocale != null && !projectLocale.trim().isEmpty()) {
            boolean hasLocaleDirective = false;
            for (int q = 0; q + 2 < toks.size(); q++) {
                if (toks.get(q).text.equals("@") && toks.get(q + 1).text.equals("locale")) {
                    hasLocaleDirective = true;
                    break;
                }
            }
            if (!hasLocaleDirective) {
                // appended at the end so no source offsets move; template evaluation reads the marker from the comment
                edit(edits, text.length(), text.length(), "\n/*@locale " + projectLocale.trim() + "*/");
            }
        }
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
            // directives that carry no meaning for the compiler yet: `@nullsafety on;`, `@locale("en");`, `@allow(…)` waivers
            // Java's modifiers exist only as annotations in v1 (`@static fun`, `@abstract type class`, `@(private final) var`): the backend reads them as words
            if (t.text.equals("@") && next != null && next.word && MODIFIERS.contains(next.text)
                    && !(i + 2 < toks.size() && toks.get(i + 2).text.equals("("))) {
                edit(edits, t.start, t.end, "");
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
                        if (next.text.equals("allow") && j + 1 < close && toks.get(j + 1).word) {
                            // a waiver of contract `Name` for the declaration that follows (the checker reads it)
                            edit(edits, t.start, toks.get(close).end, "/*@allow " + toks.get(j + 1).text + "|waiver*/");
                            i = close;
                            continue;
                        }
                        if (next.text.equals("locale") && close + 1 < toks.size() && toks.get(close + 1).text.equals(";")) {
                            end = close + 1;
                        }
                        if (next.text.equals("locale") && close > j + 1) {
                            String tag = text.substring(toks.get(j + 1).start, toks.get(close - 1).end).trim();
                            if (tag.length() >= 2 && tag.startsWith("\"") && tag.endsWith("\"")) {
                                tag = tag.substring(1, tag.length() - 1);
                            }
                            // template evaluation reads the locale from this marker; the parser ignores comments
                            edit(edits, t.start, toks.get(end).end, "/*@locale " + tag + "*/");
                            i = end;
                            continue;
                        }
                        edit(edits, t.start, toks.get(end).end, "");
                        i = end;
                        continue;
                    }
                }
            }
            if (t.word && t.text.equals("type") && next != null && next.text.equals("enum") && (prev == null || !prev.text.equals("."))
                    && i + 4 < toks.size() && toks.get(i + 2).word) {
                // `type enum Name += { C("x") }`: constants added to an @open enum; the expander merges them into the enum's own declaration
                int q = i + 3;
                while (q + 1 < toks.size() && toks.get(q).text.equals(".") && toks.get(q + 1).word) {
                    q += 2;
                }
                if (q + 2 < toks.size() && toks.get(q).text.equals("+") && toks.get(q + 1).text.equals("=") && toks.get(q + 2).text.equals("{")) {
                    int end = matchingBrace(toks, q + 2);
                    if (end > 0) {
                        String name = text.substring(toks.get(i + 2).start, toks.get(q - 1).end).replace(" ", "");
                        String consts = text.substring(toks.get(q + 2).end, toks.get(end).start).trim();
                        edit(edits, t.start, toks.get(end).end, "/*@enumext " + name + "|" + consts + "*/");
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
            if (t.word && t.text.equals("switch") && next != null && next.text.equals("{") && (prev == null || !prev.text.equals("."))) {
                edit(edits, next.start, next.start, "(true) ");// the subject-less switch (`if cond -> …` clauses) has an implicit subject
            }
            if (t.word && t.text.equals("case") && next != null && next.text.equals("(") && (prev == null || !prev.text.equals("."))) {
                // a tuple pattern `case (0, _, 1..3) ->`: a parenthesised list (a comma at its top level) before the arrow or colon
                int close = matching(toks, i + 1);
                boolean comma = false;
                int d = 0;
                for (int q = i + 2; q < close && close > 0; q++) {
                    String x = toks.get(q).text;
                    if (x.equals("(") || x.equals("[") || x.equals("{")) {
                        d++;
                    } else if (x.equals(")") || x.equals("]") || x.equals("}")) {
                        d--;
                    } else if (x.equals(",") && d == 0) {
                        comma = true;
                    }
                }
                if (close > 0 && comma && close + 1 < toks.size() && (toks.get(close + 1).text.equals(":") || toks.get(close + 1).text.equals("-")
                        && close + 2 < toks.size() && toks.get(close + 2).text.equals(">"))) {
                    StringBuilder items = new StringBuilder();
                    StringBuilder binds = new StringBuilder();
                    int from2 = i + 2;
                    int dd = 0;
                    for (int q = i + 2; q <= close; q++) {
                        String x = toks.get(q).text;
                        if (x.equals("(") || x.equals("[") || x.equals("{")) {
                            dd++;
                        } else if (x.equals(")") || x.equals("]") || x.equals("}")) {
                            dd--;
                        }
                        if (q == close || (x.equals(",") && dd == 0)) {
                            String item = text.substring(toks.get(from2).start, toks.get(q - 1).end).trim();
                            String[] two = item.split("\\s+");
                            if (two.length == 2 && two[0].matches("[A-Za-z_][\\w.<>\\[\\]]*") && two[1].matches("[A-Za-z_]\\w*") && !two[0].equals("_")) {
                                // a binding `Int x`: matches anything, and `x` is declared at the start of the arm
                                binds.append(" ").append(two[0]).append(" ").append(two[1]).append(" = (").append(two[0]).append(") $tVAR.valueAt(").append(items.toString().split("\\.add\\(", -1).length - 1).append(");");
                                item = "_";
                            }
                            items.append(".add(").append(item.equals("_") ? "HDefaults.ANY" : item).append(")");
                            from2 = q + 1;
                        }
                    }
                    String var = "$t" + (++tuplePatterns);
                    edit(edits, t.start, toks.get(close).end, "is net.hl.lang.Tuple " + var + " if HDefaults.tuplePattern()" + items + ".test(" + var + ")");
                    if (binds.length() > 0) {
                        int arm = close + 1;
                        if (toks.get(arm).text.equals("-")) {
                            arm += 2;
                        } else {
                            arm++;
                        }
                        if (arm < toks.size() && toks.get(arm).text.equals("{")) {
                            edit(edits, toks.get(arm).end, toks.get(arm).end, binds.toString().replace("$tVAR", var));
                        } else {
                            throw new IllegalStateException("HL-E-PATTERN-BIND: a tuple pattern with bindings needs a block arm `case (Int x, _) -> { … }`");
                        }
                    }
                    i = close;
                    continue;
                }
            }
            if (t.word && t.text.equals("case") && next != null && next.text.equals("_") && i + 2 < toks.size()
                    && (toks.get(i + 2).text.equals("-") || toks.get(i + 2).text.equals(":"))) {
                edit(edits, t.start, next.end, "default");// the wildcard pattern matches whatever is left
                i++;
                continue;
            }
            if (t.word && t.text.equals("case") && next != null && next.word && next.text.equals("is")) {
                edit(edits, t.start, t.end, "");// `case is String s ->`: the legacy switch has `is` clauses of its own
                continue;
            }
            if (t.word && t.text.equals("def") && next != null && (next.text.equals("lexicon") || next.text.equals("role")
                    || next.text.equals("contract") || next.text.equals("precedence") || next.text.equals("layers"))
                    && i + 2 < toks.size() && toks.get(i + 2).word) {
                // architecture and naming declarations carry no code: read as a whole and dropped (the lexicon is handed to the template expander)
                int j = i + 2;
                while (j < toks.size() && !toks.get(j).text.equals(";") && !toks.get(j).text.equals("{")) {
                    j++;
                }
                if (j < toks.size() && toks.get(j).text.equals("{")) {
                    int e = matchingBrace(toks, j);
                    j = e < 0 ? toks.size() - 1 : e;
                }
                if (j < toks.size()) {
                    String replacement = "";
                    if (next.text.equals("role")) {
                        // `def role Domain = extends Entity;` travels to the contract checker as a comment
                        int eq = i + 3;
                        if (eq < j && toks.get(eq).text.equals("=")) {
                            replacement = "/*@role " + toks.get(i + 2).text + "|" + text.substring(toks.get(eq).end, toks.get(j).start).trim() + "*/";
                        }
                    } else if (next.text.equals("contract")) {
                        int ob = i + 3;
                        if (ob < toks.size() && toks.get(ob).text.equals("{")) {
                            replacement = "/*@contract " + toks.get(i + 2).text + "|" + text.substring(toks.get(ob).end, toks.get(j).start).trim() + "*/";
                        }
                    } else if (next.text.equals("layers")) {
                        // `def layers App strict { Controller > Service > Repo }`: strict = the next layer down only, relaxed = any lower one
                        int ob = i + 3;
                        while (ob < j && !toks.get(ob).text.equals("{")) {
                            ob++;
                        }
                        boolean strict = i + 3 < j && toks.get(i + 3).text.equals("strict");
                        List<String> layers = new ArrayList<>();
                        for (int q = ob + 1; q < j; q++) {
                            if (toks.get(q).word) {
                                layers.add(toks.get(q).text);
                            }
                        }
                        StringBuilder rules = new StringBuilder();
                        for (int q = 0; q < layers.size(); q++) {
                            rules.append(layers.get(q)).append(" may use only (").append(layers.get(q));
                            for (int r = q + 1; r < layers.size() && (!strict || r == q + 1); r++) {
                                rules.append(", ").append(layers.get(r));
                            }
                            rules.append(", Plain);");
                        }
                        replacement = "/*@contract " + toks.get(i + 2).text + "|" + rules + "*/";
                    }
                    if (next.text.equals("lexicon")) {
                        // the entries travel to the template expander as a comment: `/*@lexicon plural|Person=People*/`
                        StringBuilder lex = new StringBuilder("/*@lexicon " + toks.get(i + 2).text);
                        java.util.regex.Matcher pair = java.util.regex.Pattern.compile("\"([^\"|=*]*)\"\\s*:\\s*\"([^\"|*]*)\"")
                                .matcher(text.substring(toks.get(i + 2).end, toks.get(j).end));
                        while (pair.find()) {
                            lex.append('|').append(pair.group(1)).append('=').append(pair.group(2));
                        }
                        replacement = lex.append("*/").toString();
                    }
                    edit(edits, t.start, toks.get(j).end, replacement);
                    i = j;
                    continue;
                }
            }
            if (t.word && next != null && next.text.startsWith("\"") && t.end == next.start && (prev == null || !prev.text.equals("."))
                    && (t.text.equals("d") || t.text.equals("t") || t.text.equals("p"))) {
                // prefixed literals of the standard library: d"2026-12-23" is a date, t"10:30" a time, p"[0-9]+" a regex pattern
                String factory = t.text.equals("d") ? "dateLiteral(" : t.text.equals("t") ? "timeLiteral(" : "patternLiteral(";
                edit(edits, t.start, t.end, factory);
                edit(edits, next.end, next.end, ")");
                i++;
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
                    if (after != null && (after.text.equals("=") || after.text.equals("(") || after.text.equals(";") || after.text.equals(",") || after.text.equals(")"))) {
                        edit(edits, t.start, t.end, "");// `var T x ...` is `T x ...`
                        String defaultImpl = after.text.equals("(") ? DEFAULT_IMPLEMENTATIONS.get(simpleTypeName(toks, i + 1, typeEnd)) : null;
                        if (defaultImpl != null) {
                            // `var Map<K, V> m();` builds the default implementation of the interface (SPEC §12.8 rule 7): `Map<K, V> m = HashMap();`
                            edit(edits, after.start, after.end, " = " + defaultImpl + "(");
                        }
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
            if (t.word && prev != null && prev.word && prev.text.equals("fun") && next != null && next.word
                    && (t.text.equals("Boolean") || t.text.equals("Integer") || t.text.equals("Character"))) {
                // a return type spelled with the box is the same type as `Bool`/`Int`/`Char` (decision 7.4), and must stay the primitive so that
                // `fun Boolean equals(Object o)` still overrides `Object.equals`
                edit(edits, t.start, t.end, t.text.equals("Boolean") ? "boolean" : t.text.equals("Integer") ? "int" : "char");
                continue;
            }
            if (t.word && PRIMITIVE.containsKey(t.text) && (prev == null || !prev.text.equals("."))) {
                // `Double.parseDouble(s)`, `Int.MAX_VALUE`: a type used as a qualifier is the class
                boolean qualifier = next != null && next.text.equals(".");
                // `Int?` may be null, so it is the box; `Int!` and a plain `Int` are the value (decision 7.4), except as a type argument
                boolean nullable = next != null && next.text.equals("?") && next.start == t.end
                        && i + 2 < toks.size() && !toks.get(i + 2).text.equals(".") && !toks.get(i + 2).text.equals("?") && !toks.get(i + 2).text.equals(":");
                boolean nonNull = next != null && next.text.equals("!") && next.start == t.end
                        && i + 2 < toks.size() && !toks.get(i + 2).text.equals("=") && !toks.get(i + 2).text.equals(".");
                edit(edits, t.start, t.end, angle > 0 || qualifier || nullable ? BOXED.get(t.text) : PRIMITIVE.get(t.text));
                if (nonNull) {
                    edit(edits, next.start, next.end, "");
                    i++;
                }
                continue;
            }
            if (t.text.equals("!") && prev != null && prev.end == t.start && prev.word && Character.isUpperCase(prev.text.charAt(0))
                    && !PRIMITIVE.containsKey(prev.text) && next != null && next.word && !next.text.equals("is") && !next.text.equals("in")) {
                edit(edits, t.start, t.end, "");// `String! s`: explicit non-null, nullability is not checked yet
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
        HModuleBlock.Coordinate identity = block == null ? null : block.identity;
        if (block != null && identity == null && !Boolean.TRUE.equals(PROJECT_HAS_IDENTITY.get()) && !allDeps(block).isEmpty()) {
            // `def deps` alone: the project is an anonymous module, so that the dependencies reach the backend
            identity = HModuleBlock.Coordinate.parse("hl.script:" + (pkg != null ? pkg.substring(pkg.lastIndexOf('.') + 1) : "script"));
        }
        if (block == null || identity == null) {
            if (block != null) {
                edit(edits, block.start, block.end, "");// a fragment (`def deps`): its dependencies are in the merged list
            }
            if (pkg != null) {
                String last = pkg.substring(pkg.lastIndexOf('.') + 1);
                String written = text.substring(toks.get(pkgIndex + 1).start, toks.get(pkgEnd).start);
                if (written.equals(pkg)) {
                    // `package a.b;` stays as written (so that the editor's positions are exact): the artifact and the mark are inserted around the `;`
                    edit(edits, toks.get(pkgEnd).start, toks.get(pkgEnd).start, ":" + last);
                    edit(edits, toks.get(pkgEnd).end, toks.get(pkgEnd).end, PKG_MARK);
                } else {
                    edit(edits, toks.get(pkgIndex).start, toks.get(pkgEnd).end, "package " + pkg + ":" + last + ";" + PKG_MARK);
                }
                return toks.get(pkgEnd).end;
            }
            return block == null ? 0 : block.end;
        }
        // a dependency whose version comes from the workspace's `versions` is not resolved by the single module the backend sees; with
        // -Dhl.skipDeps=true (offline builds, tests) none is imported
        List<HModuleBlock.Dep> imported = new ArrayList<>();
        if (!Boolean.getBoolean("hl.skipDeps")) {
            List<HModuleBlock.Dep> source = new ArrayList<>();
            if (MERGED.get() != null) {
                for (HModuleBlock.Merged m : MERGED.get()) {
                    source.add(m.dep);// every file of the project: one list, conflicts already refused
                }
            } else {
                for (HModuleBlock.Dep d : block.deps) {
                    source.add(block.resolved(d));
                }
            }
            for (HModuleBlock.Dep d : source) {
                if (d.coordinate.version != null) {
                    imported.add(d);
                }
            }
        }
        StringBuilder h = new StringBuilder("package ").append(pkg != null ? pkg : identity.group).append(":").append(identity.artifact);
        if (identity.version != null) {
            h.append("#").append(identity.version);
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

    /** `import a.b.@(types);` / `import a.b.@(factory implicit);` narrows a package import; the backend reads it as the package wildcard */
    private static void importSelectors(List<Tok> toks, int headerEnd, List<String[]> edits) {
        for (int i = 0; i < toks.size(); i++) {
            Tok t = toks.get(i);
            if (!(t.word && t.text.equals("import")) || (i > 0 && toks.get(i - 1).word)) {
                continue;
            }
            int j = i + 1;
            while (j < toks.size() && !toks.get(j).text.equals(";") && !toks.get(j).text.equals("{")) {
                if (toks.get(j).text.equals("@") && j + 1 < toks.size() && toks.get(j + 1).text.equals("(")) {
                    int close = matching(toks, j + 1);
                    if (close > j) {
                        edit(edits, toks.get(j).start, toks.get(close).end, "*");
                        j = close;
                    }
                }
                j++;
            }
            i = j;
        }
    }

    /**
     * The default environment of the `@auto` dependencies (the imports of every file, after its header) and what a package brings with it: after
     * `import p.*;` the `def import` lines of the `package.hl` of `p` (SPEC §13.6 rules 4 and 5). The imports are written on the line they follow.
     */
    private static void implicitImports(List<Tok> toks, int headerEnd, List<String[]> edits) {
        List<String> implicit = IMPLICIT_IMPORTS.get();
        if (implicit != null && !implicit.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (String target : implicit) {
                sb.append(" import ").append(target).append(";");
            }
            int at = headerEnd;
            // after the `package a.b;` of a file without a module block (the header end is the module block's)
            for (int i = 0; i < toks.size(); i++) {
                Tok t = toks.get(i);
                if (t.word && t.text.equals("package") && (i == 0 || !toks.get(i - 1).text.equals("import"))) {
                    int j = i + 1;
                    while (j < toks.size() && !toks.get(j).text.equals(";") && !toks.get(j).text.equals("{")) {
                        j++;
                    }
                    if (j < toks.size() && toks.get(j).text.equals(";")) {
                        at = Math.max(at, toks.get(j).end);
                    }
                    break;
                }
            }
            edit(edits, at, at, sb.toString());
        }
        Map<String, List<String>> byPackage = PACKAGE_IMPORTS.get();
        if (byPackage == null || byPackage.isEmpty()) {
            return;
        }
        for (int i = 0; i + 3 < toks.size(); i++) {
            Tok t = toks.get(i);
            if (!(t.word && t.text.equals("import")) || (i > 0 && !toks.get(i - 1).text.equals(";") && !toks.get(i - 1).text.equals("}")
                    && toks.get(i - 1).word)) {
                continue;
            }
            int j = i + 1;
            StringBuilder name = new StringBuilder();
            while (j < toks.size() && !toks.get(j).text.equals(";")) {
                name.append(toks.get(j).text);
                j++;
            }
            String n = name.toString();
            if (j < toks.size() && n.endsWith(".*") && byPackage.containsKey(n.substring(0, n.length() - 2))) {
                StringBuilder sb = new StringBuilder();
                for (String target : byPackage.get(n.substring(0, n.length() - 2))) {
                    sb.append(" import ").append(target).append(";");
                }
                edit(edits, toks.get(j).end, toks.get(j).end, sb.toString());
            }
            i = j;
        }
    }

    /** the dependencies of the header constructs of one file, or of the whole project when it was merged */
    private static List<HModuleBlock.Dep> allDeps(HModuleBlock block) {
        List<HModuleBlock.Dep> l = new ArrayList<>();
        if (MERGED.get() != null) {
            for (HModuleBlock.Merged m : MERGED.get()) {
                l.add(m.dep);
            }
        } else {
            l.addAll(block.deps);
        }
        return l;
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

    /** a binary operator spelling a project declares with `def op` (`<+>`), the level it parses at and whether it groups to the right */
    public static final class UserInfix {
        public final String spelling;
        public final int level;
        public final boolean right;
        /** a prefix operator (`~~x`), not a binary one */
        public final boolean prefix;

        UserInfix(String spelling, int level, boolean right) {
            this(spelling, level, right, false);
        }

        UserInfix(String spelling, int level, boolean right, boolean prefix) {
            this.spelling = spelling;
            this.level = level;
            this.right = right;
            this.prefix = prefix;
        }
    }

    private static final ThreadLocal<Map<String, UserInfix>> USER_INFIX = new ThreadLocal<>();

    /** the standard precedence groups by name: what `def precedence` positions a new group against (the levels are jeep's, 100 apart) */
    private static final Map<String, Integer> STANDARD_GROUPS = new HashMap<>();

    static {
        String[][] g = {{"assign", "100"}, {"ternary", "200"}, {"or", "300"}, {"and", "400"}, {"bitor", "500"}, {"xor", "600"}, {"bitand", "700"},
            {"equality", "800"}, {"relational", "900"}, {"shift", "1000"}, {"range", "1000"}, {"add", "1100"}, {"additive", "1100"}, {"sub", "1100"},
            {"mul", "1200"}, {"multiplicative", "1200"}, {"div", "1200"}, {"power", "1300"}, {"pow", "1300"}};
        for (String[] a : g) {
            STANDARD_GROUPS.put(a[0], Integer.parseInt(a[1]));
        }
    }

    /** a position in the precedence table: a group name, with an optional offset in slots of 10 (`add+1` is just above `+`, `mul-2` two slots under `*`) */
    private static Integer groupLevel(String ref, Map<String, int[]> declared) {
        String name = ref.trim();
        int offset = 0;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^([A-Za-z_]\\w*)\\s*([+-])\\s*(\\d+)$").matcher(name);
        if (m.matches()) {
            name = m.group(1);
            offset = Integer.parseInt(m.group(3)) * (m.group(2).equals("-") ? -1 : 1);
        }
        Integer base = null;
        if (declared.containsKey(name)) {
            base = declared.get(name)[0];
        } else if (STANDARD_GROUPS.containsKey(name)) {
            base = STANDARD_GROUPS.get(name);
        }
        return base == null ? null : base + offset * 10;
    }

    /**
     * `def precedence pipe { above add; assoc left; }`: `at X` / `with X` is X's level, `above X` the slot over it, `below X` the slot under it;
     * `X` may carry an offset (`add+2`). Groups may refer to groups declared before or after them in the project.
     */
    private static Map<String, int[]> collectPrecedenceGroups(List<String> rawTexts) {
        Map<String, String[]> pending = new LinkedHashMap<>();// name -> {relation, ref, assoc}
        for (String raw : rawTexts) {
            if (raw == null || !raw.contains("precedence")) {
                continue;
            }
            List<Tok> toks = lex(raw);
            for (int i = 0; i + 3 < toks.size(); i++) {
                if (!toks.get(i).text.equals("def") || !toks.get(i + 1).text.equals("precedence") || !toks.get(i + 2).word || !toks.get(i + 3).text.equals("{")) {
                    continue;
                }
                int close = matchingBrace(toks, i + 3);
                if (close < 0) {
                    continue;
                }
                String body = raw.substring(toks.get(i + 3).end, toks.get(close).start);
                String relation = null;
                String ref = null;
                String assoc = "left";
                for (String st : body.split(";")) {
                    String t = st.trim();
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(at|with|above|below)\\s+(.+)$").matcher(t);
                    if (m.matches()) {
                        relation = m.group(1);
                        ref = m.group(2).trim();
                    } else if (t.startsWith("assoc")) {
                        assoc = t.substring(5).trim();
                    } else if (!t.isEmpty()) {
                        throw new IllegalStateException("HL-E-PRECEDENCE: in `def precedence " + toks.get(i + 2).text + "`, `" + t + "` is not `above X`, `below X`, `with X` or `assoc left|right|none`");
                    }
                }
                if (relation == null) {
                    throw new IllegalStateException("HL-E-PRECEDENCE: `def precedence " + toks.get(i + 2).text + "` needs `above X`, `below X` or `with X`");
                }
                pending.put(toks.get(i + 2).text, new String[]{relation, ref, assoc});
            }
        }
        Map<String, int[]> declared = new LinkedHashMap<>();// name -> {level, right}
        int guard = pending.size() + 1;
        while (!pending.isEmpty() && guard-- > 0) {
            for (java.util.Iterator<Map.Entry<String, String[]>> it = pending.entrySet().iterator(); it.hasNext();) {
                Map.Entry<String, String[]> e = it.next();
                Integer base = groupLevel(e.getValue()[1], declared);
                if (base == null) {
                    continue;
                }
                int level = base + (e.getValue()[0].equals("above") ? 10 : e.getValue()[0].equals("below") ? -10 : 0);
                declared.put(e.getKey(), new int[]{level, "right".equals(e.getValue()[2]) ? 1 : 0});
                it.remove();
            }
        }
        if (!pending.isEmpty()) {
            Map.Entry<String, String[]> e = pending.entrySet().iterator().next();
            throw new IllegalStateException("HL-E-PRECEDENCE: `def precedence " + e.getKey() + "` refers to `" + e.getValue()[1] + "`, which is no group (declared in a cycle, or unknown)");
        }
        return declared;
    }

    private static boolean isOperatorSpelling(String sp) {
        if (sp.isEmpty()) {
            return false;
        }
        for (char c : sp.toCharArray()) {
            if ("&|+-*/^~!<=>$#%:?".indexOf(c) < 0) {
                return false;
            }
        }
        return true;
    }

    /** the method a user binary operator spelling becomes (the backend looks an operator up by the names of its characters: `<+>` is `ltplusgt`) */
    private static String symbolMethodName(String sp) {
        String[][] names = {{"&", "amp"}, {"|", "pipe"}, {"+", "plus"}, {"-", "minus"}, {"*", "mul"}, {"/", "div"}, {"^", "xor"}, {"~", "tilde"},
            {"!", "not"}, {"<", "lt"}, {"=", "eq"}, {">", "gt"}, {"$", "$"}, {"#", "sharp"}, {"%", "mod"}, {":", "column"}, {"?", "excl"}};
        StringBuilder sb = new StringBuilder();
        for (char c : sp.toCharArray()) {
            for (String[] n : names) {
                if (n[0].charAt(0) == c) {
                    sb.append(n[1]);
                }
            }
        }
        return sb.toString();
    }

    private static String spellingOf(List<Tok> p, int from, int to) {
        StringBuilder sb = new StringBuilder();
        for (int k = from; k < to; k++) {
            sb.append(p.get(k).text);
        }
        return sb.toString();
    }

    private static final Set<String> STANDARD_PREFIX = new HashSet<>(java.util.Arrays.asList("-", "+", "!", "~", "++", "--", "|"));

    /** a prefix spelling the language does not have: `-this` stays the `minus` method, `|` is the around form */
    private static boolean isUserPrefixSpelling(String sp) {
        return isOperatorSpelling(sp) && !STANDARD_PREFIX.contains(sp);
    }

    /** the binary operators of the project that the tokenizer does not know yet, for the language to declare before parsing; null when there are none */
    public static List<UserInfix> userInfixOperators() {
        Map<String, UserInfix> m = USER_INFIX.get();
        return m == null || m.isEmpty() ? null : new ArrayList<>(m.values());
    }


    private static final Map<String, String> OPERATOR_METHODS = new HashMap<>();

    static {
        String[][] m = {{"+", "plus"}, {"-", "minus"}, {"*", "mul"}, {"/", "div"}, {"%", "rem"}, {"<", "lt"}, {">", "gt"},
            {"<=", "le"}, {">=", "ge"}, {"^", "xor"}, {"^^", "pow"}, {"&", "amp"}, {"|", "pipe"}};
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
        } else if (p.size() >= 3 && p.get(0).text.equals("this") && !p.get(1).text.equals("[") && !allSymbols(p, 1, p.size())) {
            StringBuilder op = new StringBuilder();
            int k = 1;
            while (k < p.size() && !p.get(k).word) {
                op.append(p.get(k).text);
                k++;
            }
            name = OPERATOR_METHODS.get(op.toString());
            if (name == null && isOperatorSpelling(op.toString())) {
                name = symbolMethodName(op.toString());// a symbol of the user's own: declared to the parser by beginProject
            }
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
        } else if (p.size() >= 2 && p.get(p.size() - 1).text.equals("this") && allSymbols(p, 0, p.size() - 1) && isUserPrefixSpelling(spellingOf(p, 0, p.size() - 1))) {
            // prefix `(~~ this)`: a symbol of the user's own in front of the operand; the method is named by its characters
            name = symbolMethodName(spellingOf(p, 0, p.size() - 1));
        } else if (p.size() >= 2 && p.get(0).text.equals("this") && !p.get(1).text.equals("[") && allSymbols(p, 1, p.size())) {
            // postfix `(this !)`: the member `postfixBang()`; the use `n!` is rewritten to `n.postfixBang()`
            name = "postfix" + symbolName(p, 1, p.size());
        } else if (p.size() >= 3 && p.get(0).text.equals("|") && p.get(1).text.equals("this") && p.get(2).text.equals("|")) {
            name = "aroundBars";// `(| this |)`: `|x|` is `(x).aroundBars()`
        } else if (p.size() >= 4 && p.get(0).text.equals("this") && p.get(1).text.equals("[") && p.get(p.size() - 1).text.equals("]")) {
            // mixfix `(this [ Int , Int ])`: `m[i, j]` is the index operation with two indexes
            name = "getAt";
            StringBuilder params = new StringBuilder();
            int idx = 0;
            int q = open + 3;
            int stop = close - 1;
            while (q < stop) {
                int te = typeEnd(toks, q);
                if (te == q || te > stop) {
                    return from;
                }
                String type = typeText(text.substring(toks.get(q).start, toks.get(te - 1).end));
                String pn = idx == 0 ? "value" : "value" + (idx + 1);
                if (te < stop && toks.get(te).word) {
                    pn = toks.get(te).text;
                    te++;
                }
                params.append(idx > 0 ? ", " : "").append(type).append(' ').append(pn);
                idx++;
                q = te;
                if (q < stop && toks.get(q).text.equals(",")) {
                    q++;
                }
            }
            paramType = params.toString();
            paramName = "";
        } else {
            return from;
        }
        Tok def = toks.get(from);
        String returnType = typeText(text.substring(toks.get(i).start, toks.get(retEnd - 1).end));
        if (close + 2 < toks.size() && toks.get(close + 1).word && toks.get(close + 1).text.equals("in") && toks.get(close + 2).word) {
            close += 2;// `in group`: read by beginProject, not part of the method
        }
        edit(edits, def.start, toks.get(close).end, "fun " + returnType + " " + name + "(" + (paramType == null ? "" : paramType + (paramName.isEmpty() ? "" : " " + paramName)) + ")");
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

    /** the closer of the `[`, `{` or `(` at `open`, nesting of that one kind only */
    private static int matchingKind(List<Tok> toks, int open) {
        String o = toks.get(open).text;
        String c = o.equals("[") ? "]" : o.equals("{") ? "}" : ")";
        int depth = 0;
        for (int i = open; i < toks.size(); i++) {
            if (toks.get(i).text.equals(o)) {
                depth++;
            } else if (toks.get(i).text.equals(c)) {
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
        if (true) {
            return;// `@value` is an extension now (net.hl.compiler.ext): a Java record, which has equals/hashCode/toString itself
        }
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
            int bodyEnd = toks.get(b).text.equals("{") ? matchingBrace(toks, b) : -1;
            String body = bodyEnd > b ? text.substring(toks.get(b).end, toks.get(bodyEnd).start) : "";
            if (!java.util.regex.Pattern.compile("\\bfun\\s+(?:\\w+\\s+)?toString\\s*\\(").matcher(body).find()) {
                // `Pt(x=1, y=2)`, the form of a record
                StringBuilder ts = new StringBuilder("fun String toString() { return \"" + name + "(\"");
                for (int k = 0; k < fields.size(); k++) {
                    ts.append(" + \"").append(k > 0 ? ", " : "").append(fields.get(k)).append("=\" + ").append(fields.get(k));
                }
                code += ts.append(" + \")\"; } ").toString();
            }
            boolean semi = toks.get(b).text.equals(";");
            boolean hasHeritage = false;
            for (int q = close + 1; q < b; q++) {
                hasHeritage |= toks.get(q).text.equals(":");
            }
            // a value class implements the marker `===` looks for
            edit(edits, toks.get(b).start, toks.get(b).end,
                    (hasHeritage ? ", net.hl.lang.ValueObject " : " : net.hl.lang.ValueObject ") + "{ " + code + (semi ? "}" : ""));
        }
    }

    /**
     * `fun R f(A a, B b = e)`: the backend has no default values, so each shorter parameter list becomes an overload that calls the full
     * one with the defaults (`fun R f(A a) { return f(a, e); }`), written before the declaration with the same modifiers. Constructors
     * (`fun this(...)`) delegate with `this(...)`. Extension functions are not covered.
     */
    private static void defaultParameters(List<Tok> toks, int headerEnd, String text, List<String[]> edits) {
        for (int i = 0; i + 2 < toks.size(); i++) {
            Tok f = toks.get(i);
            if (f.start < headerEnd || !f.word || !f.text.equals("fun") || (i > 0 && toks.get(i - 1).text.equals("."))) {
                continue;
            }
            int open = i + 1;
            while (open < toks.size() && !toks.get(open).text.equals("(") && !toks.get(open).text.equals("{") && !toks.get(open).text.equals(";")) {
                open++;
            }
            if (open >= toks.size() || !toks.get(open).text.equals("(") || open == i + 1) {
                continue;
            }
            Tok nameTok = toks.get(open - 1);
            if (!nameTok.word || (open - 2 > i && toks.get(open - 2).text.equals("."))) {
                continue;
            }
            int close = matching(toks, open);
            if (close < 0) {
                continue;
            }
            // split the parameters at top-level commas
            List<int[]> params = new ArrayList<>();// token index range [from, to) of each parameter
            int depth = 0;
            int from = open + 1;
            for (int k = open + 1; k <= close; k++) {
                String x = toks.get(k).text;
                if (x.equals("(") || x.equals("[") || x.equals("{") || x.equals("<")) {
                    depth++;
                } else if (x.equals(")") || x.equals("]") || x.equals("}") || x.equals(">")) {
                    if (k == close) {
                        if (k > from) {
                            params.add(new int[]{from, k});
                        }
                    } else {
                        depth--;
                    }
                } else if (x.equals(",") && depth == 0) {
                    params.add(new int[]{from, k});
                    from = k + 1;
                }
            }
            int[] eq = new int[params.size()];
            int firstDefault = -1;
            for (int k = 0; k < params.size(); k++) {
                eq[k] = -1;
                int d = 0;
                for (int q = params.get(k)[0]; q < params.get(k)[1]; q++) {
                    String x = toks.get(q).text;
                    if (x.equals("(") || x.equals("<") || x.equals("[")) {
                        d++;
                    } else if (x.equals(")") || x.equals(">") || x.equals("]")) {
                        d--;
                    } else if (x.equals("=") && d == 0) {
                        eq[k] = q;
                        break;
                    }
                }
                if (eq[k] >= 0 && firstDefault < 0) {
                    firstDefault = k;
                }
            }
            if (firstDefault < 0) {
                continue;
            }
            for (int k = firstDefault; k < params.size(); k++) {
                if (eq[k] < 0) {
                    firstDefault = -2;// a required parameter after a default one: not supported
                }
            }
            if (firstDefault < 0) {
                continue;
            }
            boolean ctor = nameTok.text.equals("this") && open - 1 == i + 1;
            String ret = open - 1 > i + 1 ? text.substring(toks.get(i + 1).start, toks.get(open - 2).end) : "";
            boolean isVoid = ret.equals("Void") || ret.equals("void");
            // modifiers written as annotations before `fun`
            int declStart = i;
            while (declStart >= 2 && toks.get(declStart - 1).word && toks.get(declStart - 2).text.equals("@")) {
                declStart -= 2;
            }
            String mods = declStart < i ? text.substring(toks.get(declStart).start, f.start) : "";
            StringBuilder modWords = new StringBuilder();
            java.util.regex.Matcher mm = java.util.regex.Pattern.compile("@(\\w+)").matcher(mods);
            while (mm.find()) {
                if (MODIFIERS.contains(mm.group(1))) {
                    modWords.append(mm.group(1)).append(' ');
                }
            }
            List<String> names = new ArrayList<>();
            List<String> decls = new ArrayList<>();
            List<String> defaults = new ArrayList<>();
            for (int k = 0; k < params.size(); k++) {
                int end = eq[k] >= 0 ? eq[k] : params.get(k)[1];
                decls.add(typeText(text.substring(toks.get(params.get(k)[0]).start, toks.get(end - 1).end)));
                names.add(toks.get(end - 1).text);
                defaults.add(eq[k] >= 0 ? text.substring(toks.get(eq[k] + 1).start, toks.get(params.get(k)[1] - 1).end) : null);
            }
            StringBuilder out = new StringBuilder();
            String target = ctor ? "this" : nameTok.text;
            for (int n = firstDefault; n < params.size(); n++) {
                out.append(modWords);
                out.append(ctor ? "init" : "fun " + typeText(ret) + " " + nameTok.text).append('(');
                for (int k = 0; k < n; k++) {
                    out.append(k > 0 ? ", " : "").append(decls.get(k));
                }
                out.append(") { ").append(isVoid || ctor ? "" : "return ").append(target).append('(');
                for (int k = 0; k < params.size(); k++) {
                    out.append(k > 0 ? ", " : "").append(k < n ? names.get(k) : defaults.get(k));
                }
                out.append("); } ");
            }
            edit(edits, toks.get(declStart).start, toks.get(declStart).start, out.toString());
            for (int k = firstDefault; k < params.size(); k++) {
                edit(edits, toks.get(eq[k]).start, toks.get(params.get(k)[1] - 1).end, "");
            }
        }
    }

    /**
     * `Type::name` is a lambda whose arity comes from the method: a static method of n parameters gives `(a1..an) -> Type.name(a1..an)`,
     * an instance method of k parameters `(a1..ak+1) -> a1.name(a2..ak+1)`, and `Type::new` the constructor's. The method is looked up in the
     * classes of the text itself and, for a library class, through reflection on the imports (`java.lang` and `java.util` implied). A name that
     * cannot be found is left as written, for the backend to reject.
     */
    private static void methodReferences(List<Tok> toks, int headerEnd, String text, List<String[]> edits) {
        boolean any = false;
        for (int k = 1; k + 1 < toks.size(); k++) {
            any |= toks.get(k).text.equals(":") && toks.get(k + 1).text.equals(":") && toks.get(k).end == toks.get(k + 1).start;
        }
        if (!any) {
            return;
        }
        Map<String, Map<String, java.util.Set<String>>> own = methodIndex(toks);
        List<String> imports = new ArrayList<>();
        for (int i = 0; i + 1 < toks.size(); i++) {
            if (toks.get(i).word && toks.get(i).text.equals("import") && toks.get(i + 1).word) {
                int j = i + 1;
                while (j < toks.size() && !toks.get(j).text.equals(";")) {
                    j++;
                }
                if (j < toks.size()) {
                    imports.add(text.substring(toks.get(i + 1).start, toks.get(j - 1).end).replace(" ", ""));
                }
            }
        }
        imports.add("java.lang.*");
        imports.add("java.util.*");
        imports.add("java.util.function.*");
        imports.add("java.util.stream.*");
        for (int k = 1; k + 2 < toks.size(); k++) {
            if (!(toks.get(k).text.equals(":") && toks.get(k + 1).text.equals(":") && toks.get(k).end == toks.get(k + 1).start)
                    || !toks.get(k - 1).word || !toks.get(k + 2).word || toks.get(k - 1).start < headerEnd) {
                continue;
            }
            String type = toks.get(k - 1).text;
            String method = toks.get(k + 2).text;
            if (!Character.isUpperCase(type.charAt(0)) || (k >= 2 && toks.get(k - 2).text.equals("."))) {
                continue;// `obj::name` and `pkg.Type::name`: the receiver's type is not known here
            }
            java.util.Set<String> forms = new java.util.TreeSet<>();
            Map<String, java.util.Set<String>> ms = own.get(type);
            if (ms != null && ms.containsKey(method)) {
                forms.addAll(ms.get(method));
            } else if (ms == null) {
                String boxed = PRIMITIVE.containsKey(type) ? BOXED.get(type) : type;
                Class<?> c = null;
                for (String im : imports) {
                    String cn = im.endsWith(".*") ? im.substring(0, im.length() - 1) + boxed : im.endsWith("." + boxed) ? im : null;
                    if (cn == null) {
                        continue;
                    }
                    try {
                        c = Class.forName(cn);
                        break;
                    } catch (Throwable e) {
                        // next import
                    }
                }
                if (c != null) {
                    if (method.equals("new")) {
                        for (java.lang.reflect.Constructor<?> ct : c.getConstructors()) {
                            forms.add("s" + ct.getParameterCount());
                        }
                    } else {
                        for (java.lang.reflect.Method me : c.getMethods()) {
                            if (me.getName().equals(method)) {
                                forms.add((java.lang.reflect.Modifier.isStatic(me.getModifiers()) ? "s" : "i") + me.getParameterCount());
                            }
                        }
                    }
                }
            }
            if (forms.isEmpty()) {
                continue;
            }
            // prefer the form with the fewest lambda arguments
            String best = null;
            int bestN = Integer.MAX_VALUE;
            for (String f : forms) {
                int n = Integer.parseInt(f.substring(1)) + (f.charAt(0) == 'i' ? 1 : 0);
                if (n < bestN || (n == bestN && f.charAt(0) == 's')) {
                    best = f;
                    bestN = n;
                }
            }
            // `String::length` names its receiver type, so the lambda may carry it: `Comparator.comparing(String::length).reversed()`
            // has no target type to give the parameter one. A generic type stays untyped (a raw parameter would erase its arguments).
            boolean typedReceiver = best.charAt(0) == 'i' && bestN == 1 && !method.equals("new") && !genericTypeIn(toks, type, imports);
            StringBuilder params = new StringBuilder("(");
            StringBuilder args = new StringBuilder();
            for (int n = 1; n <= bestN; n++) {
                params.append(n > 1 ? ", " : "");
                if (n == 1 && typedReceiver) {
                    params.append(typeText(type)).append(' ');
                }
                params.append("$a").append(n);
            }
            params.append(") -> ");
            if (method.equals("new")) {
                for (int n = 1; n <= bestN; n++) {
                    args.append(n > 1 ? ", " : "").append("$a").append(n);
                }
                params.append(typeText(type)).append('(').append(args).append(')');
            } else if (best.charAt(0) == 's') {
                for (int n = 1; n <= bestN; n++) {
                    args.append(n > 1 ? ", " : "").append("$a").append(n);
                }
                params.append(typeText(type)).append('.').append(method).append('(').append(args).append(')');
            } else {
                for (int n = 2; n <= bestN; n++) {
                    args.append(n > 2 ? ", " : "").append("$a").append(n);
                }
                params.append("$a1.").append(method).append('(').append(args).append(')');
            }
            edit(edits, toks.get(k - 1).start, toks.get(k + 2).end, params.toString());
            k += 2;
        }
    }

    /** true when the type is declared in the text with type parameters, or is a library class that has some */
    private static boolean genericTypeIn(List<Tok> toks, String type, java.util.Collection<String> imports) {
        for (int i = 0; i + 2 < toks.size(); i++) {
            if (toks.get(i).word && (toks.get(i).text.equals("class") || toks.get(i).text.equals("interface")) && toks.get(i + 1).text.equals(type)) {
                return toks.get(i + 2).text.equals("<");
            }
        }
        String boxed = PRIMITIVE.containsKey(type) ? BOXED.get(type) : type;
        for (String im : imports) {
            String cn = im.endsWith(".*") ? im.substring(0, im.length() - 1) + boxed : im.endsWith("." + boxed) ? im : null;
            if (cn == null) {
                continue;
            }
            try {
                return Class.forName(cn).getTypeParameters().length > 0;
            } catch (Throwable e) {
                // next import
            }
        }
        return true;
    }

    /** class -> method -> arities (static: "s" + n, instance: "i" + n), read from the declarations of the text; "new" holds the constructors */
    private static Map<String, Map<String, java.util.Set<String>>> methodIndex(List<Tok> toks) {
        Map<String, Map<String, java.util.Set<String>>> own = new HashMap<>();
        for (int i = 0; i + 2 < toks.size(); i++) {
            if (!toks.get(i).word || !(toks.get(i).text.equals("class") || toks.get(i).text.equals("interface")) || !toks.get(i + 1).word) {
                continue;
            }
            String cn = toks.get(i + 1).text;
            int b = i + 2;
            while (b < toks.size() && !toks.get(b).text.equals("{") && !toks.get(b).text.equals(";")) {
                b++;
            }
            if (b >= toks.size() || !toks.get(b).text.equals("{")) {
                continue;
            }
            int ctorArity = 0;
            if (toks.get(i + 2).text.equals("(")) {
                int c = matching(toks, i + 2);
                ctorArity = c < 0 ? 0 : countParams(toks, i + 2, c);
            }
            Map<String, java.util.Set<String>> ms = own.computeIfAbsent(cn, x -> new HashMap<>());
            ms.computeIfAbsent("new", x -> new java.util.HashSet<>()).add("s" + ctorArity);
            int end = matchingBrace(toks, b);
            int depth = 0;
            for (int k = b; k < (end < 0 ? toks.size() : end); k++) {
                String x = toks.get(k).text;
                if (x.equals("{")) {
                    depth++;
                } else if (x.equals("}")) {
                    depth--;
                } else if (depth == 1 && toks.get(k).word && x.equals("fun")) {
                    int open = k + 1;
                    while (open < toks.size() && !toks.get(open).text.equals("(") && !toks.get(open).text.equals("{")) {
                        open++;
                    }
                    if (open >= toks.size() || !toks.get(open).text.equals("(")) {
                        continue;
                    }
                    int close = matching(toks, open);
                    if (close < 0) {
                        continue;
                    }
                    String name = toks.get(open - 1).text;
                    boolean stat = false;
                    for (int q = k - 1; q >= 1 && toks.get(q).word && toks.get(q - 1).text.equals("@"); q -= 2) {
                        stat |= toks.get(q).text.equals("static");
                    }
                    int n = countParams(toks, open, close);
                    ms.computeIfAbsent(name, y -> new java.util.HashSet<>()).add((stat ? "s" : "i") + n);
                    if (name.equals("this")) {
                        ms.computeIfAbsent("new", y -> new java.util.HashSet<>()).add("s" + n);
                    }
                }
            }
        }
        return own;
    }

    private static int countParams(List<Tok> toks, int open, int close) {
        if (close == open + 1) {
            return 0;
        }
        int n = 1;
        int depth = 0;
        for (int k = open + 1; k < close; k++) {
            String x = toks.get(k).text;
            if (x.equals("(") || x.equals("<") || x.equals("[")) {
                depth++;
            } else if (x.equals(")") || x.equals(">") || x.equals("]")) {
                depth--;
            } else if (x.equals(",") && depth == 0) {
                n++;
            }
        }
        return n;
    }

    /** `recv.#(nameExpr)(args)` is the explicit dynamic call (D7.13): `dynamicCall(recv, nameExpr, args)`, resolved at run time by name and arity. */
    /**
     * `new T(args)` is a legacy alias of `T(args)` (HL-GRAMMAR §6.5): the keyword goes, and explicit type arguments move to the declaration
     * (`var l = new ArrayList<String>()` is `var ArrayList<String> l = ArrayList()`). `new T(args) { members }` is an anonymous class, which the
     * backend does not have yet: `HL-E-ANON-CLASS` says so instead of a parse error.
     */
    /**
     * Java array creation: `new int[5]` is `int[5]()`, `new int[2][3]` is `int[2][3]()`, and `new T[]{a, b}` (nested braces for
     * more dimensions) is the array literal `((T[]) [a, b])`.
     */
    private static void javaArrayCreation(List<Tok> toks, int headerEnd, String text, List<String[]> edits) {
        for (int i = 0; i + 3 < toks.size(); i++) {
            Tok n = toks.get(i);
            if (!n.word || !n.text.equals("new") || n.start < headerEnd || i > 0 && toks.get(i - 1).text.equals(".") || !toks.get(i + 1).word) {
                continue;
            }
            int q = i + 1;
            while (q + 2 < toks.size() && toks.get(q + 1).text.equals(".") && toks.get(q + 2).word) {
                q += 2;
            }
            int k = q + 1;
            // `new Int![3]`, `new Int![]{1,2}`: the explicit non-null spelling of the element type is the primitive one
            if (k + 1 < toks.size() && toks.get(k).text.equals("!") && toks.get(k).start == toks.get(q).end && toks.get(k + 1).text.equals("[")) {
                k++;
            }
            int dims = 0;
            int filled = 0;
            int lastClose = -1;
            while (k < toks.size() && toks.get(k).text.equals("[")) {
                int c = matchingKind(toks, k);
                if (c < 0) {
                    break;
                }
                dims++;
                if (c > k + 1) {
                    filled++;
                }
                lastClose = c;
                k = c + 1;
            }
            if (dims == 0) {
                continue;
            }
            String type = text.substring(toks.get(i + 1).start, toks.get(q).end);
            if (PRIMITIVE.containsKey(type)) {
                type = PRIMITIVE.get(type);// `new Int[]{1,2}` is `int[]`: the cast below is outside the per-token rewrite
            }
            if (filled == 0 && k < toks.size() && toks.get(k).text.equals("{")) {
                int close = matchingKind(toks, k);
                if (close < 0) {
                    continue;
                }
                StringBuilder arr = new StringBuilder();
                for (int d = 0; d < dims; d++) {
                    arr.append("[]");
                }
                edit(edits, n.start, toks.get(k).end, "((" + type + arr + ") [");
                for (int m = k + 1; m < close; m++) {
                    if (toks.get(m).text.equals("{")) {
                        edit(edits, toks.get(m).start, toks.get(m).end, "[");
                    } else if (toks.get(m).text.equals("}")) {
                        edit(edits, toks.get(m).start, toks.get(m).end, "]");
                    }
                }
                edit(edits, toks.get(close).start, toks.get(close).end, "])");
                i = close;
            } else if (filled == dims && (PRIMITIVE.containsValue(type) || PRIMITIVE.containsKey(type))) {
                edit(edits, n.start, toks.get(i + 1).start, "");
                edit(edits, toks.get(lastClose).start, toks.get(lastClose).end, "]()");
                i = lastClose;
            } else if (filled == dims && dims <= 3) {
                // `String[2]()` would be an index of the name `String`: a reference element type goes through reflection, which javac checks as a cast
                StringBuilder arr = new StringBuilder();
                StringBuilder sizes = new StringBuilder();
                for (int d = 0; d < dims; d++) {
                    arr.append("[]");
                }
                int at = k - 1;
                List<String> parts = new ArrayList<>();
                int cursor = i + 1 + (q - i);
                for (int m = q + 1; m < k; m++) {
                    if (toks.get(m).text.equals("[")) {
                        int c = matchingKind(toks, m);
                        parts.add(text.substring(toks.get(m).end, toks.get(c).start));
                        m = c;
                    }
                }
                String raw = type.indexOf('<') > 0 ? type.substring(0, type.indexOf('<')) : type;
                edit(edits, n.start, toks.get(lastClose).end,
                        "((" + type + arr + ") java.lang.reflect.Array.newInstance(" + raw + ".class, " + String.join(", ", parts) + "))");
                i = lastClose;
            }
        }
    }

    /**
     * Array declarators (HL-DIALECT-V1-DECISIONS row 3): `int[] x(1,2,3);` declares and initializes with the elements, `int[3] x(0);` fills
     * and `int[3] x;` allocates. A dimension present means the single argument is a fill value; absent, the arguments are the elements.
     */
    /** a one-dimension array of `size`: `int[3]()` for a primitive, reflection for a reference type (`String[3]()` would index the name `String`) */
    private static String newArrayText(String type, String size) {
        if (PRIMITIVE.containsValue(type)) {
            return type + "[" + size + "]()";
        }
        String raw = type.indexOf('<') > 0 ? type.substring(0, type.indexOf('<')) : type;
        return "((" + type + "[]) java.lang.reflect.Array.newInstance(" + raw + ".class, " + size + "))";
    }

    private static void arrayDeclarators(List<Tok> toks, int headerEnd, String text, List<String[]> edits) {
        for (int i = 0; i + 4 < toks.size(); i++) {
            Tok t = toks.get(i);
            if (!t.word || t.start < headerEnd || !(PRIMITIVE.containsValue(t.text) || Character.isUpperCase(t.text.charAt(0)))) {
                continue;
            }
            if (i > 0 && !List.of(";", "{", "}").contains(toks.get(i - 1).text)) {
                continue;
            }
            if (!toks.get(i + 1).text.equals("[")) {
                continue;
            }
            int c = matchingKind(toks, i + 1);
            if (c < 0 || c + 2 >= toks.size() || !toks.get(c + 1).word || toks.get(c + 1).text.equals("is")) {
                continue;
            }
            Tok name = toks.get(c + 1);
            Tok next = toks.get(c + 2);
            boolean dim = c > i + 2;
            String type = PRIMITIVE.containsKey(t.text) ? PRIMITIVE.get(t.text) : t.text;// `Int[] a(1,2)` is an `int[]`
            String dimText = dim ? text.substring(toks.get(i + 1).end, toks.get(c).start) : "";
            if (next.text.equals("(")) {
                int close = matching(toks, c + 2);
                if (close < 0 || close + 1 >= toks.size() || !toks.get(close + 1).text.equals(";")) {
                    continue;
                }
                String args = text.substring(next.end, toks.get(close).start);
                if (dim) {
                    edit(edits, t.start, toks.get(close + 1).end, type + "[] " + name.text + " = " + newArrayText(type, dimText) + "; java.util.Arrays.fill(" + name.text + ", " + args + ");");
                } else {
                    edit(edits, t.start, toks.get(close + 1).end, type + "[] " + name.text + " = ((" + type + "[]) [" + args + "]);");
                }
                i = close + 1;
            } else if (dim && next.text.equals(";")) {
                edit(edits, t.start, next.end, type + "[] " + name.text + " = " + newArrayText(type, dimText) + ";");
                i = c + 2;
            }
        }
    }

    /**
     * Java spellings of the pattern forms: `x instanceof T v` is `x is T v`, and a switch label `case T v when g ->` is `case is T v if g ->`
     * (a type followed by a binding name; a bare constant such as `case RED:` is left alone).
     */
    private static void javaPatterns(List<Tok> toks, int headerEnd, List<String[]> edits) {
        for (int i = 0; i < toks.size(); i++) {
            Tok t = toks.get(i);
            if (!t.word || t.start < headerEnd) {
                continue;
            }
            if (t.text.equals("instanceof") && (i == 0 || !toks.get(i - 1).text.equals("."))) {
                edit(edits, t.start, t.end, "is");
            } else if (t.text.equals("case") && i + 3 < toks.size()) {
                Tok ty = toks.get(i + 1);
                Tok nm = toks.get(i + 2);
                Tok after = toks.get(i + 3);
                if (ty.word && nm.word && Character.isUpperCase(ty.text.charAt(0)) && Character.isLowerCase(nm.text.charAt(0))
                        && !nm.text.equals("if") && !nm.text.equals("when") && !nm.text.equals("is")
                        && (after.text.equals("->") || after.text.equals("-") || after.text.equals(":") || after.word && (after.text.equals("when") || after.text.equals("if")))) {
                    edit(edits, t.start, t.end, "");// the legacy switch has `is` clauses of its own, see the `case is` rule above
                    edit(edits, ty.start, ty.end, "is " + ty.text);
                    if (after.word && after.text.equals("when")) {
                        edit(edits, after.start, after.end, "if");
                    }
                }
            }
        }
    }

    /**
     * The map literal `[k: v, k2: v2]` and the empty `[:]` (HL-DIALECT-V1-DECISIONS §13) are `HDefaults.mapOf(k, v, k2, v2)`:
     * an insertion-ordered map typed by its entries. A `[` that follows an operand is an index, and a `:` after an unclosed `?`
     * belongs to a ternary, so neither makes a map.
     */
    private static void mapLiterals(List<Tok> toks, int headerEnd, List<String[]> edits) {
        for (int k = 0; k < toks.size(); k++) {
            Tok open = toks.get(k);
            if (!open.text.equals("[") || open.start < headerEnd) {
                continue;
            }
            Tok prev = k > 0 ? toks.get(k - 1) : null;
            boolean afterOperand = prev != null && (prev.word && !java.util.Arrays.asList("return", "in", "is", "case", "if", "while", "else", "yield", "throw", "step", "count", "by").contains(prev.text)
                    || prev.text.equals(")") || prev.text.equals("]") || prev.text.equals("}") || prev.text.equals("!")
                    || prev.text.charAt(0) == '"' || prev.text.charAt(0) == '\'' || Character.isDigit(prev.text.charAt(0)));
            if (afterOperand) {
                continue;
            }
            int close = matchingKind(toks, k);
            if (close < 0) {
                continue;
            }
            if (k + 2 == close && toks.get(k + 1).text.equals(":")) {
                edit(edits, open.start, toks.get(close).end, "HDefaults.mapOf()");
                continue;
            }
            List<Integer> colons = new ArrayList<>();
            boolean elementHasColon = false;
            boolean ok = true;
            int depth = 0;
            int questions = 0;
            for (int q = k + 1; q < close && ok; q++) {
                String x = toks.get(q).text;
                if (x.equals("(") || x.equals("[") || x.equals("{")) {
                    depth++;
                } else if (x.equals(")") || x.equals("]") || x.equals("}")) {
                    depth--;
                } else if (depth == 0) {
                    if (x.equals("?")) {
                        questions++;
                    } else if (x.equals(":")) {
                        if (questions > 0) {
                            questions--;
                        } else if (elementHasColon) {
                            ok = false;
                        } else {
                            elementHasColon = true;
                            colons.add(q);
                        }
                    } else if (x.equals(",")) {
                        if (!elementHasColon) {
                            ok = false;// a mixed list: `[a: 1, b]` is not a map
                        }
                        elementHasColon = false;
                        questions = 0;
                    } else if (x.equals("->") || x.equals("-") && q + 1 < close && toks.get(q + 1).text.equals(">")) {
                        ok = false;// a lambda body
                    }
                }
            }
            if (!ok || colons.isEmpty() || !elementHasColon) {
                continue;
            }
            edit(edits, open.start, open.end, "HDefaults.mapOf(");
            for (int c : colons) {
                edit(edits, toks.get(c).start, toks.get(c).end, ",");
            }
            edit(edits, toks.get(close).start, toks.get(close).end, ")");
        }
    }

    private static int swapCounter;

    /** `a <=> b;` swaps two assignable expressions (HL-DIALECT-V1-DECISIONS §14): `{ var t = a; a = b; b = t; }` */
    private static void swapStatements(List<Tok> toks, int headerEnd, String text, List<String[]> edits) {
        for (int k = 1; k + 1 < toks.size(); k++) {
            Tok le = toks.get(k);
            if (le.start < headerEnd || !text.startsWith("<=>", le.start)) {
                continue;
            }
            int opEnd = le.start + 3;
            int after = k + 1;
            while (after < toks.size() && toks.get(after).start < opEnd) {
                after++;
            }
            int from = k - 1;
            int depth = 0;
            while (from >= 0) {
                String x = toks.get(from).text;
                if (x.equals(")") || x.equals("]") || x.equals("}")) {
                    depth++;
                } else if (x.equals("(") || x.equals("[") || x.equals("{")) {
                    if (depth == 0) {
                        break;
                    }
                    depth--;
                } else if (depth == 0 && x.equals(";")) {
                    break;
                }
                from--;
            }
            from++;
            int to = after;
            depth = 0;
            while (to < toks.size()) {
                String x = toks.get(to).text;
                if (x.equals("(") || x.equals("[") || x.equals("{")) {
                    depth++;
                } else if (x.equals(")") || x.equals("]") || x.equals("}")) {
                    if (depth == 0) {
                        break;
                    }
                    depth--;
                } else if (depth == 0 && x.equals(";")) {
                    break;
                }
                to++;
            }
            if (from >= k || to <= after) {
                continue;
            }
            String l = text.substring(toks.get(from).start, toks.get(k - 1).end);
            String r = text.substring(toks.get(after).start, toks.get(to - 1).end);
            String tmp = "__swap" + (++swapCounter);
            int end = to < toks.size() && toks.get(to).text.equals(";") ? toks.get(to).end : toks.get(to - 1).end;
            edit(edits, toks.get(from).start, end, "{ var " + tmp + " = " + l + "; " + l + " = " + r + "; " + r + " = " + tmp + "; }");
            k = to;
        }
    }

    /**
     * `@const`, `@readonly` and `@val` (HL-DIALECT-V1-DECISIONS 7.2) on a variable or field are `@final`: the assignment javac refuses is the check
     * (shallow: the deep `@const` and array immutability are not enforced). On a type, a function or an `@immutable` they carry no check and are dropped.
     */
    private static void immutabilityAnnotations(List<Tok> toks, int headerEnd, List<String[]> edits) {
        int braces = 0;
        for (int i = 0; i + 2 < toks.size(); i++) {
            Tok at = toks.get(i);
            Tok name = toks.get(i + 1);
            if (at.text.equals("{")) {
                braces++;
            } else if (at.text.equals("}")) {
                braces--;
            }
            if (!at.text.equals("@") || at.start < headerEnd || !name.word || name.start != at.end
                    || !(name.text.equals("const") || name.text.equals("readonly") || name.text.equals("val") || name.text.equals("immutable"))) {
                continue;
            }
            int j = i + 2;
            while (j + 1 < toks.size() && toks.get(j).text.equals("@") && toks.get(j + 1).word) {
                j += 2;
                if (j < toks.size() && toks.get(j).text.equals("(")) {
                    int c = matching(toks, j);
                    j = c < 0 ? toks.size() : c + 1;
                }
            }
            boolean declaresMember = j < toks.size() && toks.get(j).word
                    && List.of("type", "class", "interface", "enum", "fun", "def", "abstract").contains(toks.get(j).text);
            if (name.text.equals("immutable") || declaresMember || braces == 0) {
                // a top-level variable is a field of the module class that the generated `main` assigns: `final` would refuse that
                edit(edits, at.start, name.end, "");
            } else {
                edit(edits, name.start, name.end, "final");
            }
        }
    }

    private static void newExpressions(List<Tok> toks, int headerEnd, String text, List<String[]> edits) {
        for (int i = 0; i + 2 < toks.size(); i++) {
            Tok n = toks.get(i);
            if (!n.word || !n.text.equals("new") || n.start < headerEnd || i > 0 && toks.get(i - 1).text.equals(".") || !toks.get(i + 1).word) {
                continue;
            }
            // the type: a qualified name with optional type arguments, then `(`
            int q = i + 1;
            while (q + 2 < toks.size() && toks.get(q + 1).text.equals(".") && toks.get(q + 2).word) {
                q += 2;
            }
            int typeEnd = q;
            int close = -1;
            if (q + 2 < toks.size() && toks.get(q + 1).text.equals("<") && toks.get(q + 2).text.equals(">")) {
                edit(edits, toks.get(q + 1).start, toks.get(q + 2).end, "");// the diamond: the arguments (or the target) tell the type
                typeEnd = q + 2;
            } else if (q + 1 < toks.size() && toks.get(q + 1).text.equals("<")) {
                int depth = 0;
                for (int k = q + 1; k < toks.size(); k++) {
                    String x = toks.get(k).text;
                    if (x.equals("<")) {
                        depth++;
                    } else if (x.equals(">")) {
                        depth--;
                        if (depth == 0) {
                            close = k;
                            break;
                        }
                    } else if (!(toks.get(k).word || x.equals(",") || x.equals(".") || x.equals("?") || x.equals("[") || x.equals("]"))) {
                        break;
                    }
                }
                if (close < 0) {
                    continue;
                }
                typeEnd = close;
            }
            if (typeEnd + 1 >= toks.size() || !toks.get(typeEnd + 1).text.equals("(")) {
                continue;
            }
            int argsClose = matching(toks, typeEnd + 1);
            if (argsClose < 0) {
                continue;
            }
            if (argsClose + 1 < toks.size() && toks.get(argsClose + 1).text.equals("{")) {
                // an anonymous class: `new` stays, the parser reads `new T(args) { members }` as a class and its creation
                continue;
            }
            String type = text.substring(toks.get(i + 1).start, toks.get(q).end);
            if (close > 0 && i >= 3 && toks.get(i - 1).text.equals("=") && toks.get(i - 2).word && toks.get(i - 3).word && toks.get(i - 3).text.equals("var")) {
                // `var name = new T<A>(…)`: the arguments become the declaration's type
                edit(edits, toks.get(i - 3).start, toks.get(i - 2).end, type + text.substring(toks.get(q + 1).start, toks.get(close).end) + " " + toks.get(i - 2).text);
            }
            edit(edits, n.start, toks.get(i + 1).start, "");
            if (close > 0) {
                edit(edits, toks.get(q + 1).start, toks.get(close).end, "");
            }
            i = typeEnd;// the arguments may hold `new` of their own
        }
    }

    private static void collectGenerics(String text, Set<String> into) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\b(?:class|interface|record)\\s+(\\w+)\\s*<([^>]*)>").matcher(text);
        while (m.find()) {
            // a template (`@template`, a `\E` or a static parameter) is expanded on the text later: its arguments are not type arguments to drop
            String before = text.substring(Math.max(0, m.start() - 40), m.start());
            if (m.group(2).contains("\\") || m.group(2).matches(".*\\b(int|long|boolean|char|static)\\b.*") || before.contains("@template")) {
                into.add("!" + m.group(1));// remembered as a template: never treated as a plain generic class
                continue;
            }
            into.add(m.group(1));
        }
    }

    /**
     * `Repo<Customer>()` builds a generic class with explicit type arguments: the backend infers them from the target, so the arguments move to
     * the declaration (`var r = Repo<String>()` is `var Repo<String> r = Repo()`) or, in any other position, are left to inference.
     */
    private static void genericConstruction(List<Tok> toks, int headerEnd, String text, List<String[]> edits) {
        Set<String> generics = new HashSet<>();
        if (GENERICS.get() != null) {
            generics.addAll(GENERICS.get());
        }
        collectGenerics(text, generics);
        for (int i = 0; i + 3 < toks.size(); i++) {
            Tok c = toks.get(i);
            // a project generic class, or any type-like name (`HashMap<String, Int>()`) whose arguments are themselves type names
            if (!c.word || c.start < headerEnd || !toks.get(i + 1).text.equals("<")
                    || !generics.contains(c.text) && (generics.contains("!" + c.text) || !(c.text.matches("[A-Z][A-Za-z0-9_]*[a-z][A-Za-z0-9_]*") && i + 2 < toks.size()
                            && (toks.get(i + 2).word && Character.isUpperCase(toks.get(i + 2).text.charAt(0)) || toks.get(i + 2).text.equals("?"))))
                    || i > 0 && (toks.get(i - 1).text.equals(".") || toks.get(i - 1).word && List.of("class", "interface", "record", "new", "extends", "implements").contains(toks.get(i - 1).text))) {
                continue;
            }
            int depth = 0;
            int close = -1;
            for (int q = i + 1; q < toks.size(); q++) {
                String x = toks.get(q).text;
                if (x.equals("<")) {
                    depth++;
                } else if (x.equals(">")) {
                    depth--;
                    if (depth == 0) {
                        close = q;
                        break;
                    }
                } else if (!(toks.get(q).word || x.equals(",") || x.equals(".") || x.equals("?") || x.equals("[") || x.equals("]"))) {
                    break;
                }
            }
            if (close < 0 || close + 1 >= toks.size() || !toks.get(close + 1).text.equals("(")) {
                continue;
            }
            int callClose = matching(toks, close + 1);
            if (callClose > 0 && callClose + 1 < toks.size() && toks.get(callClose + 1).text.equals("{")) {
                continue;// `Comparator<String>() { … }`: an anonymous class keeps its type arguments
            }
            String args = text.substring(toks.get(i + 1).start, toks.get(close).end);
            // `var name = Cls<A>(…)`
            if (i >= 3 && toks.get(i - 1).text.equals("=") && toks.get(i - 2).word && toks.get(i - 3).word && toks.get(i - 3).text.equals("var")) {
                edit(edits, toks.get(i - 3).start, toks.get(i - 2).end, c.text + args + " " + toks.get(i - 2).text);// the legacy declaration has no `var` before a type
            }
            edit(edits, toks.get(i + 1).start, toks.get(close).end, "");
            i = close;
        }
    }

    /**
     * `"""` text blocks (HL-GRAMMAR §1): the content starts on the line after the opening delimiter, the common indentation (the closing line
     * included) goes, trailing blanks of a line go, and the result is an ordinary string literal. A closing delimiter alone on its line ends the
     * text with a newline. The lines the block spanned are kept as blank lines so later error positions do not move.
     */
    private static void textBlocks(List<Tok> toks, int headerEnd, List<String[]> edits) {
        for (Tok t : toks) {
            if (t.start < headerEnd || !t.text.startsWith("\"\"\"") || t.text.length() < 6 || !t.text.endsWith("\"\"\"")) {
                continue;
            }
            String body = t.text.substring(3, t.text.length() - 3);
            int nl = body.indexOf('\n');
            if (nl < 0 || !body.substring(0, nl).trim().isEmpty()) {
                throw new IllegalStateException("HL-E-TEXT-BLOCK: the content of a text block starts on the line after the opening delimiter");
            }
            String[] lines = body.substring(nl + 1).replace("\r", "").split("\n", -1);
            int indent = Integer.MAX_VALUE;
            for (int k = 0; k < lines.length; k++) {
                String line = lines[k];
                boolean last = k == lines.length - 1;
                if (line.trim().isEmpty() && !last) {
                    continue;
                }
                int w = 0;
                while (w < line.length() && (line.charAt(w) == ' ' || line.charAt(w) == '\t')) {
                    w++;
                }
                indent = Math.min(indent, w);
            }
            if (indent == Integer.MAX_VALUE) {
                indent = 0;
            }
            StringBuilder sb = new StringBuilder();
            for (int k = 0; k < lines.length; k++) {
                String line = lines[k];
                line = line.length() >= indent ? line.substring(indent) : "";
                line = line.replaceAll("[ \\t]+$", "");
                if (k == lines.length - 1) {
                    sb.append(line);// text after the last newline: empty when the closing delimiter sits alone on its line
                } else {
                    sb.append(line).append("\\n");
                }
            }
            String lit = "\"" + sb.toString().replace("\"", "\\\"") + "\"";
            StringBuilder pad = new StringBuilder();
            for (int k = 1; k < lines.length; k++) {
                pad.append('\n');
            }
            edit(edits, t.start, t.end, lit + pad);
        }
    }

    /**
     * `Runnable() { members }` in an expression position is `new Runnable() { members }` (HL-GRAMMAR §6.5 CtorCall with a ClassBody): a type name
     * written like a call and followed by a body. Only after `= return ( , -> ?` or a `:` that is not a class header's, so a class declaration, a
     * method declaration or a construct's block is never taken for one.
     */
    /**
     * The matrix literal `[1, 2 ; 3, 4]` (decisions §13) is the array of rows `[[1, 2], [3, 4]]`: a `;` directly inside a list literal ends a row.
     * A `[` that follows an operand is an index and a `;` nested in parentheses, braces or inner brackets belongs to them.
     */
    private static void matrixLiterals(List<Tok> toks, int headerEnd, List<String[]> edits) {
        List<String> notOperand = java.util.Arrays.asList("return", "in", "is", "case", "if", "while", "else", "yield", "throw", "step", "count", "by");
        for (int k = 0; k < toks.size(); k++) {
            Tok open = toks.get(k);
            if (!open.text.equals("[") || open.start < headerEnd) {
                continue;
            }
            Tok prev = k > 0 ? toks.get(k - 1) : null;
            if (prev != null && (prev.word && !notOperand.contains(prev.text) || prev.text.equals(")") || prev.text.equals("]") || prev.text.equals("}"))) {
                continue;
            }
            int close = matchingKind(toks, k);
            if (close < 0) {
                continue;
            }
            List<Integer> rows = new ArrayList<>();
            int depth = 0;
            for (int m = k + 1; m < close; m++) {
                String x = toks.get(m).text;
                if (x.equals("(") || x.equals("[") || x.equals("{")) {
                    depth++;
                } else if (x.equals(")") || x.equals("]") || x.equals("}")) {
                    depth--;
                } else if (x.equals(";") && depth == 0) {
                    rows.add(m);
                }
            }
            if (rows.isEmpty()) {
                continue;
            }
            edit(edits, open.start, open.end, "[[");
            for (int m : rows) {
                edit(edits, toks.get(m).start, toks.get(m).end, "],[");
            }
            edit(edits, toks.get(close).start, toks.get(close).end, "]]");
        }
    }

    /** true when the innermost unclosed `{` before token `at` opens an enum body */
    private static boolean insideEnumBody(List<Tok> toks, int at) {
        int depth = 0;
        for (int k = at; k >= 0; k--) {
            String x = toks.get(k).text;
            if (x.equals("}")) {
                depth++;
            } else if (x.equals("{")) {
                if (depth == 0) {
                    for (int h = k - 1; h >= 0; h--) {
                        String y = toks.get(h).text;
                        if (y.equals(";") || y.equals("{") || y.equals("}")) {
                            return false;
                        }
                        if (toks.get(h).word && y.equals("enum")) {
                            return true;
                        }
                    }
                    return false;
                }
                depth--;
            }
        }
        return false;
    }

    private static void callStyleAnonymousClasses(List<Tok> toks, int headerEnd, List<String[]> edits) {
        for (int i = 1; i + 3 < toks.size(); i++) {
            Tok n = toks.get(i);
            if (!n.word || n.start < headerEnd || !Character.isUpperCase(n.text.charAt(0))) {
                continue;
            }
            int open = i + 1;
            if (toks.get(open).text.equals("<")) {
                int depth = 0;
                for (; open < toks.size(); open++) {
                    if (toks.get(open).text.equals("<")) {
                        depth++;
                    } else if (toks.get(open).text.equals(">")) {
                        depth--;
                        if (depth == 0) {
                            open++;
                            break;
                        }
                    } else if (!(toks.get(open).word || toks.get(open).text.equals(",") || toks.get(open).text.equals(".") || toks.get(open).text.equals("?"))) {
                        break;
                    }
                }
            }
            if (open >= toks.size() - 3 || !toks.get(open).text.equals("(")) {
                continue;
            }
            // `a.b.Runnable(…) {`: the qualifier belongs to the type
            int first = i;
            while (first >= 2 && toks.get(first - 1).text.equals(".") && toks.get(first - 2).word) {
                first -= 2;
            }
            int close = matching(toks, open);
            if (close < 0 || close + 1 >= toks.size() || !toks.get(close + 1).text.equals("{") || first == 0) {
                continue;
            }
            Tok prev = toks.get(first - 1);
            boolean exprPosition = prev.text.equals("=") || prev.text.equals("(") || prev.text.equals(",") || prev.text.equals("?")
                    || prev.word && prev.text.equals("return") || prev.text.equals(">") && first >= 2 && toks.get(first - 2).text.equals("-");
            if (prev.text.equals(":")) {
                // an extends clause (`class A : B(x) {`) or a ternary's else / a map entry: it is a header when `class`/`interface`/`enum` opens the statement
                int k = first - 1;
                boolean header = false;
                while (k >= 0 && !toks.get(k).text.equals(";") && !toks.get(k).text.equals("{") && !toks.get(k).text.equals("}")) {
                    if (toks.get(k).word && (toks.get(k).text.equals("class") || toks.get(k).text.equals("interface") || toks.get(k).text.equals("enum"))) {
                        header = true;
                        break;
                    }
                    k--;
                }
                exprPosition = !header;
            }
            if (exprPosition && prev.text.equals(",") && insideEnumBody(toks, first - 1)) {
                continue;// `ADD("+") { … }, MUL("*") { … }`: a constant with a body, not an anonymous class
            }
            if (!exprPosition || toks.get(first - 1).word && (prev.text.equals("class") || prev.text.equals("fun") || prev.text.equals("new"))) {
                continue;
            }
            edit(edits, toks.get(first).start, toks.get(first).start, "new ");
        }
    }

    /**
     * `java.math.BigDecimal("1.10")`: a constructor call through a fully qualified name. The backend reads `a.b.C(…)` as member accesses, so the
     * name becomes an import and the call uses the simple name.
     */
    private static void qualifiedConstructors(List<Tok> toks, int headerEnd, List<String[]> edits) {
        java.util.Set<String> imports = new java.util.LinkedHashSet<>();
        for (int i = 0; i + 4 < toks.size(); i++) {
            Tok first = toks.get(i);
            if (!first.word || first.start < headerEnd || !(first.text.equals("java") || first.text.equals("javax") || first.text.equals("jdk")
                    || first.text.equals("org") || first.text.equals("com") || first.text.equals("net") || first.text.equals("io"))
                    || i > 0 && (toks.get(i - 1).text.equals(".") || toks.get(i - 1).text.equals("import"))
                    || !toks.get(i + 1).text.equals(".")) {
                continue;
            }
            int k = i;
            StringBuilder q = new StringBuilder(first.text);
            while (k + 2 < toks.size() && toks.get(k + 1).text.equals(".") && toks.get(k + 2).word) {
                k += 2;
                q.append('.').append(toks.get(k).text);
                if (Character.isUpperCase(toks.get(k).text.charAt(0))) {
                    break;
                }
            }
            // `java.util.List<Int> k`, `new java.io.StringWriter()`, `java.math.BigDecimal.ONE`: the class is imported and used by its simple name;
            // two different classes of one simple name keep the second one qualified
            if (k - i < 2 || !Character.isUpperCase(toks.get(k).text.charAt(0))) {
                continue;
            }
            String simple = toks.get(k).text;
            boolean clash = false;
            for (String known : imports) {
                clash |= known.endsWith("." + simple) && !known.equals(q.toString());
            }
            if (clash) {
                continue;
            }
            imports.add(q.toString());
            edit(edits, first.start, toks.get(k).start, "");
            i = k;
        }
        if (!imports.isEmpty()) {
            int at = headerEnd;
            for (int i = 0; i + 2 < toks.size(); i++) {
                if (toks.get(i).text.equals("@") && toks.get(i + 1).text.equals("dialect")) {
                    int j = i;
                    while (j < toks.size() && !toks.get(j).text.equals(";")) {
                        j++;
                    }
                    if (j < toks.size()) {
                        at = toks.get(j).end;
                    }
                    break;
                }
            }
            StringBuilder sb = new StringBuilder(" ");
            for (String imp : imports) {
                sb.append("import ").append(imp).append("; ");
            }
            edit(edits, at, at, sb.toString());
        }
    }

    /** `0b1011` (the tokenizer reads the `b` as the byte suffix) is the decimal number it writes; a trailing `L` keeps the long */
    private static void binaryLiterals(List<Tok> toks, int headerEnd, List<String[]> edits) {
        for (Tok t : toks) {
            if (t.start >= headerEnd && t.text.length() >= 3 && t.text.charAt(0) == '0' && (t.text.charAt(1) == 'x' || t.text.charAt(1) == 'X')) {
                // `0x1F`, `0xFFL`: the tokenizer stops at the `x`
                String digits = t.text.substring(2).replace("_", "");
                String suffix = "";
                if (digits.endsWith("L") || digits.endsWith("l")) {
                    suffix = "L";
                    digits = digits.substring(0, digits.length() - 1);
                }
                if (!digits.isEmpty() && digits.matches("[0-9a-fA-F]+")) {
                    edit(edits, t.start, t.end, new java.math.BigInteger(digits, 16).toString() + suffix);
                }
                continue;
            }
            if (t.start < headerEnd || t.text.length() < 3 || t.text.charAt(0) != '0' || (t.text.charAt(1) != 'b' && t.text.charAt(1) != 'B')) {
                continue;
            }
            String digits = t.text.substring(2).replace("_", "");
            String suffix = "";
            if (digits.endsWith("L") || digits.endsWith("l")) {
                suffix = "L";
                digits = digits.substring(0, digits.length() - 1);
            }
            if (digits.isEmpty() || !digits.matches("[01]+")) {
                continue;
            }
            edit(edits, t.start, t.end, new java.math.BigInteger(digits, 2).toString() + suffix);
        }
    }

    /**
     * `x!` asserts that `x` is not null (D7.4): `b!.length()` is `HDefaults.nonNull(b).length()`. Only a `!` stuck to the operand before it and not
     * followed by `=` (`a != b`) or by an operand (`a ! b`): the postfix operators a project declares itself (`n!` as a factorial) are left to them.
     */
    private static void nonNullAssertions(List<Tok> toks, int headerEnd, List<String[]> edits) {
        Set<String> declared = POSTFIX.get();
        if (declared != null && declared.contains("postfix:!")) {
            return;
        }
        for (int i = 1; i + 1 < toks.size(); i++) {
            Tok bang = toks.get(i);
            Tok prev = toks.get(i - 1);
            Tok next = toks.get(i + 1);
            if (!bang.text.equals("!") || bang.start < headerEnd || prev.end != bang.start
                    || !(prev.word && !List.of("return", "in", "is", "case", "if", "while", "else", "var", "new", "throw").contains(prev.text)
                    || prev.text.equals(")") || prev.text.equals("]"))
                    || !(next.text.equals(".") || next.text.equals(")") || next.text.equals(";") || next.text.equals(",") || next.text.equals("]"))) {
                continue;
            }
            int start = chainStart(toks, i);
            if (start >= i) {
                continue;
            }
            edit(edits, toks.get(start).start, toks.get(start).start, "nonNull(");
            edit(edits, bang.start, bang.end, ")");
        }
    }

    /** `for (x in xs)` is `for (x : xs)`: the head names the loop variable (and its type) before `in` */
    private static void forIn(List<Tok> toks, int headerEnd, List<String[]> edits) {
        for (int i = 0; i + 3 < toks.size(); i++) {
            if (!(toks.get(i).word && toks.get(i).text.equals("for") && toks.get(i + 1).text.equals("(")) || toks.get(i).start < headerEnd) {
                continue;
            }
            int close = matching(toks, i + 1);
            if (close < 0) {
                continue;
            }
            int depth = 0;
            for (int k = i + 2; k < close; k++) {
                String x = toks.get(k).text;
                if (x.equals("(") || x.equals("[") || x.equals("{") || x.equals("<")) {
                    depth++;
                } else if (x.equals(")") || x.equals("]") || x.equals("}") || x.equals(">")) {
                    depth--;
                } else if (depth == 0 && (x.equals(";") || x.equals(":") || x.equals("="))) {
                    break;
                } else if (depth == 0 && toks.get(k).word && x.equals("in") && k > i + 2) {
                    edit(edits, toks.get(k).start, toks.get(k).end, ":");
                    break;
                }
            }
        }
    }

    /**
     * `fun void pay(Int a) throws InsufficientFunds { … }`: the clause is documentation, the backend does not check exceptions (a checked one is
     * rethrown as is), so it is dropped.
     */
    private static void throwsClauses(List<Tok> toks, int headerEnd, List<String[]> edits) {
        for (int i = 1; i < toks.size(); i++) {
            Tok t = toks.get(i);
            if (!t.word || !t.text.equals("throws") || t.start < headerEnd || !toks.get(i - 1).text.equals(")")) {
                continue;
            }
            int e = i + 1;
            while (e < toks.size() && (toks.get(e).word || toks.get(e).text.equals(",") || toks.get(e).text.equals("."))) {
                e++;
            }
            if (e > i + 1 && e < toks.size() && (toks.get(e).text.equals("{") || toks.get(e).text.equals("->") || toks.get(e).text.equals(";"))) {
                edit(edits, t.start, toks.get(e - 1).end, "");
                i = e;
            }
        }
    }

    /**
     * `do body while (c);` and `do body while c;` are `{ boolean __doN = true; while (__doN || (c)) { __doN = false; body } }`: the first pass skips
     * the test, and `continue` still reaches it. The condition is copied as written, so a rewrite that applies inside it (`Int`, `?.`…) is not
     * applied there.
     */
    private static void doWhileLoops(List<Tok> toks, int headerEnd, String text, List<String[]> edits) {
        int counter = 0;
        for (int i = 0; i + 1 < toks.size(); i++) {
            Tok d = toks.get(i);
            if (!d.word || !d.text.equals("do") || d.start < headerEnd || i > 0 && toks.get(i - 1).text.equals(".")) {
                continue;
            }
            int bodyEnd;
            boolean braces = toks.get(i + 1).text.equals("{");
            if (braces) {
                bodyEnd = matchingBrace(toks, i + 1);
            } else {
                int depth = 0;
                bodyEnd = i + 1;
                while (bodyEnd < toks.size()) {
                    String x = toks.get(bodyEnd).text;
                    if (x.equals("(") || x.equals("[") || x.equals("{")) {
                        depth++;
                    } else if (x.equals(")") || x.equals("]") || x.equals("}")) {
                        depth--;
                    } else if (x.equals(";") && depth == 0) {
                        break;
                    }
                    bodyEnd++;
                }
            }
            if (bodyEnd < 0 || bodyEnd + 2 >= toks.size() || !toks.get(bodyEnd + 1).text.equals("while")) {
                throw new IllegalStateException("HL-E-DO-WHILE: `do` needs a body followed by `while condition;`");
            }
            int condStart = bodyEnd + 2;
            int condClose;
            int endSemi;
            String cond;
            if (toks.get(condStart).text.equals("(")) {
                condClose = matching(toks, condStart);
                if (condClose < 0 || condClose + 1 >= toks.size() || !toks.get(condClose + 1).text.equals(";")) {
                    throw new IllegalStateException("HL-E-DO-WHILE: `do … while (condition)` must end with `;`");
                }
                cond = text.substring(toks.get(condStart).end, toks.get(condClose).start);
                endSemi = condClose + 1;
            } else {
                int depth = 0;
                condClose = -1;
                for (int k = condStart; k < toks.size(); k++) {
                    String x = toks.get(k).text;
                    if (x.equals("(") || x.equals("[") || x.equals("{")) {
                        depth++;
                    } else if (x.equals(")") || x.equals("]") || x.equals("}")) {
                        if (depth == 0) {
                            break;
                        }
                        depth--;
                    } else if (x.equals(";") && depth == 0) {
                        condClose = k - 1;
                        break;
                    }
                }
                if (condClose < condStart - 1) {
                    throw new IllegalStateException("HL-E-DO-WHILE: `do … while condition` must end with `;`");
                }
                if (condClose < condStart) {
                    throw new IllegalStateException("HL-E-DO-WHILE: `do … while condition` needs a condition");
                }
                cond = text.substring(toks.get(condStart).start, toks.get(condClose).end);
                endSemi = condClose + 1;
            }
            String flag = "__do" + (counter++);
            edit(edits, d.start, d.end, "{ boolean " + flag + " = true; while (" + flag + " || (" + cond + ")) " + (braces ? "" : "{ " + flag + " = false; "));
            if (braces) {
                edit(edits, toks.get(i + 1).end, toks.get(i + 1).end, " " + flag + " = false;");
            }
            edit(edits, toks.get(bodyEnd + 1).start, toks.get(endSemi).end, braces ? "}" : "} }");
            i = endSemi;
        }
    }

    /**
     * `outer: for (…) { … break outer; … continue outer; }`: the backend counts loops (`break 2`), so a label becomes the number of loops between the
     * statement and the labeled one. Only `for`/`while` loops can carry a label, and the loops between must have braces.
     */
    private static void labeledLoops(List<Tok> toks, int headerEnd, List<String[]> edits) {
        for (int i = 0; i + 3 < toks.size(); i++) {
            Tok l = toks.get(i);
            if (!l.word || l.start < headerEnd || !toks.get(i + 1).text.equals(":") || !(toks.get(i + 2).text.equals("for") || toks.get(i + 2).text.equals("while"))
                    || toks.get(i + 3).text.equals(":")) {
                continue;
            }
            Tok before = i > 0 ? toks.get(i - 1) : null;
            if (before != null && !(before.text.equals(";") || before.text.equals("{") || before.text.equals("}") || before.text.equals(")"))) {
                continue;
            }
            int[] range = loopBody(toks, i + 2);
            if (range == null) {
                continue;
            }
            List<int[]> loops = new ArrayList<>();
            loops.add(range);
            for (int k = range[0]; k <= range[1]; k++) {
                Tok x = toks.get(k);
                if (x.word && (x.text.equals("for") || x.text.equals("while") || x.text.equals("do")) && !(k > 0 && toks.get(k - 1).text.equals("."))) {
                    int[] r = x.text.equals("do") ? doBody(toks, k) : loopBody(toks, k);
                    if (r != null) {
                        loops.add(r);
                    }
                } else if (x.word && (x.text.equals("break") || x.text.equals("continue")) && k + 2 < toks.size() && toks.get(k + 1).text.equals(l.text)
                        && toks.get(k + 2).text.equals(";")) {
                    int level = 0;
                    for (int[] r : loops) {
                        if (k >= r[0] && k <= r[1]) {
                            level++;
                        }
                    }
                    // `break 1` leaves two loops, and a bare `break` the innermost one
                    edit(edits, toks.get(k + 1).start, toks.get(k + 1).end, level > 1 ? String.valueOf(level - 1) : "");
                }
            }
            edit(edits, l.start, toks.get(i + 1).end, "");
        }
    }

    /** token range of the body of the `for`/`while` at {@code k}, or null when it has none (`while (c);`) */
    private static int[] loopBody(List<Tok> toks, int k) {
        if (k + 1 >= toks.size() || !toks.get(k + 1).text.equals("(")) {
            return null;
        }
        int close = matching(toks, k + 1);
        if (close < 0 || close + 1 >= toks.size()) {
            return null;
        }
        return statementRange(toks, close + 1);
    }

    private static int[] doBody(List<Tok> toks, int k) {
        return k + 1 < toks.size() ? statementRange(toks, k + 1) : null;
    }

    /** the tokens of the statement starting at {@code from}: a block, or up to its `;` */
    private static int[] statementRange(List<Tok> toks, int from) {
        if (toks.get(from).text.equals(";")) {
            return null;
        }
        if (toks.get(from).text.equals("{")) {
            int e = matchingBrace(toks, from);
            return e < 0 ? null : new int[]{from, e};
        }
        int depth = 0;
        for (int e = from; e < toks.size(); e++) {
            String x = toks.get(e).text;
            if (x.equals("(") || x.equals("[") || x.equals("{")) {
                depth++;
            } else if (x.equals(")") || x.equals("]") || x.equals("}")) {
                depth--;
            } else if (x.equals(";") && depth == 0) {
                return new int[]{from, e};
            }
        }
        return null;
    }

    private static void dynamicCalls(List<Tok> toks, int headerEnd, String text, List<String[]> edits) {
        for (int k = 1; k + 3 < toks.size(); k++) {
            if (!toks.get(k).text.equals(".") || !toks.get(k + 1).text.equals("#") || !toks.get(k + 2).text.equals("(") || toks.get(k).start < headerEnd) {
                continue;
            }
            int nameClose = matching(toks, k + 2);
            if (nameClose < 0 || nameClose + 1 >= toks.size() || !toks.get(nameClose + 1).text.equals("(")) {
                continue;
            }
            int argClose = matching(toks, nameClose + 1);
            if (argClose < 0) {
                continue;
            }
            int start = chainStart(toks, k) - 1;
            start++;
            if (start >= k) {
                continue;
            }
            String recv = text.substring(toks.get(start).start, toks.get(k - 1).end);
            String name = text.substring(toks.get(k + 3).start, toks.get(nameClose - 1).end);
            boolean noArgs = argClose == nameClose + 2;
            String args = noArgs ? "" : ", " + text.substring(toks.get(nameClose + 2).start, toks.get(argClose - 1).end);
            edit(edits, toks.get(start).start, toks.get(argClose).end, "dynamicCall(" + recv + ", " + name + args + ")");
            k = argClose;
        }
    }

    /** the first token of the receiver chain (names, dots, calls, indexes) that ends just before the dot at {@code k} */
    private static int chainStart(List<Tok> toks, int k) {
            int start = k - 1;
            while (start >= 0) {
                Tok x = toks.get(start);
                if (x.text.equals(")") || x.text.equals("]")) {
                    String open = x.text.equals(")") ? "(" : "[";
                    int depth = 0;
                    int q = start;
                    for (; q >= 0; q--) {
                        if (toks.get(q).text.equals(x.text)) {
                            depth++;
                        } else if (toks.get(q).text.equals(open)) {
                            depth--;
                            if (depth == 0) {
                                break;
                            }
                        }
                    }
                    start = q - 1;
                    if (start >= 0 && toks.get(start).word) {
                        start--;
                    }
                } else if (x.word && !x.text.equals("return")) {
                    start--;
                } else {
                    break;
                }
                if (start >= 0 && toks.get(start).text.equals(".")) {
                    start--;
                } else {
                    break;
                }
            }
        return start + 1;
    }

    /**
     * Receiver lambdas (`R.() -> V body`) and the blocks that fill them.
     * <ul>
     * <li>the parameter type becomes `Consumer<R>` (`Function<R, V>` when V is not void) and `x.body()` becomes `body.accept(x)`;</li>
     * <li>`f(args) { … }` where f's last parameter is such a function is `f(args, ($r1) -> { … })`;</li>
     * <li>inside the block, a bare call `row(…)` to a method of the receiver's class is `$r1.row(…)`, the innermost receiver that has the method winning;</li>
     * <li>`var T x(args) { … }` is the declaration followed by the block with `x` as receiver.</li>
     * </ul>
     * Receivers are found by name in the text itself (a class and its methods, a function and its parameters).
     */
    private static void receiverLambdas(List<Tok> toks, int headerEnd, String text, List<String[]> edits) {
        Map<String, String> recvFunctions = new HashMap<>();// function name -> receiver type of its last receiver parameter
        Map<String, Boolean> recvParams = new HashMap<>();// parameter name -> returns a value
        for (int i = 0; i + 2 < toks.size(); i++) {
            Tok f = toks.get(i);
            if (f.start < headerEnd || !f.word || !f.text.equals("fun") || (i > 0 && toks.get(i - 1).text.equals("."))) {
                continue;
            }
            int open = i + 1;
            while (open < toks.size() && !toks.get(open).text.equals("(") && !toks.get(open).text.equals("{") && !toks.get(open).text.equals(";")) {
                open++;
            }
            if (open >= toks.size() || !toks.get(open).text.equals("(") || open == i + 1) {
                continue;
            }
            int close = matching(toks, open);
            if (close < 0) {
                continue;
            }
            int from = open + 1;
            int depth = 0;
            for (int k = open + 1; k <= close; k++) {
                String x = toks.get(k).text;
                boolean end = k == close || (x.equals(",") && depth == 0);
                if (!end) {
                    if (x.equals("(") || x.equals("<") || x.equals("[")) {
                        depth++;
                    } else if (x.equals(")") || x.equals(">") || x.equals("]")) {
                        depth--;
                    }
                    continue;
                }
                // the parameter is tokens [from, k)
                int dot = -1;
                for (int q = from; q + 3 < k; q++) {
                    if (toks.get(q).text.equals(".") && toks.get(q + 1).text.equals("(") && toks.get(q + 2).text.equals(")")
                            && toks.get(q + 3).text.equals("-") && q + 4 < k && toks.get(q + 4).text.equals(">")) {
                        dot = q;
                        break;
                    }
                }
                if (dot > from && k - 1 > dot + 4) {
                    String recv = typeText(text.substring(toks.get(from).start, toks.get(dot - 1).end));
                    String value = text.substring(toks.get(dot + 5).start, toks.get(k - 2).end);
                    boolean isVoid = value.equals("void") || value.equals("Void");
                    String name = toks.get(k - 1).text;
                    String type = isVoid ? "java.util.function.Consumer<" + recv + ">"
                            : "java.util.function.Function<" + recv + ", " + typeText(value).replaceAll("\\bint\\b", "Integer").replaceAll("\\blong\\b", "Long")
                            .replaceAll("\\bboolean\\b", "Boolean").replaceAll("\\bdouble\\b", "Double") + ">";
                    edit(edits, toks.get(from).start, toks.get(k - 1).start, type + " ");
                    recvFunctions.put(toks.get(open - 1).text, recv);
                    recvParams.put(name, !isVoid);
                }
                from = k + 1;
            }
        }
        // `x.body()` on a receiver parameter
        for (int k = 1; k + 3 < toks.size(); k++) {
            if (toks.get(k).text.equals(".") && toks.get(k + 1).word && recvParams.containsKey(toks.get(k + 1).text)
                    && toks.get(k + 2).text.equals("(") && toks.get(k + 3).text.equals(")") && toks.get(k).start >= headerEnd) {
                int start = chainStart(toks, k);
                if (start >= k) {
                    continue;
                }
                String recv = text.substring(toks.get(start).start, toks.get(k - 1).end);
                edit(edits, toks.get(start).start, toks.get(k + 3).end,
                        toks.get(k + 1).text + (recvParams.get(toks.get(k + 1).text) ? ".apply(" : ".accept(") + recv + ")");
                k += 3;
            }
        }
        if (recvFunctions.isEmpty() && !text.contains("var ")) {
            return;
        }
        Map<String, Map<String, java.util.Set<String>>> index = methodIndex(toks);
        // blocks: [openBrace, closeBrace] with their receiver expression and type
        List<int[]> blocks = new ArrayList<>();
        List<String> blockVar = new ArrayList<>();
        List<String> blockType = new ArrayList<>();
        int counter = 0;
        for (int k = 0; k + 1 < toks.size(); k++) {
            Tok t = toks.get(k);
            if (t.start < headerEnd) {
                continue;
            }
            if (t.text.equals(")") && toks.get(k + 1).text.equals("{")) {
                int open = k;
                int depth = 0;
                for (; open >= 0; open--) {
                    if (toks.get(open).text.equals(")")) {
                        depth++;
                    } else if (toks.get(open).text.equals("(")) {
                        depth--;
                        if (depth == 0) {
                            break;
                        }
                    }
                }
                if (open >= 1 && toks.get(open - 1).word && recvFunctions.containsKey(toks.get(open - 1).text)
                        && !isDeclarationHead(toks, open - 1)) {
                    int end = matchingBrace(toks, k + 1);
                    if (end < 0) {
                        continue;
                    }
                    String v = "$r" + (++counter);
                    boolean noArgs = k == open + 1;
                    edit(edits, t.start, t.end, (noArgs ? "" : ", ") + "(" + v + ") -> ");
                    edit(edits, toks.get(end).end, toks.get(end).end, ")" + semiAfterBlock(toks, end));
                    blocks.add(new int[]{k + 1, end});
                    blockVar.add(v);
                    blockType.add(recvFunctions.get(toks.get(open - 1).text));
                }
            } else if (t.word && recvFunctions.containsKey(t.text) && toks.get(k + 1).text.equals("{")
                    && !(k > 0 && (toks.get(k - 1).text.equals("fun") || toks.get(k - 1).text.equals("."))) && !toks.get(k + 1).text.equals("(")) {
                int end = matchingBrace(toks, k + 1);
                if (end < 0) {
                    continue;
                }
                String v = "$r" + (++counter);
                edit(edits, toks.get(k + 1).start, toks.get(k + 1).start, "(" + v + ") -> ");
                edit(edits, toks.get(end).end, toks.get(end).end, ")" + semiAfterBlock(toks, end));
                // `name { }` as a call: the parentheses open before the lambda
                edit(edits, t.end, t.end, "(");
                blocks.add(new int[]{k + 1, end});
                blockVar.add(v);
                blockType.add(recvFunctions.get(t.text));
            } else if (t.word && t.text.equals("var") && (k == 0 || !toks.get(k - 1).text.equals("."))) {
                int te = typeEnd(toks, k + 1);
                if (te > k + 1 && te + 1 < toks.size() && toks.get(te).word && toks.get(te + 1).text.equals("(")) {
                    int close = matching(toks, te + 1);
                    if (close > 0 && close + 1 < toks.size() && toks.get(close + 1).text.equals("{")) {
                        int end = matchingBrace(toks, close + 1);
                        if (end > 0) {
                            edit(edits, toks.get(close + 1).start, toks.get(close + 1).start, "; ");
                            blocks.add(new int[]{close + 1, end});
                            blockVar.add(toks.get(te).text);
                            blockType.add(toks.get(k + 1).text);
                        }
                    }
                }
            }
        }
        for (int k = 0; k + 1 < toks.size(); k++) {
            Tok t = toks.get(k);
            if (!t.word || !toks.get(k + 1).text.equals("(") || (k > 0 && (toks.get(k - 1).text.equals(".") || toks.get(k - 1).text.equals("fun")
                    || toks.get(k - 1).text.equals("new")))) {
                continue;
            }
            for (int b = blocks.size() - 1; b >= 0; b--) {
                // the innermost block holds the latest opening brace
                int best = -1;
                for (int c = 0; c < blocks.size(); c++) {
                    if (blocks.get(c)[0] < k && k < blocks.get(c)[1] && (best < 0 || blocks.get(c)[0] > blocks.get(best)[0])
                            && index.containsKey(blockType.get(c)) && index.get(blockType.get(c)).containsKey(t.text)) {
                        // a receiver further in wins only when it has the method: scan from the innermost outwards
                        best = c;
                    }
                }
                if (best >= 0) {
                    edit(edits, t.start, t.start, blockVar.get(best) + ".");
                }
                break;
            }
        }
    }

    /** whether the name at {@code nameIdx} is declared by a `fun` earlier in the same statement head */
    private static boolean isDeclarationHead(List<Tok> toks, int nameIdx) {
        for (int j = nameIdx - 1; j >= 0; j--) {
            String x = toks.get(j).text;
            if (x.equals(";") || x.equals("{") || x.equals("}")) {
                return false;
            }
            if (x.equals("fun") && toks.get(j).word) {
                return true;
            }
        }
        return false;
    }

    /** a call that ends with a block is a statement when what follows is not part of an expression */
    private static String semiAfterBlock(List<Tok> toks, int closeBrace) {
        if (closeBrace + 1 >= toks.size()) {
            return ";";
        }
        String n = toks.get(closeBrace + 1).text;
        return n.equals(")") || n.equals(";") || n.equals(",") || n.equals(".") || n.equals("]") || n.equals("?") || n.equals(":") ? "" : ";";
    }

    /**
     * `a..b step n`, `a..b count n` and `a..b by n` (the words are operators only in infix position, so they stay names elsewhere):
     * `rangeStep(a..b, n)` / `rangeCount(a..b, n)` / `rangeBy(a..b, n)`.
     */
    private static void rangeModifiers(List<Tok> toks, int headerEnd, List<String[]> edits) {
        for (int k = 1; k + 1 < toks.size(); k++) {
            Tok t = toks.get(k);
            if (t.start < headerEnd || !t.word || !(t.text.equals("step") || t.text.equals("count") || t.text.equals("by")) || toks.get(k - 1).text.equals(".")) {
                continue;
            }
            Tok prev = toks.get(k - 1);
            Tok next = toks.get(k + 1);
            boolean operandBefore = prev.word && !prev.text.equals("return") || Character.isDigit(prev.text.charAt(0)) || prev.text.equals(")") || prev.text.equals("]");
            String n = next.text;
            if (!operandBefore || n.equals("=") || n.equals(";") || n.equals(")") || n.equals(",") || n.equals(".") || n.equals(":") || n.equals("(") && !isOperandStart(next)) {
                continue;
            }
            // walk back to the start of the expression, noting whether a `..` sits at its top level
            int depth = 0;
            boolean range = false;
            int start = k;
            for (int q = k - 1; q >= 0; q--) {
                String x = toks.get(q).text;
                if (x.equals(")") || x.equals("]") || x.equals("}")) {
                    depth++;
                } else if (x.equals("(") || x.equals("[") || x.equals("{")) {
                    if (depth == 0) {
                        break;
                    }
                    depth--;
                } else if (depth == 0 && (x.equals(",") || x.equals(";") || x.equals("=") || (x.equals(":") && !(q > 0 && toks.get(q - 1).text.equals(":")))
                        || toks.get(q).word && (x.equals("return") || x.equals("in")))) {
                    break;
                } else if (depth == 0 && (x.equals(".") && q > 0 && toks.get(q - 1).text.equals(".") && toks.get(q - 1).end == toks.get(q).start
                        || x.contains(".."))) {
                    range = true;// (the lexer keeps `0..` or `1..9` in one number token)
                }
                start = q;
            }
            if (!range) {
                continue;
            }
            int end = k + 1;
            int d = 0;
            for (; end < toks.size(); end++) {
                String x = toks.get(end).text;
                if (x.equals("(") || x.equals("[") || x.equals("{")) {
                    d++;
                } else if (x.equals(")") || x.equals("]") || x.equals("}")) {
                    if (d == 0) {
                        break;
                    }
                    d--;
                } else if (d == 0 && (x.equals(",") || x.equals(";"))) {
                    break;
                }
            }
            edit(edits, toks.get(start).start, toks.get(start).start,
                    t.text.equals("step") ? "rangeStep(" : t.text.equals("count") ? "rangeCount(" : "rangeBy(");
            edit(edits, t.start, t.end, ",");
            edit(edits, toks.get(end - 1).end, toks.get(end - 1).end, ")");
            k = end - 1;
        }
    }

    private static boolean isOperandStart(Tok t) {
        return true;
    }

    /** `type class P(String id) : Entity(id);` is a class with an empty body */
    private static void emptyBodies(List<Tok> toks, int headerEnd, List<String[]> edits) {
        for (int i = 0; i + 2 < toks.size(); i++) {
            Tok t = toks.get(i);
            if (t.start < headerEnd || !t.word || !t.text.equals("type") || (i > 0 && toks.get(i - 1).text.equals("."))
                    || !(toks.get(i + 1).text.equals("class") || toks.get(i + 1).text.equals("interface")) || !toks.get(i + 2).word) {
                continue;
            }
            int depth = 0;
            for (int k = i + 3; k < toks.size(); k++) {
                String x = toks.get(k).text;
                if (x.equals("(") || x.equals("<")) {
                    depth++;
                } else if (x.equals(")") || x.equals(">")) {
                    depth--;
                } else if (depth <= 0 && x.equals("{")) {
                    break;
                } else if (depth <= 0 && x.equals(";")) {
                    edit(edits, toks.get(k).start, toks.get(k).end, "{ }");
                    break;
                }
            }
        }
    }

    /**
     * Inside `[ … ]` of an index or slice a lone `$` is the length of the indexed dimension, and a range may be open on either side:
     * `s[$-1]` is `s[lengthOf(s) - 1]`, `a[2..]` is `a[2..<lengthOf(a)]`, `a[..5]` is `a[0..5]`, `a[..]` is `a[0..<lengthOf(a)]`.
     */
    private static void indexPlaceholders(List<Tok> toks, int headerEnd, String text, List<String[]> edits) {
        // the same inside the `${ … }` of an interpolated string: `$"last ${xs[$ - 1]}"`
        for (int k = 1; k < toks.size(); k++) {
            Tok st = toks.get(k);
            if (st.text.startsWith("\"") && toks.get(k - 1).text.equals("$") && toks.get(k - 1).end == st.start && st.start >= headerEnd && st.text.contains("[")) {
                java.util.regex.Matcher segment = java.util.regex.Pattern.compile("\\$\\{([^}]*)}").matcher(st.text);
                while (segment.find()) {
                    String expr = segment.group(1);
                    java.util.regex.Matcher idx = java.util.regex.Pattern.compile("([A-Za-z_][\\w.]*)\\[([^\\[\\]]*)]").matcher(expr);
                    StringBuilder rewritten = new StringBuilder();
                    int last = 0;
                    boolean changed = false;
                    while (idx.find()) {
                        String inner = idx.group(2);
                        String repl = inner;
                        String length = "lengthOf(" + idx.group(1) + ")";
                        repl = repl.replaceAll("(?<![\\w$])\\$(?![\\w$\"{])", java.util.regex.Matcher.quoteReplacement(length));
                        String tr = repl.trim();
                        if (tr.startsWith("..") && !tr.startsWith("..<")) {
                            repl = "0" + tr;
                        }
                        if (tr.endsWith("..") && !tr.endsWith("<..")) {
                            repl = tr + "<" + length;
                        }
                        if (!repl.equals(inner)) {
                            changed = true;
                            rewritten.append(expr, last, idx.start(2)).append(repl);
                            last = idx.end(2);
                        }
                    }
                    if (changed) {
                        rewritten.append(expr.substring(last));
                        edit(edits, st.start + segment.start(1), st.start + segment.end(1), rewritten.toString());
                    }
                }
            }
        }
        java.util.Set<String> notOperand = new java.util.HashSet<>(java.util.Arrays.asList("return", "in", "is", "case", "else", "yield", "throw", "if", "while"));
        for (int k = 1; k < toks.size(); k++) {
            Tok open = toks.get(k);
            Tok prev = toks.get(k - 1);
            if (!open.text.equals("[") || open.start < headerEnd || !(prev.word && !notOperand.contains(prev.text) || prev.text.equals(")") || prev.text.equals("]"))) {
                continue;
            }
            int depth = 0;
            int close = -1;
            for (int q = k; q < toks.size(); q++) {
                if (toks.get(q).text.equals("[")) {
                    depth++;
                } else if (toks.get(q).text.equals("]")) {
                    depth--;
                    if (depth == 0) {
                        close = q;
                        break;
                    }
                }
            }
            if (close < 0 || close == k + 1) {
                continue;
            }
            String content = text.substring(open.end, toks.get(close).start);
            String trimmed = content.trim();
            boolean dollar = java.util.regex.Pattern.compile("(?<![\\w$])\\$(?![\\w$\"{])").matcher(content).find();
            boolean openLeft = trimmed.startsWith("..") && !trimmed.startsWith("..<");
            boolean openRight = trimmed.endsWith("..") && !trimmed.endsWith("<..");
            if (!dollar && !openLeft && !openRight) {
                continue;
            }
            int start = chainStart(toks, k);
            if (start >= k) {
                continue;
            }
            String receiver = text.substring(toks.get(start).start, prev.end);
            String length = "lengthOf(" + receiver + ")";
            String rewritten = content.replaceAll("(?<![\\w$])\\$(?![\\w$\"{])", java.util.regex.Matcher.quoteReplacement(length));
            if (openLeft) {
                rewritten = "0" + rewritten.trim();
            }
            if (openRight) {
                rewritten = rewritten.trim() + "<" + length;
            }
            edit(edits, open.end, toks.get(close).start, rewritten);
        }
    }

    /**
     * `type class P(String id, @final String name, var Int n = 0)`: a primary parameter is a field when it carries an annotation or `var`;
     * the others are constructor-only and get the marker `@ctorparam` for the generator.
     */
    private static void primaryParameters(List<Tok> toks, int headerEnd, List<String[]> edits) {
        for (int i = 0; i + 3 < toks.size(); i++) {
            Tok t = toks.get(i);
            if (t.start < headerEnd || !t.word || !(t.text.equals("class") || t.text.equals("enum")) || (i > 0 && toks.get(i - 1).text.equals("."))
                    || !(i > 0 && (toks.get(i - 1).text.equals("type") || toks.get(i - 1).text.equals("@") || toks.get(i - 1).word))
                    || !toks.get(i + 1).word) {
                continue;
            }
            int open = i + 2;
            if (toks.get(open).text.equals("<")) {
                int depth = 0;
                for (; open < toks.size(); open++) {
                    if (toks.get(open).text.equals("<")) {
                        depth++;
                    } else if (toks.get(open).text.equals(">")) {
                        depth--;
                        if (depth == 0) {
                            open++;
                            break;
                        }
                    }
                }
            }
            if (open >= toks.size() || !toks.get(open).text.equals("(")) {
                continue;
            }
            int close = matching(toks, open);
            if (close < 0) {
                continue;
            }
            // the names the class forwards to its superclass constructor (`: Account(id, balance)`): those parameters stay constructor-only,
            // the superclass owns the field (a second one would shadow it)
            Set<String> forwarded = new HashSet<>();
            Set<String> ctorOnly = new HashSet<>();
            if (close + 2 < toks.size() && toks.get(close + 1).text.equals(":") && toks.get(close + 2).word) {
                int sc = close + 3;
                while (sc + 1 < toks.size() && toks.get(sc).text.equals(".") && toks.get(sc + 1).word) {
                    sc += 2;
                }
                if (sc < toks.size() && toks.get(sc).text.equals("(")) {
                    int scClose = matching(toks, sc);
                    // only an argument that is the bare parameter is a forward (`: Account(id, balance)`); `: Exception("short by " + n)` computes from it
                    int argStart = sc + 1;
                    int argDepth = 0;
                    for (int k = sc + 1; k <= scClose; k++) {
                        String ax = toks.get(k).text;
                        if (k < scClose && (ax.equals("(") || ax.equals("[") || ax.equals("{"))) {
                            argDepth++;
                        } else if (k < scClose && (ax.equals(")") || ax.equals("]") || ax.equals("}"))) {
                            argDepth--;
                        } else if (k == scClose || ax.equals(",") && argDepth == 0) {
                            if (k == argStart + 1 && toks.get(argStart).word) {
                                forwarded.add(toks.get(argStart).text);
                            }
                            argStart = k + 1;
                        }
                    }
                }
            }
            int from = open + 1;
            int depth = 0;
            for (int k = open + 1; k <= close; k++) {
                String x = toks.get(k).text;
                boolean end = k == close || (x.equals(",") && depth == 0);
                if (!end) {
                    if (x.equals("(") || x.equals("<") || x.equals("[")) {
                        depth++;
                    } else if (x.equals(")") || x.equals(">") || x.equals("]")) {
                        depth--;
                    }
                    continue;
                }
                if (k > from) {
                    // `@param Int w`: the spelling of a constructor-only parameter, the backend's `@ctorparam`
                    for (int q = from; q + 1 < k; q++) {
                        if (toks.get(q).text.equals("@") && toks.get(q + 1).word && toks.get(q + 1).text.equals("param")) {
                            edit(edits, toks.get(q + 1).start, toks.get(q + 1).end, "ctorparam");
                            if (toks.get(k - 1).word) {
                                ctorOnly.add(toks.get(k - 1).text);
                            }
                        }
                    }
                    Tok first = toks.get(from);
                    boolean marked = first.text.equals("@") || first.text.equals("var") && first.word;
                    String paramName = toks.get(k - 1).word ? toks.get(k - 1).text : "";
                    // (an unmarked parameter that is not forwarded is a field, as it always was: see STATUS.md)
                    if (!marked && forwarded.contains(paramName)) {
                        edit(edits, first.start, first.start, "@ctorparam ");
                    }
                }
                from = k + 1;
            }
            if (!ctorOnly.isEmpty()) {
                checkCtorOnlyUse(toks, close, ctorOnly);
            }
        }
    }

    /** a `@param` parameter exists only while the constructor runs: a function body naming it is an HL error, not a javac one */
    private static void checkCtorOnlyUse(List<Tok> toks, int close, Set<String> names) {
        int bodyOpen = close + 1;
        while (bodyOpen < toks.size() && !toks.get(bodyOpen).text.equals("{") && !toks.get(bodyOpen).text.equals(";")) {
            bodyOpen++;
        }
        if (bodyOpen >= toks.size() || !toks.get(bodyOpen).text.equals("{")) {
            return;
        }
        int bodyClose = matchingBrace(toks, bodyOpen);
        if (bodyClose < 0) {
            return;
        }
        for (int f = bodyOpen + 1; f < bodyClose; f++) {
            if (!(toks.get(f).word && toks.get(f).text.equals("fun"))) {
                continue;
            }
            int po = f + 1;
            while (po < bodyClose && !toks.get(po).text.equals("(")) {
                po++;
            }
            if (po >= bodyClose) {
                break;
            }
            int pc = matching(toks, po);
            if (pc < 0) {
                break;
            }
            Set<String> own = new HashSet<>();
            for (int k = po + 1; k < pc; k++) {
                if (toks.get(k).word) {
                    own.add(toks.get(k).text);
                }
            }
            int end = pc + 1;
            while (end < bodyClose && !toks.get(end).text.equals("{") && !toks.get(end).text.equals("->") && !toks.get(end).text.equals(";")) {
                end++;
            }
            int stop;
            if (end < bodyClose && toks.get(end).text.equals("{")) {
                stop = matchingBrace(toks, end);
            } else if (end < bodyClose && toks.get(end).text.equals("->")) {
                stop = end;
                while (stop < bodyClose && !toks.get(stop).text.equals(";")) {
                    stop++;
                }
            } else {
                continue;
            }
            if (stop < 0) {
                continue;
            }
            for (int k = end + 1; k < stop; k++) {
                Tok u = toks.get(k);
                if (u.word && names.contains(u.text) && !own.contains(u.text) && !toks.get(k - 1).text.equals(".")) {
                    throw new IllegalStateException("HL-E-PARAM-MEMBER: `" + u.text + "` is a constructor-only parameter (@param) and cannot be used in a function body;"
                            + " drop @param to make it a field");
                }
            }
            f = stop;
        }
    }

    private static boolean allSymbols(List<Tok> p, int from, int to) {
        for (int k = from; k < to; k++) {
            if (p.get(k).word || p.get(k).text.matches("[\\[\\](){},;]")) {
                return false;
            }
        }
        return to > from;
    }

    private static final Map<Character, String> SYMBOL_NAMES = new HashMap<>();

    static {
        String[][] names = {{"!", "Bang"}, {"%", "Percent"}, {"?", "Question"}, {"~", "Tilde"}, {"#", "Hash"}, {"^", "Caret"}, {"&", "Amp"},
            {"*", "Star"}, {"+", "Plus"}, {"-", "Minus"}, {"/", "Slash"}, {"<", "Lt"}, {">", "Gt"}, {"=", "Eq"}, {"|", "Bar"}, {":", "Colon"}, {"$", "Dollar"}};
        for (String[] n : names) {
            SYMBOL_NAMES.put(n[0].charAt(0), n[1]);
        }
    }

    private static String symbolName(List<Tok> p, int from, int to) {
        StringBuilder sb = new StringBuilder();
        for (int k = from; k < to; k++) {
            for (char c : p.get(k).text.toCharArray()) {
                sb.append(SYMBOL_NAMES.getOrDefault(c, "U" + (int) c));
            }
        }
        return sb.toString();
    }

    /** the postfix spellings (`!`, `%`…) and whether `|x|` is declared, found in the sources of the project being rewritten */
    private static final ThreadLocal<Set<String>> POSTFIX = new ThreadLocal<>();

    /** called once per project, with the raw texts, before each of them is rewritten: a postfix operator declared in one file is used in another */
    private static final ThreadLocal<List<HModuleBlock.Merged>> MERGED = new ThreadLocal<>();
    /** whether some file of the project names the module (`def module "g:a#v"`); a project made of `def deps` alone is an anonymous script module */
    private static final ThreadLocal<Boolean> PROJECT_HAS_IDENTITY = new ThreadLocal<>();
    private static final ThreadLocal<Map<String, String>> PROJECT_ALIASES = new ThreadLocal<>();
    /** the generic classes declared in the files of the project (`class Repo<T>`) */
    private static final ThreadLocal<Set<String>> GENERICS = new ThreadLocal<>();
    /** all source-declared types of the project, and the ones declared @immutable/@value (deep @const/@immutable checking) */
    private static final ThreadLocal<Set<String>> PROJECT_TYPES = new ThreadLocal<>();
    private static final ThreadLocal<Set<String>> PROJECT_IMMUTABLE_TYPES = new ThreadLocal<>();
    /** module-wide `hl.nullsafety` default from `def module { props { … } }` (file `@nullsafety` wins) */
    private static final ThreadLocal<String> PROJECT_NULLSAFETY = new ThreadLocal<>();
    private static final ThreadLocal<String> PROJECT_LOCALE = new ThreadLocal<>();
    private static final ThreadLocal<List<String>> NULL_WARNINGS = ThreadLocal.withInitial(ArrayList::new);

    /** warnings collected while preprocessing (the compiler logs them after the rewrite) */
    public static List<String> drainWarnings() {
        List<String> out = new ArrayList<>(NULL_WARNINGS.get());
        NULL_WARNINGS.get().clear();
        return out;
    }

    public static void clearWarnings() {
        NULL_WARNINGS.get().clear();
    }

    private static Map<String, String> collectAliases(List<String> rawTexts) {
        Map<String, String> out = new HashMap<>();
        for (String raw : rawTexts) {
            if (raw == null || !raw.contains("alias")) {
                continue;
            }
            List<Tok> toks = lex(raw);
            for (int i = 0; i + 4 < toks.size(); i++) {
                if (toks.get(i).text.equals("type") && toks.get(i + 1).text.equals("alias") && toks.get(i + 2).word && toks.get(i + 3).text.equals("=")) {
                    int semi = i + 4;
                    while (semi < toks.size() && !toks.get(semi).text.equals(";")) {
                        semi++;
                    }
                    if (semi < toks.size() && semi > i + 4) {
                        out.put(toks.get(i + 2).text, raw.substring(toks.get(i + 4).start, toks.get(semi - 1).end));
                    }
                }
            }
        }
        return out;
    }

    public static void beginProject(List<String> rawTexts) {
        // the module blocks of all the files are one module: their dependencies merge, conflicts are errors
        List<HModuleBlock> blocks = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (int i = 0; i < rawTexts.size(); i++) {
            String raw = rawTexts.get(i);
            blocks.add(raw == null ? null : HModuleBlock.parseHeader(raw));
            names.add("file #" + (i + 1));
        }
        MERGED.set(HModuleBlock.merge(names, blocks));
        boolean anyIdentity = false;
        for (HModuleBlock b : blocks) {
            anyIdentity |= b != null && b.identity != null;
        }
        PROJECT_HAS_IDENTITY.set(anyIdentity);
        PROJECT_ALIASES.set(collectAliases(rawTexts));
        Map<String, String> factories = new LinkedHashMap<>();
        java.util.regex.Pattern fp = java.util.regex.Pattern.compile("@(factory|implicit)\\s+fun\\s+(?:[A-Za-z_$][\\w$.]*\\.)?([A-Za-z_$][\\w$]*)\\s+of\\s*\\(");
        for (String raw : rawTexts) {
            if (raw == null || !raw.contains("of")) {
                continue;
            }
            java.util.regex.Matcher fm = fp.matcher(HTemplateExpander.mask(raw));
            while (fm.find()) {
                String type = fm.group(2);
                factories.put(type, (fm.group(1).equals("implicit") ? "implicitNew" : "new") + type);
            }
        }
        PROJECT_FACTORIES.set(factories);
        Set<String> projectTypes = new HashSet<>();
        Set<String> projectImmutable = new HashSet<>();
        collectProjectTypes(rawTexts, projectTypes, projectImmutable);
        PROJECT_TYPES.set(projectTypes);
        PROJECT_IMMUTABLE_TYPES.set(projectImmutable);
        String projectNullsafety = null;
        String projectLocale = null;
        for (HModuleBlock b : blocks) {
            if (b != null && b.props.containsKey("hl.nullsafety")) {
                projectNullsafety = b.props.get("hl.nullsafety");
            }
            if (b != null && b.props.containsKey("hl.locale")) {
                projectLocale = b.props.get("hl.locale");
            }
        }
        PROJECT_NULLSAFETY.set(projectNullsafety);
        PROJECT_LOCALE.set(projectLocale);
        Map<String, List<String>> packageImports = new LinkedHashMap<>();
        for (String raw : rawTexts) {
            if (raw == null || !raw.contains(IMPORT_MARK)) {
                continue;
            }
            java.util.regex.Matcher pk = PACKAGE_PATTERN.matcher(raw);
            if (!pk.find()) {
                continue;// `def import` in a module file: it is the environment of the module, for the projects that depend on it
            }
            java.util.regex.Matcher im = IMPORT_MARK_PATTERN.matcher(raw);
            while (im.find()) {
                packageImports.computeIfAbsent(pk.group(1), k -> new ArrayList<>()).add(im.group(1).trim());
            }
        }
        PACKAGE_IMPORTS.set(packageImports);
        Set<String> generics = new HashSet<>();
        for (String raw : rawTexts) {
            if (raw != null) {
                collectGenerics(raw, generics);
            }
        }
        GENERICS.set(generics);
        Set<String> found = new HashSet<>();
        for (String raw : rawTexts) {
            if (raw == null || !raw.contains("def op")) {
                continue;
            }
            List<Tok> toks = lex(raw);
            for (int i = 0; i + 2 < toks.size(); i++) {
                if (toks.get(i).text.equals("def") && toks.get(i + 1).text.equals("op")) {
                    int open = i + 2;
                    while (open < toks.size() && !toks.get(open).text.equals("(")) {
                        open++;
                    }
                    int close = open < toks.size() ? matching(toks, open) : -1;
                    if (close < 0) {
                        continue;
                    }
                    List<Tok> p = toks.subList(open + 1, close);
                    if (p.size() >= 2 && p.get(0).text.equals("this") && !p.get(1).text.equals("[") && allSymbols(p, 1, p.size())) {
                        StringBuilder sp = new StringBuilder();
                        for (int k = 1; k < p.size(); k++) {
                            sp.append(p.get(k).text);
                        }
                        // a binary operator has an operand type after its symbols, so only a pattern that ends with the symbols is postfix
                        found.add("postfix:" + sp);
                    } else if (p.size() >= 3 && p.get(0).text.equals("|") && p.get(1).text.equals("this") && p.get(2).text.equals("|")) {
                        found.add("around:|");
                    }
                }
            }
        }
        POSTFIX.set(found);
        collectUserInfix(rawTexts);
    }

    private static void collectUserInfix(List<String> rawTexts) {
        Map<String, UserInfix> infix = new LinkedHashMap<>();
        Map<String, int[]> groups = null;
        for (String raw : rawTexts) {
            if (raw == null || !raw.contains("def op")) {
                continue;
            }
            List<Tok> toks = lex(raw);
            for (int i = 0; i + 2 < toks.size(); i++) {
                if (!(toks.get(i).text.equals("def") && toks.get(i + 1).text.equals("op"))) {
                    continue;
                }
                int open = i + 2;
                while (open < toks.size() && !toks.get(open).text.equals("(")) {
                    open++;
                }
                int close = open < toks.size() ? matching(toks, open) : -1;
                if (close < 0) {
                    continue;
                }
                List<Tok> p = toks.subList(open + 1, close);
                if (p.size() >= 2 && p.get(p.size() - 1).text.equals("this") && allSymbols(p, 0, p.size() - 1) && isUserPrefixSpelling(spellingOf(p, 0, p.size() - 1))) {
                    String prefixSpelling = spellingOf(p, 0, p.size() - 1);
                    infix.put("prefix:" + prefixSpelling, new UserInfix(prefixSpelling, 1600, true, true));
                    continue;
                }
                if (p.size() < 3 || !p.get(0).text.equals("this") || p.get(1).text.equals("[")) {
                    continue;
                }
                StringBuilder sp = new StringBuilder();
                int k = 1;
                while (k < p.size() && !p.get(k).word) {
                    sp.append(p.get(k).text);
                    k++;
                }
                String spelling = sp.toString();
                if (k >= p.size() || OPERATOR_METHODS.containsKey(spelling) || !isOperatorSpelling(spelling) || STANDARD_OPERATORS.contains(spelling)) {
                    continue;
                }
                int level = 1100;// a symbol with no group parses like `+`
                boolean right = false;
                if (close + 2 < toks.size() && toks.get(close + 1).text.equals("in") && toks.get(close + 2).word) {
                    if (groups == null) {
                        groups = collectPrecedenceGroups(rawTexts);
                    }
                    int[] g = groups.get(toks.get(close + 2).text);
                    if (g == null) {
                        throw new IllegalStateException("HL-E-PRECEDENCE: operator `" + spelling + "` is placed in `" + toks.get(close + 2).text + "`, which no `def precedence` declares");
                    }
                    level = g[0];
                    right = g[1] == 1;
                }
                UserInfix had = infix.get(spelling);
                if (had != null && (had.level != level || had.right != right)) {
                    throw new IllegalStateException("HL-E-PRECEDENCE-CLASH: operator `" + spelling + "` is declared in two precedence groups");
                }
                infix.put(spelling, new UserInfix(spelling, level, right));
            }
        }
        if (groups == null && rawTexts.stream().anyMatch(t -> t != null && t.contains("def precedence"))) {
            collectPrecedenceGroups(rawTexts);// a group nobody uses yet is still checked
        }
        USER_INFIX.set(infix);
        if (!infix.isEmpty()) {
            net.hl.compiler.core.HadraLanguage.declareUserInfixOperators(new ArrayList<>(infix.values()));
        }
    }

    /** the binary spellings the language knows already: `def op` on one of them is the ordinary operator method, not a new symbol */
    private static final Set<String> STANDARD_OPERATORS = new HashSet<>(java.util.Arrays.asList("&&", "||", "==", "!=", "===", "!==", "<<", ">>", ">>>", "..",
            "..<", "<..", "<..<", "??", "?.", "::", "->", "=>", "<=>", "**", "++", "--"));

    /**
     * `for (x : xs) -> { ... lastExpr }` (TODO §2): a block body whose final statement is an expression without a
     * semicolon yields that expression, exactly as if `yield lastExpr;` had been written. Only the top-level last
     * statement of a parenthesised `for (...) -> { ... }` is rewritten; a body that already contains `yield` is left
     * to the parser.
     */
    private static void forExpressionLastExpression(List<Tok> toks, int headerEnd, List<String[]> edits) {
        for (int i = 0; i + 3 < toks.size(); i++) {
            if (!toks.get(i).word || !toks.get(i).text.equals("for") || toks.get(i).start < headerEnd) {
                continue;
            }
            if (!toks.get(i + 1).text.equals("(")) {
                continue;
            }
            int close = matching(toks, i + 1);
            if (close < 0 || close + 2 >= toks.size() || !toks.get(close + 1).text.equals("-") || !toks.get(close + 2).text.equals(">")) {
                continue;
            }
            int open = close + 3;
            if (open >= toks.size() || !toks.get(open).text.equals("{")) {
                continue;
            }
            int end = matchingBrace(toks, open);
            if (end < 0 || end <= open + 1) {
                continue;
            }
            boolean hasYield = false;
            for (int q = open + 1; q < end; q++) {
                if (toks.get(q).word && toks.get(q).text.equals("yield")) {
                    hasYield = true;
                    break;
                }
            }
            int last = end - 1;
            if (toks.get(last).text.equals(";") || toks.get(last).text.equals("}")) {
                continue;
            }
            if (hasYield) {
                throw new IllegalStateException("HL-E-YIELD-MIX: a for-expression body cannot mix `yield` with a trailing expression");
            }
            // find the start of the last top-level statement
            int depth = 0;
            int stmtStart = open + 1;
            for (int q = open + 1; q <= last; q++) {
                String x = toks.get(q).text;
                if (x.equals("(") || x.equals("[") || x.equals("{")) {
                    depth++;
                } else if (x.equals(")") || x.equals("]") || x.equals("}")) {
                    depth--;
                } else if (depth == 0 && x.equals(";")) {
                    stmtStart = q + 1;
                }
            }
            if (stmtStart > last) {
                continue;
            }
            Tok first = toks.get(stmtStart);
            if (first.word && List.of("return", "throw", "break", "continue", "yield", "var", "fun", "type", "def", "if", "for", "while", "switch", "try", "do").contains(first.text)) {
                continue;
            }
            edit(edits, first.start, first.start, "yield ");
            edit(edits, toks.get(last).end, toks.get(last).end, ";");
        }
    }

    /** `@private def package p;`: keep a marker comment and a normal package declaration for the parser */
    /** `Apple.of(args)` is the explicit form of a declared factory: call its lowered static constructor function */
    private static void factoryCalls(List<Tok> toks, int headerEnd, List<String[]> edits) {
        Map<String, String> factories = PROJECT_FACTORIES.get();
        if (factories == null || factories.isEmpty()) {
            return;
        }
        for (int i = 0; i + 3 < toks.size(); i++) {
            Tok t = toks.get(i);
            if (!t.word || !factories.containsKey(t.text) || (i > 0 && toks.get(i - 1).text.equals("."))
                    || !toks.get(i + 1).text.equals(".") || !toks.get(i + 2).word || !toks.get(i + 2).text.equals("of")
                    || !toks.get(i + 3).text.equals("(")) {
                continue;
            }
            edit(edits, t.start, toks.get(i + 2).end, factories.get(t.text));
            i += 3;
        }
    }

    /**
     * `@factory fun Apple of(Int n) -> ...` / `@implicit fun Apple of(Int n) -> ...` declares a construction factory: it becomes the
     * static constructor function `fun Apple newApple(Int n)` the resolver already looks for when constructing `Apple(...)` and when
     * converting implicitly (`@implicit`).
     */
    private static void factories(List<Tok> toks, int headerEnd, String text, List<String[]> edits) {
        for (int i = 0; i + 3 < toks.size(); i++) {
            Tok at = toks.get(i);
            Tok ann = toks.get(i + 1);
            if (at.start < headerEnd || !at.text.equals("@") || !ann.word || !(ann.text.equals("factory") || ann.text.equals("implicit"))) {
                continue;
            }
            int fun = i + 2;
            if (fun >= toks.size() || !toks.get(fun).word || !toks.get(fun).text.equals("fun")) {
                continue;
            }
            if (fun + 1 < toks.size() && toks.get(fun + 1).word && toks.get(fun + 1).text.equals("this")) {
                // `@implicit fun this(...) -> this(...)`: a conversion constructor; the parser reads the constructor itself
                edit(edits, at.start, ann.end, "");
                i = fun + 1;
                continue;
            }
            int nameIdx = -1;
            for (int j = fun + 1; j + 1 < toks.size(); j++) {
                String x = toks.get(j).text;
                if (x.equals(";") || x.equals("{")) {
                    break;
                }
                if (toks.get(j).word && x.equals("of") && toks.get(j + 1).text.equals("(")) {
                    nameIdx = j;
                    break;
                }
            }
            if (nameIdx < 0) {
                continue;
            }
            String typeName = null;
            int angle = 0;
            for (int j = fun + 1; j < nameIdx; j++) {
                Tok t = toks.get(j);
                if (t.text.equals("<")) {
                    angle++;
                } else if (t.text.equals(">")) {
                    angle--;
                } else if (angle == 0 && t.word) {
                    typeName = t.text;
                }
            }
            if (typeName == null || typeName.isEmpty()) {
                continue;
            }
            edit(edits, at.start, ann.end, "");
            edit(edits, toks.get(nameIdx).start, toks.get(nameIdx).end,
                    (ann.text.equals("implicit") ? "implicitNew" : "new") + typeName);
            i = nameIdx;
        }
    }

    private static void privatePackageDirectives(List<Tok> toks, int headerEnd, List<String[]> edits) {
        for (int i = 0; i + 2 < toks.size(); i++) {
            Tok at = toks.get(i);
            if (!at.text.equals("@") || !toks.get(i + 1).word || !toks.get(i + 1).text.equals("private")) {
                continue;
            }
            int pkg = i + 2;
            if (pkg < toks.size() && toks.get(pkg).word && toks.get(pkg).text.equals("def")) {
                pkg++;
            }
            if (pkg >= toks.size() || !toks.get(pkg).word || !toks.get(pkg).text.equals("package")) {
                continue;
            }
            int removeTo = pkg - 1;
            if (removeTo < i + 1) {
                removeTo = i + 1;
            }
            edit(edits, at.start, toks.get(removeTo).end, "/*@privatePackage*/");
            i = pkg;
        }
    }

    /** TODO §3 glyph spellings of the library-defined quantifiers: `∑ ∏ ∫ ∀ ∃` are ASCII aliases at the front end */
    private static final Map<String, String> QUANTIFIER_GLYPHS = Map.of(
            "∑", "sum", "∏", "prod", "∫", "integral", "∀", "forall", "∃", "exists"
    );

    private static void quantifierGlyphs(List<Tok> toks, int headerEnd, List<String[]> edits) {
        for (Tok t : toks) {
            if (t.start >= headerEnd && !t.word) {
                String ascii = QUANTIFIER_GLYPHS.get(t.text);
                if (ascii != null) {
                    edit(edits, t.start, t.end, ascii);
                }
            }
        }
    }

    private static final ThreadLocal<Boolean> CURRENT_V1 = ThreadLocal.withInitial(() -> false);

    /** whether the project being compiled on this thread is Standard Dialect v1 (its `case x:` falls through, as in Java; the legacy dialect always breaks) */
    public static boolean currentProjectIsV1() {
        return CURRENT_V1.get();
    }

    public static void setCurrentProjectIsV1(boolean v1) {
        CURRENT_V1.set(v1);
    }

    public static void endProject() {
        POSTFIX.remove();
        USER_INFIX.remove();
        MERGED.remove();
        PROJECT_HAS_IDENTITY.remove();
        PROJECT_ALIASES.remove();
        PROJECT_FACTORIES.remove();
        PACKAGE_IMPORTS.remove();
        GENERICS.remove();
        PROJECT_TYPES.remove();
        PROJECT_IMMUTABLE_TYPES.remove();
        PROJECT_NULLSAFETY.remove();
        PROJECT_LOCALE.remove();
    }

    /** the source-declared type names of the project and which of them are @immutable/@value (a @const/@immutable field may not use a mutable user type) */
    private static void collectProjectTypes(List<String> rawTexts, Set<String> types, Set<String> immutable) {
        for (String raw : rawTexts) {
            if (raw == null) {
                continue;
            }
            List<Tok> toks = lex(raw);
            for (int i = 0; i < toks.size(); i++) {
                Tok t = toks.get(i);
                int kind = -1;
                int nameAt = -1;
                if (t.word && t.text.equals("type")) {
                    int k = i + 1;
                    if (k < toks.size() && toks.get(k).word && List.of("class", "interface", "enum", "alias").contains(toks.get(k).text)) {
                        if (toks.get(k).text.equals("alias")) {
                            continue;
                        }
                        k++;
                    }
                    if (k < toks.size() && toks.get(k).word) {
                        kind = i;
                        nameAt = k;
                    }
                } else if (t.word && t.text.equals("class")) {
                    int k = i + 1;
                    if (k < toks.size() && toks.get(k).word) {
                        kind = i;
                        nameAt = k;
                    }
                }
                if (kind < 0 || nameAt < 0) {
                    continue;
                }
                String name = toks.get(nameAt).text;
                types.add(name);
                int b = kind - 1;
                while (b >= 0) {
                    String x = toks.get(b).text;
                    if (x.equals(";") || x.equals("{") || x.equals("}")) {
                        break;
                    }
                    b--;
                }
                for (int q = b + 1; q < kind; q++) {
                    Tok a = toks.get(q);
                    if (a.word && (a.text.equals("immutable") || a.text.equals("value"))) {
                        // only an annotation (@immutable / @value), not an identifier used in some other declaration
                        if (q > 0 && toks.get(q - 1).text.equals("@")) {
                            immutable.add(name);
                        }
                    }
                }
            }
        }
    }

    /** `n!` is `n.postfixBang()`, `|x|` is `(x).aroundBars()`, for the operators the project declares */
    private static void userOperators(List<Tok> toks, int headerEnd, String text, List<String[]> edits) {
        Set<String> declared = POSTFIX.get();
        if (declared == null || declared.isEmpty()) {
            return;
        }
        for (String d : declared) {
            if (d.startsWith("postfix:")) {
                String spelling = d.substring("postfix:".length());
                for (int k = 1; k < toks.size(); k++) {
                    // the spelling may be several symbol tokens written together
                    int e = k;
                    StringBuilder sb = new StringBuilder();
                    while (e < toks.size() && !toks.get(e).word && sb.length() < spelling.length() && (e == k || toks.get(e).start == toks.get(e - 1).end)) {
                        sb.append(toks.get(e).text);
                        e++;
                    }
                    if (!sb.toString().equals(spelling) || toks.get(k).start < headerEnd) {
                        continue;
                    }
                    Tok prev = toks.get(k - 1);
                    boolean operand = prev.word && !java.util.Arrays.asList("return", "in", "is", "case", "if", "while", "else", "var", "val").contains(prev.text)
                            || prev.text.equals(")") || prev.text.equals("]") || prev.text.length() > 0 && Character.isDigit(prev.text.charAt(0));
                    Tok after = e < toks.size() ? toks.get(e) : null;
                    boolean attached = prev.end == toks.get(k).start;
                    boolean nextStartsOperand = after != null && (after.word || after.text.startsWith("\"") || after.text.equals("(")
                            || Character.isDigit(after.text.charAt(0)) && after.start - toks.get(e - 1).end >= 0 && !spelling.equals("!"));
                    if (!operand || (spelling.equals("!") && (!attached || (after != null && after.text.equals("="))))
                            || (!spelling.equals("!") && nextStartsOperand)) {
                        continue;
                    }
                    int start = chainStart(toks, k);
                    boolean literal = Character.isDigit(prev.text.charAt(0));
                    String name = "postfix" + symbolName(java.util.Collections.singletonList(new Tok(0, spelling.length(), spelling, false)), 0, 1);
                    if (literal && start == k - 1) {
                        edit(edits, prev.start, prev.start, "(");
                        edit(edits, toks.get(k).start, toks.get(e - 1).end, ")." + name + "()");
                    } else {
                        edit(edits, toks.get(k).start, toks.get(e - 1).end, "." + name + "()");
                    }
                    k = e - 1;
                }
            } else if (d.startsWith("around:")) {
                for (int k = 0; k + 2 < toks.size(); k++) {
                    Tok open = toks.get(k);
                    if (!open.text.equals("|") || open.start < headerEnd || toks.get(k + 1).start != open.end) {
                        continue;
                    }
                    Tok prev = k > 0 ? toks.get(k - 1) : null;
                    boolean afterOperand = prev != null && (prev.word && !java.util.Arrays.asList("return", "in", "is", "case", "if", "while", "else").contains(prev.text)
                            || prev.text.equals(")") || prev.text.equals("]") || Character.isDigit(prev.text.charAt(0)));
                    if (afterOperand || toks.get(k + 1).text.equals("|")) {
                        continue;
                    }
                    int depth = 0;
                    int close = -1;
                    for (int q = k + 1; q < toks.size(); q++) {
                        String x = toks.get(q).text;
                        if (x.equals("(") || x.equals("[") || x.equals("{")) {
                            depth++;
                        } else if (x.equals(")") || x.equals("]") || x.equals("}")) {
                            if (depth == 0) {
                                break;
                            }
                            depth--;
                        } else if (depth == 0 && x.equals("|") && toks.get(q - 1).end == toks.get(q).start && !(q + 1 < toks.size() && toks.get(q + 1).text.equals("|"))) {
                            close = q;
                            break;
                        } else if (depth == 0 && (x.equals(";") || x.equals(","))) {
                            break;
                        }
                    }
                    if (close > 0) {
                        edit(edits, open.start, open.end, "(");
                        edit(edits, toks.get(close).start, toks.get(close).end, ").aroundBars()");
                        k = close;
                    }
                }
            }
        }
    }

    /**
     * `@nullsafety on;` (D7.4): a type is non-null unless it ends with `?`. What is checked here is what the text alone shows: a `null` literal given
     * to a declaration or parameter default whose type is not nullable, `return null` (or `-> null`) in a function whose return type is not
     * nullable, and `x = null` for a name declared exactly once in the file with a non-nullable type. A `T?` name declared once and dereferenced with `.` before any test of it in the text is refused too
     * (a textual approximation of flow typing). Violations are `HL-E-NULL`.
     */
    /**
     * `@const` is deep (decisions 7.2): beside being final, the declared type must not be one the library defines as mutable. `@const List<Int> xs`,
     * `@const Int[] a` and `@const StringBuilder b` are refused (`HL-E-CONST`); `@const var x = …` has no written type and is not judged here.
     */
    private static void deepConst(List<Tok> toks, int headerEnd) {
        for (int i = 0; i + 3 < toks.size(); i++) {
            Tok at = toks.get(i);
            Tok name = toks.get(i + 1);
            if (!at.text.equals("@") || at.start < headerEnd || !name.word || name.start != at.end || !name.text.equals("const")) {
                continue;
            }
            int j = i + 2;
            while (j + 1 < toks.size() && toks.get(j).text.equals("@") && toks.get(j + 1).word) {
                j += 2;
            }
            if (j < toks.size() && toks.get(j).word && toks.get(j).text.equals("var")) {
                // `@const var x = Box(1)`: when the initializer names a mutable type the inferred type is mutable too
                int eq = -1;
                for (int q = j + 1; q < toks.size(); q++) {
                    String x = toks.get(q).text;
                    if (x.equals("=")) {
                        eq = q;
                        break;
                    }
                    if (x.equals(";") || x.equals("{") || x.equals("}")) {
                        break;
                    }
                }
                if (eq > 0) {
                    int q = eq + 1;
                    if (q < toks.size() && toks.get(q).word && toks.get(q).text.equals("new")) {
                        q++;
                    }
                    if (q < toks.size() && toks.get(q).word) {
                        String offending = mutableTypeName(toks, q, q, new HashSet<>());
                        if (offending != null) {
                            String vname = j + 1 < toks.size() && toks.get(j + 1).word ? toks.get(j + 1).text : "value";
                            throw new IllegalStateException("HL-E-CONST: `" + vname + "` is @const but its inferred type `" + offending
                                    + "` is mutable; write an immutable type or use @final");
                        }
                    }
                }
                continue;
            }
            if (j < toks.size() && toks.get(j).word && List.of("type", "class", "interface", "enum", "fun", "def", "abstract").contains(toks.get(j).text)) {
                continue;
            }
            int m = j;
            int angle = 0;
            while (m < toks.size()) {
                String x = toks.get(m).text;
                if (x.equals("<")) {
                    angle++;
                } else if (x.equals(">")) {
                    angle--;
                } else if (angle == 0 && (x.equals("=") || x.equals(";") || x.equals("(") || x.equals("{") || x.equals(")") || x.equals(","))) {
                    break;
                }
                m++;
            }
            if (m - 1 <= j || m >= toks.size() || !toks.get(m - 1).word) {
                continue;
            }
            String offending = mutableTypeName(toks, j, m - 1, new HashSet<>());
            if (offending != null) {
                throw new IllegalStateException("HL-E-CONST: `" + toks.get(m - 1).text + "` is @const but its type `" + offending
                        + "` is mutable; use an immutable type or @final");
            }
        }
    }

    private static final Map<String, String> LOWERCASE_PRIMITIVES = Map.of("int", "Int", "long", "Long", "short", "Short", "byte", "Byte",
            "char", "Char", "boolean", "Bool", "double", "Double", "float", "Float");

    /** Java's lowercase primitive names are not types of the standard dialect: `Int`, `Bool`… are (DECISIONS §7.4) */
    private static void lowercasePrimitives(List<Tok> toks, int headerEnd, String text) {
        for (int i = 0; i < toks.size(); i++) {
            Tok t = toks.get(i);
            String good = t.word && t.start >= headerEnd ? LOWERCASE_PRIMITIVES.get(t.text) : null;
            if (good == null || (i > 0 && toks.get(i - 1).text.equals("."))
                    || (i + 1 < toks.size() && toks.get(i + 1).text.equals("("))) {
                continue;
            }
            int line = 1;
            for (int k = 0; k < t.start && k < text.length(); k++) {
                if (text.charAt(k) == '\n') {
                    line++;
                }
            }
            throw new IllegalStateException("HL-E-PRIMITIVE: line " + line + ": `" + t.text + "` is not a type of the standard dialect; write `" + good + "`");
        }
    }

    /** `Int x[]` / `Int x[3]` (C and Java) clash with the initializer forms of §3: the dimensions go on the type, `Int[] x(1,2)`, `Int[3] x` */
    private static void cStyleArrayDeclarators(List<Tok> toks, int headerEnd, String text) {
        for (int i = 1; i + 1 < toks.size(); i++) {
            Tok t = toks.get(i);
            Tok prev = toks.get(i - 1);
            if (t.start >= headerEnd && t.word && toks.get(i + 1).text.equals("[") && prev.word && Character.isUpperCase(prev.text.charAt(0))
                    && !(i > 1 && toks.get(i - 2).text.equals("."))) {
                int line = 1;
                for (int k = 0; k < t.start && k < text.length(); k++) {
                    if (text.charAt(k) == '\n') {
                        line++;
                    }
                }
                throw new IllegalStateException("HL-E-ARRAY-DECLARATOR: line " + line + ": `" + prev.text + " " + t.text + "[…]` is not part of the dialect; write `"
                        + prev.text + "[…] " + t.text + "`");
            }
        }
    }

    private static final Set<String> MUTABLE_TYPES = new HashSet<>(java.util.Arrays.asList("List", "ArrayList", "LinkedList", "Map", "HashMap", "TreeMap",
            "LinkedHashMap", "Set", "HashSet", "TreeSet", "LinkedHashSet", "Collection", "Queue", "Deque", "ArrayDeque", "StringBuilder", "StringBuffer", "Date"));

    /** `System.in` is `HDefaults.stdin()`: `in` is the membership operator, which the parser does not take as a member name after a dot */
    private static void standardInput(List<Tok> toks, int headerEnd, List<String[]> edits) {
        for (int i = 2; i < toks.size(); i++) {
            Tok t = toks.get(i);
            if (t.start < headerEnd || !t.text.equals("in") || !toks.get(i - 1).text.equals(".") || !toks.get(i - 2).word || !toks.get(i - 2).text.equals("System")
                    || i >= 3 && toks.get(i - 3).text.equals(".")) {
                continue;
            }
            if (i + 1 < toks.size() && toks.get(i + 1).text.equals("(")) {
                continue;
            }
            edit(edits, toks.get(i - 2).start, t.end, "net.hl.lang.HDefaults.stdin()");
        }
    }

    /**
     * `@immutable` (and `@value`, which implies it) on a class is checked: every field is final (a constructor parameter is one only while no
     * method assigns it), no method assigns a field, and no field has a type the library defines as mutable (arrays, `List`, `Map`, `Set`,
     * `StringBuilder`, `Date`…). Textual, like the null checks: it reads the class as written, so it is a safety net and not a proof.
     */
    private static void immutableTypes(List<Tok> toks, int headerEnd, String text) {
        for (int i = 0; i + 2 < toks.size(); i++) {
            Tok at = toks.get(i);
            Tok name = toks.get(i + 1);
            if (!at.text.equals("@") || at.start < headerEnd || !name.word || name.start != at.end
                    || !(name.text.equals("immutable") || name.text.equals("value"))) {
                continue;
            }
            int j = i + 2;
            while (j + 1 < toks.size() && toks.get(j).text.equals("@") && toks.get(j + 1).word) {
                j += 2;
                if (j < toks.size() && toks.get(j).text.equals("(")) {
                    int c = matching(toks, j);
                    j = c < 0 ? toks.size() : c + 1;
                }
            }
            if (j < toks.size() && toks.get(j).word && toks.get(j).text.equals("type")) {
                j++;
            }
            if (j + 1 >= toks.size() || !toks.get(j).word || !toks.get(j).text.equals("class")) {
                continue;
            }
            String cls = toks.get(j + 1).text;
            int k = j + 2;
            List<String> fields = new ArrayList<>();
            if (k < toks.size() && toks.get(k).text.equals("<")) {
                int depth = 0;
                for (; k < toks.size(); k++) {
                    if (toks.get(k).text.equals("<")) {
                        depth++;
                    } else if (toks.get(k).text.equals(">") && --depth == 0) {
                        k++;
                        break;
                    }
                }
            }
            if (k < toks.size() && toks.get(k).text.equals("(")) {
                int close = matching(toks, k);
                if (close < 0) {
                    continue;
                }
                int from = k + 1;
                int depth = 0;
                for (int m = k + 1; m <= close; m++) {
                    String x = toks.get(m).text;
                    if (x.equals("<") || x.equals("(") || x.equals("[")) {
                        depth++;
                    } else if (x.equals(">") || x.equals("]") || (x.equals(")") && m != close)) {
                        depth--;
                    } else if (depth == 0 && (x.equals(",") || m == close)) {
                        if (m > from) {
                            requireImmutableType(cls, toks.get(m - 1).text, toks, from, m - 2);
                            fields.add(toks.get(m - 1).text);
                        }
                        from = m + 1;
                    }
                }
                k = close + 1;
            }
            while (k < toks.size() && !toks.get(k).text.equals("{") && !toks.get(k).text.equals(";")) {
                if (toks.get(k).text.equals("(")) {
                    int c = matching(toks, k);
                    k = c < 0 ? toks.size() : c;
                }
                k++;
            }
            if (k >= toks.size() || !toks.get(k).text.equals("{")) {
                continue;
            }
            int end = matchingKind(toks, k);
            if (end < 0) {
                continue;
            }
            // fields of the body: statements at depth 1 that are not members with their own parentheses or braces
            int depth = 0;
            int stmt = k + 1;
            for (int m = k + 1; m < end; m++) {
                String x = toks.get(m).text;
                if (x.equals("{") || x.equals("(") || x.equals("[")) {
                    depth++;
                } else if (x.equals("}") || x.equals(")") || x.equals("]")) {
                    depth--;
                    if (depth == 0 && x.equals("}")) {
                        stmt = m + 1;
                    }
                } else if (depth == 0 && (x.equals(";") || x.equals("=") && !toks.get(m - 1).text.matches("[=!<>+\\-*/%&|^]"))) {
                    // a field declaration `[@ann]* Type name` ending at `;` or `=` (a member with `(` before it is a function and has no `=` here)
                    boolean member = false;
                    boolean fin = false;
                    int first = stmt;
                    for (int q = stmt; q < m; q++) {
                        Tok tq = toks.get(q);
                        if (tq.text.equals("(")) {
                            member = true;
                        }
                        if (tq.word && List.of("fun", "def", "type", "class", "interface", "enum", "static").contains(tq.text) && !(q > 0 && toks.get(q - 1).text.equals("."))) {
                            member = true;
                        }
                        if (tq.word && q > 0 && toks.get(q - 1).text.equals("@") && List.of("final", "val", "const", "readonly").contains(tq.text)) {
                            fin = true;
                        }
                    }
                    if (!member && m - 1 > stmt && toks.get(m - 1).word) {
                        int nameIdx = m - 1;
                        int ty = stmt;
                        while (ty < nameIdx && (toks.get(ty).text.equals("@") || ty > 0 && toks.get(ty - 1).text.equals("@") && toks.get(ty).word)) {
                            ty++;
                        }
                        if (ty < nameIdx) {
                            String fname = toks.get(nameIdx).text;
                            if (!fin) {
                                throw new IllegalStateException("HL-E-IMMUTABLE: field `" + fname + "` of the @immutable class " + cls + " must be final; write @final");
                            }
                            requireImmutableType(cls, fname, toks, ty, nameIdx - 1);
                            fields.add(fname);
                        }
                    }
                    if (x.equals(";")) {
                        stmt = m + 1;
                    } else {
                        // skip the initializer up to its `;`
                        while (m < end && !(toks.get(m).text.equals(";") && depth == 0)) {
                            String y = toks.get(m).text;
                            if (y.equals("{") || y.equals("(") || y.equals("[")) {
                                depth++;
                            } else if (y.equals("}") || y.equals(")") || y.equals("]")) {
                                depth--;
                            }
                            m++;
                        }
                        stmt = m + 1;
                    }
                }
            }
            // assignments to a field inside the body (methods): `x = …`, `x += …`, `x++`, `this.x = …`
            for (int m = k + 1; m + 1 < end; m++) {
                Tok f = toks.get(m);
                if (!f.word || !fields.contains(f.text)) {
                    continue;
                }
                Tok prev = toks.get(m - 1);
                Tok nx = toks.get(m + 1);
                boolean viaThis = prev.text.equals(".") && m >= 2 && toks.get(m - 2).text.equals("this");
                if (prev.text.equals(".") && !viaThis || prev.word && !List.of("return", "else", "yield", "throw").contains(prev.text)) {
                    continue;// `a.x = …` is another object's field and `Int x = …` declares a local
                }
                boolean assigns = nx.text.equals("=") && !(m + 2 < toks.size() && toks.get(m + 2).text.equals("="))
                        || nx.text.matches("[-+*/%&|^]") && m + 2 < toks.size() && toks.get(m + 2).text.equals("=") && toks.get(m + 2).start == nx.end
                        || nx.text.equals("++") || nx.text.equals("--") || prev.text.equals("++") || prev.text.equals("--")
                        || (nx.text.equals("+") || nx.text.equals("-")) && m + 2 < toks.size() && toks.get(m + 2).text.equals(nx.text) && toks.get(m + 2).start == nx.end
                        || (prev.text.equals("+") || prev.text.equals("-")) && m >= 2 && toks.get(m - 2).text.equals(prev.text) && toks.get(m - 2).end == prev.start;
                boolean inFunction = false;
                int dd = 0;
                for (int q = m; q > k; q--) {
                    String y = toks.get(q).text;
                    if (y.equals("}")) {
                        dd++;
                    } else if (y.equals("{")) {
                        if (dd == 0) {
                            inFunction = true;
                            break;
                        }
                        dd--;
                    }
                }
                if (assigns && inFunction) {
                    throw new IllegalStateException("HL-E-IMMUTABLE: `" + f.text + "` is a field of the @immutable class " + cls + " and cannot be assigned; return a new "
                            + cls + " instead");
                }
            }
        }
    }

    private static void requireImmutableType(String cls, String field, List<Tok> toks, int from, int to) {
        String offending = mutableTypeName(toks, from, to, new HashSet<>());
        if (offending != null) {
            throw new IllegalStateException("HL-E-IMMUTABLE: `" + field + "` of the @immutable class " + cls + " has the mutable type `" + offending
                    + "`; copy it into an immutable value (List.copyOf) or make the class mutable");
        }
    }

    /** the first mutable type in [from, to], following type aliases, or null when all types are immutable/library-immutable */
    private static String mutableTypeName(List<Tok> toks, int from, int to, Set<String> seenAliases) {
        Set<String> projectTypes = PROJECT_TYPES.get();
        Set<String> projectImmutable = PROJECT_IMMUTABLE_TYPES.get();
        for (int q = from; q <= to && q < toks.size(); q++) {
            Tok t = toks.get(q);
            if (q > from && toks.get(q - 1).text.equals(".")) {
                continue;
            }
            if (t.text.equals("[") && q + 1 <= to && toks.get(q + 1).text.equals("]")) {
                return "array";
            }
            if (!t.word) {
                continue;
            }
            if (MUTABLE_TYPES.contains(t.text)) {
                return t.text;
            }
            if (projectTypes != null && projectTypes.contains(t.text)
                    && (projectImmutable == null || !projectImmutable.contains(t.text))) {
                return t.text;
            }
            Map<String, String> aliases = PROJECT_ALIASES.get();
            if (aliases != null && aliases.containsKey(t.text) && seenAliases.add(t.text)) {
                String target = aliases.get(t.text);
                List<Tok> tt = lex(target == null ? "" : target);
                String offending = mutableTypeName(tt, 0, tt.size() - 1, seenAliases);
                if (offending != null) {
                    return t.text + " -> " + offending;
                }
            }
        }
        return null;
    }

    /**
     * `if (x == null) <body>` with `x == null` as the whole condition, a body that neither returns, throws, breaks nor continues and no
     * `else`: the test proves nothing about the code after it. `q` is the index of `x`.
     */
    private static boolean testIsOnlyNullBranch(List<Tok> toks, int q) {
        int n = toks.size();
        if (q < 2 || q + 4 >= n || !toks.get(q - 1).text.equals("(") || !toks.get(q - 2).word || !toks.get(q - 2).text.equals("if")) {
            return false;
        }
        // `==` is one token or two
        int k = q + 1;
        if (toks.get(k).text.equals("==")) {
            k++;
        } else if (toks.get(k).text.equals("=") && toks.get(k + 1).text.equals("=")) {
            k += 2;
        } else {
            return false;
        }
        if (k + 1 >= n || !toks.get(k).text.equals("null") || !toks.get(k + 1).text.equals(")")) {
            return false;
        }
        int bodyStart = k + 2;
        int bodyEnd;
        if (toks.get(bodyStart).text.equals("{")) {
            bodyEnd = matchingKind(toks, bodyStart);
        } else {
            bodyEnd = bodyStart;
            while (bodyEnd < n && !toks.get(bodyEnd).text.equals(";")) {
                bodyEnd++;
            }
        }
        if (bodyEnd < 0 || bodyEnd >= n) {
            return false;
        }
        for (int m = bodyStart; m <= bodyEnd; m++) {
            Tok t = toks.get(m);
            if (t.word && List.of("return", "throw", "break", "continue", "yield").contains(t.text)) {
                return false;
            }
        }
        return !(bodyEnd + 1 < n && toks.get(bodyEnd + 1).word && toks.get(bodyEnd + 1).text.equals("else"));
    }

    private static void nullSafety(List<Tok> toks, int headerEnd, String text) {
        String mode = PROJECT_NULLSAFETY.get();// module default: off|warn|on
        for (int i = 0; i + 3 < toks.size(); i++) {
            if (toks.get(i).text.equals("@") && toks.get(i + 1).text.equals("nullsafety") && i + 2 < toks.size()) {
                String m = toks.get(i + 2).text;
                if (m.equals("on") || m.equals("off") || m.equals("warn")) {
                    mode = m;// the file directive overrides the module prop
                }
            }
        }
        if (mode == null || mode.isEmpty()) {
            mode = "warn";// D7.4: the default is warn; the directive/prop can set off or on
        }
        if ("off".equals(mode)) {
            return;
        }
        Map<String, List<Boolean>> declared = new HashMap<>();// name -> nullable flags of its declarations
        List<int[]> nullInits = new ArrayList<>();// [name token, null token]
        for (int k = 1; k + 1 < toks.size(); k++) {
            if (!toks.get(k).text.equals("=") || toks.get(k - 1).text.matches("[=!<>+\\-*/%&|^]") || !toks.get(k - 1).word) {
                continue;
            }
            int nameIdx = k - 1;
            // the type before the name: back to a boundary
            int b = nameIdx - 1;
            int angle = 0;
            while (b >= 0) {
                String x = toks.get(b).text;
                if (x.equals(">")) {
                    angle++;
                } else if (x.equals("<")) {
                    angle--;
                } else if (angle <= 0 && (x.equals(";") || x.equals("{") || x.equals("}") || x.equals("(") || x.equals(","))) {
                    break;
                }
                b--;
            }
            int from = b + 1;
            while (from < nameIdx && (toks.get(from).text.equals("@") || toks.get(from).text.equals("var") && toks.get(from).word
                    || toks.get(from - 1 >= 0 ? from - 1 : 0).text.equals("@"))) {
                from++;
            }
            if (from >= nameIdx) {
                continue;// `x = …` is an assignment, not a declaration
            }
            String type = text.substring(toks.get(from).start, toks.get(nameIdx - 1).end);
            boolean nullable = type.trim().endsWith("?");
            declared.computeIfAbsent(toks.get(nameIdx).text, n -> new ArrayList<>()).add(nullable);
            if (toks.get(k + 1).text.equals("null") && !nullable && toks.get(k).start >= headerEnd) {
                nullViolation(mode, "HL-E-NULL: `" + toks.get(nameIdx).text + "` is declared " + type.trim() + ", which does not accept null; write "
                        + type.trim() + "? to allow it");
            }
        }
        // `x = null` for a name with one non-nullable declaration
        for (int k = 1; k + 1 < toks.size(); k++) {
            if (toks.get(k).text.equals("=") && toks.get(k + 1).text.equals("null") && toks.get(k - 1).word && toks.get(k).start >= headerEnd
                    && !(k + 2 < toks.size() && toks.get(k + 2).text.equals("."))) {
                List<Boolean> d = declared.get(toks.get(k - 1).text);
                if (d != null && d.size() == 1 && !d.get(0) && (k < 2 || !toks.get(k - 2).text.equals(".")) ) {
                    // already reported when it is the declaration's own initializer; here the earlier loop did not throw, so it is a later assignment
                    boolean isInit = false;
                    for (int q = k - 2; q >= 0 && q >= k - 8; q--) {
                        if (toks.get(q).text.equals(";") || toks.get(q).text.equals("{") || toks.get(q).text.equals("}")) {
                            break;
                        }
                        isInit |= toks.get(q).word && !toks.get(q).text.equals("this");
                    }
                    if (!isInit) {
                        nullViolation(mode, "HL-E-NULL: `" + toks.get(k - 1).text + "` does not accept null: its declared type is not nullable");
                    }
                }
            }
        }
        // a `T? name` declared once and dereferenced with `.` before any test of it (`!= null`, `== null`, `is`, `??`, an assignment)
        Map<String, List<Integer>> nullableDecls = new HashMap<>();
        for (int q = 2; q + 1 < toks.size(); q++) {
            Tok n = toks.get(q);
            Tok qm = toks.get(q - 1);
            if (n.word && qm.text.equals("?") && qm.start == toks.get(q - 2).end
                    && (toks.get(q - 2).word || toks.get(q - 2).text.equals(">") || toks.get(q - 2).text.equals("]"))
                    && List.of("=", ";", ",", ")").contains(toks.get(q + 1).text)) {
                nullableDecls.computeIfAbsent(n.text, x -> new ArrayList<>()).add(q);
            }
        }
        for (Map.Entry<String, List<Integer>> e : nullableDecls.entrySet()) {
            List<Boolean> all = declared.get(e.getKey());
            if (e.getValue().size() != 1 || all != null && all.size() != 1) {
                continue;// declared more than once: which one a use refers to is not known from the text
            }
            int d = e.getValue().get(0);
            List<int[]> guards = nullableGuardRanges(toks, e.getKey());
            for (int q = d + 1; q + 2 < toks.size(); q++) {
                Tok t = toks.get(q);
                if (!t.word || !t.text.equals(e.getKey())) {
                    continue;
                }
                Tok pv = toks.get(q - 1);
                Tok nx = toks.get(q + 1);
                if (nx.text.equals(".") && (!pv.text.equals(".") || isThisMember(toks, q)) && !toks.get(q + 2).text.equals(".") && t.start >= headerEnd) {
                    boolean guarded = false;
                    for (int[] g : guards) {
                        if (q >= g[0] && q <= g[1] && !assignedBetween(toks, e.getKey(), g[0], q)) {
                            guarded = true;
                            break;
                        }
                    }
                    if (!guarded) {
                        nullViolation(mode, "HL-E-NULL: `" + t.text + "` may be null here: test it first (`if (" + t.text + " != null)`) or use `" + t.text + "?.`");
                    }
                }
            }
        }
        // `return null` / `-> null` in a function whose return type is not nullable
        for (int i = 0; i + 2 < toks.size(); i++) {
            if (!toks.get(i).word || !toks.get(i).text.equals("fun") || toks.get(i).start < headerEnd) {
                continue;
            }
            int open = i + 1;
            while (open < toks.size() && !toks.get(open).text.equals("(")) {
                open++;
            }
            if (open >= toks.size() || open == i + 1) {
                continue;
            }
            int close = matching(toks, open);
            if (close < 0) {
                continue;
            }
            String ret = open - 2 > i ? text.substring(toks.get(i + 1).start, toks.get(open - 2).end).trim() : "";
            if (ret.isEmpty() || ret.endsWith("?") || ret.equals("Void") || ret.equals("void")) {
                continue;
            }
            int bodyStart = close + 1;
            while (bodyStart < toks.size() && !toks.get(bodyStart).text.equals("{") && !(toks.get(bodyStart).text.equals("-") && bodyStart + 1 < toks.size()
                    && toks.get(bodyStart + 1).text.equals(">")) && !toks.get(bodyStart).text.equals(";")) {
                bodyStart++;
            }
            if (bodyStart >= toks.size()) {
                continue;
            }
            int bodyEnd;
            if (toks.get(bodyStart).text.equals("{")) {
                bodyEnd = matchingBrace(toks, bodyStart);
            } else if (toks.get(bodyStart).text.equals("-")) {
                bodyEnd = bodyStart;
                while (bodyEnd < toks.size() && !toks.get(bodyEnd).text.equals(";")) {
                    bodyEnd++;
                }
            } else {
                continue;
            }
            for (int q = bodyStart; q + 1 < Math.min(bodyEnd < 0 ? toks.size() : bodyEnd, toks.size()); q++) {
                boolean isReturnNull = toks.get(q).text.equals("return") && toks.get(q + 1).text.equals("null");
                boolean isArrowNull = toks.get(q).text.equals(">") && toks.get(q - 1).text.equals("-") && toks.get(q + 1).text.equals("null");
                if (isReturnNull || isArrowNull) {
                    nullViolation(mode, "HL-E-NULL: `" + toks.get(open - 1).text + "` returns " + ret + ", which does not accept null; write "
                            + ret + "? to allow it");
                }
            }
        }
    }

    private static void nullViolation(String mode, String message) {
        if ("on".equals(mode)) {
            throw new IllegalStateException(message);
        }
        if ("warn".equals(mode)) {
            NULL_WARNINGS.get().add(message.startsWith("HL-E-NULL") ? "HL-W-NULL" + message.substring("HL-E-NULL".length()) : message);
        }
    }

    /**
     * The token ranges where an `if` test proves that `name` is non-null: the positive branch of `if (x != null)`
     * (and the `else` branch of `if (x == null)`), the right-hand side of `x != null && x.member`, and — when the null
     * branch leaves by `return`/`throw`/`break`/`continue` — the rest of the enclosing block. This is still a textual
     * flow rule, but it no longer lets a test from one branch guard uses after the branch.
     */
    private static List<int[]> nullableGuardRanges(List<Tok> toks, String name) {
        List<int[]> ranges = new ArrayList<>();
        for (int i = 0; i + 3 < toks.size(); i++) {
            if (!toks.get(i).word || !(toks.get(i).text.equals("if") || toks.get(i).text.equals("while")) || !toks.get(i + 1).text.equals("(")) {
                continue;
            }
            boolean isWhile = toks.get(i).text.equals("while");
            int open = i + 1;
            int close = matching(toks, open);
            if (close < 0) {
                continue;
            }
            int polarity = 0;// +1: condition says non-null; -1: condition says null
            int testEnd = -1;
            int depth = 0;
            for (int q = open + 1; q < close; q++) {
                String x = toks.get(q).text;
                if (x.equals("(") || x.equals("[") || x.equals("{")) {
                    depth++;
                } else if (x.equals(")") || x.equals("]") || x.equals("}")) {
                    depth--;
                } else if (depth == 0 && toks.get(q).word && toks.get(q).text.equals(name)
                        && (q == open + 1 || !toks.get(q - 1).text.equals(".") || isThisMember(toks, q))) {
                    if (q + 1 < close && toks.get(q + 1).word && toks.get(q + 1).text.equals("is")) {
                        polarity = 1;
                        testEnd = q + 1;
                    } else if (isWordOp(toks, q, "!", "=", "null")) {
                        polarity = 1;
                        testEnd = q + 3;
                    } else if (isWordOp(toks, q, "=", "=", "null")) {
                        polarity = -1;
                        testEnd = q + 3;
                    } else if (q >= 4 && toks.get(q - 3).word && toks.get(q - 3).text.equals("null")
                            && isOp(toks, q - 2, "!", "=")) {
                        polarity = 1;
                        testEnd = q;
                    } else if (q >= 4 && toks.get(q - 3).word && toks.get(q - 3).text.equals("null")
                            && isOp(toks, q - 2, "=", "=")) {
                        polarity = -1;
                        testEnd = q;
                    }
                    if (polarity != 0) {
                        break;
                    }
                } else if (depth == 0 && x.equals("!") && q + 1 < close && toks.get(q + 1).text.equals("(")) {
                    // `if (!(x == null))`: read the inner test as positive
                    int innerClose = matching(toks, q + 1);
                    if (innerClose > 0) {
                        for (int k = q + 2; k < innerClose; k++) {
                            if (toks.get(k).word && toks.get(k).text.equals(name) && isWordOp(toks, k, "=", "=", "null")) {
                                polarity = 1;
                                testEnd = k + 3;
                                break;
                            }
                        }
                        if (polarity != 0) {
                            break;
                        }
                    }
                }
            }
            if (polarity == 0) {
                continue;
            }
            int thenStart = close + 1;
            if (thenStart >= toks.size()) {
                continue;
            }
            int thenEnd = statementRangeEnd(toks, thenStart);
            if (thenEnd < thenStart) {
                continue;
            }
            if (polarity > 0) {
                ranges.add(new int[]{thenStart, thenEnd});
                if (testEnd + 1 < close && !hasLogicalOr(toks, testEnd + 1, close)) {
                    ranges.add(new int[]{testEnd + 1, close});// `x != null && x.length() > 0`
                }
            }
            if (isWhile) {
                continue;// only the non-null condition guards the loop body
            }
            int afterThen = thenEnd + 1;
            int elseStart = -1;
            int elseEnd = -1;
            if (afterThen < toks.size() && toks.get(afterThen).word && toks.get(afterThen).text.equals("else")) {
                elseStart = afterThen + 1;
                elseEnd = elseStart < toks.size() ? statementRangeEnd(toks, elseStart) : -1;
                if (elseEnd < elseStart) {
                    elseStart = -1;
                }
            }
            if (polarity < 0 && elseStart >= 0) {
                ranges.add(new int[]{elseStart, elseEnd});
            }
            if (polarity < 0 && exits(toks, thenStart, thenEnd)) {
                int afterIf = elseStart >= 0 ? elseEnd + 1 : thenEnd + 1;
                int enclosingEnd = enclosingBlockEnd(toks, i);
                if (afterIf <= enclosingEnd) {
                    ranges.add(new int[]{afterIf, enclosingEnd});
                }
            }
        }
        // `s != null ? s.length() : 0` and `s == null ? 0 : s.length()` guard one branch of the ternary
        for (int q = 1; q + 2 < toks.size(); q++) {
            if (!toks.get(q).text.equals("?") || toks.get(q - 1).text.equals("?") || toks.get(q + 1).text.equals("?")) {
                continue;
            }
            int polarity = ternaryConditionPolarity(toks, name, q);
            if (polarity == 0) {
                continue;
            }
            int depth = 0;
            int nested = 0;
            int colon = -1;
            for (int k = q + 1; k < toks.size(); k++) {
                String x = toks.get(k).text;
                if (x.equals("(") || x.equals("[") || x.equals("{")) {
                    depth++;
                } else if (x.equals(")") || x.equals("]") || x.equals("}")) {
                    if (depth == 0) {
                        break;
                    }
                    depth--;
                } else if (depth == 0) {
                    if (x.equals("?")) {
                        nested++;
                    } else if (x.equals(":") && !(k + 1 < toks.size() && toks.get(k + 1).text.equals(":"))
                            && !(k > 0 && toks.get(k - 1).text.equals(":"))) {
                        if (nested == 0) {
                            colon = k;
                            break;
                        }
                        nested--;
                    } else if (x.equals(";") || x.equals(",") || x.equals("{")) {
                        break;
                    }
                }
            }
            if (colon < 0) {
                continue;
            }
            if (polarity > 0) {
                ranges.add(new int[]{q + 1, colon - 1});
            } else {
                int end = toks.size() - 1;
                int d = 0;
                for (int k = colon + 1; k < toks.size(); k++) {
                    String x = toks.get(k).text;
                    if (x.equals("(") || x.equals("[") || x.equals("{")) {
                        d++;
                    } else if (x.equals(")") || x.equals("]") || x.equals("}")) {
                        if (d == 0) {
                            end = k - 1;
                            break;
                        }
                        d--;
                    } else if (d == 0 && (x.equals(";") || x.equals(",") || x.equals(":"))) {
                        end = k - 1;
                        break;
                    }
                }
                ranges.add(new int[]{colon + 1, end});
            }
        }
        return ranges;
    }

    /** the token is `this.name`, a member access on the current instance */
    private static boolean isThisMember(List<Tok> toks, int idx) {
        return idx >= 2 && toks.get(idx - 1).text.equals(".") && toks.get(idx - 2).word && toks.get(idx - 2).text.equals("this");
    }

    /** +1 for `name != null ? …`, -1 for `name == null ? …` (either order of operands), 0 otherwise */
    private static int ternaryConditionPolarity(List<Tok> toks, String name, int question) {
        java.util.List<String> t = new java.util.ArrayList<>();
        for (int k = Math.max(0, question - 8); k < question; k++) {
            t.add(toks.get(k).text);
        }
        String n = name;
        java.util.List<java.util.List<String>> nonNull = java.util.Arrays.asList(
                java.util.Arrays.asList(n, "!", "=", "null"),
                java.util.Arrays.asList(n, "!=", "null"),
                java.util.Arrays.asList("null", "!", "=", n),
                java.util.Arrays.asList("null", "!=", n));
        java.util.List<java.util.List<String>> isNull = java.util.Arrays.asList(
                java.util.Arrays.asList(n, "=", "=", "null"),
                java.util.Arrays.asList(n, "==", "null"),
                java.util.Arrays.asList("null", "=", "=", n),
                java.util.Arrays.asList("null", "==", n));
        for (java.util.List<String> p : nonNull) {
            if (endsWith(t, p) || endsWithParen(t, p)) {
                return 1;
            }
        }
        for (java.util.List<String> p : isNull) {
            if (endsWith(t, p) || endsWithParen(t, p)) {
                return -1;
            }
        }
        return 0;
    }

    private static boolean endsWithParen(java.util.List<String> list, java.util.List<String> inner) {
        java.util.List<String> full = new java.util.ArrayList<>();
        full.add("(");
        full.addAll(inner);
        full.add(")");
        return endsWith(list, full);
    }

    private static boolean endsWith(java.util.List<String> list, java.util.List<String> suffix) {
        if (list.size() < suffix.size()) {
            return false;
        }
        int off = list.size() - suffix.size();
        for (int i = 0; i < suffix.size(); i++) {
            if (!list.get(off + i).equals(suffix.get(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isOp(List<Tok> toks, int idx, String a, String b) {
        if (idx < 0 || idx + 1 >= toks.size()) {
            return false;
        }
        if (toks.get(idx).text.equals(a + b)) {
            return true;
        }
        return toks.get(idx).text.equals(a) && toks.get(idx + 1).text.equals(b);
    }

    private static boolean isWordOp(List<Tok> toks, int idx, String a, String b, String word) {
        if (idx < 0 || idx + 3 >= toks.size()) {
            return false;
        }
        int k = idx + 1;
        if (toks.get(k).text.equals(a + b)) {
            k++;
        } else if (toks.get(k).text.equals(a) && k + 1 < toks.size() && toks.get(k + 1).text.equals(b)) {
            k += 2;
        } else {
            return false;
        }
        return k < toks.size() && toks.get(k).word && toks.get(k).text.equals(word);
    }

    private static boolean hasLogicalOr(List<Tok> toks, int from, int to) {
        for (int k = from; k < to; k++) {
            if (toks.get(k).text.equals("||")) {
                return true;
            }
            if (toks.get(k).text.equals("|") && k + 1 < to && toks.get(k + 1).text.equals("|")) {
                return true;
            }
        }
        return false;
    }

    private static int statementRangeEnd(List<Tok> toks, int start) {
        if (start >= toks.size()) {
            return -1;
        }
        if (toks.get(start).text.equals("{")) {
            return matchingBrace(toks, start);
        }
        int depth = 0;
        for (int k = start; k < toks.size(); k++) {
            String x = toks.get(k).text;
            if (x.equals("(") || x.equals("[") || x.equals("{")) {
                depth++;
            } else if (x.equals(")") || x.equals("]") || x.equals("}")) {
                if (depth == 0) {
                    return k - 1;
                }
                depth--;
            } else if (depth == 0 && x.equals(";")) {
                return k;
            }
        }
        return toks.size() - 1;
    }

    private static boolean exits(List<Tok> toks, int from, int to) {
        for (int k = from; k <= to && k < toks.size(); k++) {
            Tok t = toks.get(k);
            if (t.word && List.of("return", "throw", "break", "continue").contains(t.text)) {
                return true;
            }
        }
        return false;
    }

    private static int enclosingBlockEnd(List<Tok> toks, int at) {
        int depth = 0;
        for (int k = at - 1; k >= 0; k--) {
            String x = toks.get(k).text;
            if (x.equals("}")) {
                depth++;
            } else if (x.equals("{")) {
                if (depth == 0) {
                    int e = matchingBrace(toks, k);
                    return e < 0 ? toks.size() - 1 : e;
                }
                depth--;
            }
        }
        return toks.size() - 1;
    }

    private static boolean assignedBetween(List<Tok> toks, String name, int from, int to) {
        for (int k = from; k + 1 <= to && k + 1 < toks.size(); k++) {
            Tok t = toks.get(k);
            if (t.word && t.text.equals(name) && (!(k > 0 && toks.get(k - 1).text.equals(".")) || isThisMember(toks, k))) {
                Tok nx = toks.get(k + 1);
                if (nx.text.equals("=") && !(k + 2 < toks.size() && toks.get(k + 2).text.equals("="))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** `fun (Int, String) f(…)`, `(Int, Int) p` as a parameter or `var`: the tuple type `Tuple<Integer,String>` */
    private static void tupleTypes(List<Tok> toks, int headerEnd, String text, List<String[]> edits) {
        for (int i = 0; i + 4 < toks.size(); i++) {
            Tok open = toks.get(i);
            Tok before = i > 0 ? toks.get(i - 1) : null;
            if (!open.text.equals("(") || open.start < headerEnd || before == null
                    || !(before.text.equals("fun") && before.word || before.text.equals("(") || before.text.equals(",") || before.text.equals("var") && before.word)) {
                continue;
            }
            int close = matching(toks, open == null ? i : i);
            if (close < 0 || close + 1 >= toks.size() || !toks.get(close + 1).word) {
                continue;
            }
            // the elements are types: words, generics, arrays; at least one top-level comma
            boolean comma = false;
            int depth = 0;
            boolean typeLike = true;
            for (int q = i + 1; q < close; q++) {
                String x = toks.get(q).text;
                if (x.equals("<") || x.equals("[")) {
                    depth++;
                } else if (x.equals(">") || x.equals("]")) {
                    depth--;
                } else if (x.equals(",") && depth == 0) {
                    comma = true;
                } else if (!toks.get(q).word && !x.equals(".") && !x.equals("?") && !x.equals(",") && !x.equals("(") && !x.equals(")")) {
                    typeLike = false;
                }
            }
            String afterName = close + 2 < toks.size() ? toks.get(close + 2).text : "";
            if (!comma || !typeLike || !(afterName.equals("(") || afterName.equals(",") || afterName.equals(")") || afterName.equals("=") || afterName.equals(";"))) {
                continue;
            }
            // a tuple of types, each boxed as a type argument
            StringBuilder args = new StringBuilder();
            int from = i + 1;
            int dd = 0;
            for (int q = i + 1; q <= close; q++) {
                String x = toks.get(q).text;
                if (x.equals("<") || x.equals("[") || x.equals("(")) {
                    dd++;
                } else if (x.equals(">") || x.equals("]") || x.equals(")")) {
                    dd--;
                }
                if (q == close || (x.equals(",") && dd == 0)) {
                    String el = text.substring(toks.get(from).start, toks.get(q - 1).end).trim();
                    String boxed = PRIMITIVE.containsKey(el) ? BOXED.get(el) : el;
                    args.append(args.length() > 0 ? "," : "").append(typeText(boxed));
                    from = q + 1;
                }
            }
            edit(edits, open.start, toks.get(close).end, "Tuple<" + args + ">");
            i = close;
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
            } else if (c == '"' && text.startsWith("\"\"\"", i)) {
                // a text block: one token up to the closing `"""`
                int j = i + 3;
                while (j < n && !(text.startsWith("\"\"\"", j))) {
                    if (text.charAt(j) == '\\') {
                        j++;
                    }
                    j++;
                }
                j = Math.min(n, j + 3);
                out.add(new Tok(i, j, text.substring(i, j), false));
                i = j;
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
