package net.hl.compiler.module;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The `def module` header of a source file (doc/spec/HL-GRAMMAR.md §2.3, HL-MODULES-DESIGN.md §3): identity, dependencies, modules, props,
 * versions, repositories, info and a raw `maven` fragment. It is read by the kernel before anything else, from the text, so it has its own
 * small lexer (strings, `=`, `?=`, `!`, braces, words) and does not depend on any dialect declaration.
 */
public final class HModuleBlock {
    /** A module-header syntax/semantic error with its source token range. */
    public static final class ParseException extends IllegalArgumentException {
        public final int start;
        public final int end;

        ParseException(String message, int start, int end) {
            super(message);
            this.start = Math.max(0, start);
            this.end = Math.max(this.start, end);
        }
    }

    /** `group:artifact[:classifier]#version[?packaging=pom]` */
    public static final class Coordinate {
        public final String group;
        public final String artifact;
        public final String classifier;
        public final String version;
        public final String packaging;

        Coordinate(String group, String artifact, String classifier, String version, String packaging) {
            this.group = group;
            this.artifact = artifact;
            this.classifier = classifier;
            this.version = version;
            this.packaging = packaging;
        }

        public static Coordinate parse(String s) {
            String rest = s;
            String packaging = null;
            int q = rest.indexOf('?');
            if (q >= 0) {
                for (String kv : rest.substring(q + 1).split("&")) {
                    if (kv.startsWith("packaging=")) {
                        packaging = kv.substring("packaging=".length());
                    } else {
                        throw new IllegalArgumentException("unsupported coordinate property in '" + s + "': " + kv + " (use `without` for exclusions)");
                    }
                }
                rest = rest.substring(0, q);
            }
            String version = null;
            int h = rest.indexOf('#');
            if (h >= 0) {
                version = rest.substring(h + 1);
                rest = rest.substring(0, h);
            }
            String[] p = rest.split(":");
            if (p.length < 2 || p.length > 3) {
                throw new IllegalArgumentException("invalid coordinate '" + s + "': expected group:artifact[:classifier]#version");
            }
            if (packaging != null && !packaging.equals("jar") && !packaging.equals("pom")) {
                throw new IllegalArgumentException("unsupported packaging '" + packaging + "' in '" + s + "'");
            }
            return new Coordinate(p[0], p[1], p.length == 3 ? p[2] : null, version, packaging);
        }

        public String ga() {
            return group + ":" + artifact;
        }

        @Override
        public String toString() {
            return group + ":" + artifact + (classifier == null ? "" : ":" + classifier) + (version == null ? "" : "#" + version)
                    + (packaging == null ? "" : "?packaging=" + packaging);
        }
    }

    public static final class Dep {
        public Coordinate coordinate;
        /** compile (none), provided, runtime, test */
        public String scope = "compile";
        public boolean optional;
        /** declared by `@auto def deps`: the dependency's default environment (`def import`, `def syntax`) applies too */
        public boolean auto;
        public final List<String> without = new ArrayList<>();
        /** source range of the coordinate token */
        public int start = -1;
        public int end = -1;
    }

    public static final class Version {
        public String key;
        /** null: a BOM import (the key carries the version) */
        public String value;
        public boolean defaultOnly;
        /** source range of the key/value entry */
        public int start = -1;
        public int end = -1;
        /** source range of the key string token */
        public int keyStart = -1;
        public int keyEnd = -1;
    }

    public static final class Repo {
        public String url;
        public boolean excluded;
        public final Map<String, String> annotations = new LinkedHashMap<>();
        /** source range of the repository entry */
        public int start = -1;
        public int end = -1;
        /** source range of the url string token */
        public int urlStart = -1;
        public int urlEnd = -1;
    }

    public static final class ModuleEntry {
        public final String name;
        public final int start;
        public final int end;
        public final int nameStart;
        public final int nameEnd;

        ModuleEntry(String name, int start, int end, int nameStart, int nameEnd) {
            this.name = name;
            this.start = start;
            this.end = end;
            this.nameStart = nameStart;
            this.nameEnd = nameEnd;
        }
    }

    public static final class PropEntry {
        public final String name;
        public final String value;
        public final boolean defaultOnly;
        public final int start;
        public final int end;
        /** source range of the property name token(s) */
        public final int nameEnd;

        PropEntry(String name, String value, boolean defaultOnly, int start, int end, int nameEnd) {
            this.name = name;
            this.value = value;
            this.defaultOnly = defaultOnly;
            this.start = start;
            this.end = end;
            this.nameEnd = nameEnd;
        }
    }

