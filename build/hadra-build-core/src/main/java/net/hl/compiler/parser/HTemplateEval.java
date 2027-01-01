package net.hl.compiler.parser;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The compile-time side of templates: the small expression language of `\{…}`, `\if (…)`, `\for (x : …)` and of the default of a value parameter
 * (`String Es = plural(E)`), the lexicons, and the model of a class (`E.fields`) read from the source text.
 *
 * <pre>
 * Expr   ::= Or ;  Or ::= And { '||' And } ;  And ::= Eq { '&&' Eq } ;  Eq ::= Un { ('=='|'!=') Un }
 * Un     ::= '!' Un | Primary { '.' name [ '(' args ')' ] }
 * Primary::= string | number | true | false | name [ '(' args ')' ] | '(' Expr ')'
 * </pre>
 * Values are strings, booleans, numbers, lists, and the two model objects {@link Field} and {@link TypeRef}. A string that names a class has
 * `fields`; a string has `capitalized() uncapitalized() lower() upper() plural() singular() length()`. Anything else is an error that names the
 * expression, never a silent empty string.
 */
final class HTemplateEval {
    /** the compile-time view of a type use: `List<Order>?` has name `List<Order>`, base `List`, nullable true */
    static final class TypeRef {
        final String name;
        final boolean nullable;

        TypeRef(String text) {
            String t = text.trim();
            nullable = t.endsWith("?");
            if (nullable) {
                t = t.substring(0, t.length() - 1).trim();
            }
            name = t;
        }

        String base() {
            String b = name;
            int lt = b.indexOf('<');
            if (lt >= 0) {
                b = b.substring(0, lt);
            }
            while (b.endsWith("[]")) {
                b = b.substring(0, b.length() - 2);
            }
            return b.trim();
        }

        @Override
        public String toString() {
            return name;
        }
    }

    static final class Field {
        final String name;
        final TypeRef type;

        Field(String name, String type) {
            this.name = name;
            this.type = new TypeRef(type);
        }

        @Override
        public String toString() {
            return name;
        }
    }

    final Map<String, String> plural = new HashMap<>();
    final Map<String, String> pluralByType = new HashMap<>();
    final Map<String, String> concepts = new HashMap<>();
    final Map<String, Map<String, String>> lexicons = new HashMap<>();
    String locale = "en";
    private final List<String> sources;
    private final List<String> masked;

    HTemplateEval(List<String> sources) {
        this.sources = sources;
        this.masked = new ArrayList<>();
        for (String s : sources) {
            masked.add(HTemplateExpander.mask(s));
        }
        Pattern p = Pattern.compile("/\\*@lexicon ([A-Za-z_$][\\w$]*)((?:\\|[^|=*]*=[^|*]*)*)\\*/");
        for (String s : sources) {
            Matcher m = p.matcher(s);
            while (m.find()) {
                Map<String, String> lex = lexicons.computeIfAbsent(m.group(1), k -> new HashMap<>());
                for (String pair : m.group(2).split("\\|")) {
                    int eq = pair.indexOf('=');
                    if (eq > 0) {
                        lex.put(pair.substring(0, eq), pair.substring(eq + 1));
                    }
                }
            }
            Matcher lm = Pattern.compile("/\\*@locale ([^*]+)\\*/").matcher(s);
            while (lm.find()) {
                locale = lm.group(1).trim();
            }
            Matcher pa = Pattern.compile("@plural\\s*\\(\\s*\"([^\"]+)\"\\s*\\)\\s*(?:@[A-Za-z_$][\\w$]*(?:\\s*\\([^)]*\\))?\\s*)*(?:type\\s+)?(?:class\\s+|enum\\s+|interface\\s+)?([A-Za-z_$][\\w$]*)").matcher(s);
            while (pa.find()) {
                pluralByType.put(pa.group(2), pa.group(1));
            }
            Matcher cm = Pattern.compile("/\\*@concept ([A-Za-z_$][\\w$]*)\\|([A-Za-z0-9+/=]*)\\*/").matcher(s);
            while (cm.find()) {
                byte[] raw = java.util.Base64.getDecoder().decode(cm.group(2));
                concepts.put(cm.group(1), new String(raw, java.nio.charset.StandardCharsets.UTF_8));
            }
        }
        plural.putAll(lexicons.getOrDefault("plural", Collections.<String, String>emptyMap()));
    }

