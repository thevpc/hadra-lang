package net.hl.compiler.parser;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Compile-time templates, expanded on the source text before it is parsed.
 *
 * <pre>
 * class Vec&lt;T, \G, int N&gt; { ... }          // T stays a Java generic; G (a type) and N (a value) are static
 * Vec&lt;String, Long, 5&gt; v;                   // becomes Vec__Long__5&lt;String&gt; v;
 * </pre>
 *
 * <ul>
 * <li>A <b>static type parameter</b> is written {@code \G} or {@code @static G}; a <b>static value parameter</b>
 * is a typed name, {@code int N} (optionally {@code @static int N}). Every other parameter is an ordinary
 * (erased) generic parameter and survives on the instance.</li>
 * <li>Each distinct list of static arguments produces one class, {@code Name__arg1__arg2}, in the same source as the
 * template, with the static parameters replaced by their arguments in the header and body (whole words, never inside
 * strings or comments). The template itself is removed.</li>
 * <li><b>Name splicing</b>: {@code \{G}} in the body is replaced by the argument, so {@code find\{G}} becomes
 * {@code findLong}; the argument is made identifier-safe.</li>
 * <li>Instances may use other templates (or the same one with other arguments): expansion repeats until nothing new
 * appears.</li>
 * </ul>
 * The expansion keeps the line count of the template source (the template is blanked, instances are appended), so a
 * diagnostic in the code that uses the template points at the right line. Not handled (yet): {@code \for} / {@code \if}
 * member generation, lexicon functions inside {@code \{...}}, and templates that are not classes.
 */
public class HTemplateExpander {
    private static final Pattern CLASS_TEMPLATE = Pattern.compile("(?<![\\w$.])class\\s+([A-Za-z_$][\\w$]*)\\s*<");
    private static final int MAX_ROUNDS = 16;

    private static class Param {
        String text;
        String name;
        boolean isStatic;
        boolean isValue;
    }

    private static class Template {
        String name;
        int source;
        int start;
        int end;
        List<Param> params = new ArrayList<>();
        String header;
        String body;
    }

    /** @return the sources with templates expanded (the same list when there is no template) */
    public static List<String> expand(List<String> sources) {
        List<String> current = new ArrayList<>(sources);
        if (findTemplates(current).isEmpty()) {
            return current;
        }
        for (int round = 0; round < MAX_ROUNDS; round++) {
            List<String> next = expandOnce(current);
            if (next == null) {
                return stripTemplates(current);
            }
            current = next;
        }
        throw new IllegalStateException("template expansion does not terminate (a template instantiates itself with ever new arguments)");
    }

    /** the templates themselves are not code: blanked (line count kept) once every instance exists */
    private static List<String> stripTemplates(List<String> sources) {
        List<Template> templates = findTemplates(sources);
        List<String> out = new ArrayList<>();
        for (int si = 0; si < sources.size(); si++) {
            StringBuilder sb = new StringBuilder(sources.get(si));
            List<Template> mine = new ArrayList<>();
            for (Template t : templates) {
                if (t.source == si) {
                    mine.add(t);
                }
            }
            mine.sort((a, b) -> Integer.compare(b.start, a.start));
            for (Template t : mine) {
                sb.replace(t.start, t.end, blank(sb.substring(t.start, t.end)));
            }
            out.add(sb.toString());
        }
        return out;
    }

    public static boolean containsTemplate(String source) {
        return !findTemplates(Collections.singletonList(source)).isEmpty();
    }