    public static final class InfoEntry {
        public final String key;
        public final String value;
        public final int start;
        public final int end;
        /** source range end of the key token */
        public final int keyEnd;

        InfoEntry(String key, String value, int start, int end, int keyEnd) {
            this.key = key;
            this.value = value;
            this.start = start;
            this.end = end;
            this.keyEnd = keyEnd;
        }
    }

    public static final class Section {
        public final String name;
        /** source range [start, end) covering the section name and its braces */
        public final int start;
        public final int end;

        Section(String name, int start, int end) {
            this.name = name;
            this.start = start;
            this.end = end;
        }
    }

    public Coordinate identity;
    /** the source range of the identity string token, when present */
    public int identityStart = -1;
    public int identityEnd = -1;
    /** top-level sections in source order, with their ranges */
    public final List<Section> sections = new ArrayList<>();
    public final List<Dep> deps = new ArrayList<>();
    public final List<String> modules = new ArrayList<>();
    public final List<ModuleEntry> moduleEntries = new ArrayList<>();
    public final Map<String, String> props = new LinkedHashMap<>();
    public final List<String> defaultProps = new ArrayList<>();
    public final List<PropEntry> propEntries = new ArrayList<>();
    public final List<Version> versions = new ArrayList<>();
    public final List<Repo> repositories = new ArrayList<>();
    public final Map<String, String> info = new LinkedHashMap<>();
    public final List<InfoEntry> infoEntries = new ArrayList<>();
    public String maven;
    public int mavenStart = -1;
    public int mavenEnd = -1;
    /** the offsets of the block in the source text: [start, end) */
    public int start = -1;
    /** `@auto def deps`: the dependencies also apply their default environment (SPEC §13.6) */
    public boolean autoDeps;
    public int end = -1;

    private static final class T {
        final String kind;// str, word, sym
        final String text;
        final int start;
        final int end;

        T(String kind, String text, int start, int end) {
            this.kind = kind;
            this.text = text;
            this.start = start;
            this.end = end;
        }
    }

    /** the module block that starts the text (after blanks, comments and `@` directives are NOT skipped: it must come first), or null */
    private static final java.util.List<String> SECTION_WORDS = java.util.Arrays.asList(
            "deps", "modules", "props", "versions", "repositories", "info", "maven");
    private static final java.util.List<String> DEP_SCOPES = java.util.Arrays.asList(
            "test", "provided", "runtime", "compile", "optional");

