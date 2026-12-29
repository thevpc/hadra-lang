package net.hl.compiler.parser;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * User-defined constructs (SPEC §9.6). A function marked {@code @construct} is an {@code @inline} definition that can also be
 * written as syntax:
 *
 * <pre>
 * &#64;construct fun void retry(int times, Runnable body, Runnable else_) { ... }
 *
 * retry 3 { work(); } else { giveUp(); }          // = retry(3, () -> { work(); }, () -> { giveUp(); })
 * </pre>
 *
 * Parameters that are not {@code Runnable} are the construct's head (one expression, or several in parentheses). The first
 * {@code Runnable} is the body block; each further one is an optional clause introduced by the parameter's name, where a trailing
 * underscore is dropped so that reserved words can be used ({@code else_} is the clause {@code else}). An absent clause is an empty
 * block. {@code @construct("name")} gives the construct another name than the function's.
 *
 * <p>The registry is read from the source text before parsing, because the parser has to know which words begin a construct. All
 * the sources of a project share it; scoped import of constructs is not implemented yet.
 */
public final class HConstructRegistry {
    public static final class Param {
        public final String name;
        public final boolean lazy;
        /** a Supplier block: its block is a single expression that provides a value */
        public final boolean value;
        /** the word that introduces this block (lazy parameters after the first), null for the body and for head parameters */
        public final String clause;

        Param(String name, boolean lazy, boolean value, String clause) {
            this.name = name;
            this.lazy = lazy;
            this.value = value;
            this.clause = clause;
        }
    }

    public static final class Construct {
        /** the word that starts the construct in source */
        public final String name;
        /** the @construct function it calls (differs from {@link #name} when the construct was given an alias) */
        public final String function;
        public final List<Param> params;

        Construct(String name, String function, List<Param> params) {
            this.name = name;
            this.function = function;
            this.params = params;
        }

        public int headCount() {
            int n = 0;
            for (Param p : params) {
                if (!p.lazy) {
                    n++;
                }
            }
            return n;
        }

        public Param clause(String word) {
            for (Param p : params) {
                if (p.clause != null && p.clause.equals(word)) {
                    return p;
                }
            }
            return null;
        }
    }

    private static final Pattern MARK = Pattern.compile("@(construct|quantifier)\\b(?:\\s*\\(\\s*\"([A-Za-z_$][\\w$]*)\"\\s*\\))?");
    private static volatile HConstructRegistry current = new HConstructRegistry(Collections.emptyMap());

    private final Map<String, Construct> byName;
    private final Map<String, String> quantifiers;

    private HConstructRegistry(Map<String, Construct> byName) {
        this(byName, Collections.emptyMap());
    }

    private HConstructRegistry(Map<String, Construct> byName, Map<String, String> quantifiers) {
        this.byName = byName;
        this.quantifiers = quantifiers;
    }

    /** the function behind a quantifier word (`@quantifier fun … sum(domain, body)`), or null */
    public String quantifier(String name) {
        return quantifiers.get(name);
    }

    /** the registry of the project being compiled (set before its sources are parsed) */
    public static HConstructRegistry current() {
        return current;
    }

    public static void setCurrent(HConstructRegistry registry) {
        current = registry == null ? new HConstructRegistry(Collections.emptyMap()) : registry;
    }

    public Construct find(String name) {
        return byName.get(name);
    }

    public boolean isEmpty() {
        return byName.isEmpty() && quantifiers.isEmpty();
    }

    public static HConstructRegistry scan(List<String> sources) {
        Map<String, Construct> out = new LinkedHashMap<>();
        Map<String, String> quantifiers = new LinkedHashMap<>();
        for (String source : sources) {
            String masked = HTemplateExpander.mask(source);
            Matcher m = MARK.matcher(masked);
            while (m.find()) {
                // the literal alias is in a string: read it from the real text
                Matcher real = MARK.matcher(source.substring(m.start()));
                String alias = real.lookingAt() ? real.group(2) : null;
                boolean quantifier = "quantifier".equals(m.group(1));
                int fun = indexOfWord(masked, "fun", m.end());
                if (fun < 0) {
                    continue;
                }
                int open = masked.indexOf('(', fun);
                if (open < 0) {
                    continue;
                }
                String head = masked.substring(fun + 3, open).trim();
                Matcher nm = Pattern.compile("([A-Za-z_$][\\w$]*)\\s*$").matcher(head);
                if (!nm.find()) {
                    continue;
                }
                String fn = nm.group(1);
                int close = matching(masked, open);
                if (close < 0) {
                    continue;
                }
                if (quantifier) {
                    quantifiers.put(alias != null ? alias : fn, fn);
                    continue;
                }
                List<Param> params = new ArrayList<>();
                boolean firstLazy = true;
                for (String raw : splitTop(source.substring(open + 1, close))) {
                    String p = raw.trim();
                    if (p.isEmpty()) {
                        continue;
                    }
                    Matcher pm = Pattern.compile("^(.*?)\\s+([A-Za-z_$][\\w$]*)$", Pattern.DOTALL).matcher(p);
                    if (!pm.matches()) {
                        continue;
                    }
                    String type = pm.group(1).trim();
                    String name = pm.group(2);
                    boolean supplier = type.matches("(java\\.util\\.function\\.)?Supplier(<.*>)?");
                    boolean lazy = type.equals("Runnable") || type.equals("java.lang.Runnable") || supplier;
                    String clause = null;
                    if (lazy) {
                        if (firstLazy) {
                            firstLazy = false;
                        } else {
                            clause = name.endsWith("_") ? name.substring(0, name.length() - 1) : name;
                        }
                    }
                    params.add(new Param(name, lazy, supplier, clause));
                }
                String name = alias != null ? alias : fn;
                out.put(name, new Construct(name, fn, params));
            }
        }
        return new HConstructRegistry(out, quantifiers);
    }

    private static int indexOfWord(String s, String word, int from) {
        Matcher m = Pattern.compile("(?<![\\w$])" + word + "(?![\\w$])").matcher(s);
        return m.find(from) ? m.start() : -1;
    }

    private static int matching(String m, int open) {
        int depth = 0;
        for (int i = open; i < m.length(); i++) {
            char c = m.charAt(i);
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static List<String> splitTop(String s) {
        List<String> out = new ArrayList<>();
        String m = HTemplateExpander.mask(s);
        int depth = 0;
        int last = 0;
        for (int i = 0; i < m.length(); i++) {
            char c = m.charAt(i);
            if (c == '<' || c == '(' || c == '[') {
                depth++;
            } else if (c == '>' || c == ')' || c == ']') {
                depth--;
            } else if (c == ',' && depth == 0) {
                out.add(s.substring(last, i));
                last = i + 1;
            }
        }
        out.add(s.substring(last));
        return out;
    }
}
