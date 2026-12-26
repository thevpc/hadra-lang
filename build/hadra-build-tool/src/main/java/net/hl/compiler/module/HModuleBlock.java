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
        public final List<String> without = new ArrayList<>();
    }

    public static final class Version {
        public String key;
        /** null: a BOM import (the key carries the version) */
        public String value;
        public boolean defaultOnly;
    }

    public static final class Repo {
        public String url;
        public boolean excluded;
        public final Map<String, String> annotations = new LinkedHashMap<>();
    }

    public Coordinate identity;
    public final List<Dep> deps = new ArrayList<>();
    public final List<String> modules = new ArrayList<>();
    public final Map<String, String> props = new LinkedHashMap<>();
    public final List<String> defaultProps = new ArrayList<>();
    public final List<Version> versions = new ArrayList<>();
    public final List<Repo> repositories = new ArrayList<>();
    public final Map<String, String> info = new LinkedHashMap<>();
    public String maven;
    /** the offsets of the block in the source text: [start, end) */
    public int start = -1;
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
    public static HModuleBlock parseHeader(String text) {
        List<T> toks = lex(text);
        if (toks.size() < 2 || !toks.get(0).text.equals("def") || !toks.get(1).text.equals("module")) {
            return null;
        }
        return new Reader(toks, text).read();
    }

    private static final class Reader {
        final List<T> t;
        final String text;
        int i;

        Reader(List<T> t, String text) {
            this.t = t;
            this.text = text;
        }

        T peek() {
            return i < t.size() ? t.get(i) : null;
        }

        T next() {
            return t.get(i++);
        }

        boolean is(String s) {
            return peek() != null && peek().text.equals(s);
        }

        T expect(String s) {
            if (!is(s)) {
                throw new IllegalArgumentException("module block: expected '" + s + "' but found " + (peek() == null ? "end of file" : "'" + peek().text + "'"));
            }
            return next();
        }

        String string() {
            if (peek() == null || !peek().kind.equals("str")) {
                throw new IllegalArgumentException("module block: expected a string but found " + (peek() == null ? "end of file" : "'" + peek().text + "'"));
            }
            return unquote(next().text);
        }

        void sep() {
            if (is(";") || is(",")) {
                next();
            }
        }

        HModuleBlock read() {
            HModuleBlock b = new HModuleBlock();
            b.start = t.get(0).start;
            next();
            next();
            if (peek() != null && peek().kind.equals("str")) {
                b.identity = Coordinate.parse(string());
            }
            expect("{");
            java.util.Set<String> seen = new java.util.HashSet<>();
            while (!is("}")) {
                T section = next();
                if (!seen.add(section.text)) {
                    throw new IllegalArgumentException("module block: section '" + section.text + "' appears twice");
                }
                expect("{");
                switch (section.text) {
                    case "deps":
                        deps(b);
                        break;
                    case "modules":
                        while (!is("}")) {
                            boolean excl = is("!");
                            if (excl) {
                                next();
                            }
                            b.modules.add((excl ? "!" : "") + string());
                            sep();
                        }
                        break;
                    case "props":
                        while (!is("}")) {
                            StringBuilder name = new StringBuilder(next().text);
                            while (is(".")) {
                                name.append(next().text).append(next().text);
                            }
                            boolean dflt = is("?=");
                            if (!dflt && !is("=")) {
                                throw new IllegalArgumentException("module block: expected '=' or '?=' after prop " + name);
                            }
                            next();
                            b.props.put(name.toString(), string());
                            if (dflt) {
                                b.defaultProps.add(name.toString());
                            }
                            sep();
                        }
                        break;
                    case "versions":
                        while (!is("}")) {
                            Version v = new Version();
                            v.key = string();
                            if (is("=") || is("?=")) {
                                v.defaultOnly = next().text.equals("?=");
                                v.value = string();
                            }
                            b.versions.add(v);
                            sep();
                        }
                        break;
                    case "repositories":
                        while (!is("}")) {
                            Repo r = new Repo();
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
                                        sb.append(unquote(next().text));
                                    }
                                    next();
                                    av = sb.toString();
                                }
                                r.annotations.put(an, av);
                            }
                            r.url = string();
                            b.repositories.add(r);
                            sep();
                        }
                        break;
                    case "info":
                        while (!is("}")) {
                            String key = next().text;
                            expect("=");
                            b.info.put(key, string());
                            sep();
                        }
                        break;
                    case "maven":
                        b.maven = string();
                        break;
                    default:
                        throw new IllegalArgumentException("module block: unknown section '" + section.text + "'");
                }
                expect("}");
            }
            b.end = next().end;
            return b;
        }

        void deps(HModuleBlock b) {
            while (!is("}")) {
                Dep d = new Dep();
                d.coordinate = Coordinate.parse(string());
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
                                throw new IllegalArgumentException("module block: unknown scope '" + w + "'");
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
