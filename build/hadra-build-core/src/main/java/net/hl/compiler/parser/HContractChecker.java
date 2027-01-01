package net.hl.compiler.parser;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Architecture contracts (DECISIONS §12), checked on the project's sources before templates are expanded.
 *
 * <p>The dialect front end keeps the declarations as comments: {@code /*@role Domain|extends Entity*\/ },
 * {@code /*@contract Shop|<rules>*\/ } and {@code /*@allow Shop|reason*\/ } (a waiver for the declaration that follows).
 * A class is described by what its text says: package, annotations, supertypes, simple name. A class <em>uses</em> another class of the project
 * when its text names it (a supertype, a field, a parameter, a construction, a call on it, a type argument). Library classes are
 * {@code Plain}. A top-level function is not a class and is not judged (§12.4, open point 1).
 *
 * <p>Supported rules: {@code A may use only (R…)}, {@code A must not use (R… | dynamic)}, {@code A must be in "pkg.."},
 * {@code A must extend T}, {@code A must be @x}, {@code slices "…" must be acyclic} (checked on packages), each with an optional
 * {@code because "…"}. A violation is {@code HL-E-CONTRACT} naming the rule, both roles and the reason.
 */
public final class HContractChecker {
    private static final class Role {
        String name;
        String expr;
    }

    private static final class Decl {
        String name;
        String pkg = "";
        List<String> annotations = new ArrayList<>();
        List<String> supers = new ArrayList<>();
        int start;
        int end;
        int source;
        String text;
        boolean usesDynamic;
    }

    private static final class Waiver {
        String contract;
        int source;
        int from;
        int to;
    }

    private final List<String> sources;
    private final List<String> masked = new ArrayList<>();
    private final Map<String, Role> roles = new LinkedHashMap<>();
    private final Map<String, String> contracts = new LinkedHashMap<>();
    private final List<Decl> decls = new ArrayList<>();
    private final List<Waiver> waivers = new ArrayList<>();

    private HContractChecker(List<String> sources) {
        this.sources = sources;
        for (String s : sources) {
            masked.add(HTemplateExpander.mask(s));
        }
    }

    /**
     * `hl check --contracts`: the role(s) of every class and the dependency edges between roles, for CI and review. Reads the texts as the
     * compiler does (after the dialect front end), prints one line per class and one per role edge, and does not judge anything.
     */
    public static String report(List<String> sources) {
        HContractChecker c = new HContractChecker(sources);
        c.read();
        StringBuilder sb = new StringBuilder();
        sb.append("roles: ").append(c.roles.keySet()).append(", contracts: ").append(c.contracts.keySet()).append("\n");
        Map<String, Set<String>> edges = new TreeMap<>();
        for (Decl d : c.decls) {
            sb.append(String.format("%-32s %s%n", d.name, c.rolesOf(d)));
            for (Decl used : c.usedBy(d)) {
                for (String from : c.rolesOf(d)) {
                    for (String to : c.rolesOf(used)) {
                        edges.computeIfAbsent(from + " -> " + to, k -> new TreeSet<>()).add(d.name + " -> " + used.name);
                    }
                }
            }
        }
        sb.append("edges between roles:\n");
        for (Map.Entry<String, Set<String>> e : edges.entrySet()) {
            sb.append("  ").append(e.getKey()).append("  (").append(e.getValue().size()).append(")\n");
        }
        return sb.toString();
    }

    /** machine-readable form of {@link #report(List)} for `hl check --contracts --format json` */
    public static String reportJson(List<String> sources) {
        HContractChecker c = new HContractChecker(sources);
        c.read();
        Map<String, Set<String>> edges = new TreeMap<>();
        List<String> classes = new ArrayList<>();
        for (Decl d : c.decls) {
            List<String> roles = c.rolesOf(d);
            List<String> uses = new ArrayList<>();
            for (Decl used : c.usedBy(d)) {
                uses.add(used.name);
                for (String from : roles) {
                    for (String to : c.rolesOf(used)) {
                        edges.computeIfAbsent(from + " -> " + to, k -> new TreeSet<>()).add(d.name + " -> " + used.name);
                    }
                }
            }
            classes.add("{\"name\": \"" + jsonEsc(d.name) + "\", \"roles\": " + jsonStringList(roles)
                    + ", \"uses\": " + jsonStringList(uses) + "}");
        }
        List<String> contracts = new ArrayList<>();
        for (Map.Entry<String, String> e : c.contracts.entrySet()) {
            contracts.add("{\"name\": \"" + jsonEsc(e.getKey()) + "\", \"rules\": \"" + jsonEsc(e.getValue()) + "\"}");
        }
        List<String> edgeJson = new ArrayList<>();
        for (Map.Entry<String, Set<String>> e : edges.entrySet()) {
            edgeJson.add("{\"from\": \"" + jsonEsc(e.getKey().substring(0, e.getKey().indexOf(" -> ")))
                    + "\", \"to\": \"" + jsonEsc(e.getKey().substring(e.getKey().indexOf(" -> ") + 4))
                    + "\", \"edges\": " + jsonStringList(new ArrayList<>(e.getValue())) + "}");
        }
        return "{\n  \"roles\": " + jsonStringList(new ArrayList<>(c.roles.keySet()))
                + ",\n  \"contracts\": [" + String.join(", ", contracts) + "]"
                + ",\n  \"classes\": [" + String.join(", ", classes) + "]"
                + ",\n  \"edges\": [" + String.join(", ", edgeJson) + "]\n}";
    }

    private static String jsonStringList(List<String> values) {
        List<String> out = new ArrayList<>();
        for (String v : values) {
            out.add("\"" + jsonEsc(v) + "\"");
        }
        return "[" + String.join(", ", out) + "]";
    }

    private static String jsonEsc(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                default:
                    if (ch < 0x20) {
                        b.append(String.format("\\u%04x", (int) ch));
                    } else {
                        b.append(ch);
                    }
            }
        }
        return b.toString();
    }

    /** @throws IllegalStateException with the first violation, naming the rule; nothing when the sources hold no contract */
    static void check(List<String> sources) {
        boolean any = false;
        for (String s : sources) {
            any |= s.contains("/*@contract ");
        }
        if (!any) {
            return;
        }
        HContractChecker c = new HContractChecker(sources);
        c.read();
        c.verify();
    }

    // -------------------------------------------------------------------------------------------- reading

    private void read() {
        Pattern comment = Pattern.compile("/\\*@(role|contract|allow) ([\\w$]+)\\|(.*?)\\*/", Pattern.DOTALL);
        for (int si = 0; si < sources.size(); si++) {
            Matcher m = comment.matcher(sources.get(si));
            while (m.find()) {
                switch (m.group(1)) {
                    case "role": {
                        Role r = new Role();
                        r.name = m.group(2);
                        r.expr = m.group(3).trim();
                        roles.put(r.name, r);
                        break;
                    }
                    case "contract":
                        contracts.put(m.group(2), m.group(3));
                        break;
                    default: {
                        Waiver w = new Waiver();
                        w.contract = m.group(2);
                        w.source = si;
                        int[] range = declarationAfter(si, m.end());
                        w.from = range[0];
                        w.to = range[1];
                        waivers.add(w);
                    }
                }
            }
            readDeclarations(si);
        }
    }

    /** the extent of the class or function that follows a waiver comment (annotations and comments skipped) */
    private int[] declarationAfter(int si, int from) {
        String m = masked.get(si);
        int i = from;
        while (i < m.length() && (Character.isWhitespace(m.charAt(i)) || m.charAt(i) == '@' || Character.isJavaIdentifierPart(m.charAt(i)) && !startsDeclaration(m, i))) {
            i++;
        }
        int semi = m.indexOf(';', i);
        int brace = m.indexOf('{', i);
        int end;
        if (brace >= 0 && (semi < 0 || brace < semi)) {
            int close = matchingBrace(m, brace);
            end = close < 0 ? m.length() : close + 1;
        } else {
            end = semi < 0 ? m.length() : semi + 1;
        }
        return new int[]{from, end};
    }

    private static boolean startsDeclaration(String m, int i) {
        return m.startsWith("fun ", i) || m.startsWith("class ", i) || m.startsWith("interface ", i);
    }

    private void readDeclarations(int si) {
        String m = masked.get(si);
        String text = sources.get(si);
        Matcher pk = Pattern.compile("package\\s+([\\w.]+)").matcher(m);
        String pkg = pk.find() ? pk.group(1) : "";
        Matcher cm = Pattern.compile("(?<![\\w$.])(class|interface)\\s+([A-Za-z_$][\\w$]*)").matcher(m);
        int from = 0;
        while (cm.find(from)) {
            Decl d = new Decl();
            d.name = cm.group(2);
            d.pkg = pkg;
            d.source = si;
            d.start = cm.start();
            int brace = indexOfBraceOrSemi(m, cm.end());
            int end = brace < 0 ? m.length() : m.charAt(brace) == '{' ? matchingBrace(m, brace) + 1 : brace + 1;
            if (end <= 0) {
                end = m.length();
            }
            d.end = end;
            d.text = m.substring(d.start, d.end);
            // annotations just before the keyword (`@value @open class …`, with or without `@enum`)
            Matcher an = Pattern.compile("@([A-Za-z_]\\w*)(?:\\([^)]*\\))?\\s*$").matcher(m.substring(Math.max(0, d.start - 160), d.start));
            String before = m.substring(Math.max(0, d.start - 160), d.start);
            Matcher all = Pattern.compile("@([A-Za-z_]\\w*)").matcher(before.substring(Math.max(0, before.lastIndexOf(';') + 1)).replaceAll("\\}.*$", ""));
            while (all.find()) {
                d.annotations.add(all.group(1));
            }
            // supertypes: after `:` or `extends` in the header, up to the body
            String header = m.substring(cm.end(), brace < 0 ? m.length() : brace);
            Matcher sup = Pattern.compile("(?:^|[\\s)>])(?::|extends|implements)\\s*([^{;]*)$").matcher(stripParens(header));
            if (sup.find()) {
                Matcher w = Pattern.compile("[A-Za-z_$][\\w$.]*").matcher(sup.group(1));
                while (w.find()) {
                    d.supers.add(w.group().substring(w.group().lastIndexOf('.') + 1));
                }
            }
            d.usesDynamic = m.substring(d.start, d.end).contains("dynamicCall(");
            decls.add(d);
            from = brace < 0 ? m.length() : cm.end();
            if (from >= m.length()) {
                break;
            }
        }
    }

    private static String stripParens(String s) {
        StringBuilder sb = new StringBuilder();
        int depth = 0;
        for (char c : s.toCharArray()) {
            if (c == '(' || c == '<') {
                depth++;
            } else if (c == ')' || c == '>') {
                depth--;
                sb.append(' ');
            } else if (depth == 0) {
                sb.append(c);
            } else {
                sb.append(' ');
            }
        }
        return sb.toString();
    }

    private static int indexOfBraceOrSemi(String m, int from) {
        int depth = 0;
        for (int i = from; i < m.length(); i++) {
            char c = m.charAt(i);
            if (c == '(' || c == '<') {
                depth++;
            } else if (c == ')' || c == '>') {
                depth--;
            } else if (depth <= 0 && (c == '{' || c == ';')) {
                return i;
            }
        }
        return -1;
    }

    private static int matchingBrace(String m, int open) {
        int depth = 0;
        for (int i = open; i < m.length(); i++) {
            if (m.charAt(i) == '{') {
                depth++;
            } else if (m.charAt(i) == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    // -------------------------------------------------------------------------------------------- roles

    private Decl find(String simpleName) {
        for (Decl d : decls) {
            if (d.name.equals(simpleName)) {
                return d;
            }
        }
        return null;
    }

    private boolean extendsType(Decl d, String type, int depth) {
        if (depth > 16) {
            return false;
        }
        for (String s : d.supers) {
            if (s.equals(type)) {
                return true;
            }
            Decl parent = find(s);
            if (parent != null && extendsType(parent, type, depth + 1)) {
                return true;
            }
        }
        return false;
    }

    private static boolean glob(String pattern, String s) {
        String re = pattern.replace(".", "\\.").replace("*", ".*");
        return s.matches(re);
    }

    private static boolean inPackage(String pattern, String pkg) {
        // `..` is any depth, `*` one segment; "..web.." matches any package containing a `web` segment
        String re = pattern.replace(".", "\\.").replace("\\.\\.", "(?:.*\\.)?").replace("*", "[^.]*");
        return pkg.matches(re) || pkg.matches(".*" + re + ".*") && pattern.startsWith("..");
    }

    private boolean matches(String roleName, Decl d, int depth) {
        if (roleName.equals("Plain")) {
            return false;// resolved by the caller: no named role matches
        }
        Role r = roles.get(roleName);
        if (r == null || depth > 16) {
            throw new IllegalStateException("HL-E-CONTRACT: unknown role " + roleName);
        }
        return new RoleParser(r.expr, d, depth).parse();
    }

    private final class RoleParser {
        final String s;
        final Decl d;
        final int depth;
        int pos;

        RoleParser(String s, Decl d, int depth) {
            this.s = s;
            this.d = d;
            this.depth = depth;
        }

        void ws() {
            while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) {
                pos++;
            }
        }

        boolean word(String w) {
            ws();
            if (s.startsWith(w, pos) && (pos + w.length() >= s.length() || !Character.isJavaIdentifierPart(s.charAt(pos + w.length())))) {
                pos += w.length();
                return true;
            }
            return false;
        }

        boolean parse() {
            boolean v = or();
            ws();
            if (pos < s.length()) {
                throw new IllegalStateException("HL-E-CONTRACT: cannot read role expression `" + s + "` at `" + s.substring(pos) + "`");
            }
            return v;
        }

        boolean or() {
            boolean v = and();
            while (word("or")) {
                boolean r = and();
                v = v || r;
            }
            return v;
        }

        boolean and() {
            boolean v = not();
            while (word("and")) {
                boolean r = not();
                v = v && r;
            }
            return v;
        }

        boolean not() {
            if (word("not")) {
                return !not();
            }
            return atom();
        }

        String quoted() {
            ws();
            int st = s.indexOf('"', pos);
            int en = s.indexOf('"', st + 1);
            if (st < 0 || en < 0) {
                throw new IllegalStateException("HL-E-CONTRACT: expected a quoted pattern in `" + s + "`");
            }
            pos = en + 1;
            return s.substring(st + 1, en);
        }

        boolean atom() {
            ws();
            if (pos < s.length() && s.charAt(pos) == '(') {
                pos++;
                boolean v = or();
                ws();
                pos++;
                return v;
            }
            if (pos < s.length() && s.charAt(pos) == '@') {
                pos++;
                int st = pos;
                while (pos < s.length() && Character.isJavaIdentifierPart(s.charAt(pos))) {
                    pos++;
                }
                return d.annotations.contains(s.substring(st, pos));
            }
            if (word("in")) {
                if (word("module")) {
                    quoted();
                    return false;// one module per project here: coordinates are not part of the class text
                }
                return inPackage(quoted(), d.pkg);
            }
            if (word("extends")) {
                ws();
                int st = pos;
                while (pos < s.length() && (Character.isJavaIdentifierPart(s.charAt(pos)) || s.charAt(pos) == '.')) {
                    pos++;
                }
                String type = s.substring(st, pos);
                ws();
                if (pos < s.length() && s.charAt(pos) == '<') {
                    int dd = 0;
                    while (pos < s.length()) {
                        if (s.charAt(pos) == '<') {
                            dd++;
                        } else if (s.charAt(pos) == '>') {
                            dd--;
                            if (dd == 0) {
                                pos++;
                                break;
                            }
                        }
                        pos++;
                    }
                }
                return extendsType(d, type.substring(type.lastIndexOf('.') + 1), 0);
            }
            if (word("named")) {
                return glob(quoted(), d.name);
            }
            // another role by name
            int st = pos;
            while (pos < s.length() && Character.isJavaIdentifierPart(s.charAt(pos))) {
                pos++;
            }
            if (st == pos) {
                throw new IllegalStateException("HL-E-CONTRACT: cannot read role expression `" + s + "`");
            }
            return matches(s.substring(st, pos), d, depth + 1);
        }
    }

    private List<String> rolesOf(Decl d) {
        List<String> out = new ArrayList<>();
        for (String r : roles.keySet()) {
            if (matches(r, d, 0)) {
                out.add(r);
            }
        }
        if (out.isEmpty()) {
            out.add("Plain");
        }
        return out;
    }

    // -------------------------------------------------------------------------------------------- verification

    private boolean waived(String contract, Decl user, int offsetInSource) {
        for (Waiver w : waivers) {
            if (w.contract.equals(contract) && w.source == user.source && offsetInSource >= w.from && offsetInSource < w.to) {
                return true;
            }
        }
        return false;
    }

    private void verify() {
        for (Map.Entry<String, String> contract : contracts.entrySet()) {
            for (String rule : splitRules(contract.getValue())) {
                verifyRule(contract.getKey(), rule.trim());
            }
        }
    }

    private static List<String> splitRules(String body) {
        List<String> out = new ArrayList<>();
        String m = HTemplateExpander.mask(body);
        int last = 0;
        for (int i = 0; i < m.length(); i++) {
            if (m.charAt(i) == ';') {
                String r = body.substring(last, i).trim();
                if (!r.isEmpty()) {
                    out.add(r);
                }
                last = i + 1;
            }
        }
        String tail = body.substring(last).trim();
        if (!tail.isEmpty()) {
            out.add(tail);
        }
        return out;
    }

    private static List<String> list(String s) {
        List<String> out = new ArrayList<>();
        for (String p : s.replace("(", " ").replace(")", " ").split("[,\\s]+")) {
            if (!p.isEmpty()) {
                out.add(p);
            }
        }
        return out;
    }

    private void verifyRule(String contract, String ruleText) {
        String because = "";
        Matcher bm = Pattern.compile("\\s+because\\s+\"([^\"]*)\"\\s*$").matcher(ruleText);
        if (bm.find()) {
            because = " because " + bm.group(1);
            ruleText = ruleText.substring(0, bm.start()).trim();
        }
        Matcher may = Pattern.compile("^(\\w+)\\s+may\\s+use\\s+only\\s+(.*)$", Pattern.DOTALL).matcher(ruleText);
        Matcher mustNot = Pattern.compile("^(\\w+)\\s+must\\s+not\\s+use\\s+(.*)$", Pattern.DOTALL).matcher(ruleText);
        Matcher place = Pattern.compile("^(\\w+)\\s+must\\s+(be\\s+in|extend|be)\\s+(.*)$", Pattern.DOTALL).matcher(ruleText);
        if (may.matches()) {
            String subject = may.group(1);
            List<String> allowed = list(may.group(2));
            for (Decl user : decls) {
                if (!inRole(subject, user)) {
                    continue;
                }
                for (Decl used : usedBy(user)) {
                    boolean ok = false;
                    for (String r : allowed) {
                        ok |= inRole(r, used);
                    }
                    if (!ok && !waived(contract, user, user.start)) {
                        violation(contract, ruleText + because, user, used);
                    }
                }
            }
        } else if (mustNot.matches()) {
            String subject = mustNot.group(1);
            List<String> forbidden = list(mustNot.group(2));
            for (Decl user : decls) {
                if (!inRole(subject, user)) {
                    continue;
                }
                if (forbidden.contains("dynamic") && user.usesDynamic && !waived(contract, user, user.start)) {
                    throw new IllegalStateException("HL-E-CONTRACT: " + user.name + " (" + subject + ") uses a dynamic call; rule `" + contract + "`: "
                            + ruleText + because);
                }
                for (Decl used : usedBy(user)) {
                    for (String r : forbidden) {
                        if (!r.equals("dynamic") && inRole(r, used) && !waived(contract, user, user.start)) {
                            violation(contract, ruleText + because, user, used);
                        }
                    }
                }
            }
        } else if (place.matches()) {
            String subject = place.group(1);
            String kind = place.group(2).replaceAll("\\s+", " ");
            String arg = place.group(3).trim();
            for (Decl d : decls) {
                if (!inRole(subject, d)) {
                    continue;
                }
                boolean ok;
                if (kind.equals("be in")) {
                    ok = inPackage(arg.replace("\"", ""), d.pkg);
                } else if (kind.equals("extend")) {
                    ok = extendsType(d, arg.replaceAll("<.*", ""), 0);
                } else {
                    ok = d.annotations.contains(arg.replace("@", ""));
                }
                if (!ok && !waived(contract, d, d.start)) {
                    throw new IllegalStateException("HL-E-CONTRACT: " + d.name + " (" + subject + ") breaks rule `" + contract + "`: " + ruleText + because);
                }
            }
        } else if (ruleText.startsWith("slices")) {
            verifySlices(contract, ruleText, because);
        } else {
            throw new IllegalStateException("HL-E-CONTRACT: cannot read rule `" + ruleText + "` of contract " + contract);
        }
    }

    /** `slices "org.example.(*).." must be acyclic`: the packages grouped by the captured segment form no dependency cycle */
    private void verifySlices(String contract, String ruleText, String because) {
        Matcher m = Pattern.compile("^slices\\s+\"([^\"]+)\"\\s+must\\s+be\\s+acyclic$").matcher(ruleText.trim());
        if (!m.matches()) {
            throw new IllegalStateException("HL-E-CONTRACT: cannot read rule `" + ruleText + "` of contract " + contract);
        }
        String pattern = m.group(1);
        String re = "^" + pattern.replace(".", "\\.").replace("\\.\\.", "(?:\\..*)?").replace("(*)", "([^.]+)").replace("*", "[^.]*") + "$";
        Pattern slicePattern = Pattern.compile(re);
        Map<String, Set<String>> edges = new LinkedHashMap<>();
        for (Decl user : decls) {
            Matcher a = slicePattern.matcher(user.pkg);
            if (!a.matches()) {
                continue;
            }
            String from = a.groupCount() >= 1 ? a.group(1) : user.pkg;
            edges.computeIfAbsent(from, k -> new LinkedHashSet<>());
            for (Decl used : usedBy(user)) {
                Matcher b = slicePattern.matcher(used.pkg);
                if (b.matches()) {
                    String to = b.groupCount() >= 1 ? b.group(1) : used.pkg;
                    if (!to.equals(from) && !waived(contract, user, user.start)) {
                        edges.get(from).add(to);
                    }
                }
            }
        }
        for (String start : edges.keySet()) {
            List<String> path = new ArrayList<>();
            if (cycle(start, start, edges, new HashSet<>(), path)) {
                throw new IllegalStateException("HL-E-CONTRACT: slices of contract " + contract + " form a cycle: " + String.join(" -> ", path) + " -> " + start + because);
            }
        }
    }

    private static boolean cycle(String start, String at, Map<String, Set<String>> edges, Set<String> seen, List<String> path) {
        path.add(at);
        for (String next : edges.getOrDefault(at, Collections.<String>emptySet())) {
            if (next.equals(start)) {
                return true;
            }
            if (seen.add(next) && cycle(start, next, edges, seen, path)) {
                return true;
            }
        }
        path.remove(path.size() - 1);
        return false;
    }

    private boolean inRole(String role, Decl d) {
        List<String> mine = rolesOf(d);
        return mine.contains(role);
    }

    private List<Decl> usedBy(Decl user) {
        List<Decl> out = new ArrayList<>();
        for (Decl other : decls) {
            if (other == user) {
                continue;
            }
            if (Pattern.compile("(?<![\\w$.])" + Pattern.quote(other.name) + "(?![\\w$])").matcher(user.text).find()) {
                out.add(other);
            }
        }
        return out;
    }

    private void violation(String contract, String rule, Decl user, Decl used) {
        throw new IllegalStateException("HL-E-CONTRACT: " + user.name + " " + rolesOf(user) + " uses " + used.name + " " + rolesOf(used)
                + "; contract " + contract + ": " + rule);
    }
}
