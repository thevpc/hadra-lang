package net.hl.compiler.ext.engine;

import net.hl.compiler.ext.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;

/**
 * The registry of type extensions: every {@link HTypeExtension} found through {@link ServiceLoader}. The built-in ones
 * (`hadra-build-ext`) register the same way a third party does, so the core knows none of them.
 */
public final class HExtensions {
    private static volatile Map<String, HTypeExtension> byAnnotation;

    private HExtensions() {
    }

    private static Map<String, HTypeExtension> registry() {
        Map<String, HTypeExtension> r = byAnnotation;
        if (r == null) {
            synchronized (HExtensions.class) {
                if (byAnnotation == null) {
                    Map<String, HTypeExtension> m = new LinkedHashMap<>();
                    load(m, Thread.currentThread().getContextClassLoader());
                    load(m, HExtensions.class.getClassLoader());
                    byAnnotation = m;
                }
                r = byAnnotation;
            }
        }
        return r;
    }

    private static void load(Map<String, HTypeExtension> m, ClassLoader loader) {
        for (HTypeExtension e : ServiceLoader.load(HTypeExtension.class, loader)) {
            m.putIfAbsent(e.annotation(), e);
        }
    }

    /** true for the annotation of an extension or one of its markers: they are read by the compiler only */
    public static boolean isMarker(String name) {
        for (HTypeExtension e : registry().values()) {
            if (e.annotation().equals(name) || e.markers().contains(name)) {
                return true;
            }
        }
        return false;
    }

    /** the extensions a set of annotations asks for, with the ones they imply, each once, implied ones first */
    public static List<HTypeExtension> forAnnotations(Set<String> annotations, Set<String> imports) {
        Set<String> wanted = new LinkedHashSet<>();
        for (String a : annotations) {
            collect(a, wanted, 0, imports);
        }
        List<HTypeExtension> r = new ArrayList<>();
        for (String a : wanted) {
            HTypeExtension e = registry().get(a);
            if (e != null) {
                r.add(e);
            }
        }
        return r;
    }

    /** an extension of the prelude is always on; any other is wired by an import of its package (or of its annotation) */
    private static boolean wired(HTypeExtension e, Set<String> imports) {
        String pack = e.pack();
        return pack == null || imports.contains(pack + ".*") || imports.contains(pack + "." + e.annotation())
                || imports.contains(pack + "." + Character.toUpperCase(e.annotation().charAt(0)) + e.annotation().substring(1));
    }

    private static void collect(String annotation, Set<String> out, int depth, Set<String> imports) {
        HTypeExtension e = registry().get(annotation);
        if (e == null || depth > 8 || !wired(e, imports)) {
            return;
        }
        for (String implied : e.implies()) {
            collect(implied, out, depth + 1, imports);
        }
        out.add(annotation);
    }
}
