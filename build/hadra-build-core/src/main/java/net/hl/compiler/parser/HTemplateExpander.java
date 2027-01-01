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
    private static final int DEFAULT_MAX_DEPTH = 16;
    private static final int DEFAULT_MAX_INSTANCES = 256;
    private static final int DEFAULT_MAX_SIZE = 4_000_000;
    private static final Map<String, String> PRIMITIVES = new HashMap<>();

    static int templateLimit(String property, int defaultValue) {
        String v = System.getProperty(property);
        if (v == null || v.trim().isEmpty()) {
            return defaultValue;
        }
        try {
            int n = Integer.parseInt(v.trim());
            return n > 0 ? n : defaultValue;
        } catch (NumberFormatException ex) {
            return defaultValue;
        }
    }

    static int maxTemplateSize() {
        return templateLimit("hl.template.maxSize", DEFAULT_MAX_SIZE);
    }

    private static int limit(String property, int defaultValue) {
        return templateLimit(property, defaultValue);
    }

    static {
        PRIMITIVES.put("Long", "long");
        PRIMITIVES.put("Integer", "int");
        PRIMITIVES.put("Double", "double");
        PRIMITIVES.put("Float", "float");
        PRIMITIVES.put("Short", "short");
        PRIMITIVES.put("Byte", "byte");
        PRIMITIVES.put("Boolean", "boolean");
        PRIMITIVES.put("Character", "char");
    }

    private static class Param {
        String text;
        String name;
        boolean isStatic;
        boolean isValue;
        String bound;
        String defaultExpr;
        String valueType;
        boolean isPack;
        String literal;
    }

    private static class Template {
        String name;
        int source;
        int start;
        int end;
        boolean specialized;
        List<Param> params = new ArrayList<>();
        String header;
        String body;
    }

    /**
     * `@concept Name<T> { fun T +(T) ... }`: structural requirements are not runtime code. The declaration is replaced by a comment marker
     * carrying its encoded body, so the parser ignores it and {@link HTemplateEval} can check template bounds at an instantiation site.
     */
    private static List<String> extractConcepts(List<String> sources) {
        List<String> out = new ArrayList<>(sources);
        for (int si = 0; si < out.size(); si++) {
            String text = out.get(si);
            if (text == null || !text.contains("@concept")) {
                continue;
            }
            StringBuilder sb = new StringBuilder(text);
            String m = mask(text);
            Matcher mt = Pattern.compile("@concept\\s+([A-Za-z_$][\\w$]*)(?:\\s*<[^>]*>)?").matcher(m);
            int from = 0;
            while (mt.find(from)) {
                int brace = m.indexOf('{', mt.end());
                if (brace < 0) {
                    break;
                }
                int end = matching(m, brace, '{', '}');
                if (end < 0) {
                    break;
                }
                String name = mt.group(1);
                String body = text.substring(brace + 1, end).replace("*/", "* /");
                String encoded = java.util.Base64.getEncoder().encodeToString(body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                String marker = "/*@concept " + name + "|" + encoded + "*/";
                int newlines = 0;
                for (int k = mt.start(); k <= end; k++) {
                    if (text.charAt(k) == '\n') {
                        newlines++;
                    }
                }
                StringBuilder replacement = new StringBuilder(marker);
                for (int k = 0; k < newlines; k++) {
                    replacement.append('\n');
                }
                sb.replace(mt.start(), end + 1, replacement.toString());
                int delta = replacement.length() - (end + 1 - mt.start());
                text = sb.toString();
                m = mask(text);
                from = end + 1 + delta;
            }
            out.set(si, sb.toString());
        }
        return out;
    }

    /**
     * `type enum X += { C("c") }` (kept by the dialect front end as `/*@enumext X|C("c")*\/ `) adds constants to an `@open` enum declared in the
     * project: they are appended to the constant list of that declaration, in the order the extensions appear. A target that is not there, or is
     * not `@open`, is an error (an enum nobody opened cannot grow).
     */
    static List<String> mergeEnumExtensions(List<String> sources) {
        Pattern ext = Pattern.compile("/\\*@enumext ([\\w.$]+)\\|(.*?)\\*/", Pattern.DOTALL);
        boolean any = false;
        for (String s : sources) {
            any |= s.contains("/*@enumext ");
        }
        if (!any) {
            return sources;
        }
        List<String> out = new ArrayList<>(sources);
        for (int si = 0; si < sources.size(); si++) {
            Matcher m = ext.matcher(sources.get(si));
            while (m.find()) {
                String target = m.group(1);
                String simple = target.substring(target.lastIndexOf('.') + 1);
                String constants = m.group(2).trim();
                if (constants.endsWith(",")) {
                    constants = constants.substring(0, constants.length() - 1).trim();
                }
                boolean merged = false;
                for (int ti = 0; ti < out.size() && !merged; ti++) {
                    String text = out.get(ti);
                    String masked = mask(text);
                    Matcher decl = Pattern.compile("(?<![\\w$.])class\\s+" + Pattern.quote(simple) + "(?![\\w$])").matcher(masked);
                    while (decl.find() && !merged) {
                        String head = text.substring(Math.max(0, decl.start() - 80), decl.start());
                        if (!head.contains("@enum")) {
                            continue;
                        }
                        if (!head.contains("@open")) {
                            throw new IllegalStateException("HL-E-OPEN-CONFLICT: enum " + target + " is not @open, it cannot be extended");
                        }
                        int brace = masked.indexOf('{', decl.end());
                        int close = matching(masked, brace, '{', '}');
                        if (brace < 0 || close < 0) {
                            continue;
                        }
                        int semi = -1;
                        int depth = 0;
                        for (int k = brace + 1; k < close; k++) {
                            char c = masked.charAt(k);
                            if (c == '(' || c == '{') {
                                depth++;
                            } else if (c == ')' || c == '}') {
                                depth--;
                            } else if (c == ';' && depth == 0) {
                                semi = k;
                                break;
                            }
                        }
                        int at = semi >= 0 ? semi : close;
                        String before = text.substring(brace + 1, at).trim();
                        String add = (before.isEmpty() ? "" : (before.endsWith(",") ? " " : ", ")) + constants + (semi >= 0 ? "" : ";");
                        // the constants already written may end with a trailing comma
                        out.set(ti, text.substring(0, at) + add + text.substring(at));
                        merged = true;
                    }
                }
                if (!merged) {
                    throw new IllegalStateException("HL-E-OPEN-CONFLICT: enum " + target + " is not declared in this project");
                }
            }
        }
        // the extension declarations themselves are not code
        for (int si = 0; si < out.size(); si++) {
            Matcher m = ext.matcher(out.get(si));
            StringBuffer sb = new StringBuffer();
            while (m.find()) {
                m.appendReplacement(sb, Matcher.quoteReplacement(blank(m.group())));
            }
            m.appendTail(sb);
            out.set(si, sb.toString());
        }
        return out;
    }

    /** @return the sources with templates expanded (the same list when there is no template) */
    public static List<String> expand(List<String> sources) {
        List<String> current = extractConcepts(mergeEnumExtensions(new ArrayList<>(sources)));
        HContractChecker.check(current);
        if (findTemplates(current).isEmpty()) {
            return renderStatic(current);
        }
        int maxDepth = limit("hl.template.maxDepth", DEFAULT_MAX_DEPTH);
        for (int round = 0; round < maxDepth; round++) {
            List<String> next = expandOnce(current);
            if (next == null) {
                return renderStatic(stripTemplates(current));
            }
            current = next;
        }
        throw new IllegalStateException("HL-E-TPL-LIMIT: template expansion exceeded the maximum depth of " + maxDepth
                + " (raise hl.template.maxDepth or break the recursive instantiation)");
    }

    /**
     * `\for` and `\if` outside a template (in a plain class body, a function, at the top of a file) are evaluated with no parameters: lists,
     * ranges and the fields of the project's classes are what they can iterate. Only the constructs themselves are rendered, so `\{x}` of an
     * ordinary interpolated string elsewhere is left alone.
     */
    private static List<String> renderStatic(List<String> sources) {
        List<String> out = new ArrayList<>();
        HTemplateEval eval = null;
        for (String source : sources) {
            if (!source.contains("\\for") && !source.contains("\\if")) {
                out.add(source);
                continue;
            }
            if (eval == null) {
                eval = new HTemplateEval(sources);
            }
            String m = mask(source);
            StringBuilder sb = new StringBuilder();
            int i = 0;
            while (i < source.length()) {
                boolean isFor = m.startsWith("\\for", i) && !Character.isJavaIdentifierPart(i + 4 < m.length() ? m.charAt(i + 4) : ' ');
                boolean isIf = m.startsWith("\\if", i) && !Character.isJavaIdentifierPart(i + 3 < m.length() ? m.charAt(i + 3) : ' ');
                if (!isFor && !isIf) {
                    sb.append(source.charAt(i));
                    i++;
                    continue;
                }
                int open = m.indexOf('(', i);
                int close = open < 0 ? -1 : matching(m, open, '(', ')');
                int brace = close < 0 ? -1 : m.indexOf('{', close);
                int end = brace < 0 ? -1 : matching(m, brace, '{', '}');
                if (end < 0) {
                    throw new IllegalStateException("HL-E-TEMPLATE: malformed " + (isFor ? "\\for" : "\\if"));
                }
                int stop = end + 1;
                if (isIf) {
                    int k = stop;
                    while (k < m.length() && Character.isWhitespace(m.charAt(k))) {
                        k++;
                    }
                    if (m.startsWith("\\else", k)) {
                        int eb = m.indexOf('{', k);
                        int ee = eb < 0 ? -1 : matching(m, eb, '{', '}');
                        if (ee >= 0) {
                            stop = ee + 1;
                        }
                    }
                }
                String piece = source.substring(i, stop);
                try {
                    String rendered = eval.render(piece, new HashMap<>());
                    // the lines the construct spanned stay, so error positions after it do not move
                    int lost = piece.split("\n", -1).length - rendered.split("\n", -1).length;
                    sb.append(rendered);
                    for (int k = 0; k < lost; k++) {
                        sb.append('\n');
                    }
                } catch (HTemplateEval.Failure f) {
                    throw new IllegalStateException("HL-E-TEMPLATE: " + f.getMessage());
                }
                i = stop;
            }
            out.add(sb.toString());
        }
        return out;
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

    /** `name`/source pairs of the templates a text declares, for packaging under `META-INF/hl/templates/` */
    public static List<String[]> templateDeclarations(String source) {
        List<String[]> out = new ArrayList<>();
        if (source == null || !(source.contains("@template") || source.contains("@specialize"))) {
            return out;
        }
        String masked = mask(source);
        Matcher mt = Pattern.compile("@(?:template|specialize)\\s+(?:(?:type|class)\\s+)*([A-Za-z_$][\\w$]*)\\s*<").matcher(masked);
        int from = 0;
        while (from < masked.length() && mt.find(from)) {
            int open = mt.end() - 1;
            int close = matching(masked, open, '<', '>');
            if (close < 0) {
                from = mt.end();
                continue;
            }
            int brace = masked.indexOf('{', close + 1);
            if (brace < 0) {
                break;
            }
            int endBrace = matching(masked, brace, '{', '}');
            if (endBrace < 0) {
                break;
            }
            out.add(new String[]{mt.group(1), source.substring(mt.start(), endBrace + 1)});
            from = endBrace + 1;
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
        HTemplateEval eval = new HTemplateEval(sources);
        Map<String, List<Template>> byName = new LinkedHashMap<>();
        for (Template t : templates) {
            byName.computeIfAbsent(t.name, k -> new ArrayList<>()).add(t);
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
            for (Map.Entry<String, List<Template>> group : byName.entrySet()) {
                Matcher mt = Pattern.compile("(?<![\\w$.])" + Pattern.quote(group.getKey()) + "\\s*<").matcher(m);
                while (mt.find()) {
                    int open = mt.end() - 1;
                    if (inTemplate(templates, si, open)) {
                        continue;
                    }
                    int close = matching(m, open, '<', '>');
                    if (close < 0) {
                        continue;
                    }
                    List<String> rawArgs = splitTop(sources.get(si).substring(open + 1, close));
                    Template t = null;
                    List<String> args = null;
                    int bestScore = -1;
                    boolean tied = false;
                    for (Template cand : group.getValue()) {
                        List<String> prepared = prepareTemplateArgs(cand, rawArgs, eval);
                        if (prepared == null) {
                            continue;
                        }
                        int score = (cand.specialized ? 1000 : 0);
                        for (Param cp : cand.params) {
                            if (cp.literal != null) {
                                score += 10;
                            }
                        }
                        if (score > bestScore) {
                            bestScore = score;
                            t = cand;
                            args = prepared;
                            tied = false;
                        } else if (score == bestScore) {
                            tied = true;
                        }
                    }
                    if (t == null) {
                        continue;
                    }
                    if (tied) {
                        throw new IllegalStateException("HL-E-TPL-SPECIALIZE: several equally specific template declarations of " + group.getKey()
                                + " match <" + join(", ", rawArgs.toArray(new String[0])) + ">");
                    }
                    final List<String> finalArgs = args;
                    final int maxInstances = limit("hl.template.maxInstances", DEFAULT_MAX_INSTANCES);
                    List<String> staticArgs = new ArrayList<>();
                    List<String> genericArgs = new ArrayList<>();
                    for (int k = 0; k < t.params.size(); k++) {
                        Param p = t.params.get(k);
                        if (p.literal != null) {
                            staticArgs.add(p.literal);
                            continue;
                        }
                        if (p.isPack) {
                            for (int j = k; j < args.size(); j++) {
                                (p.isStatic ? staticArgs : genericArgs).add(args.get(j).trim());
                            }
                            break;
                        }
                        if (k < args.size()) {
                            (p.isStatic ? staticArgs : genericArgs).add(args.get(k).trim());
                        }
                    }
                    String instanceName = t.name + "__" + join("__", staticArgs.stream().map(HTemplateExpander::identifierSafe).toArray(String[]::new));
                    anyUsage[0] = true;
                    if (!sources.get(t.source).contains("class " + instanceName + "<") && !sources.get(t.source).contains("class " + instanceName + " ")
                            && !sources.get(t.source).contains("class " + instanceName + "{")) {
                        Map<String, String> bySource = instances.computeIfAbsent(t.source, k -> new LinkedHashMap<>());
                        if (!bySource.containsKey(instanceName)) {
                            if (bySource.size() >= maxInstances) {
                                throw new IllegalStateException("HL-E-TPL-LIMIT: template " + t.name
                                        + " would generate more than " + maxInstances + " instances (raise hl.template.maxInstances)");
                            }
                            bySource.put(instanceName, instantiate(t, instanceName, finalArgs, eval));
                        }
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
        int totalSize = 0;
        for (String text : out) {
            totalSize += text == null ? 0 : text.length();
        }
        int maxSize = limit("hl.template.maxSize", DEFAULT_MAX_SIZE);
        if (totalSize > maxSize) {
            throw new IllegalStateException("HL-E-TPL-LIMIT: expanded template text is " + totalSize
                    + " characters, above the limit of " + maxSize + " (raise hl.template.maxSize)");
        }
        return out;
    }

    /** checks arity/defaults and literal patterns of one candidate template; null when it does not match */
    private static List<String> prepareTemplateArgs(Template t, List<String> rawArgs, HTemplateEval eval) {
        List<String> args = new ArrayList<>(rawArgs);
        int packIndex = -1;
        for (int k = 0; k < t.params.size(); k++) {
            if (t.params.get(k).isPack) {
                packIndex = k;
                break;
            }
        }
        if (packIndex >= 0 && packIndex != t.params.size() - 1) {
            return null;// packs are supported as the final parameter for now
        }
        int fixed = packIndex < 0 ? t.params.size() : packIndex;
        if (packIndex < 0 && args.size() > t.params.size()) {
            return null;
        }
        if (args.size() < fixed) {
            // trailing parameters with a default take it (or an empty final pack when everything before it is supplied)
            boolean covered = true;
            for (int k = args.size(); k < fixed; k++) {
                covered &= t.params.get(k).defaultExpr != null;
            }
            if (!covered) {
                return null;
            }
            Map<String, Object> env = new HashMap<>();
            for (int k = 0; k < args.size(); k++) {
                env.put(t.params.get(k).name, args.get(k).trim());
            }
            for (int k = args.size(); k < fixed; k++) {
                Param dp = t.params.get(k);
                String v;
                try {
                    v = String.valueOf(eval.eval(dp.defaultExpr, env));
                } catch (HTemplateEval.Failure f) {
                    throw new IllegalStateException("template " + t.name + ": default of " + dp.name + ": " + f.getMessage());
                }
                env.put(dp.name, v);
                args.add(v);
            }
        }
        for (int k = 0; k < t.params.size(); k++) {
            Param p = t.params.get(k);
            if (p.literal != null) {
                if (k >= args.size() || !args.get(k).trim().equals(p.literal)) {
                    return null;
                }
            }
        }
        return args;
    }

    private static boolean inTemplate(List<Template> templates, int source, int pos) {
        for (Template t : templates) {
            if (t.source == source && pos >= t.start && pos < t.end) {
                return true;
            }
        }
        return false;
    }

    private static String instantiate(Template t, String instanceName, List<String> args, HTemplateEval eval) {
        Map<String, String> subst = new LinkedHashMap<>();
        Map<String, Object> env = new HashMap<>();
        List<String> keptParams = new ArrayList<>();
        for (int k = 0; k < t.params.size(); k++) {
            Param p = t.params.get(k);
            if (p.literal != null) {
                continue;
            }
            if (p.isPack) {
                List<Object> packValues = new ArrayList<>();
                List<String> packArgs = new ArrayList<>();
                for (int j = k; j < args.size(); j++) {
                    String arg = args.get(j).trim();
                    packArgs.add(arg);
                    packValues.add(arg.startsWith("\"") && arg.endsWith("\"") && arg.length() >= 2 ? arg.substring(1, arg.length() - 1) : arg);
                }
                env.put(p.name, packValues);
                if (p.isStatic) {
                    for (String arg : packArgs) {
                        if (p.bound != null && !p.isValue) {
                            String bound = p.bound.replaceAll("<.*", "").trim();
                            String conceptFailure = eval.conceptViolation(arg, bound);
                            if (conceptFailure != null) {
                                throw new IllegalStateException("HL-E-TPL-CONCEPT: " + t.name + "<" + arg + ">: " + arg
                                        + " does not satisfy @concept " + bound + ": missing " + conceptFailure);
                            }
                            if (!eval.concepts.containsKey(bound)) {
                                Boolean ok = eval.isSubtype(arg, bound);
                                if (Boolean.FALSE.equals(ok)) {
                                    throw new IllegalStateException("HL-E-TEMPLATE-BOUND: " + t.name + "<" + arg + ">: " + arg + " is not a " + p.bound.trim());
                                }
                            }
                        }
                    }
                } else {
                    keptParams.addAll(packArgs);
                }
                break;
            }
            if (p.isStatic) {
                String arg = args.get(k).trim();
                if (p.bound != null && !p.isValue) {
                    String bound = p.bound.replaceAll("<.*", "").trim();
                    String conceptFailure = eval.conceptViolation(arg, bound);
                    if (conceptFailure != null) {
                        throw new IllegalStateException("HL-E-TPL-CONCEPT: " + t.name + "<" + arg + ">: " + arg
                                + " does not satisfy @concept " + bound + ": missing " + conceptFailure);
                    }
                    if (!eval.concepts.containsKey(bound)) {
                        // `\E : Entity`: the argument must be an Entity (checked when the argument is a class of the project)
                        Boolean ok = eval.isSubtype(arg, bound);
                        if (Boolean.FALSE.equals(ok)) {
                            throw new IllegalStateException("HL-E-TEMPLATE-BOUND: " + t.name + "<" + arg + ">: " + arg + " is not a " + p.bound.trim());
                        }
                    }
                }
                env.put(p.name, arg.startsWith("\"") && arg.endsWith("\"") && arg.length() >= 2 ? arg.substring(1, arg.length() - 1) : arg);
                boolean quote = p.isValue && "String".equals(p.valueType) && !arg.startsWith("\"");
                subst.put(p.name, quote ? "\"" + arg + "\"" : arg);
            } else {
                keptParams.add(p.text);
            }
        }
        String header = t.header;
        String body = t.body;
        try {
            header = eval.render(header, env);
            body = eval.render(body, env);
        } catch (HTemplateEval.Failure f) {
            throw new IllegalStateException("template " + t.name + " for " + instanceName + ": " + f.getMessage());
        }
        // `T[N]` with T = Long is an array of primitives (the point of an all-static template: nothing is boxed)
        for (Map.Entry<String, String> e : subst.entrySet()) {
            String prim = PRIMITIVES.get(e.getValue());
            if (prim != null) {
                body = body.replaceAll("(?<![\\w$.])" + Pattern.quote(e.getKey()) + "(\\s*\\[)", prim + "$1");
                header = header.replaceAll("(?<![\\w$.])" + Pattern.quote(e.getKey()) + "(\\s*\\[)", prim + "$1");
            }
        }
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
    static String replaceWords(String text, Map<String, String> subst) {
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
                // `@template` in front of the class makes every parameter static (no erased generics left)
                boolean specialized = false;
                Matcher marker = Pattern.compile("@template\\s+(?:type\\s+)?$").matcher(m.substring(0, mt.start()));
                if (marker.find()) {
                    for (Param p : params) {
                        p.isStatic = true;
                    }
                } else {
                    Matcher spec = Pattern.compile("@specialize\\s+(?:type\\s+)?$").matcher(m.substring(0, mt.start()));
                    if (spec.find()) {
                        specialized = true;
                        for (Param p : params) {
                            String raw = p.text == null ? "" : p.text.trim();
                            if (!raw.startsWith("\\") && !raw.startsWith("@static") && !raw.contains("=")
                                    && !raw.contains(":") && !raw.contains(" ") && !p.isValue && !p.isPack) {
                                p.literal = raw;
                                p.isStatic = true;
                            }
                        }
                    }
                }
                boolean anyStatic = specialized || params.stream().anyMatch(p -> p.isStatic);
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
                t.specialized = specialized;
                t.params = params;
                t.header = text.substring(close + 1, brace);
                t.body = text.substring(brace + 1, end);
                t.start = mt.start();
                t.end = end + 1;
                // a `@template` / `@specialize` marker directly in front belongs to the extent
                if (specialized) {
                    Matcher ann = Pattern.compile("@specialize\\s+(?:type\\s+)?$").matcher(m.substring(0, t.start));
                    if (ann.find()) {
                        t.start = ann.start();
                    }
                } else {
                    Matcher ann = Pattern.compile("@template\\s+(?:type\\s+)?$").matcher(m.substring(0, t.start));
                    if (ann.find()) {
                        t.start = ann.start();
                    }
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
        if (s.endsWith("...")) {
            p.isPack = true;
            s = s.substring(0, s.length() - 3).trim();
        }
        int eqAt = topLevelEquals(s);
        if (eqAt >= 0) {
            p.defaultExpr = s.substring(eqAt + 1).trim();
            s = s.substring(0, eqAt).trim();
        }
        boolean marked = false;
        if (s.startsWith("\\")) {
            marked = true;
            s = s.substring(1).trim();
        } else if (s.startsWith("@static")) {
            marked = true;
            s = s.substring("@static".length()).trim();
        }
        Matcher valueParam = Pattern.compile("^([A-Za-z_$][\\w$.]*(?:\\[\\])*)\\s+([A-Za-z_$][\\w$]*)$").matcher(s);
        if (!s.contains("extends") && !s.contains(":") && valueParam.matches()) {
            // `int N`: a typed name is a static value
            p.isStatic = true;
            p.isValue = true;
            p.valueType = valueParam.group(1);
            p.name = valueParam.group(2);
        } else if (marked) {
            p.isStatic = true;
            Matcher bound = Pattern.compile("^([A-Za-z_$][\\w$]*)\\s*(?:extends|:)\\s*(.+)$").matcher(s);
            if (bound.matches()) {
                p.name = bound.group(1);
                p.bound = bound.group(2).trim();
            } else {
                p.name = s.trim();
            }
        } else {
            p.name = s.replaceAll("\\s+extends\\s+.*$", "").trim();
        }
        return p;
    }

    private static int topLevelEquals(String s) {
        int depth = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '(' || c == '<' || c == '[') {
                depth++;
            } else if (c == ')' || c == '>' || c == ']') {
                depth--;
            } else if (c == '=' && depth == 0 && (i + 1 >= s.length() || s.charAt(i + 1) != '=')) {
                return i;
            }
        }
        return -1;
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