    /** @return null when nothing was expanded */
    private static List<String> expandOnce(List<String> sources) {
        List<Template> templates = findTemplates(sources);
        if (templates.isEmpty()) {
            return null;
        }
        boolean[] anyUsage = {false};
        Map<String, Template> byName = new LinkedHashMap<>();
        for (Template t : templates) {
            byName.put(t.name, t);
        }
        List<String> masked = new ArrayList<>();
        for (String s : sources) {
            masked.add(mask(s));
        }
        // instance name -> text, per template source
        Map<Integer, Map<String, String>> instances = new LinkedHashMap<>();
        List<List<int[]>> replacementSpans = new ArrayList<>();
        List<List<String>> replacementTexts = new ArrayList<>();
        for (int i = 0; i < sources.size(); i++) {
            replacementSpans.add(new ArrayList<>());
            replacementTexts.add(new ArrayList<>());
        }
        for (int si = 0; si < sources.size(); si++) {
            String m = masked.get(si);
            for (Template t : byName.values()) {
                Matcher mt = Pattern.compile("(?<![\\w$.])" + Pattern.quote(t.name) + "\\s*<").matcher(m);
                while (mt.find()) {
                    int open = mt.end() - 1;
                    if (inTemplate(templates, si, open)) {
                        continue;
                    }
                    int close = matching(m, open, '<', '>');
                    if (close < 0) {
                        continue;
                    }
                    List<String> args = splitTop(sources.get(si).substring(open + 1, close));
                    if (args.size() != t.params.size()) {
                        continue;
                    }
                    List<String> staticArgs = new ArrayList<>();
                    List<String> genericArgs = new ArrayList<>();
                    for (int k = 0; k < args.size(); k++) {
                        (t.params.get(k).isStatic ? staticArgs : genericArgs).add(args.get(k).trim());
                    }
                    String instanceName = t.name + "__" + join("__", staticArgs.stream().map(HTemplateExpander::identifierSafe).toArray(String[]::new));
                    anyUsage[0] = true;
                    if (!sources.get(t.source).contains("class " + instanceName + "<") && !sources.get(t.source).contains("class " + instanceName + " ")
                            && !sources.get(t.source).contains("class " + instanceName + "{")) {
                        instances.computeIfAbsent(t.source, k -> new LinkedHashMap<>())
                                .computeIfAbsent(instanceName, k -> instantiate(t, instanceName, args));
                    }
                    replacementSpans.get(si).add(new int[]{mt.start(), close + 1});
                    replacementTexts.get(si).add(instanceName + (genericArgs.isEmpty() ? "" : "<" + join(", ", genericArgs.toArray(new String[0])) + ">"));
                }
            }
        }
        if (!anyUsage[0]) {
            return null;
        }
        // rewrite: usages (right to left), instance appending
        List<String> out = new ArrayList<>();
        for (int si = 0; si < sources.size(); si++) {
            String text = sources.get(si);
            List<int[]> spans = replacementSpans.get(si);
            List<String> repl = replacementTexts.get(si);
            // template extents are blanked, usages replaced; both are disjoint
            List<int[]> edits = new ArrayList<>();
            List<String> editText = new ArrayList<>();
            for (int k = 0; k < spans.size(); k++) {
                edits.add(spans.get(k));
                editText.add(repl.get(k));
            }
            Integer[] order = new Integer[edits.size()];
            for (int k = 0; k < order.length; k++) {
                order[k] = k;
            }
            Arrays.sort(order, (a, b) -> Integer.compare(edits.get(b)[0], edits.get(a)[0]));
            StringBuilder sb = new StringBuilder(text);
            for (int k : order) {
                sb.replace(edits.get(k)[0], edits.get(k)[1], editText.get(k));
            }
            Map<String, String> inst = instances.get(si);
            if (inst != null) {
                for (String body : inst.values()) {
                    sb.append("\n").append(body).append("\n");
                }
            }
            out.add(sb.toString());
        }
        return out;
    }

    private static boolean inTemplate(List<Template> templates, int source, int pos) {
        for (Template t : templates) {
            if (t.source == source && pos >= t.start && pos < t.end) {
                return true;
            }
        }
        return false;
    }

    private static String instantiate(Template t, String instanceName, List<String> args) {
        Map<String, String> subst = new LinkedHashMap<>();
        List<String> keptParams = new ArrayList<>();
        for (int k = 0; k < t.params.size(); k++) {
            Param p = t.params.get(k);
            if (p.isStatic) {
                subst.put(p.name, args.get(k).trim());
            } else {
                keptParams.add(p.text);
            }
        }
        String header = t.header;
        String body = t.body;
        header = splice(header, subst);
        body = splice(body, subst);
        header = replaceWords(header, subst);
        body = replaceWords(body, subst);
        StringBuilder sb = new StringBuilder("class ").append(instanceName);
        if (!keptParams.isEmpty()) {
            sb.append("<").append(join(", ", keptParams.toArray(new String[0]))).append(">");
        }
        sb.append(header).append("{").append(body).append("}");
        return sb.toString();
    }

    /** {@code \{G}} -> the argument, made safe to be part of an identifier */
    private static String splice(String text, Map<String, String> subst) {
        Matcher m = Pattern.compile("\\\\\\{\\s*([A-Za-z_$][\\w$]*)\\s*}").matcher(text);
        StringBuilder sb = new StringBuilder();
        int last = 0;
        while (m.find()) {
            String a = subst.get(m.group(1));
            sb.append(text, last, m.start());
            sb.append(a == null ? m.group() : identifierSafe(a));
            last = m.end();
        }
        sb.append(text.substring(last));
        return sb.toString();
    }

    /** whole-word replacement outside strings and comments */
    private static String replaceWords(String text, Map<String, String> subst) {
        if (subst.isEmpty()) {
            return text;
        }
        String m = mask(text);
        String alt = join("|", subst.keySet().stream().map(Pattern::quote).toArray(String[]::new));
        Matcher mt = Pattern.compile("(?<![\\w$.])(" + alt + ")(?![\\w$])").matcher(m);
        StringBuilder sb = new StringBuilder();
        int last = 0;
        while (mt.find()) {
            sb.append(text, last, mt.start());
            sb.append(subst.get(mt.group(1)));
            last = mt.end();
        }
        sb.append(text.substring(last));
        return sb.toString();
    }

