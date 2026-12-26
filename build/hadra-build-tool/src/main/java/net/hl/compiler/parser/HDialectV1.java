package net.hl.compiler.parser;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * First slice of Standard Dialect v1 (doc/spec/HL-GRAMMAR.md), read by rewriting the source text into the dialect the compiler
 * implements, before parsing. Opt-in per file with a first statement {@code @dialect v1;}; without it the text is untouched.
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

    public static boolean isV1(String text) {
        String t = HTemplateExpander.mask(text);
        int i = 0;
        while (i < t.length() && Character.isWhitespace(t.charAt(i))) {
            i++;
        }
        return t.startsWith("@dialect", i) && t.indexOf("v1", i) > 0 && t.indexOf("v1", i) < t.indexOf(';', i);
    }

    public static String rewrite(String text) {
        if (!isV1(text)) {
            return text;
        }
        List<Tok> toks = lex(text);
        char[] out = text.toCharArray();
        List<String[]> edits = new ArrayList<>();// start, end, replacement (as strings)
        int angle = 0;
        for (int i = 0; i < toks.size(); i++) {
            Tok t = toks.get(i);
            Tok prev = i > 0 ? toks.get(i - 1) : null;
            Tok next = i + 1 < toks.size() ? toks.get(i + 1) : null;
            if (t.text.equals("@") && next != null && next.text.equals("dialect")) {
                // `@dialect v1;`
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
            // header metadata that has no meaning for the compiler yet: `def module "g:a#v" { deps { … } }`, `@use syntax "…";`,
            // `@nullsafety on;`, `@locale("en");`, `@allow(…)` waivers
            if (t.word && t.text.equals("def") && next != null && next.text.equals("module")) {
                int open = i + 2;
                while (open < toks.size() && !toks.get(open).text.equals("{") && !toks.get(open).text.equals(";")) {
                    open++;
                }
                int end = open;
                if (open < toks.size() && toks.get(open).text.equals("{")) {
                    end = matchingBrace(toks, open);
                }
                if (end >= 0 && end < toks.size()) {
                    edit(edits, t.start, toks.get(end).end, "");
                    i = end;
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
            if (t.word && t.text.equals("type") && next != null && (next.text.equals("class") || next.text.equals("interface") || next.text.equals("enum"))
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
                edit(edits, t.start, t.end, angle > 0 ? BOXED.get(t.text) : PRIMITIVE.get(t.text));
                continue;
            }
            if (t.text.equals("?") && prev != null && prev.end == t.start && (prev.word && Character.isUpperCase(prev.text.charAt(0))
                    || prev.text.equals(">") || prev.text.equals("]"))
                    && next != null && !next.text.equals(".") && !next.text.equals("?") && !next.text.equals(":")) {
                edit(edits, t.start, t.end, "");// `String? s`: nullability is not checked yet
            }
        }
        ternaries(toks, edits);
        return apply(text, edits);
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

    private static void edit(List<String[]> edits, int start, int end, String replacement) {
        edits.add(new String[]{String.valueOf(start), String.valueOf(end), replacement});
    }

    /** applies the edits; a removed span becomes blanks (newlines kept) so columns and lines of the rest do not move more than needed */
    private static String apply(String text, List<String[]> edits) {
        edits.sort((a, b) -> Integer.compare(Integer.parseInt(a[0]), Integer.parseInt(b[0])));// rules add them out of order
        StringBuilder sb = new StringBuilder();
        int pos = 0;
        for (String[] e : edits) {
            int s = Integer.parseInt(e[0]);
            int en = Integer.parseInt(e[1]);
            if (s < pos) {
                continue;
            }
            sb.append(text, pos, s);
            String original = text.substring(s, en);
            if (e[2].isEmpty()) {
                for (int k = 0; k < original.length(); k++) {
                    sb.append(original.charAt(k) == '\n' ? '\n' : ' ');
                }
            } else {
                sb.append(e[2]);
                for (int k = 0; k < original.length(); k++) {
                    if (original.charAt(k) == '\n') {
                        sb.append('\n');// keep the number of lines of a replaced span
                    }
                }
            }
            pos = en;
        }
        sb.append(text.substring(pos));
        return sb.toString();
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