    // ---------------------------------------------------------------------------------------- names

    String pluralOf(String word) {
        String annotated = pluralByType.get(word);
        if (annotated != null) {
            return annotated;
        }
        String known = plural.get(word);
        if (known != null) {
            return known;
        }
        if (locale != null && (locale.equals("fr") || locale.startsWith("fr-"))) {
            // French rule table: words ending in s/x/z are invariant, the rest take a final s
            return word.endsWith("s") || word.endsWith("x") || word.endsWith("z") ? word : word + "s";
        }
        if (word.endsWith("s") || word.endsWith("x") || word.endsWith("z") || word.endsWith("ch") || word.endsWith("sh")) {
            return word + "es";
        }
        if (word.length() > 1 && word.endsWith("y") && "aeiou".indexOf(Character.toLowerCase(word.charAt(word.length() - 2))) < 0) {
            return word.substring(0, word.length() - 1) + "ies";
        }
        return word + "s";
    }

    String singularOf(String word) {
        for (Map.Entry<String, String> e : pluralByType.entrySet()) {
            if (e.getValue().equals(word)) {
                return e.getKey();
            }
        }
        for (Map.Entry<String, String> e : plural.entrySet()) {
            if (e.getValue().equals(word)) {
                return e.getKey();
            }
        }
        if (locale != null && (locale.equals("fr") || locale.startsWith("fr-"))) {
            return word.endsWith("s") && word.length() > 1 ? word.substring(0, word.length() - 1) : word;
        }
        if (word.endsWith("ies") && word.length() > 3) {
            return word.substring(0, word.length() - 3) + "y";
        }
        if (word.endsWith("es") && (word.endsWith("ses") || word.endsWith("xes") || word.endsWith("zes") || word.endsWith("ches") || word.endsWith("shes"))) {
            return word.substring(0, word.length() - 2);
        }
        return word.endsWith("s") && word.length() > 1 ? word.substring(0, word.length() - 1) : word;
    }

    // ---------------------------------------------------------------------------------------- the class model

