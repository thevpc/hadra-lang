package net.hl.compiler.parser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Syntax forms (HL-SYNTAX-PACKS-DESIGN.md §2, layer L2): {@code def syntax query { from \x:id in \src [where \cond] select \out } => { … };}
 * declares a form by a pattern over tokens and the source it expands to. This is what a LINQ-like clause syntax is made of.
 *
 * <ul>
 * <li>the pattern: a word or symbol is a literal; {@code \name} captures an expression, {@code \name:id} one identifier; {@code [ … ]} is optional.
 * The first element must be a literal (the form's trigger). An expression capture runs up to the next literal the pattern may continue with, or
 * to the end of the expression (a {@code ; , ) ] }} at its own depth).</li>
 * <li>the expansion: {@code { text }} (or text up to the {@code ;}), where {@code \name} is the captured source and
 * {@code \?name{ text }} is kept only when the optional part that captures {@code name} was present.</li>
 * <li>the forms of a project are its {@code def syntax} declarations, plus those of the packs it names with {@code def syntax "name";}
 * (the resource {@code META-INF/hl/syntax/name.hl} of a jar on the class path) or {@code def syntax path "dir";} (a folder of {@code .hl} files).</li>
 * </ul>
 * It runs on the raw texts before anything else reads them, and keeps their line counts, so error positions below an expansion do not move.
 */
public final class HSyntaxForms {
    private HSyntaxForms() {
    }

    private static final int DEFAULT_MAX_DEPTH = 12;
    private static final int DEFAULT_MAX_APPLICATIONS = 10000;
    private static final int DEFAULT_MAX_SIZE = 4_000_000;
    private static final ThreadLocal<int[]> APPLICATIONS = ThreadLocal.withInitial(() -> new int[]{0});

