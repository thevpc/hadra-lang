package net.hl.compiler.ext.engine;

import net.hl.compiler.ext.*;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Runs the {@link HTypeExtension}s over the text of a file, before anything is resolved: for each type declaration whose annotations ask
 * for a wired extension, it builds the {@link HExtType} from the declaration, lets the extensions check it, and answers with text edits
 * (members inserted before the closing brace, an extra interface in the heritage clause, `@final` before primary parameters). What it
 * inserts is ordinary source, so the members are found by the resolver like any other.
 */
public final class HExtPass {
    private HExtPass() {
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

    /** edits `{start, end, replacement}` (as strings) to apply on {@code text}; tokens before {@code headerEnd} are left alone */
    public static List<String[]> edits(String text, int headerEnd) {
        List<String[]> edits = new ArrayList<>();
        if (text == null || text.indexOf('@') < 0) {
            return edits;
        }
        List<Tok> toks = lex(text);
        Set<String> imports = imports(toks);
        for (int i = 1; i < toks.size(); i++) {
            Tok t = toks.get(i);
            if (t.start < headerEnd || !t.word || !t.text.equals("type") || toks.get(i - 1).text.equals(".")) {
                continue;
            }
            Set<String> annotations = annotationsBefore(toks, i);
            if (annotations.isEmpty()) {
                continue;
            }
            List<HTypeExtension> exts = HExtensions.forAnnotations(annotations, imports);
            if (exts.isEmpty()) {
                continue;
            }
            declare(text, toks, i, annotations, exts, edits);
        }
        return edits;
    }

    private static void declare(String text, List<Tok> toks, int typeAt, Set<String> annotations, List<HTypeExtension> exts, List<String[]> edits) {
        int k = typeAt + 1;
        if (k < toks.size() && toks.get(k).word && (toks.get(k).text.equals("class"))) {
            k++;
        } else if (k < toks.size() && toks.get(k).word && (toks.get(k).text.equals("interface") || toks.get(k).text.equals("enum")
                || toks.get(k).text.equals("alias"))) {
            return;// an extension works on classes
        }
        if (k >= toks.size() || !toks.get(k).word) {
            return;
        }
        String name = toks.get(k).text;
        k++;
        // a qualified name (`type a.b.Complex`) declares `Complex`: the extensions work on the simple name
        while (k + 1 < toks.size() && toks.get(k).text.equals(".") && toks.get(k + 1).word) {
            name = toks.get(k + 1).text;
            k += 2;
        }
        String typeParameters = "";
        String typeArguments = "";
        if (k < toks.size() && toks.get(k).text.equals("<")) {
            int close = closing(toks, k, "<", ">");
            if (close < 0) {
                return;
            }
            typeParameters = text.substring(toks.get(k).start, toks.get(close).end);
            StringBuilder args = new StringBuilder("<");
            int depth = 0;
            boolean expectName = true;
            for (int q = k; q <= close; q++) {
                String x = toks.get(q).text;
                if (x.equals("<")) {
                    depth++;
                } else if (x.equals(">")) {
                    depth--;
                } else if (depth == 1 && x.equals(",")) {
                    expectName = true;
                } else if (depth == 1 && expectName && toks.get(q).word) {
                    args.append(args.length() > 1 ? ", " : "").append(x);
                    expectName = false;
                }
            }
            typeArguments = args.append(">").toString();
            k = close + 1;
        }
        boolean hasPrimary = false;
        List<HExtField> fields = new ArrayList<>();
        List<String> ctorOnly = new ArrayList<>();
        List<int[]> paramStarts = new ArrayList<>();// {tokenIndex, hasFinal}
        if (k < toks.size() && toks.get(k).text.equals("(")) {
            int close = closing(toks, k, "(", ")");
            if (close < 0) {
                return;
            }
            hasPrimary = close > k + 1;
            int from = k + 1;
            int depth = 0;
            for (int q = k + 1; q <= close; q++) {
                String x = toks.get(q).text;
                boolean end = q == close || (x.equals(",") && depth == 0);
                if (!end) {
                    if (x.equals("(") || x.equals("<") || x.equals("[") || x.equals("{")) {
                        depth++;
                    } else if (x.equals(")") || x.equals(">") || x.equals("]") || x.equals("}")) {
                        depth--;
                    }
                    continue;
                }
                if (q > from) {
                    parameter(text, toks, from, q, fields, ctorOnly, paramStarts);
                }
                from = q + 1;
            }
            k = close + 1;
        }
        // the heritage clause, then the body
        int bodyOpen = k;
        while (bodyOpen < toks.size() && !toks.get(bodyOpen).text.equals("{") && !toks.get(bodyOpen).text.equals(";")) {
            if (toks.get(bodyOpen).text.equals("(")) {
                int c = closing(toks, bodyOpen, "(", ")");
                if (c < 0) {
                    return;
                }
                bodyOpen = c;
            }
            bodyOpen++;
        }
        if (bodyOpen >= toks.size()) {
            return;
        }
        boolean hasHeritage = false;
        for (int q = k; q < bodyOpen; q++) {
            hasHeritage |= toks.get(q).text.equals(":");
        }
        List<String> methods = new ArrayList<>();
        int bodyClose = -1;
        if (toks.get(bodyOpen).text.equals("{")) {
            bodyClose = closing(toks, bodyOpen, "{", "}");
            if (bodyClose < 0) {
                return;
            }
            body(text, toks, bodyOpen, bodyClose, fields, methods);
        }
        HExtType type = new HExtType(name, typeParameters, typeArguments, annotations.contains("value"), fields, ctorOnly, hasPrimary, methods, annotations);
        StringBuilder members = new StringBuilder();
        List<String> interfaces = new ArrayList<>();
        boolean makeFinal = false;
        for (HTypeExtension e : exts) {
            e.check(type);
            for (String m : e.members(type)) {
                members.append(" ").append(m);
            }
            for (String i : e.interfaces(type)) {
                if (!interfaces.contains(i)) {
                    interfaces.add(i);
                }
            }
            makeFinal |= e.finalFields(type);
        }
        if (makeFinal) {
            for (int[] p : paramStarts) {
                if (p[1] == 0) {
                    edits.add(new String[]{String.valueOf(toks.get(p[0]).start), String.valueOf(toks.get(p[0]).start), "@final "});
                }
            }
        }
        String heritage = interfaces.isEmpty() ? "" : (hasHeritage ? ", " : " : ") + String.join(", ", interfaces) + " ";
        Tok open = toks.get(bodyOpen);
        if (bodyClose < 0) {
            // `type P(Int x);` has no body: it gets one
            edits.add(new String[]{String.valueOf(open.start), String.valueOf(open.end), heritage + "{" + members + " }"});
        } else {
            if (!heritage.isEmpty()) {
                edits.add(new String[]{String.valueOf(open.start), String.valueOf(open.start), heritage});
            }
            if (members.length() > 0) {
                Tok close = toks.get(bodyClose);
                edits.add(new String[]{String.valueOf(close.start), String.valueOf(close.start), members + " "});
            }
        }
    }

    /** `@final` and its spellings `@val`, `@readonly`, `@const` (DECISIONS §7.2) */
    private static boolean finalMarked(Set<String> annotations) {
        return annotations.contains("final") || annotations.contains("val") || annotations.contains("readonly") || annotations.contains("const");
    }

    private static void parameter(String text, List<Tok> toks, int from, int to, List<HExtField> fields, List<String> ctorOnly, List<int[]> paramStarts) {
        Set<String> annotations = new LinkedHashSet<>();
        int q = from;
        while (q < to && toks.get(q).text.equals("@") && q + 1 < to && toks.get(q + 1).word) {
            annotations.add(toks.get(q + 1).text);
            q += 2;
            if (q < to && toks.get(q).text.equals("(")) {
                int c = closing(toks, q, "(", ")");
                q = c < 0 ? to : c + 1;
            }
        }
        if (q < to && toks.get(q).word && toks.get(q).text.equals("var")) {
            q++;
        }
        int eq = -1;
        int depth = 0;
        for (int x = q; x < to; x++) {
            String s = toks.get(x).text;
            if (s.equals("(") || s.equals("<") || s.equals("[")) {
                depth++;
            } else if (s.equals(")") || s.equals(">") || s.equals("]")) {
                depth--;
            } else if (depth == 0 && s.equals("=")) {
                eq = x;
                break;
            }
        }
        int nameAt = (eq < 0 ? to : eq) - 1;
        if (nameAt <= q || !toks.get(nameAt).word) {
            return;
        }
        String name = toks.get(nameAt).text;
        String type = text.substring(toks.get(q).start, toks.get(nameAt).start).trim();
        if (annotations.contains("param") || annotations.contains("ctorparam")) {
            ctorOnly.add(name);
            return;
        }
        fields.add(new HExtField(name, type, finalMarked(annotations), false, true, annotations));
        paramStarts.add(new int[]{from, finalMarked(annotations) ? 1 : 0});
    }

    private static void body(String text, List<Tok> toks, int open, int close, List<HExtField> fields, List<String> methods) {
        int i = open + 1;
        while (i < close) {
            Set<String> annotations = new LinkedHashSet<>();
            while (i < close && toks.get(i).text.equals("@") && i + 1 < close && toks.get(i + 1).word) {
                annotations.add(toks.get(i + 1).text);
                i += 2;
                if (i < close && toks.get(i).text.equals("(")) {
                    int c = closing(toks, i, "(", ")");
                    i = c < 0 ? close : c + 1;
                }
            }
            if (i >= close) {
                break;
            }
            Tok t = toks.get(i);
            if (t.word && (t.text.equals("fun") || t.text.equals("type") || t.text.equals("def") || t.text.equals("class"))) {
                int j = i + 1;
                while (j < close && !toks.get(j).text.equals("(") && !toks.get(j).text.equals("{") && !toks.get(j).text.equals(";")) {
                    j++;
                }
                if (t.text.equals("fun") && j < close && toks.get(j).text.equals("(") && j > i + 1 && toks.get(j - 1).word) {
                    int pc = closing(toks, j, "(", ")");
                    if (pc < 0) {
                        return;
                    }
                    int params = 0;
                    if (pc > j + 1) {
                        params = 1;
                        int d = 0;
                        for (int q = j + 1; q < pc; q++) {
                            String x = toks.get(q).text;
                            if (x.equals("(") || x.equals("<") || x.equals("[")) {
                                d++;
                            } else if (x.equals(")") || x.equals(">") || x.equals("]")) {
                                d--;
                            } else if (d == 0 && x.equals(",")) {
                                params++;
                            }
                        }
                    }
                    methods.add(toks.get(j - 1).text + "/" + params);
                    j = pc + 1;
                }
                i = skipDeclaration(toks, j, close);
                continue;
            }
            int semi = i;
            int depth = 0;
            while (semi < close) {
                String x = toks.get(semi).text;
                if (x.equals("(") || x.equals("{") || x.equals("[")) {
                    depth++;
                } else if (x.equals(")") || x.equals("}") || x.equals("]")) {
                    depth--;
                } else if (depth == 0 && x.equals(";")) {
                    break;
                }
                semi++;
            }
            field(text, toks, i, semi, annotations, fields);
            i = semi + 1;
        }
    }

    /** from the token that opens the rest of a function or type (`{`, `->` or `;`): the index after it */
    private static int skipDeclaration(List<Tok> toks, int j, int limit) {
        int depth = 0;
        while (j < limit) {
            String x = toks.get(j).text;
            if (x.equals("{")) {
                int c = closing(toks, j, "{", "}");
                return c < 0 ? limit : c + 1;
            }
            if (x.equals("(") || x.equals("[")) {
                depth++;
            } else if (x.equals(")") || x.equals("]")) {
                depth--;
            } else if (depth == 0 && x.equals(";")) {
                return j + 1;
            }
            j++;
        }
        return limit;
    }

    private static void field(String text, List<Tok> toks, int from, int to, Set<String> annotations, List<HExtField> fields) {
        if (annotations.contains("static") || annotations.contains("exclude") && false) {
            return;
        }
        int q = from;
        boolean isVar = toks.get(q).word && toks.get(q).text.equals("var");
        if (isVar) {
            q++;
        }
        int end = to;
        int depth = 0;
        for (int x = q; x < to; x++) {
            String s = toks.get(x).text;
            if (s.equals("(") || s.equals("<") || s.equals("[")) {
                depth++;
            } else if (s.equals(")") || s.equals(">") || s.equals("]")) {
                depth--;
            } else if (depth == 0 && (s.equals("=") || s.equals("("))) {
                end = x;
                break;
            }
        }
        int nameAt = end - 1;
        if (nameAt < q || !toks.get(nameAt).word) {
            return;
        }
        String type = nameAt > q ? text.substring(toks.get(q).start, toks.get(nameAt).start).trim() : "Object";
        if (!isVar && nameAt == q) {
            return;// a lone word is not a declaration
        }
        fields.add(new HExtField(toks.get(nameAt).text, type, finalMarked(annotations), false, false, annotations));
    }

    private static Set<String> annotationsBefore(List<Tok> toks, int typeAt) {
        Set<String> names = new LinkedHashSet<>();
        int i = typeAt - 1;
        while (i >= 1) {
            Tok t = toks.get(i);
            if (t.word && i >= 1 && toks.get(i - 1).text.equals("@")) {
                names.add(t.text);
                i -= 2;
            } else if (t.text.equals(")")) {
                int depth = 0;
                int q = i;
                for (; q >= 0; q--) {
                    if (toks.get(q).text.equals(")")) {
                        depth++;
                    } else if (toks.get(q).text.equals("(")) {
                        depth--;
                        if (depth == 0) {
                            break;
                        }
                    }
                }
                if (q >= 2 && toks.get(q - 1).word && toks.get(q - 2).text.equals("@")) {
                    names.add(toks.get(q - 1).text);
                    i = q - 3;
                } else {
                    break;
                }
            } else {
                break;
            }
        }
        return names;
    }

    private static Set<String> imports(List<Tok> toks) {
        Set<String> r = new LinkedHashSet<>();
        for (int i = 0; i < toks.size(); i++) {
            if (toks.get(i).word && toks.get(i).text.equals("import") && (i == 0 || !toks.get(i - 1).text.equals("@"))) {
                StringBuilder sb = new StringBuilder();
                int j = i + 1;
                if (j < toks.size() && toks.get(j).text.equals("package")) {
                    continue;
                }
                while (j < toks.size() && !toks.get(j).text.equals(";")) {
                    sb.append(toks.get(j).text);
                    j++;
                }
                r.add(sb.toString());
            }
        }
        return r;
    }

    private static int closing(List<Tok> toks, int open, String o, String c) {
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

    private static List<Tok> lex(String s) {
        List<Tok> r = new ArrayList<>();
        int i = 0;
        int n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (c == '/' && i + 1 < n && s.charAt(i + 1) == '/') {
                while (i < n && s.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
                int e = s.indexOf("*/", i + 2);
                i = e < 0 ? n : e + 2;
            } else if (c == '"' || c == '\'') {
                int j = i + 1;
                while (j < n && s.charAt(j) != c) {
                    j += s.charAt(j) == '\\' ? 2 : 1;
                }
                j = Math.min(n, j + 1);
                r.add(new Tok(i, j, s.substring(i, j), false));
                i = j;
            } else if (Character.isJavaIdentifierStart(c)) {
                int j = i + 1;
                while (j < n && Character.isJavaIdentifierPart(s.charAt(j))) {
                    j++;
                }
                r.add(new Tok(i, j, s.substring(i, j), true));
                i = j;
            } else if (Character.isDigit(c)) {
                int j = i + 1;
                while (j < n && (Character.isLetterOrDigit(s.charAt(j)) || s.charAt(j) == '.' || s.charAt(j) == '_')) {
                    j++;
                }
                r.add(new Tok(i, j, s.substring(i, j), false));
                i = j;
            } else {
                r.add(new Tok(i, i + 1, String.valueOf(c), false));
                i++;
            }
        }
        return r;
    }
}
