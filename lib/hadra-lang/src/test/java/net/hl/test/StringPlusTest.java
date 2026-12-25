package net.hl.test;

import net.hl.lang.ext.CharSequenceExtensions;
import net.hl.lang.ext.HJavaDefaultOperators;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

public class StringPlusTest {
    @Test
    public void values() {
        Assertions.assertEquals("ab", HJavaDefaultOperators.plus("a", "b"));
        Assertions.assertEquals("nullb", HJavaDefaultOperators.plus((String) null, "b"));
        Assertions.assertEquals("ab", CharSequenceExtensions.plus(new StringBuilder("a"), new StringBuilder("b")));
        Assertions.assertEquals("ab", CharSequenceExtensions.plus(new StringBuilder("a"), "b"));
        Assertions.assertEquals("ab", CharSequenceExtensions.plus("a", new StringBuilder("b")));
        Assertions.assertEquals("a1", HJavaDefaultOperators.plus("a", (Object) 1));
    }

    private static List<Method> plusMethods() {
        List<Method> all = new ArrayList<Method>();
        for (Class<?> c : new Class<?>[]{HJavaDefaultOperators.class, CharSequenceExtensions.class}) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals("plus") && Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 2
                        && !m.getParameterTypes()[0].isPrimitive() && !m.getParameterTypes()[1].isPrimitive()) {
                    all.add(m);
                }
            }
        }
        return all;
    }

    private static boolean moreSpecific(Method a, Method b) {
        for (int i = 0; i < 2; i++) {
            if (!b.getParameterTypes()[i].isAssignableFrom(a.getParameterTypes()[i])) {
                return false;
            }
        }
        return true;
    }

    /** Java rule: some applicable candidate must be at least as specific as every other one */
    @Test
    public void everyPairOfStringLikeArgumentsHasOneBestPlus() {
        Class<?>[] types = {String.class, StringBuilder.class, CharSequence.class, StringBuffer.class, Integer.class, Object.class};
        for (Class<?> a : types) {
            for (Class<?> b : types) {
                if (a == Integer.class && b == Integer.class || a == Object.class && b == Object.class
                        || (a == Integer.class || a == Object.class) && (b == Integer.class || b == Object.class)) {
                    continue; // neither side is string-like: not a concatenation
                }
                List<Method> applicable = new ArrayList<Method>();
                for (Method m : plusMethods()) {
                    if (m.getParameterTypes()[0].isAssignableFrom(a) && m.getParameterTypes()[1].isAssignableFrom(b)) {
                        applicable.add(m);
                    }
                }
                Assertions.assertFalse(applicable.isEmpty(), a.getSimpleName() + " + " + b.getSimpleName());
                int best = 0;
                for (Method m : applicable) {
                    boolean beatsAll = true;
                    for (Method o : applicable) {
                        beatsAll &= moreSpecific(m, o);
                    }
                    if (beatsAll) {
                        best++;
                    }
                }
                Assertions.assertEquals(1, best, a.getSimpleName() + " + " + b.getSimpleName() + " among " + applicable);
            }
        }
    }
}