    private static int limit(String property, int defaultValue) {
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

    /** the hooks enabled by the `def syntax` activations of the project being expanded */
    private static final ThreadLocal<List<HSyntaxHook>> HOOKS = new ThreadLocal<>();
    private static final ThreadLocal<Integer> HYGIENE = ThreadLocal.withInitial(() -> 0);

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

    /** one element of a pattern */
    private static final class El {
        String literal;// non-null: a literal token
        String capture;// non-null: a capture name
        boolean ident;// the capture is a single identifier
        List<El> optional;// non-null: an optional group, or a group that repeats when {@code repeat}
        boolean repeat;// `{ … }*`: zero or more times
    }

    private static final class Form {
        String name;
        List<El> pattern;
        String expansion;
    }

    public static List<String> expand(List<String> texts) {
        List<Form> forms = new ArrayList<>();
        List<String> work = new ArrayList<>();
        boolean any = false;
        for (String t : texts) {
            if (t != null && (t.contains("def syntax"))) {
                any = true;
            }
        }
        any |= !HDialectV1.implicitSyntax().isEmpty();
        if (!any) {
            return texts;
        }
        HOOKS.set(new ArrayList<>());
        APPLICATIONS.set(new int[]{0});
        Set<String> loaded = new HashSet<>();
        for (String pack : HDialectV1.implicitSyntax()) {// the syntax packs of the `@auto` dependencies
            if (loaded.add("pack:" + pack)) {
                collect(loadPack(false, pack), forms, loaded);
            }
        }
        for (String t : texts) {
            work.add(t == null ? null : collect(t, forms, loaded));
        }
        if (forms.isEmpty() && HOOKS.get().isEmpty()) {
            return work;
        }
        List<String> out = new ArrayList<>();
        try {
            for (String t : work) {
                out.add(t == null ? null : apply(t, forms, 0));
            }
        } finally {
            HOOKS.remove();
            APPLICATIONS.remove();
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------------------ declarations

    private static final Pattern USE = Pattern.compile("\\bdef\\s+syntax\\s+(path\\s+)?(?:\"([^\"]*)\"|([A-Za-z_][\\w.\\-]*))\\s*;");

    /** reads (and blanks) the `def syntax` declarations and activations of a text */
    private static String collect(String text, List<Form> forms, Set<String> loaded) {
        StringBuilder sb = new StringBuilder(text);
        Matcher u = USE.matcher(text);
        List<int[]> uses = new ArrayList<>();
        List<String> packs = new ArrayList<>();
        while (u.find()) {
            uses.add(new int[]{u.start(), u.end()});
            String packName = u.group(2) != null ? u.group(2) : u.group(3);
            String key = (u.group(1) != null ? "path:" : "pack:") + packName;
            if (loaded.add(key)) {
                packs.add(loadPack(u.group(1) != null, packName));
            }
        }
        for (String pack : packs) {
            collect(pack, forms, loaded);
        }
        for (int k = uses.size() - 1; k >= 0; k--) {
            sb.replace(uses.get(k)[0], uses.get(k)[1], blank(text.substring(uses.get(k)[0], uses.get(k)[1])));
        }
        text = sb.toString();
        List<Tok> toks = lex(text);
        List<int[]> spans = new ArrayList<>();
        for (int i = 0; i + 3 < toks.size(); i++) {
            if (!(toks.get(i).text.equals("def") && toks.get(i + 1).text.equals("syntax") && toks.get(i + 2).word && toks.get(i + 3).text.equals("{"))) {
                continue;
            }
            int close = matching(toks, i + 3, "{", "}");
            if (close < 0 || close + 2 >= toks.size() || !toks.get(close + 1).text.equals("=") || !toks.get(close + 2).text.equals(">")) {
                throw new IllegalStateException("HL-E-SYNTAX: `def syntax " + toks.get(i + 2).text + " { pattern } => { expansion }` is the form of a syntax declaration");
            }
            Form f = new Form();
            f.name = toks.get(i + 2).text;
            f.pattern = parsePattern(toks, i + 4, close, f.name);
            int from = close + 3;
            int end;
            if (from < toks.size() && toks.get(from).text.equals("{")) {
                int e = matching(toks, from, "{", "}");
                if (e < 0) {
                    throw new IllegalStateException("HL-E-SYNTAX: the expansion of `" + f.name + "` is not closed");
                }
                f.expansion = text.substring(toks.get(from).end, toks.get(e).start);
                end = e;
                if (end + 1 < toks.size() && toks.get(end + 1).text.equals(";")) {
                    end++;
                }
            } else {
                int e = from;
                while (e < toks.size() && !toks.get(e).text.equals(";")) {
                    e++;
                }
                f.expansion = text.substring(toks.get(from).start, toks.get(Math.max(from, e - 1)).end);
                end = Math.min(e, toks.size() - 1);
            }
            if (f.pattern.isEmpty() || f.pattern.get(0).literal == null) {
                throw new IllegalStateException("HL-E-SYNTAX: the pattern of `" + f.name + "` must start with a literal word, the one that triggers it");
            }
            forms.add(f);
            spans.add(new int[]{toks.get(i).start, toks.get(end).end});
            i = end;
        }
        StringBuilder out = new StringBuilder(text);
        for (int k = spans.size() - 1; k >= 0; k--) {
            out.replace(spans.get(k)[0], spans.get(k)[1], blank(text.substring(spans.get(k)[0], spans.get(k)[1])));
        }
        return out.toString();
    }

    private static final java.util.Map<String, ClassLoader> PACK_LOADERS = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * The loader a pack is read through: the compiler's class path, unless the pack is named by a coordinate (`g:a#v`) that the class path does not
     * carry: then the module system (Nuts) fetches the jar and a loader over it, parented by the class path, is used.
     */
    private static ClassLoader packLoader(String name, String resource) {
        ClassLoader base = Thread.currentThread().getContextClassLoader() == null ? HSyntaxForms.class.getClassLoader() : Thread.currentThread().getContextClassLoader();
        String extra = System.getProperty("hl.syntax.jars");
        if (extra != null && !extra.isEmpty()) {
            // `-Dhl.syntax.jars=a.jar:b.jar`: pack jars that are neither on the class path nor in a repository
            final ClassLoader parent = base;
            base = PACK_LOADERS.computeIfAbsent("jars:" + extra, k -> {
                List<java.net.URL> urls = new ArrayList<>();
                for (String f : extra.split(java.io.File.pathSeparator)) {
                    try {
                        urls.add(new java.io.File(f).toURI().toURL());
                    } catch (java.net.MalformedURLException e) {
                        throw new IllegalStateException("HL-E-SYNTAX-PACK: bad jar " + f);
                    }
                }
                return new java.net.URLClassLoader(urls.toArray(new java.net.URL[0]), parent);
            });
        }
        if (!name.contains(":") || base.getResource("META-INF/hl/syntax/" + resource + ".hl") != null || name.startsWith("net.thevpc.hadralang:")
                || "true".equals(System.getProperty("hl.skipDeps"))) {
            return base;
        }
        final ClassLoader fetchParent = base;
        return PACK_LOADERS.computeIfAbsent(name, n -> {
            try {
                net.thevpc.nuts.artifact.NDefinition def = net.thevpc.nuts.command.NFetch.of().id(n)
                        .dependencyFilter(net.thevpc.nuts.artifact.NDependencyFilter.ofRunnable()).getResultDefinition();
                if (def != null && def.content().isPresent()) {
                    return new java.net.URLClassLoader(new java.net.URL[]{def.content().get().toPath().get().toUri().toURL()}, fetchParent);
                }
            } catch (Throwable ignore) {
                // the module system cannot (or need not) fetch it: the class path is all there is
            }
            return fetchParent;
        });
    }

    private static String loadPack(boolean isPath, String name) {
        String wantedVersion = null;
        if (!isPath && name.contains("#")) {
            wantedVersion = name.substring(name.indexOf('#') + 1);
        }
        if (!isPath) {
            // a Java hook of a jar (layer L3) is enabled by the pack name (or the coordinate's artifact)
            String artifact = name.contains(":") ? name.substring(name.lastIndexOf(':') + 1) : name;
            if (artifact.contains("#")) {
                artifact = artifact.substring(0, artifact.indexOf('#'));
            }
            String artifactResource = artifact;
            ClassLoader hl = packLoader(name, artifactResource);
            for (HSyntaxHook hook : loadHooks(hl, name)) {
                if (hook.pack().equals(name) || hook.pack().equals(artifact)) {
                    HOOKS.get().add(hook);
                }
            }
        }
        String text = loadPackText(isPath, name);
        if (wantedVersion != null) {
            java.util.regex.Matcher m = Pattern.compile("//\\s*@version\\s+(\\S+)").matcher(text);
            if (m.find() && !m.group(1).equals(wantedVersion)) {
                throw new IllegalStateException("HL-E-SYNTAX-PACK: `" + name + "` asks for version " + wantedVersion + " but the pack on the class path is " + m.group(1));
            }
        }
        return text;
    }

    /** the hooks of a class path, through Nuts' service loader (the JDK's when there is no workspace to ask) */
    private static List<HSyntaxHook> loadHooks(ClassLoader loader, String criteria) {
        try {
            return net.thevpc.nuts.ext.NServiceLoader.of(HSyntaxHook.class, Object.class, loader).loadAll(criteria);
        } catch (RuntimeException | LinkageError noWorkspace) {
            if (System.getProperty("hl.trace") != null) {
                System.err.println("NServiceLoader unavailable (" + noWorkspace + "), using the JDK's");
            }
            List<HSyntaxHook> out = new ArrayList<>();
            for (HSyntaxHook hook : java.util.ServiceLoader.load(HSyntaxHook.class, loader)) {
                out.add(hook);
            }
            return out;
        }
    }

    private static String loadPackText(boolean isPath, String name) {
        try {
            if (isPath) {
                Path dir = Paths.get(name);
                if (!Files.isDirectory(dir)) {
                    throw new IllegalStateException("HL-E-SYNTAX-PACK: `def syntax path \"" + name + "\";` is not a folder");
                }
                StringBuilder sb = new StringBuilder();
                List<Path> files = new ArrayList<>();
                try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.hl")) {
                    for (Path p : ds) {
                        files.add(p);
                    }
                }
                files.sort(null);
                for (Path p : files) {
                    sb.append(new String(Files.readAllBytes(p), StandardCharsets.UTF_8)).append('\n');
                }
                return sb.toString();
            }
            // a coordinate (`g:a#v`) names the pack by its artifact: the jar carries META-INF/hl/syntax/<a>.hl
            String resource = name;
            if (name.contains(":")) {
                resource = name.substring(name.lastIndexOf(':') + 1);
            }
            if (resource.contains("#")) {
                resource = resource.substring(0, resource.indexOf('#'));
            }
            ClassLoader cl = packLoader(name, resource);
            try (InputStream in = cl.getResourceAsStream("META-INF/hl/syntax/" + resource + ".hl")) {
                if (in == null && name.startsWith("net.thevpc.hadralang:")) {
                    return "";// a first-party pack the compiler implements itself (`hl-contracts`)
                }
                if (in == null && !HOOKS.get().isEmpty() && HOOKS.get().stream().anyMatch(h -> h.pack().equals(name) || name.contains(h.pack()))) {
                    return "";// a pack made of a Java hook only
                }
                if (in == null) {
                    throw new IllegalStateException("HL-E-SYNTAX-PACK: no syntax pack `" + name + "` (looked for META-INF/hl/syntax/" + name + ".hl on the class path)");
                }
                return new String(readAll(in), StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            throw new IllegalStateException("HL-E-SYNTAX-PACK: " + name + ": " + e.getMessage());
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) {
            b.write(buf, 0, n);
        }
        return b.toByteArray();
    }

    private static List<El> parsePattern(List<Tok> toks, int from, int to, String form) {
        List<El> out = new ArrayList<>();
        int i = from;
        while (i < to) {
            Tok t = toks.get(i);
            El e = new El();
            if (t.text.equals("\\") && i + 1 < to && toks.get(i + 1).word) {
                e.capture = toks.get(i + 1).text;
                i += 2;
                if (i + 1 < to && toks.get(i).text.equals(":") && toks.get(i + 1).text.equals("id")) {
                    e.ident = true;
                    i += 2;
                }
            } else if (t.text.equals("{") && matching(toks, i, "{", "}") > 0 && matching(toks, i, "{", "}") + 1 < to
                    && toks.get(matching(toks, i, "{", "}") + 1).text.equals("*")) {
                int c = matching(toks, i, "{", "}");
                e.optional = parsePattern(toks, i + 1, c, form);
                e.repeat = true;
                i = c + 2;
            } else if (t.text.equals("[")) {
                int c = matching(toks, i, "[", "]");
                if (c < 0 || c > to) {
                    throw new IllegalStateException("HL-E-SYNTAX: an optional part of `" + form + "` is not closed");
                }
                e.optional = parsePattern(toks, i + 1, c, form);
                i = c + 1;
            } else {
                e.literal = t.text;
                i++;
            }
            out.add(e);
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------------------ expansion

    private static String apply(String text, List<Form> forms, int depth) {
        return apply(text, forms, depth, null);
    }

    /**
     * {@code r2o}, when not null (the top level of a text), receives for every character of the result the offset in {@code text} it comes from:
     * its own offset when copied, the start of the form when it belongs to an expansion.
     */
    private static String apply(String text, List<Form> forms, int depth, List<Integer> r2o) {
        int maxDepth = limit("hl.syntax.maxDepth", DEFAULT_MAX_DEPTH);
        if (depth > maxDepth) {
            throw new IllegalStateException("HL-E-SYNTAX-LIMIT: syntax forms expand into each other deeper than " + maxDepth
                    + " (raise hl.syntax.maxDepth)");
        }
        int maxSize = limit("hl.syntax.maxSize", DEFAULT_MAX_SIZE);
        List<Tok> toks = lex(text);
        StringBuilder out = new StringBuilder();
        int copied = 0;
        for (int i = 0; i < toks.size(); i++) {
            HSyntaxHook.Result hooked = null;
            for (HSyntaxHook hook : HOOKS.get()) {
                if (toks.get(i).text.equals(hook.trigger())) {
                    hooked = hook.expand(text, toks.get(i).start);
                    if (hooked != null) {
                        break;
                    }
                }
            }
            if (hooked != null) {
                int endTok = i;
                while (endTok < toks.size() && toks.get(endTok).start < hooked.end) {
                    endTok++;
                }
                mapCopied(r2o, copied, toks.get(i).start);
                out.append(text, copied, toks.get(i).start).append(hooked.replacement);
                mapAll(r2o, hooked.replacement.length(), toks.get(i).start);
                int lost = count(text.substring(toks.get(i).start, Math.max(toks.get(i).start, hooked.end)), '\n') - count(hooked.replacement, '\n');
                for (int k = 0; k < lost; k++) {
                    out.append('\n');
                    mapAll(r2o, 1, toks.get(i).start);
                }
                copied = Math.max(hooked.end, toks.get(i).end);
                i = endTok - 1;
                continue;
            }
            for (Form f : forms) {
                if (!toks.get(i).text.equals(f.pattern.get(0).literal)) {
                    continue;
                }
                java.util.Map<String, String> caps = new java.util.LinkedHashMap<>();
                int end = match(f.pattern, 0, toks, i, text, caps, forms);
                if (end < 0) {
                    continue;
                }
                int[] apps = APPLICATIONS.get();
                int maxApps = limit("hl.syntax.maxApplications", DEFAULT_MAX_APPLICATIONS);
                if (++apps[0] > maxApps) {
                    throw new IllegalStateException("HL-E-SYNTAX-LIMIT: syntax forms applied more than " + maxApps
                            + " times in one compilation (raise hl.syntax.maxApplications)");
                }
                String expansion = render(f.expansion, caps, f.name);
                String expanded = apply(expansion, forms, depth + 1);
                if (out.length() + expanded.length() > maxSize) {
                    throw new IllegalStateException("HL-E-SYNTAX-LIMIT: expanded source is larger than " + maxSize
                            + " characters (raise hl.syntax.maxSize)");
                }
                mapCopied(r2o, copied, toks.get(i).start);
                out.append(text, copied, toks.get(i).start);
                out.append(expanded);
                mapAll(r2o, expanded.length(), toks.get(i).start);
                // the lines the form spanned stay, as blank lines after it
                String spanned = text.substring(toks.get(i).start, toks.get(end - 1).end);
                int lost = count(spanned, '\n') - count(expanded, '\n');
                for (int k = 0; k < lost; k++) {
                    out.append('\n');
                    mapAll(r2o, 1, toks.get(i).start);
                }
                copied = toks.get(end - 1).end;
                i = end - 1;
                break;
            }
        }
        mapCopied(r2o, copied, text.length());
        out.append(text.substring(copied));
        if (r2o != null) {
            r2o.add(text.length());
        }
        return out.toString();
    }

    private static void mapCopied(List<Integer> r2o, int from, int to) {
        if (r2o != null) {
            for (int k = from; k < to; k++) {
                r2o.add(k);
            }
        }
    }

    private static void mapAll(List<Integer> r2o, int count, int original) {
        if (r2o != null) {
            for (int k = 0; k < count; k++) {
                r2o.add(original);
            }
        }
    }

    /** the same expansion, with the offset maps between the raw texts and the expanded ones (what the language server needs to point at the user's text) */
    public static List<HDialectV1.MappedText> expandMapped(List<String> texts) {
        List<String> expanded = expand(texts);
        List<HDialectV1.MappedText> out = new ArrayList<>();
        if (expanded == texts) {
            for (String t : texts) {
                out.add(HDialectV1.MappedText.identity(t));
            }
            return out;
        }
        // the maps are rebuilt by running the top-level pass once more over each blanked text with a map listener
        List<Form> forms = new ArrayList<>();
        Set<String> loaded = new HashSet<>();
        HOOKS.set(new ArrayList<>());
        APPLICATIONS.set(new int[]{0});
        try {
            List<String> work = new ArrayList<>();
            for (String t : texts) {
                work.add(t == null ? null : collect(t, forms, loaded));
            }
            for (int k = 0; k < work.size(); k++) {
                String w = work.get(k);
                if (w == null) {
                    out.add(HDialectV1.MappedText.identity(null));
                    continue;
                }
                List<Integer> r2o = new ArrayList<>();
                String result = apply(w, forms, 0, r2o);
                int[] r = new int[r2o.size()];
                for (int q = 0; q < r.length; q++) {
                    r[q] = r2o.get(q);
                }
                int[] o = new int[w.length() + 1];
                java.util.Arrays.fill(o, -1);
                for (int q = r.length - 1; q >= 0; q--) {
                    o[Math.min(r[q], w.length())] = q;// the first output offset a source offset gave
                }
                int last = 0;
                for (int q = 0; q < o.length; q++) {
                    if (o[q] < 0) {
                        o[q] = last;// inside a form: the start of its expansion
                    }
                    last = o[q];
                }
                out.add(new HDialectV1.MappedText(result, r, o));
            }
        } finally {
            HOOKS.remove();
            APPLICATIONS.remove();
        }
        return out;
    }

    private static int count(String s, char c) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            n += s.charAt(i) == c ? 1 : 0;
        }
        return n;
    }

    /** matches {@code pattern[index..]} at {@code pos}; the position after the match, or -1 */
    private static final ThreadLocal<List<java.util.Map<String, String>>> REPS = new ThreadLocal<>();

    private static int match(List<El> pattern, int index, List<Tok> toks, int pos, String text, java.util.Map<String, String> caps, List<Form> forms) {
        REPS.set(new ArrayList<>());
        return matchFrom(pattern, index, toks, pos, text, caps, new ArrayList<>());
    }

    /** {@code outerFollow}: the literals that may come after this pattern (when it is an optional group) */
    private static int matchFrom(List<El> pattern, int index, List<Tok> toks, int pos, String text, java.util.Map<String, String> caps, List<String> outerFollow) {
        int p = pos;
        for (int k = index; k < pattern.size(); k++) {
            El e = pattern.get(k);
            if (e.literal != null) {
                if (p >= toks.size() || !toks.get(p).text.equals(e.literal)) {
                    return -1;
                }
                p++;
            } else if (e.capture != null) {
                if (e.ident) {
                    if (p >= toks.size() || !toks.get(p).word) {
                        return -1;
                    }
                    caps.put(e.capture, toks.get(p).text);
                    p++;
                } else {
                    Set<String> stop = new HashSet<>(followers(pattern, k + 1));
                    if (followersOpen(pattern, k + 1)) {
                        stop.addAll(outerFollow);
                    }
                    int q = p;
                    int depth = 0;
                    while (q < toks.size()) {
                        String x = toks.get(q).text;
                        if (x.equals("(") || x.equals("[") || x.equals("{")) {
                            depth++;
                        } else if (x.equals(")") || x.equals("]") || x.equals("}")) {
                            if (depth == 0) {
                                break;
                            }
                            depth--;
                        } else if (depth == 0 && (x.equals(";") || x.equals(",") || stop.contains(x) && toks.get(q).word)) {
                            break;
                        }
                        q++;
                    }
                    if (q == p) {
                        return -1;
                    }
                    caps.put(e.capture, text.substring(toks.get(p).start, toks.get(q - 1).end));
                    p = q;
                }
            } else {
                // an optional part: taken when its first literal is next, and the whole group matches
                if (e.optional.isEmpty() || e.optional.get(0).literal == null || p >= toks.size() || !toks.get(p).text.equals(e.optional.get(0).literal)) {
                    continue;
                }
                List<String> follow = new ArrayList<>(followers(pattern, k + 1));
                if (followersOpen(pattern, k + 1)) {
                    follow.addAll(outerFollow);
                }
                if (e.repeat) {
                    // the group again and again (`{where \cond}*`); each pass keeps its own captures for `\*{ … }`
                    List<String> again = new ArrayList<>(follow);
                    again.add(e.optional.get(0).literal);
                    while (p < toks.size() && toks.get(p).text.equals(e.optional.get(0).literal)) {
                        java.util.Map<String, String> pass = new java.util.LinkedHashMap<>();
                        int q = matchFrom(e.optional, 0, toks, p, text, pass, again);
                        if (q < 0 || q == p) {
                            break;
                        }
                        REPS.get().add(pass);
                        p = q;
                    }
                    continue;
                }
                java.util.Map<String, String> inner = new java.util.LinkedHashMap<>();
                int q = matchFrom(e.optional, 0, toks, p, text, inner, follow);
                if (q >= 0) {
                    caps.putAll(inner);
                    p = q;
                }
            }
        }
        return p;
    }

    /** the literals that can come right after position {@code k} of a pattern (an optional group lets the next elements through too) */
    private static List<String> followers(List<El> pattern, int k) {
        List<String> out = new ArrayList<>();
        for (int i = k; i < pattern.size(); i++) {
            El e = pattern.get(i);
            if (e.literal != null) {
                out.add(e.literal);
                return out;
            }
            if (e.optional != null && !e.optional.isEmpty() && e.optional.get(0).literal != null) {
                out.add(e.optional.get(0).literal);
                continue;
            }
            return out;
        }
        return out;
    }

    /** true when what follows {@code k} can be empty, so the enclosing pattern's continuation matters too */
    private static boolean followersOpen(List<El> pattern, int k) {
        for (int i = k; i < pattern.size(); i++) {
            if (pattern.get(i).optional == null) {
                return false;
            }
        }
        return true;
    }

    private static String render(String expansion, java.util.Map<String, String> caps, String form) {
        int id = HYGIENE.get();
        HYGIENE.set(id + 1);
        return render0(expansion, caps, form, id);
    }

    /** `\$tmp` in an expansion is a name of the form's own: each expansion gets its own `tmp$hN`, so it cannot clash with the user's names */
    private static String render0(String expansion, java.util.Map<String, String> caps, String form, int hygiene) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < expansion.length()) {
            char c = expansion.charAt(i);
            if (c == '\\' && i + 1 < expansion.length()) {
                if (expansion.charAt(i + 1) == '*' && i + 2 < expansion.length() && expansion.charAt(i + 2) == '{') {
                    int close = matchingChar(expansion, i + 2);
                    if (close < 0) {
                        throw new IllegalStateException("HL-E-SYNTAX: `\\*{` is not closed in the expansion of `" + form + "`");
                    }
                    String body = expansion.substring(i + 3, close);
                    for (java.util.Map<String, String> pass : REPS.get()) {
                        java.util.Map<String, String> merged = new java.util.LinkedHashMap<>(caps);
                        merged.putAll(pass);
                        out.append(render0(body, merged, form, hygiene));
                    }
                    i = close + 1;
                    continue;
                }
                if (expansion.charAt(i + 1) == '?') {
                    int n = i + 2;
                    while (n < expansion.length() && Character.isJavaIdentifierPart(expansion.charAt(n))) {
                        n++;
                    }
                    String name = expansion.substring(i + 2, n);
                    if (n < expansion.length() && expansion.charAt(n) == '{') {
                        int close = matchingChar(expansion, n);
                        if (close < 0) {
                            throw new IllegalStateException("HL-E-SYNTAX: `\\?" + name + "{` is not closed in the expansion of `" + form + "`");
                        }
                        if (caps.containsKey(name)) {
                            out.append(render0(expansion.substring(n + 1, close), caps, form, hygiene));
                        }
                        i = close + 1;
                        continue;
                    }
                } else if (expansion.charAt(i + 1) == '$' && i + 2 < expansion.length() && Character.isJavaIdentifierStart(expansion.charAt(i + 2))) {
                    int n = i + 2;
                    while (n < expansion.length() && Character.isJavaIdentifierPart(expansion.charAt(n))) {
                        n++;
                    }
                    out.append(expansion, i + 2, n).append("$h").append(hygiene);
                    i = n;
                    continue;
                } else if (Character.isJavaIdentifierStart(expansion.charAt(i + 1))) {
                    int n = i + 1;
                    while (n < expansion.length() && Character.isJavaIdentifierPart(expansion.charAt(n))) {
                        n++;
                    }
                    String name = expansion.substring(i + 1, n);
                    if (caps.containsKey(name)) {
                        out.append(caps.get(name));
                        i = n;
                        continue;
                    }
                }
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    private static int matchingChar(String s, int open) {
        int depth = 0;
        for (int i = open; i < s.length(); i++) {
            if (s.charAt(i) == '{') {
                depth++;
            } else if (s.charAt(i) == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    // ------------------------------------------------------------------------------------------------------------ lexing

    private static String blank(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            sb.append(c == '\n' ? '\n' : ' ');
        }
        return sb.toString();
    }

    private static int matching(List<Tok> toks, int open, String o, String c) {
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
                    j += text.charAt(j) == '\\' ? 2 : 1;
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