    /** the fields of class {@code name}: primary-constructor parameters, `var` members, then those of its superclass */
    List<Field> fieldsOf(String name) {
        List<Field> all = new ArrayList<>();
        collectFields(name, all, 0);
        List<Field> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Field f : all) {
            if (seen.add(f.name)) {
                out.add(f);// a subclass parameter that forwards to the superclass is one field
            }
        }
        return out;
    }

    private void collectFields(String name, List<Field> out, int depth) {
        if (depth > 16) {
            return;
        }
        Pattern decl = Pattern.compile("(?<![\\w$.])class\\s+" + Pattern.quote(name) + "(?![\\w$])");
        for (int si = 0; si < sources.size(); si++) {
            String m = masked.get(si);
            String text = sources.get(si);
            Matcher mt = decl.matcher(m);
            if (!mt.find()) {
                continue;
            }
            int i = mt.end();
            while (i < m.length() && Character.isWhitespace(m.charAt(i))) {
                i++;
            }
            if (i < m.length() && m.charAt(i) == '<') {
                int close = matching(m, i, '<', '>');
                i = close < 0 ? i : close + 1;
                while (i < m.length() && Character.isWhitespace(m.charAt(i))) {
                    i++;
                }
            }
            if (i < m.length() && m.charAt(i) == '(') {
                int close = matching(m, i, '(', ')');
                if (close > 0) {
                    for (String param : splitTop(text.substring(i + 1, close))) {
                        Field f = parseDeclaration(param, true);
                        if (f != null) {
                            out.add(f);
                        }
                    }
                    i = close + 1;
                }
            }
            // `: Super(args), Iface` or `extends Super`
            int brace = i;
            while (brace < m.length() && m.charAt(brace) != '{' && m.charAt(brace) != ';') {
                brace++;
            }
            String heritage = text.substring(i, Math.min(brace, text.length()));
            Matcher sup = Pattern.compile("(?:^|\\s)(?::|extends)\\s*([A-Za-z_$][\\w$]*)").matcher(heritage);
            if (brace < m.length() && m.charAt(brace) == '{') {
                int end = matching(m, brace, '{', '}');
                if (end > 0) {
                    int d = 0;
                    int stmtStart = brace + 1;
                    for (int k = brace + 1; k < end; k++) {
                        char ch = m.charAt(k);
                        if (ch == '{' || ch == '(') {
                            d++;
                        } else if (ch == '}' || ch == ')') {
                            d--;
                            if (d == 0 && ch == '}') {
                                stmtStart = k + 1;
                            }
                        } else if (ch == ';' && d == 0) {
                            String stmt = text.substring(stmtStart, k);
                            if (!stmt.contains("(") && !stmt.contains("fun ")) {
                                Field f = parseDeclaration(stmt, false);
                                if (f != null) {
                                    out.add(f);
                                }
                            }
                            stmtStart = k + 1;
                        }
                    }
                }
            }
            if (sup.find()) {
                collectFields(sup.group(1), out, depth + 1);
            }
            return;
        }
    }

    /** `@final String id`, `var String? email = null`, `Int stock = 0` → a field; modifiers and annotations are skipped */
    private static Field parseDeclaration(String raw, boolean parameter) {
        String s = raw.trim();
        int eq = indexOfTop(s, '=');
        if (eq >= 0) {
            s = s.substring(0, eq).trim();
        }
        s = s.replaceAll("@\\w+(\\([^)]*\\))?", " ").trim();
        List<String> words = new ArrayList<>();
        int depth = 0;
        StringBuilder cur = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c == '<' || c == '(' || c == '[') {
                depth++;
            } else if (c == '>' || c == ')' || c == ']') {
                depth--;
            }
            if (Character.isWhitespace(c) && depth == 0) {
                if (cur.length() > 0) {
                    words.add(cur.toString());
                    cur.setLength(0);
                }
            } else {
                cur.append(c);
            }
        }
        if (cur.length() > 0) {
            words.add(cur.toString());
        }
        words.removeIf(w -> w.equals("var") || w.equals("val") || w.equals("final") || w.equals("private") || w.equals("public")
                || w.equals("protected") || w.equals("static") || w.equals("const"));
        if (words.size() < 2) {
            return null;
        }
        String name = words.get(words.size() - 1);
        if (!name.matches("[A-Za-z_$][\\w$]*")) {
            return null;
        }
        return new Field(name, String.join(" ", words.subList(0, words.size() - 1)));
    }

    /** direct supertypes of a class declared in the sources (`: A(args), B` or `extends A`), or null when no such class is declared */
    private List<String> supersOf(String name) {
        Pattern decl = Pattern.compile("(?<![\\w$.])(?:class|interface)\\s+" + Pattern.quote(name) + "(?![\\w$])");
        for (int si = 0; si < sources.size(); si++) {
            String m = masked.get(si);
            Matcher mt = decl.matcher(m);
            if (!mt.find()) {
                continue;
            }
            int i = mt.end();
            int depth = 0;
            int stop = i;
            while (stop < m.length()) {
                char c = m.charAt(stop);
                if (c == '(' || c == '<') {
                    depth++;
                } else if (c == ')' || c == '>') {
                    depth--;
                } else if (depth <= 0 && (c == '{' || c == ';')) {
                    break;
                }
                stop++;
            }
            StringBuilder flat = new StringBuilder();
            int d = 0;
            for (int k = i; k < stop; k++) {
                char c = m.charAt(k);
                if (c == '(') {
                    d++;
                    flat.append(' ');
                } else if (c == ')') {
                    d--;
                    flat.append(' ');
                } else {
                    flat.append(d == 0 ? c : ' ');
                }
            }
            String header = flat.toString();
            int colon = Math.max(header.indexOf(':'), -1);
            int ext = header.indexOf("extends");
            int at = colon >= 0 ? colon + 1 : ext >= 0 ? ext + "extends".length() : -1;
            List<String> out = new ArrayList<>();
            if (at >= 0) {
                Matcher w = Pattern.compile("[A-Za-z_$][\\w$.]*").matcher(header.substring(at));
                while (w.find()) {
                    out.add(w.group().substring(w.group().lastIndexOf('.') + 1));
                }
            }
            return out;
        }
        return null;
    }

    /** whether class {@code type} is {@code bound} or inherits from it; null when {@code type} is not declared in the sources (a library class: unknown) */
    /** @return the first requirement of the concept the type does not satisfy, or null when it satisfies all */
    String conceptViolation(String typeArg, String conceptName) {
        String requirements = concepts.get(conceptName);
        if (requirements == null) {
            return null;
        }
        String type = new TypeRef(typeArg).base();
        String body = classBody(type);
        Matcher req = Pattern.compile("fun\\s+([A-Za-z_$][\\w$<>?\\[\\].]*)\\s+([A-Za-z_$+\\-*/%<>=!&|^~]+)\\s*\\(([^)]*)\\)").matcher(requirements);
        while (req.find()) {
            String member = req.group(2);
            String display = "fun " + req.group(1) + " " + member + "(" + req.group(3).trim() + ")";
            if (body == null) {
                return display + " (type " + type + " is not declared in the project)";
            }
            String method = member.matches("[A-Za-z_$].*") ? member : operatorMethodName(member);
            if (method == null) {
                return display + " (unsupported operator " + member + ")";
            }
            Matcher m = Pattern.compile("(?m)(?:^|[;{}])\\s*(?:@[A-Za-z_$][\\w$]*(?:\\([^)]*\\))?\\s*)*(?:static\\s+)?fun\\s+[^;{}()]*\\b"
                    + Pattern.quote(method) + "\\s*\\(").matcher(body);
            if (!m.find()) {
                if (member.matches("[A-Za-z_$].*")) {
                    return display + " (no method " + member + " on " + type + ")";
                }
                return display + " (no operator " + member + " on " + type + ")";
            }
        }
        return null;
    }

    private static String operatorMethodName(String op) {
        switch (op) {
            case "+": return "plus";
            case "-": return "minus";
            case "*": return "mul";
            case "/": return "div";
            case "%": return "rem";
            case "<": return "lt";
            case ">": return "gt";
            case "<=": return "le";
            case ">=": return "ge";
            case "^": return "xor";
            case "^^": return "pow";
            case "&": return "amp";
            case "|": return "pipe";
            default:
                StringBuilder sb = new StringBuilder();
                for (char c : op.toCharArray()) {
                    switch (c) {
                        case '&': sb.append("amp"); break;
                        case '|': sb.append("pipe"); break;
                        case '+': sb.append("plus"); break;
                        case '-': sb.append("minus"); break;
                        case '*': sb.append("mul"); break;
                        case '/': sb.append("div"); break;
                        case '^': sb.append("xor"); break;
                        case '~': sb.append("tilde"); break;
                        case '!': sb.append("not"); break;
                        case '<': sb.append("lt"); break;
                        case '=': sb.append("eq"); break;
                        case '>': sb.append("gt"); break;
                        case '$': sb.append('$'); break;
                        case '#': sb.append("sharp"); break;
                        case ':': sb.append("column"); break;
                        case '?': sb.append("excl"); break;
                        default: return null;
                    }
                }
                return sb.toString();
        }
    }

    private String classBody(String name) {
        Pattern decl = Pattern.compile("(?<![\\w$.])class\\s+" + Pattern.quote(name) + "(?![\\w$])");
        for (int si = 0; si < sources.size(); si++) {
            String m = masked.get(si);
            Matcher mt = decl.matcher(m);
            if (mt.find()) {
                int brace = m.indexOf('{', mt.end());
                if (brace >= 0) {
                    int end = matching(m, brace, '{', '}');
                    if (end > brace) {
                        return sources.get(si).substring(brace + 1, end);
                    }
                }
            }
        }
        return null;
    }

    Boolean isSubtype(String type, String bound) {
        return isSubtype(type, bound, 0);
    }

    private Boolean isSubtype(String type, String bound, int depth) {
        if (type.equals(bound)) {
            return Boolean.TRUE;
        }
        List<String> supers = supersOf(type);
        if (supers == null || depth > 16) {
            return depth == 0 ? null : Boolean.FALSE;
        }
        for (String s : supers) {
            Boolean r = isSubtype(s, bound, depth + 1);
            if (Boolean.TRUE.equals(r)) {
                return Boolean.TRUE;
            }
        }
        return Boolean.FALSE;
    }

    // ---------------------------------------------------------------------------------------- evaluation

    static final class Failure extends RuntimeException {
        Failure(String message) {
            super(message);
        }
    }

    private final class Parser {
        final String s;
        final Map<String, Object> env;
        int pos;

        Parser(String s, Map<String, Object> env) {
            this.s = s;
            this.env = env;
        }

        void ws() {
            while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) {
                pos++;
            }
        }

        boolean eat(String t) {
            ws();
            if (s.startsWith(t, pos)) {
                pos += t.length();
                return true;
            }
            return false;
        }

        Object parse() {
            Object v = or();
            ws();
            if (pos < s.length()) {
                throw new Failure("unexpected '" + s.substring(pos) + "' in template expression `" + s + "`");
            }
            return v;
        }

        Object or() {
            Object v = and();
            while (eat("||")) {
                Object r = and();
                v = truth(v) || truth(r);
            }
            return v;
        }

        Object and() {
            Object v = eq();
            while (eat("&&")) {
                Object r = eq();
                v = truth(v) && truth(r);
            }
            return v;
        }

        Object eq() {
            Object v = cmp();
            while (true) {
                if (eat("==")) {
                    v = same(v, cmp());
                } else if (eat("!=")) {
                    v = !same(v, cmp());
                } else {
                    return v;
                }
            }
        }

        Object cmp() {
            Object v = range();
            while (true) {
                ws();
                if (s.startsWith("<=", pos) || s.startsWith(">=", pos)) {
                    boolean le = s.charAt(pos) == '<';
                    pos += 2;
                    long r = number(range());
                    v = le ? number(v) <= r : number(v) >= r;
                } else if (pos < s.length() && (s.charAt(pos) == '<' || s.charAt(pos) == '>') && !s.startsWith("<<", pos) && !s.startsWith(">>", pos)) {
                    boolean lt = s.charAt(pos) == '<';
                    pos++;
                    long r = number(range());
                    v = lt ? number(v) < r : number(v) > r;
                } else {
                    return v;
                }
            }
        }

        /** `1..3` (both ends in) and `0..<n` (the end out) are lists of numbers */
        Object range() {
            Object v = add();
            ws();
            if (s.startsWith("..<", pos)) {
                pos += 3;
                return numbers(number(v), number(add()) - 1);
            }
            if (s.startsWith("..", pos) && !s.startsWith("...", pos)) {
                pos += 2;
                return numbers(number(v), number(add()));
            }
            return v;
        }

        Object add() {
            Object v = mul();
            while (true) {
                ws();
                if (pos < s.length() && s.charAt(pos) == '+') {
                    pos++;
                    Object r = mul();
                    v = v instanceof Long && r instanceof Long ? (Object) ((Long) v + (Long) r) : String.valueOf(v) + r;
                } else if (pos < s.length() && s.charAt(pos) == '-' && !s.startsWith("->", pos)) {
                    pos++;
                    v = number(v) - number(mul());
                } else {
                    return v;
                }
            }
        }

        Object mul() {
            Object v = unary();
            while (true) {
                ws();
                if (pos < s.length() && s.charAt(pos) == '*') {
                    pos++;
                    v = number(v) * number(unary());
                } else {
                    return v;
                }
            }
        }

        long number(Object v) {
            if (v instanceof Long) {
                return (Long) v;
            }
            throw new Failure("expected a number, got `" + v + "` in template expression `" + s + "`");
        }

        List<Object> numbers(long from, long to) {
            List<Object> out = new ArrayList<>();
            for (long k = from; k <= to; k++) {
                out.add(k);
            }
            return out;
        }

        Object unary() {
            ws();
            if (pos < s.length() && s.charAt(pos) == '!' && !s.startsWith("!=", pos)) {
                pos++;
                return !truth(unary());
            }
            Object v = primary();
            while (true) {
                ws();
                if (pos < s.length() && s.charAt(pos) == '.') {
                    pos++;
                    String name = ident();
                    List<Object> args = null;
                    if (eat("(")) {
                        args = args();
                    }
                    v = member(v, name, args);
                } else {
                    return v;
                }
            }
        }

        List<Object> args() {
            List<Object> out = new ArrayList<>();
            if (eat(")")) {
                return out;
            }
            do {
                out.add(or());
            } while (eat(","));
            if (!eat(")")) {
                throw new Failure("expected ) in template expression `" + s + "`");
            }
            return out;
        }

        String ident() {
            ws();
            int st = pos;
            while (pos < s.length() && (Character.isJavaIdentifierPart(s.charAt(pos)))) {
                pos++;
            }
            if (st == pos) {
                throw new Failure("expected a name in template expression `" + s + "`");
            }
            return s.substring(st, pos);
        }

        Object primary() {
            ws();
            if (pos >= s.length()) {
                throw new Failure("unexpected end of template expression `" + s + "`");
            }
            char c = s.charAt(pos);
            if (c == '"') {
                int st = ++pos;
                while (pos < s.length() && s.charAt(pos) != '"') {
                    pos += s.charAt(pos) == '\\' ? 2 : 1;
                }
                String v = s.substring(st, Math.min(pos, s.length()));
                pos++;
                return v;
            }
            if (c == '[') {
                pos++;
                List<Object> items = new ArrayList<>();
                if (!eat("]")) {
                    do {
                        items.add(or());
                    } while (eat(","));
                    if (!eat("]")) {
                        throw new Failure("expected ] in template expression `" + s + "`");
                    }
                }
                return items;
            }
            if (c == '(') {
                pos++;
                Object v = or();
                if (!eat(")")) {
                    throw new Failure("expected ) in template expression `" + s + "`");
                }
                return v;
            }
            if (Character.isDigit(c)) {
                int st = pos;
                while (pos < s.length() && Character.isDigit(s.charAt(pos))) {
                    pos++;
                }
                return Long.parseLong(s.substring(st, pos));
            }
            String name = ident();
            if (name.equals("true") || name.equals("false")) {
                return Boolean.valueOf(name);
            }
            if (eat("(")) {
                return call(name, args());
            }
            if (!env.containsKey(name)) {
                if (isClass(name)) {
                    return name;// a class of the project, as a value: `Point.fields`
                }
                throw new Failure("unknown name '" + name + "' in template expression `" + s + "`");
            }
            return env.get(name);
        }
    }

    Object eval(String expr, Map<String, Object> env) {
        return new Parser(expr.trim(), env).parse();
    }

    private static boolean truth(Object v) {
        if (v instanceof Boolean) {
            return (Boolean) v;
        }
        throw new Failure("a condition must be a boolean, not `" + v + "`");
    }

    private static boolean same(Object a, Object b) {
        return String.valueOf(a).equals(String.valueOf(b));
    }

    private Object call(String name, List<Object> args) {
        if (args.isEmpty()) {
            throw new Failure("template function '" + name + "' expects an argument");
        }
        String arg = String.valueOf(args.get(0));
        switch (name) {
            case "plural":
                return pluralOf(arg);
            case "singular":
                return singularOf(arg);
            case "capitalized":
            case "capitalize":
                return capitalized(arg);
            case "uncapitalize":
            case "uncapitalized":
                return arg.isEmpty() ? arg : Character.toLowerCase(arg.charAt(0)) + arg.substring(1);
            case "lower":
                return arg.toLowerCase(Locale.ROOT);
            case "upper":
                return arg.toUpperCase(Locale.ROOT);
            case "camel":
                return camel(arg);
            case "snake":
                return snake(arg);
            default:
                throw new Failure("unknown template function '" + name + "'");
        }
    }

    private static String simpleName(String s) {
        String t = s.trim();
        if (t.endsWith("?")) {
            t = t.substring(0, t.length() - 1).trim();
        }
        int lt = t.indexOf('<');
        if (lt >= 0) {
            t = t.substring(0, lt).trim();
        }
        int dot = t.lastIndexOf('.');
        return dot >= 0 ? t.substring(dot + 1) : t;
    }

    private static String mangled(String s) {
        String t = s.trim().replaceAll("[^A-Za-z0-9_$]+", "_").replaceAll("^_+|_+$", "");
        return t.isEmpty() ? "_" : t;
    }

    private static String capitalized(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static String camel(String s) {
        String[] parts = s.split("[^A-Za-z0-9]+");
        StringBuilder b = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            if (b.length() == 0) {
                b.append(Character.toLowerCase(part.charAt(0))).append(part.substring(1));
            } else {
                b.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
            }
        }
        return b.length() == 0 ? s : b.toString();
    }

    private static String snake(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!Character.isLetterOrDigit(c)) {
                if (b.length() > 0 && b.charAt(b.length() - 1) != '_') {
                    b.append('_');
                }
                continue;
            }
            if (Character.isUpperCase(c) && b.length() > 0) {
                char prev = b.charAt(b.length() - 1);
                boolean nextLower = i + 1 < s.length() && Character.isLowerCase(s.charAt(i + 1));
                if (prev != '_' && (Character.isLowerCase(prev) || Character.isDigit(prev) || nextLower)) {
                    b.append('_');
                }
            }
            b.append(Character.toLowerCase(c));
        }
        while (b.length() > 0 && b.charAt(b.length() - 1) == '_') {
            b.setLength(b.length() - 1);
        }
        return b.toString();
    }

    private Object member(Object v, String name, List<Object> args) {
        if (v instanceof Field) {
            Field f = (Field) v;
            if (name.equals("name") && args == null) {
                return f.name;
            }
            if (name.equals("type") && args == null) {
                return f.type;
            }
        } else if (v instanceof TypeRef) {
            TypeRef t = (TypeRef) v;
            if (args == null) {
                switch (name) {
                    case "name":
                        return t.name;
                    case "base":
                        return new TypeRef(t.base());
                    case "nullable":
                        return t.nullable;
                    case "mangled":
                        return mangled(t.name);
                    case "fullName":
                        return t.name;
                    case "simpleName":
                        return t.base();
                    default:
                        break;
                }
            }
        } else if (v instanceof String) {
            String s = (String) v;
            if (args == null && name.equals("fields")) {
                List<Field> fs = fieldsOf(s);
                if (fs.isEmpty() && !isClass(s)) {
                    throw new Failure("`" + s + ".fields`: no class '" + s + "' in the sources");
                }
                return fs;
            }
            if (args == null && name.equals("mangled")) {
                return mangled(s);
            }
            if (args == null && name.equals("fullName")) {
                return s;
            }
            if (args == null && (name.equals("simpleName") || name.equals("base"))) {
                return simpleName(s);
            }
            if (args != null && args.isEmpty()) {
                switch (name) {
                    case "capitalized":
                    case "capitalize":
                        return capitalized(s);
                    case "uncapitalized":
                    case "uncapitalize":
                        return s.isEmpty() ? s : Character.toLowerCase(s.charAt(0)) + s.substring(1);
                    case "lower":
                        return s.toLowerCase(Locale.ROOT);
                    case "upper":
                        return s.toUpperCase(Locale.ROOT);
                    case "camel":
                        return camel(s);
                    case "snake":
                        return snake(s);
                    case "plural":
                        return pluralOf(s);
                    case "singular":
                        return singularOf(s);
                    case "length":
                        return (long) s.length();
                    default:
                        break;
                }
            }
        } else if (v instanceof TypeRef) {
            return null;
        }
        throw new Failure("no member '" + name + "' on `" + v + "`");
    }

    private boolean isClass(String name) {
        Pattern decl = Pattern.compile("(?<![\\w$.])class\\s+" + Pattern.quote(name) + "(?![\\w$])");
        for (String m : masked) {
            if (decl.matcher(m).find()) {
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------------------------------- text rendering

    /**
     * Renders a template body for one instance: `\for (x : list) { … }` repeats its block, `\if (cond) { … } [\else { … }]` keeps one, and
     * `\{expr}` becomes the value, made safe to be part of an identifier.
     */
    String render(String text, Map<String, Object> env) {
        StringBuilder out = new StringBuilder();
        String m = HTemplateExpander.mask(text);
        int i = 0;
        while (i < text.length()) {
            if (text.charAt(i) == '\\' && i + 1 < text.length()) {
                if (text.startsWith("for", i + 1) && !Character.isJavaIdentifierPart(charAt(text, i + 4))) {
                    int open = text.indexOf('(', i);
                    int close = matching(m, open, '(', ')');
                    int brace = m.indexOf('{', close);
                    int end = matching(m, brace, '{', '}');
                    if (open < 0 || close < 0 || brace < 0 || end < 0) {
                        throw new Failure("malformed \\for in template");
                    }
                    String head = text.substring(open + 1, close);
                    int colon = head.indexOf(':');
                    if (colon < 0) {
                        throw new Failure("\\for expects (name : list), got (" + head + ")");
                    }
                    String var = head.substring(0, colon).trim();
                    Object seq = eval(head.substring(colon + 1), env);
                    if (!(seq instanceof List)) {
                        throw new Failure("\\for expects a list, got `" + seq + "`");
                    }
                    String block = text.substring(brace + 1, end);
                    int maxIterations = HTemplateExpander.templateLimit("hl.template.maxIterations", 10000);
                    if (((List<?>) seq).size() > maxIterations) {
                        throw new Failure("HL-E-TPL-LIMIT: compile-time loop of " + ((List<?>) seq).size()
                                + " items exceeds the limit of " + maxIterations + " (raise hl.template.maxIterations)");
                    }
                    for (Object item : (List<?>) seq) {
                        Map<String, Object> inner = new HashMap<>(env);
                        inner.put(var, item);
                        String renderedBlock = render(block, inner);
                        if (item instanceof String || item instanceof TypeRef) {
                            Map<String, String> word = new HashMap<>();
                            word.put(var, String.valueOf(item));
                            renderedBlock = HTemplateExpander.replaceWords(renderedBlock, word);
                        }
                        out.append(renderedBlock);
                        if (out.length() > HTemplateExpander.maxTemplateSize()) {
                            throw new Failure("HL-E-TPL-LIMIT: rendered template text exceeds the size limit of "
                                    + HTemplateExpander.maxTemplateSize() + " characters (raise hl.template.maxSize)");
                        }
                    }
                    i = end + 1;
                    continue;
                }
                if (text.startsWith("if", i + 1) && !Character.isJavaIdentifierPart(charAt(text, i + 3))) {
                    int open = text.indexOf('(', i);
                    int close = matching(m, open, '(', ')');
                    int brace = close < 0 ? -1 : m.indexOf('{', close);
                    int end = brace < 0 ? -1 : matching(m, brace, '{', '}');
                    if (open < 0 || close < 0 || brace < 0 || end < 0) {
                        throw new Failure("malformed \\if in template");
                    }
                    boolean cond = truth(eval(text.substring(open + 1, close), env));
                    String elseBlock = null;
                    int next = end + 1;
                    Matcher els = Pattern.compile("\\G\\s*\\\\else\\s*\\{").matcher(m);
                    if (els.find(end + 1)) {
                        int eb = els.end() - 1;
                        int ee = matching(m, eb, '{', '}');
                        if (ee > 0) {
                            elseBlock = text.substring(eb + 1, ee);
                            next = ee + 1;
                        }
                    }
                    if (cond) {
                        out.append(render(text.substring(brace + 1, end), env));
                    } else if (elseBlock != null) {
                        out.append(render(elseBlock, env));
                    }
                    i = next;
                    continue;
                }
                if (text.charAt(i + 1) == '{') {
                    int end = matching(text, i + 1, '{', '}');
                    if (end > 0) {
                        Object v = eval(text.substring(i + 2, end), env);
                        String textValue = String.valueOf(v);
                        if (v instanceof String) {
                            textValue = simpleName(textValue);
                        }
                        if (!(textValue.matches("[A-Za-z_$][A-Za-z0-9_$]*") || textValue.matches("[0-9]+"))) {
                            throw new Failure("HL-E-TPL-BAD-NAME: a template name splice yields `" + textValue
                                    + "`, which is not a valid identifier");
                        }
                        out.append(textValue);
                        i = end + 1;
                        continue;
                    }
                }
            }
            out.append(text.charAt(i));
            i++;
        }
        return out.toString();
    }

    private static char charAt(String s, int i) {
        return i < s.length() ? s.charAt(i) : ' ';
    }

    private static String identifierSafe(String s) {
        String t = s.trim().replaceAll("[^A-Za-z0-9_$]+", "_").replaceAll("^_+|_+$", "");
        return t.isEmpty() ? "_" : t;
    }

    // ---------------------------------------------------------------------------------------- scanning helpers

    private static int matching(String m, int open, char o, char c) {
        if (open < 0) {
            return -1;
        }
        int depth = 0;
        for (int i = open; i < m.length(); i++) {
            char ch = m.charAt(i);
            if (ch == o) {
                depth++;
            } else if (ch == c) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static int indexOfTop(String s, char target) {
        int depth = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '(' || ch == '<' || ch == '[' || ch == '{') {
                depth++;
            } else if (ch == ')' || ch == '>' || ch == ']' || ch == '}') {
                depth--;
            } else if (ch == target && depth == 0) {
                return i;
            }
        }
        return -1;
    }

    private static List<String> splitTop(String s) {
        List<String> out = new ArrayList<>();
        int depth = 0;
        int last = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '<' || ch == '(' || ch == '[' || ch == '{') {
                depth++;
            } else if (ch == '>' || ch == ')' || ch == ']' || ch == '}') {
                depth--;
            } else if (ch == ',' && depth == 0) {
                out.add(s.substring(last, i));
                last = i + 1;
            }
        }
        out.add(s.substring(last));
        return out;
    }
}