    private static List<Template> findTemplates(List<String> sources) {
        List<Template> out = new ArrayList<>();
        for (int si = 0; si < sources.size(); si++) {
            String text = sources.get(si);
            String m = mask(text);
            Matcher mt = CLASS_TEMPLATE.matcher(m);
            int from = 0;
            while (mt.find(from)) {
                int open = mt.end() - 1;
                int close = matching(m, open, '<', '>');
                if (close < 0) {
                    from = mt.end();
                    continue;
                }
                List<Param> params = new ArrayList<>();
                for (String raw : splitTop(text.substring(open + 1, close))) {
                    params.add(parseParam(raw.trim()));
                }
                boolean anyStatic = params.stream().anyMatch(p -> p.isStatic);
                int brace = indexOfTop(m, close + 1, '{');
                if (!anyStatic || brace < 0) {
                    from = close + 1;
                    continue;
                }
                int end = matching(m, brace, '{', '}');
                if (end < 0) {
                    from = close + 1;
                    continue;
                }
                Template t = new Template();
                t.name = mt.group(1);
                t.source = si;
                t.params = params;
                t.header = text.substring(close + 1, brace);
                t.body = text.substring(brace + 1, end);
                t.start = mt.start();
                t.end = end + 1;
                // a `@template` marker directly in front belongs to the extent
                Matcher ann = Pattern.compile("@template\\s*$").matcher(m.substring(0, t.start));
                if (ann.find()) {
                    t.start = ann.start();
                }
                out.add(t);
                from = end + 1;
            }
        }
        return out;
    }

    private static Param parseParam(String raw) {
        Param p = new Param();
        p.text = raw;
        String s = raw;
        boolean marked = false;
        if (s.startsWith("\\")) {
            marked = true;
            s = s.substring(1).trim();
        } else if (s.startsWith("@static")) {
            marked = true;
            s = s.substring("@static".length()).trim();
        }
        Matcher valueParam = Pattern.compile("^[A-Za-z_$][\\w$.]*(\\[\\])*\\s+([A-Za-z_$][\\w$]*)$").matcher(s);
        if (!s.contains("extends") && valueParam.matches()) {
            // `int N`: a typed name is a static value
            p.isStatic = true;
            p.isValue = true;
            p.name = valueParam.group(2);
        } else if (marked) {
            p.isStatic = true;
            p.name = s.replaceAll("\\s+extends\\s+.*$", "").trim();
        } else {
            p.name = s.replaceAll("\\s+extends\\s+.*$", "").trim();
        }
        return p;
    }

    /** strings and comments replaced by spaces (same length, newlines kept) so structure can be scanned safely */
    static String mask(String s) {
        char[] c = s.toCharArray();
        int i = 0;
        while (i < c.length) {
            if (c[i] == '/' && i + 1 < c.length && c[i + 1] == '/') {
                while (i < c.length && c[i] != '\n') {
                    c[i++] = ' ';
                }
            } else if (c[i] == '/' && i + 1 < c.length && c[i + 1] == '*') {
                c[i++] = ' ';
                c[i++] = ' ';
                while (i < c.length && !(c[i] == '*' && i + 1 < c.length && c[i + 1] == '/')) {
                    if (c[i] != '\n') {
                        c[i] = ' ';
                    }
                    i++;
                }
                if (i < c.length) {
                    c[i++] = ' ';
                }
                if (i < c.length) {
                    c[i++] = ' ';
                }
            } else if (c[i] == '"' || c[i] == '\'') {
                char q = c[i];
                c[i++] = ' ';
                while (i < c.length && c[i] != q) {
                    if (c[i] == '\\' && i + 1 < c.length) {
                        c[i++] = ' ';
                    }
                    if (c[i] != '\n') {
                        c[i] = ' ';
                    }
                    i++;
                }
                if (i < c.length) {
                    c[i++] = ' ';
                }
            } else {
                i++;
            }
        }
        return new String(c);
    }

    /** index of the closer matching the opener at {@code open}, or -1 */
    private static int matching(String m, int open, char o, char c) {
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

    /** first {@code target} at parenthesis depth 0 from {@code from} */
    private static int indexOfTop(String m, int from, char target) {
        int depth = 0;
        for (int i = from; i < m.length(); i++) {
            char ch = m.charAt(i);
            if (ch == '(') {
                depth++;
            } else if (ch == ')') {
                depth--;
            } else if (ch == target && depth == 0) {
                return i;
            } else if (ch == ';' && depth == 0) {
                return -1;
            }
        }
        return -1;
    }

    private static List<String> splitTop(String s) {
        List<String> out = new ArrayList<>();
        String m = mask(s);
        int depth = 0;
        int last = 0;
        for (int i = 0; i < m.length(); i++) {
            char ch = m.charAt(i);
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

    private static String identifierSafe(String s) {
        String t = s.trim().replaceAll("[^A-Za-z0-9_$]+", "_").replaceAll("^_+|_+$", "");
        return t.isEmpty() ? "_" : t;
    }

    private static String blank(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            sb.append(c == '\n' ? '\n' : ' ');
        }
        return sb.toString();
    }

    private static String join(String sep, String... items) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.length; i++) {
            if (i > 0) {
                sb.append(sep);
            }
            sb.append(items[i]);
        }
        return sb.toString();
    }
}
