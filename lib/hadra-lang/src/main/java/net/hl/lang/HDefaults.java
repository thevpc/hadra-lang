package net.hl.lang;

import java.lang.reflect.Array;
import java.util.Collection;
import java.util.Map;
import java.util.Scanner;

/**
 * @author vpc
 */
//@JeepImported({ElementType.TYPE})
public class HDefaults {
    private static Scanner scanner = null;

    /**
     * `$"a ${x} b"`: the interpolated string. The pattern keeps the shape the compiler writes (`{0}` for the n-th value, `'{'` for a
     * literal brace, `''` for a quote) but values are written as `String.valueOf` says: no grouping separators, no locale.
     */
    /** `System.in`: `in` is an operator word of the language, so the dialect spells the standard input as this call */
    public static java.io.InputStream stdin() {
        return System.in;
    }

    public static String interpolate(String pattern, Object... values) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        boolean quoted = false;
        while (i < pattern.length()) {
            char c = pattern.charAt(i);
            if (c == '\'') {
                if (i + 1 < pattern.length() && pattern.charAt(i + 1) == '\'') {
                    sb.append('\'');
                    i += 2;
                } else {
                    quoted = !quoted;
                    i++;
                }
            } else if (c == '{' && !quoted) {
                int close = pattern.indexOf('}', i);
                int n = Integer.parseInt(pattern.substring(i + 1, close));
                sb.append(values[n] != null && values[n].getClass().isArray() ? format(values[n]) : String.valueOf(values[n]));
                i = close + 1;
            } else {
                sb.append(c);
                i++;
            }
        }
        return sb.toString();
    }

    /** `a === b`: the same object, or two values of a `@value` class with the same fields */
    public static boolean identical(Object a, Object b) {
        return a == b || (a instanceof ValueObject && a.equals(b));
    }

    /** the `_` of a tuple pattern: matches anything */
    public static final Object ANY = new Object() {
        @Override
        public String toString() {
            return "_";
        }
    };

    /** `case (0, _, 1..3) ->`: a tuple pattern, built one element at a time (`HDefaults.tuplePattern().add(0).add(ANY).add(1..3)`) */
    public static TuplePattern tuplePattern() {
        return new TuplePattern();
    }

    /**
     * Each element pattern is a value (equal), `_` ({@link #ANY}), a range (contains), a regex (matches the whole string) or `null`; the
     * tuple must have the same size.
     */
    public static final class TuplePattern {
        private final java.util.List<Object> patterns = new java.util.ArrayList<>();

        public TuplePattern add(Object pattern) {
            patterns.add(pattern);
            return this;
        }

        public boolean test(Tuple tuple) {
            if (tuple == null || tuple.size() != patterns.size()) {
                return false;
            }
            for (int i = 0; i < patterns.size(); i++) {
                Object p = patterns.get(i);
                Object v = tuple.valueAt(i);
                if (p == ANY) {
                    continue;
                }
                if (p instanceof IntRange && v instanceof Number) {
                    if (!((IntRange) p).contains(((Number) v).longValue())) {
                        return false;
                    }
                } else if (p instanceof java.util.regex.Pattern && v instanceof CharSequence) {
                    if (!((java.util.regex.Pattern) p).matcher((CharSequence) v).matches()) {
                        return false;
                    }
                } else if (!java.util.Objects.equals(p, v)
                        && !(p instanceof Number && v instanceof Number && ((Number) p).doubleValue() == ((Number) v).doubleValue())) {
                    return false;
                }
            }
            return true;
        }
    }

    /** the `$` of `a[0..<$]`: the length of the indexed dimension (array, collection, string, map) */
    public static int lengthOf(Object indexed) {
        if (indexed == null) {
            throw new NullPointerException("`$` on null");
        }
        if (indexed.getClass().isArray()) {
            return Array.getLength(indexed);
        }
        if (indexed instanceof Collection) {
            return ((Collection<?>) indexed).size();
        }
        if (indexed instanceof CharSequence) {
            return ((CharSequence) indexed).length();
        }
        if (indexed instanceof Map) {
            return ((Map<?, ?>) indexed).size();
        }
        throw new IllegalArgumentException("`$` is not defined for " + indexed.getClass().getName());
    }

    /** `require(cond, "message")`: an argument or state precondition; fails with an IllegalArgumentException */
    public static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }

    public static void require(boolean condition) {
        if (!condition) {
            throw new IllegalArgumentException("requirement failed");
        }
    }

    /** `1..9 step 2` */
    public static IntRange rangeStep(IntRange range, int step) {
        return net.hl.lang.defaults.SteppedIntRange.step(range, step);
    }

    /** `1..9 count 3` */
    public static IntRange rangeCount(IntRange range, int count) {
        return net.hl.lang.defaults.SteppedIntRange.count(range, count);
    }

    /** `1..9 by 2`, `9..1 by -1` */
    public static IntRange rangeBy(IntRange range, int step) {
        return net.hl.lang.defaults.SteppedIntRange.by(range, step);
    }

    /** `yield *collection` in a for expression: appends every element to the result list */
    public static <T> void appendAll(java.util.List<T> target, Iterable<? extends T> source) {
        if (source != null) {
            for (T element : source) {
                target.add(element);
            }
        }
    }

    public static <T> void appendAll(java.util.List<T> target, T[] source) {
        if (source != null) {
            for (T element : source) {
                target.add(element);
            }
        }
    }

    public static <T> void appendAll(java.util.List<T> target, java.util.stream.Stream<? extends T> source) {
        if (source != null) {
            source.forEach(target::add);
        }
    }

    public static void appendAll(java.util.List<? super Integer> target, int[] source) {
        if (source != null) {
            for (int element : source) {
                target.add(element);
            }
        }
    }

    public static void appendAll(java.util.List<? super Long> target, long[] source) {
        if (source != null) {
            for (long element : source) {
                target.add(element);
            }
        }
    }

    public static void appendAll(java.util.List<? super Double> target, double[] source) {
        if (source != null) {
            for (double element : source) {
                target.add(element);
            }
        }
    }

    public static void appendAll(java.util.List<? super Float> target, float[] source) {
        if (source != null) {
            for (float element : source) {
                target.add(element);
            }
        }
    }

    public static void appendAll(java.util.List<? super Character> target, char[] source) {
        if (source != null) {
            for (char element : source) {
                target.add(element);
            }
        }
    }

    public static void appendAll(java.util.List<? super Boolean> target, boolean[] source) {
        if (source != null) {
            for (boolean element : source) {
                target.add(element);
            }
        }
    }

    public static void appendAll(java.util.List<? super Byte> target, byte[] source) {
        if (source != null) {
            for (byte element : source) {
                target.add(element);
            }
        }
    }

    public static void appendAll(java.util.List<? super Short> target, short[] source) {
        if (source != null) {
            for (short element : source) {
                target.add(element);
            }
        }
    }

    public static void appendAll(java.util.List<? super Character> target, CharSequence source) {
        if (source != null) {
            for (int i = 0; i < source.length(); i++) {
                target.add(source.charAt(i));
            }
        }
    }

    public static void appendAll(java.util.List<? super Integer> target, java.util.stream.IntStream source) {
        if (source != null) {
            source.forEach(target::add);
        }
    }

    public static void appendAll(java.util.List<? super Long> target, java.util.stream.LongStream source) {
        if (source != null) {
            source.forEach(target::add);
        }
    }

    public static void appendAll(java.util.List<? super Double> target, java.util.stream.DoubleStream source) {
        if (source != null) {
            source.forEach(target::add);
        }
    }

    /** `d"2026-12-23"` */
    public static java.time.LocalDate dateLiteral(String s) {
        return java.time.LocalDate.parse(s);
    }

    /** `t"10:30"` */
    public static java.time.LocalTime timeLiteral(String s) {
        return java.time.LocalTime.parse(s);
    }

    /** `p"[0-9]+"`: a regex; `case p"[0-9]+" ->` matches a string subject as a whole */
    public static java.util.regex.Pattern patternLiteral(String s) {
        return java.util.regex.Pattern.compile(s);
    }

    /**
     * `o.#("get" + name)(args)`: the explicit dynamic call. The method is looked up at run time by name and argument count
     * (and argument types, loosely); a missing or ambiguous method is an error naming the call.
     */
    public static Object dynamicCall(Object target, String name, Object... args) {
        if (target == null) {
            throw new NullPointerException("dynamic call ." + name + " on null");
        }
        boolean isClass = target instanceof Class;
        Class<?> c = isClass ? (Class<?>) target : target.getClass();
        java.lang.reflect.Method found = null;
        for (java.lang.reflect.Method m : c.getMethods()) {
            if (!m.getName().equals(name) || m.getParameterCount() != args.length) {
                continue;
            }
            boolean ok = true;
            Class<?>[] pt = m.getParameterTypes();
            for (int i = 0; i < pt.length && ok; i++) {
                Class<?> p = pt[i].isPrimitive() ? java.lang.reflect.Array.get(java.lang.reflect.Array.newInstance(pt[i], 1), 0).getClass() : pt[i];
                ok = args[i] == null || p.isInstance(args[i]) || (args[i] instanceof Number && Number.class.isAssignableFrom(p));
            }
            if (ok) {
                found = m;
                break;
            }
        }
        if (found == null && args.length <= 1) {
            // a property: `getName()` / `isName()` read the field `name`, `setName(v)` writes it
            String prop = null;
            boolean write = false;
            if (name.length() > 3 && name.startsWith("get") && args.length == 0) {
                prop = name.substring(3);
            } else if (name.length() > 2 && name.startsWith("is") && args.length == 0) {
                prop = name.substring(2);
            } else if (name.length() > 3 && name.startsWith("set") && args.length == 1) {
                prop = name.substring(3);
                write = true;
            }
            if (prop != null) {
                String field = Character.toLowerCase(prop.charAt(0)) + prop.substring(1);
                try {
                    java.lang.reflect.Field f = c.getField(field);
                    if (write) {
                        f.set(target, args[0]);
                        return null;
                    }
                    return f.get(isClass ? null : target);
                } catch (ReflectiveOperationException e) {
                    // no such field either: the error below
                }
            }
        }
        if (found == null) {
            throw new IllegalArgumentException("no method " + c.getName() + "." + name + " taking " + args.length + " argument(s)");
        }
        Class<?>[] want = found.getParameterTypes();
        Object[] call = args.clone();
        for (int i = 0; i < call.length; i++) {
            if (call[i] instanceof Number) {
                Number n = (Number) call[i];
                Class<?> w = want[i];
                if (w == long.class || w == Long.class) {
                    call[i] = n.longValue();
                } else if (w == int.class || w == Integer.class) {
                    call[i] = n.intValue();
                } else if (w == double.class || w == Double.class) {
                    call[i] = n.doubleValue();
                } else if (w == float.class || w == Float.class) {
                    call[i] = n.floatValue();
                } else if (w == short.class || w == Short.class) {
                    call[i] = n.shortValue();
                } else if (w == byte.class || w == Byte.class) {
                    call[i] = n.byteValue();
                }
            }
        }
        try {
            return found.invoke(isClass ? null : target, call);
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable t = e.getCause();
            if (t instanceof RuntimeException) {
                throw (RuntimeException) t;
            }
            throw new RuntimeException(t);
        } catch (IllegalAccessException e) {
            throw new RuntimeException(e);
        }
    }

    public static String format(Object any) {
        if (any == null) {
            return "null";
        } else {
            Class<?> aClass = any.getClass();
            if (aClass.isArray()) {
                StringBuilder sb = new StringBuilder();
                sb.append("[");
                int len = Array.getLength(any);
                for (int i = 0; i < len; i++) {
                    if (i > 0) {
                        sb.append(",");
                    }
                    sb.append(format(Array.get(any, i)));
                }
                sb.append("]");
                return sb.toString();
            } else if (Collection.class.isAssignableFrom(aClass)) {
                int index = 0;
                StringBuilder sb = new StringBuilder();
                sb.append("[");
                for (Object o : ((Collection) any)) {
                    if (index > 0) {
                        sb.append(",");
                    }
                    sb.append(format(o));
                    index++;
                }
                sb.append("]");
                return sb.toString();
            } else if (Map.class.isAssignableFrom(aClass)) {
                int index = 0;
                StringBuilder sb = new StringBuilder();
                sb.append("{");
                for (Map.Entry o : ((Map<?, ?>) any).entrySet()) {
                    if (index > 0) {
                        sb.append(",");
                    }
                    sb.append(format(o.getKey()));
                    sb.append(":");
                    sb.append(format(o.getValue()));
                    index++;
                }
                sb.append("}");
                return sb.toString();
            } else {
                return String.valueOf(any);
            }
        }
    }

    /** `x!`: the value, or a NullPointerException that says it was asserted not to be null */
    public static <T> T nonNull(T value) {
        if (value == null) {
            throw new NullPointerException("a value asserted not null with `!` is null");
        }
        return value;
    }

    /** like {@link #println(Object)} without the line end */
    public static void print(Object any) {
        System.out.print(format(any));
    }

    public static void println(Object any) {
        System.out.println(format(any));
    }

    public static void println(Object... any) {
        if (any == null || any.length == 0) {
            System.out.println();// `println()` ends the line
        } else {
            for (int i = 0; i < any.length - 1; i++) {
                System.out.print(format(any[i]));
            }
            System.out.println(format(any[any.length - 1]));
        }
    }

    public static void printf(String pattern, Object... any) {
        System.out.printf(pattern, any);
    }

    private static Scanner _s() {
        if (scanner == null) {
            scanner = new Scanner(System.in);
        }
        return scanner;
    }

    public static void disposeScanner(){
        if(scanner!=null) {
            scanner.close();
            scanner = null;
        }
    }

    public static String readln() {
        return _s().nextLine();
    }

    public static int readInt() {
        return _s().nextInt();
    }

    public static long readLong() {
        return _s().nextLong();
    }

    public static float readFloat() {
        return _s().nextFloat();
    }

    public static double readDouble() {
        return _s().nextDouble();
    }

    public static boolean readBoolean() {
        return _s().nextBoolean();
    }


    /** the map literal `[k: v, …]`: insertion ordered, typed by its entries */
    public static <K, V> java.util.Map<K, V> mapOf() {
        return new java.util.LinkedHashMap<K, V>();
    }
    public static <K, V> java.util.Map<K, V> mapOf(K k1, V v1) {
        java.util.Map<K, V> m = new java.util.LinkedHashMap<K, V>();
        m.put(k1, v1);
        return m;
    }
    public static <K, V> java.util.Map<K, V> mapOf(K k1, V v1, K k2, V v2) {
        java.util.Map<K, V> m = new java.util.LinkedHashMap<K, V>();
        m.put(k1, v1);
        m.put(k2, v2);
        return m;
    }
    public static <K, V> java.util.Map<K, V> mapOf(K k1, V v1, K k2, V v2, K k3, V v3) {
        java.util.Map<K, V> m = new java.util.LinkedHashMap<K, V>();
        m.put(k1, v1);
        m.put(k2, v2);
        m.put(k3, v3);
        return m;
    }
    public static <K, V> java.util.Map<K, V> mapOf(K k1, V v1, K k2, V v2, K k3, V v3, K k4, V v4) {
        java.util.Map<K, V> m = new java.util.LinkedHashMap<K, V>();
        m.put(k1, v1);
        m.put(k2, v2);
        m.put(k3, v3);
        m.put(k4, v4);
        return m;
    }
    public static <K, V> java.util.Map<K, V> mapOf(K k1, V v1, K k2, V v2, K k3, V v3, K k4, V v4, K k5, V v5) {
        java.util.Map<K, V> m = new java.util.LinkedHashMap<K, V>();
        m.put(k1, v1);
        m.put(k2, v2);
        m.put(k3, v3);
        m.put(k4, v4);
        m.put(k5, v5);
        return m;
    }
    public static <K, V> java.util.Map<K, V> mapOf(K k1, V v1, K k2, V v2, K k3, V v3, K k4, V v4, K k5, V v5, K k6, V v6) {
        java.util.Map<K, V> m = new java.util.LinkedHashMap<K, V>();
        m.put(k1, v1);
        m.put(k2, v2);
        m.put(k3, v3);
        m.put(k4, v4);
        m.put(k5, v5);
        m.put(k6, v6);
        return m;
    }
    public static <K, V> java.util.Map<K, V> mapOf(K k1, V v1, K k2, V v2, K k3, V v3, K k4, V v4, K k5, V v5, K k6, V v6, K k7, V v7) {
        java.util.Map<K, V> m = new java.util.LinkedHashMap<K, V>();
        m.put(k1, v1);
        m.put(k2, v2);
        m.put(k3, v3);
        m.put(k4, v4);
        m.put(k5, v5);
        m.put(k6, v6);
        m.put(k7, v7);
        return m;
    }
    public static <K, V> java.util.Map<K, V> mapOf(K k1, V v1, K k2, V v2, K k3, V v3, K k4, V v4, K k5, V v5, K k6, V v6, K k7, V v7, K k8, V v8) {
        java.util.Map<K, V> m = new java.util.LinkedHashMap<K, V>();
        m.put(k1, v1);
        m.put(k2, v2);
        m.put(k3, v3);
        m.put(k4, v4);
        m.put(k5, v5);
        m.put(k6, v6);
        m.put(k7, v7);
        m.put(k8, v8);
        return m;
    }
    /** more than eight entries: key, value, key, value… */
    public static java.util.Map<Object, Object> mapOf(Object... kv) {
        java.util.Map<Object, Object> m = new java.util.LinkedHashMap<Object, Object>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

}