    /**
     * Completion candidates for a module descriptor at the given offset,
     * derived from the same lexer and brace/section structure HModuleBlock
     * uses to parse it.
     */
    public static java.util.List<String> completeWords(String text, int offset) {
        if (text == null || text.isEmpty()) {
            return java.util.Collections.emptyList();
        }
        int pos = Math.max(0, Math.min(offset, text.length()));
        int prefixStart = pos;
        while (prefixStart > 0 && Character.isJavaIdentifierPart(text.charAt(prefixStart - 1))) {
            prefixStart--;
        }
        String prefix = text.substring(prefixStart, pos);
        List<T> toks = lex(text);
        java.util.ArrayDeque<String> sections = new java.util.ArrayDeque<>();
        String pendingSection = null;
        String lastWord = null;
        int depth = 0;
        for (T t : toks) {
            if (t.end >= pos) {
                break;
            }
            if (t.kind.equals("sym")) {
                if (t.text.equals("{")) {
                    depth++;
                    if (depth == 2) {
                        sections.push(pendingSection == null ? "" : pendingSection);
                    }
                } else if (t.text.equals("}")) {
                    if (depth == 2) {
                        sections.poll();
                    }
                    depth = Math.max(0, depth - 1);
                }
            } else if (t.kind.equals("word")) {
                lastWord = t.text;
                if (depth == 1) {
                    pendingSection = t.text;
                }
            }
        }
        java.util.List<String> candidates = new java.util.ArrayList<>();
        if (depth == 1) {
            candidates.addAll(SECTION_WORDS);
        } else if (depth >= 2) {
            String section = sections.peek();
            if ("deps".equals(section)) {
                if ("for".equals(lastWord)) {
                    candidates.addAll(DEP_SCOPES);
                } else if (!"without".equals(lastWord)) {
                    candidates.add("for");
                    candidates.add("without");
                }
            }
        }
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String c : candidates) {
            if (c.startsWith(prefix) && !out.contains(c)) {
                out.add(c);
            }
        }
        return out;
    }

    /**
     * The header constructs at the start of a file: `def module [coordinate] { … }`, any number of `def deps …;` / `def deps { … }` (optionally
     * `@auto`), between them `def syntax …;` activations and the file directives, which are skipped. All of them are one block: the
     * dependencies of the several constructs are concatenated. Null when the file starts with none of them.
     */
    public static HModuleBlock parseHeader(String text) {
        List<T> toks = lex(text);
        if (toks.isEmpty()) {
            return null;
        }
        return new Reader(toks, text).readHeader();
    }

    private static final class Reader {
        final List<T> t;
        final String text;
        int i;
        T last;

        Reader(List<T> t, String text) {
            this.t = t;
            this.text = text;
        }

        T peek() {
            return i < t.size() ? t.get(i) : null;
        }

        T next() {
            if (i >= t.size()) {
                throw error("module block: unexpected end of file");
            }
            last = t.get(i++);
            return last;
        }

        ParseException error(String message) {
            return errorAt(peek() != null ? peek() : last, message);
        }

        ParseException errorAt(T token, String message) {
            int start = token == null ? 0 : token.start;
            int end = token == null ? Math.min(text.length(), start + 1) : token.end;
            return new ParseException(message, start, end);
        }

        Coordinate coordinate() {
            T token = peek();
            String value = string();
            try {
                return Coordinate.parse(value);
            } catch (IllegalArgumentException ex) {
                throw errorAt(token, ex.getMessage());
            }
        }

        boolean is(String s) {
            return peek() != null && peek().text.equals(s);
        }

        T expect(String s) {
            if (!is(s)) {
                throw error("module block: expected '" + s + "' but found " + (peek() == null ? "end of file" : "'" + peek().text + "'"));
            }
            return next();
        }

        String string() {
            if (peek() == null || !peek().kind.equals("str")) {
                throw error("module block: expected a string but found " + (peek() == null ? "end of file" : "'" + peek().text + "'"));
            }
            return unquote(next().text);
        }

        void sep() {
            if (is(";") || is(",")) {
                next();
            }
        }

        boolean at(int offset, String word) {
            return i + offset < t.size() && t.get(i + offset).text.equals(word);
        }

        /** the header constructs, see {@link HModuleBlock#parseHeader} */
        HModuleBlock readHeader() {
            HModuleBlock b = null;
            boolean moduleSeen = false;
            while (i < t.size()) {
                int mark = i;
                int annotationStart = -1;
                boolean auto = false;
                if (at(0, "@") && at(1, "auto")) {
                    annotationStart = t.get(i).start;
                    auto = true;
                    i += 2;
                }
                if (at(0, "def") && at(1, "module")) {
                    if (moduleSeen) {
                        throw errorAt(t.get(i), "module block: a second `def module` in the same file");
                    }
                    moduleSeen = true;
                    if (b == null) {
                        b = new HModuleBlock();
                        b.start = annotationStart >= 0 ? annotationStart : t.get(i).start;
                    }
                    readModule(b);
                    continue;
                }
                if (at(0, "def") && at(1, "deps")) {
                    if (b == null) {
                        b = new HModuleBlock();
                        b.start = annotationStart >= 0 ? annotationStart : t.get(i).start;
                    }
                    int sectionStart = t.get(i).start;
                    int depsBefore = b.deps.size();
                    next();
                    next();
                    if (is("{")) {
                        next();
                        deps(b);
                        expect("}");
                    } else {
                        oneDep(b);
                        if (is(";")) {
                            next();
                        }
                    }
                    if (auto) {
                        b.autoDeps = true;
                        for (int k = depsBefore; k < b.deps.size(); k++) {
                            b.deps.get(k).auto = true;
                        }
                    }
                    b.end = last.end;
                    b.sections.add(new Section("deps", sectionStart, b.end));
                    continue;
                }
                if (!auto && b != null && at(0, "def") && at(1, "syntax")) {
                    int j = i + 2;
                    while (j < t.size() && !t.get(j).text.equals(";") && !t.get(j).text.equals("{")) {
                        j++;
                    }
                    if (j < t.size() && t.get(j).text.equals(";")) {
                        i = j + 1;// an activation: skipped, not part of the block
                        continue;
                    }
                }
                if (!auto && b != null && at(0, "@") && (at(1, "dialect") || at(1, "locale") || at(1, "nullsafety"))) {
                    int j = i + 2;
                    while (j < t.size() && !t.get(j).text.equals(";")) {
                        j++;
                    }
                    if (j < t.size()) {
                        i = j + 1;
                        continue;
                    }
                }
                i = mark;
                break;
            }
            return b;
        }

        /** from the {@code def} of {@code def module}: the identity and the sections */
        void readModule(HModuleBlock b) {
            next();
            next();
            if (peek() != null && peek().kind.equals("str")) {
                T identityToken = peek();
                b.identity = coordinate();
                b.identityStart = identityToken.start;
                b.identityEnd = identityToken.end;
            }
            expect("{");
            java.util.Set<String> seen = new java.util.HashSet<>();
            while (!is("}")) {
                T section = next();
                if (!seen.add(section.text)) {
                    throw errorAt(section, "module block: section '" + section.text + "' appears twice");
                }
                expect("{");
                int sectionStart = section.start;
                switch (section.text) {
                    case "deps":
                        deps(b);
                        break;
                    case "modules":
                        while (!is("}")) {
                            T moduleStart = peek();
                            boolean excl = is("!");
                            if (excl) {
                                next();
                            }
                            T moduleToken = peek();
                            String moduleName = (excl ? "!" : "") + string();
                            b.modules.add(moduleName);
                            b.moduleEntries.add(new ModuleEntry(moduleName,
                                    moduleStart == null ? -1 : moduleStart.start,
                                    last == null ? -1 : last.end,
                                    moduleToken == null ? -1 : moduleToken.start,
                                    moduleToken == null ? -1 : moduleToken.end));
                            sep();
                        }
                        break;
                    case "props":
                        while (!is("}")) {
                            T propStart = peek();
                            StringBuilder name = new StringBuilder(next().text);
                            while (is(".")) {
                                name.append(next().text).append(next().text);
                            }
                            int propNameEnd = last == null ? (propStart == null ? -1 : propStart.end) : last.end;
                            boolean dflt = is("?=");
                            if (!dflt && !is("=")) {
                                throw error("module block: expected '=' or '?=' after prop " + name);
                            }
                            next();
                            String propValue = string();
                            b.props.put(name.toString(), propValue);
                            b.propEntries.add(new PropEntry(name.toString(), propValue, dflt,
                                    propStart == null ? -1 : propStart.start,
                                    last == null ? -1 : last.end, propNameEnd));
                            if (dflt) {
                                b.defaultProps.add(name.toString());
                            }
                            sep();
                        }
                        break;
                    case "versions":
                        while (!is("}")) {
                            T versionStart = peek();
                            Version v = new Version();
                            v.start = versionStart == null ? -1 : versionStart.start;
                            T keyToken = peek();
                            v.key = string();
                            v.keyStart = keyToken == null ? -1 : keyToken.start;
                            v.keyEnd = keyToken == null ? -1 : keyToken.end;
                            if (is("=") || is("?=")) {
                                v.defaultOnly = next().text.equals("?=");
                                v.value = string();
                            }
                            v.end = last == null ? v.start : last.end;
                            b.versions.add(v);
                            sep();
                        }
                        break;
                    case "repositories":
                        while (!is("}")) {
                            T repoStart = peek();
                            Repo r = new Repo();
                            r.start = repoStart == null ? -1 : repoStart.start;
                            if (is("!")) {
                                next();
                                r.excluded = true;
                            }
                            while (is("@")) {
                                next();
                                String an = next().text;
                                String av = "true";
                                if (is("(")) {
                                    next();
                                    StringBuilder sb = new StringBuilder();
                                    while (!is(")")) {
                                        String raw = next().text;
                                        sb.append(raw.startsWith("\"") ? unquote(raw) : raw);
                                    }
                                    next();
                                    av = sb.toString();
                                }
                                r.annotations.put(an, av);
                            }
                            T urlToken = peek();
                            r.url = string();
                            r.end = last == null ? r.start : last.end;
                            r.urlStart = urlToken == null ? -1 : urlToken.start;
                            r.urlEnd = urlToken == null ? -1 : urlToken.end;
                            b.repositories.add(r);
                            sep();
                        }
                        break;
                    case "info":
                        while (!is("}")) {
                            T infoStart = peek();
                            String key = next().text;
                            int infoKeyEnd = last == null ? (infoStart == null ? -1 : infoStart.end) : last.end;
                            expect("=");
                            String infoValue = string();
                            b.info.put(key, infoValue);
                            b.infoEntries.add(new InfoEntry(key, infoValue,
                                    infoStart == null ? -1 : infoStart.start,
                                    last == null ? -1 : last.end, infoKeyEnd));
                            sep();
                        }
                        break;
                    case "maven":
                        T mavenStartToken = peek();
                        b.mavenStart = mavenStartToken == null ? -1 : mavenStartToken.start;
                        b.maven = string();
                        b.mavenEnd = last == null ? b.mavenStart : last.end;
                        break;
                    default:
                        throw errorAt(section, "module block: unknown section '" + section.text + "'");
                }
                expect("}");
                int sectionEnd = last == null ? sectionStart : last.end;
                b.sections.add(new Section(section.text, sectionStart, sectionEnd));
            }
            b.end = next().end;
        }

        void deps(HModuleBlock b) {
            while (!is("}")) {
                oneDep(b);
            }
        }

        /** one dependency entry: a coordinate, `for` scopes, `without` exclusions; the separator that follows is consumed */
        void oneDep(HModuleBlock b) {
            {
                Dep d = new Dep();
                T coordToken = peek();
                d.start = coordToken == null ? -1 : coordToken.start;
                d.coordinate = coordinate();
                d.end = last == null ? d.start : last.end;
                if (is("for")) {
                    next();
                    while (peek() != null && peek().kind.equals("word") && !is("without")) {
                        String w = next().text;
                        switch (w) {
                            case "test":
                            case "provided":
                            case "runtime":
                                d.scope = w;
                                break;
                            case "compile":
                                d.scope = "compile";
                                break;
                            case "optional":
                                d.optional = true;
                                break;
                            default:
                                throw errorAt(last, "module block: unknown scope '" + w + "'");
                        }
                    }
                }
                while (is("without")) {
                    next();
                    d.without.add(string());
                }
                b.deps.add(d);
                sep();
            }
        }
    }

    /**
     * `${name}` in a coordinate or a version: the module's `props`, then `project.version` / `project.group` / `project.artifact`. A name nobody
     * defines is an error (`HL-E-PROP`), never an empty string. Maven's own `${…}` stays in the generated pom, which defines the same props.
     */
    public String expand(String s) {
        String cur = s;
        for (int round = 0; round < 8 && cur.contains("${"); round++) {
            StringBuilder sb = new StringBuilder();
            int i = 0;
            while (i < cur.length()) {
                int at = cur.indexOf("${", i);
                if (at < 0) {
                    sb.append(cur, i, cur.length());
                    break;
                }
                int close = cur.indexOf('}', at);
                if (close < 0) {
                    throw new IllegalArgumentException("HL-E-PROP: unterminated ${ in '" + s + "'");
                }
                String key = cur.substring(at + 2, close).trim();
                String v = props.get(key);
                if (v == null && identity != null) {
                    v = key.equals("project.version") ? identity.version : key.equals("project.group") ? identity.group
                            : key.equals("project.artifact") ? identity.artifact : null;
                }
                if (v == null) {
                    throw new IllegalArgumentException("HL-E-PROP: property '" + key + "' is not defined (module props: " + props.keySet() + ")");
                }
                sb.append(cur, i, at).append(v);
                i = close + 1;
            }
            cur = sb.toString();
        }
        return cur;
    }

    /** the dependency with its properties expanded */
    public Dep resolved(Dep d) {
        Dep r = new Dep();
        r.coordinate = Coordinate.parse(expand(d.coordinate.toString()));
        r.scope = d.scope;
        r.optional = d.optional;
        r.auto = d.auto;
        r.without.addAll(d.without);
        return r;
    }

    /** a dependency of the merged list and the file that declared it */
    public static final class Merged {
        public final Dep dep;
        public final String file;

        Merged(Dep dep, String file) {
            this.dep = dep;
            this.file = file;
        }
    }

    private static int scopeRank(String scope) {
        switch (scope) {
            case "compile":
                return 0;
            case "provided":
                return 1;
            case "runtime":
                return 2;
            default:
                return 3;
        }
    }

    /**
     * The dependencies of every module block of one project, merged: the same `group:artifact[:classifier]` listed twice keeps the widest
     * scope; two different versions are `HL-E-DEP-CONFLICT` naming both files, never a silent pick. Two blocks that name different
     * coordinates for the project are `HL-E-MODULE-IDENTITY`.
     */
    public static List<Merged> merge(List<String> files, List<HModuleBlock> blocks) {
        List<Merged> out = new ArrayList<>();
        Map<String, Merged> byKey = new LinkedHashMap<>();
        Coordinate identity = null;
        String identityFile = null;
        for (int i = 0; i < blocks.size(); i++) {
            HModuleBlock b = blocks.get(i);
            if (b == null) {
                continue;
            }
            if (b.identity != null) {
                if (identity == null) {
                    identity = b.identity;
                    identityFile = files.get(i);
                } else if (!identity.toString().equals(b.identity.toString())) {
                    throw new IllegalStateException("HL-E-MODULE-IDENTITY: " + files.get(i) + " declares module " + b.identity + " but " + identityFile
                            + " declares " + identity + ": the files of one module share one identity");
                }
            }
            for (Dep d : b.deps) {
                Dep r = b.resolved(d);
                String key = r.coordinate.ga() + (r.coordinate.classifier == null ? "" : ":" + r.coordinate.classifier);
                Merged old = byKey.get(key);
                if (old == null) {
                    Merged m = new Merged(r, files.get(i));
                    byKey.put(key, m);
                    out.add(m);
                    continue;
                }
                String ov = old.dep.coordinate.version;
                String nv = r.coordinate.version;
                if (ov != null && nv != null && !ov.equals(nv)) {
                    throw new IllegalStateException("HL-E-DEP-CONFLICT: " + key + " is " + ov + " in " + old.file + " and " + nv + " in " + files.get(i));
                }
                if (old.dep.coordinate.version == null && nv != null) {
                    old.dep.coordinate = r.coordinate;
                }
                if (scopeRank(r.scope) < scopeRank(old.dep.scope)) {
                    old.dep.scope = r.scope;
                }
                old.dep.optional &= r.optional;
            }
        }
        return out;
    }

    public static String unquote(String lit) {
        String body;
        if (lit.startsWith("\"\"\"")) {
            body = lit.substring(3, lit.length() - 3);
            // a text block drops the line break after the opening quotes and the common indentation
            if (body.startsWith("\n")) {
                body = body.substring(1);
            }
            String[] lines = body.split("\n", -1);
            int min = Integer.MAX_VALUE;
            for (String l : lines) {
                if (l.trim().isEmpty()) {
                    continue;
                }
                int k = 0;
                while (k < l.length() && l.charAt(k) == ' ') {
                    k++;
                }
                min = Math.min(min, k);
            }
            StringBuilder sb = new StringBuilder();
            for (int k = 0; k < lines.length; k++) {
                String l = lines[k];
                sb.append(l.length() >= min && min != Integer.MAX_VALUE ? l.substring(min) : l.trim().isEmpty() ? "" : l);
                if (k < lines.length - 1) {
                    sb.append('\n');
                }
            }
            return sb.toString().replaceAll("[ \\t\\n]+$", "").replace("\\${", "${");
        }
        body = lit.substring(1, lit.length() - 1);
        return body.replace("\\${", "${").replace("\\\"", "\"").replace("\\\\", "\\");
    }

    private static List<T> lex(String text) {
        List<T> out = new ArrayList<>();
        int i = 0;
        int n = text.length();
        while (i < n) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (c == '/' && i + 1 < n && text.charAt(i + 1) == '/') {
                while (i < n && text.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && i + 1 < n && text.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < n && !(text.charAt(i) == '*' && text.charAt(i + 1) == '/')) {
                    i++;
                }
                i = Math.min(n, i + 2);
            } else if (text.startsWith("\"\"\"", i)) {
                int j = text.indexOf("\"\"\"", i + 3);
                j = j < 0 ? n : j + 3;
                out.add(new T("str", text.substring(i, j), i, j));
                i = j;
            } else if (c == '"') {
                int j = i + 1;
                while (j < n && text.charAt(j) != '"') {
                    if (text.charAt(j) == '\\') {
                        j++;
                    }
                    j++;
                }
                j = Math.min(n, j + 1);
                out.add(new T("str", text.substring(i, j), i, j));
                i = j;
            } else if (Character.isJavaIdentifierStart(c)) {
                int j = i + 1;
                while (j < n && Character.isJavaIdentifierPart(text.charAt(j))) {
                    j++;
                }
                out.add(new T("word", text.substring(i, j), i, j));
                i = j;
            } else if (c == '?' && i + 1 < n && text.charAt(i + 1) == '=') {
                out.add(new T("sym", "?=", i, i + 2));
                i += 2;
            } else {
                out.add(new T("sym", String.valueOf(c), i, i + 1));
                i++;
            }
        }
        return out;
    }
}
