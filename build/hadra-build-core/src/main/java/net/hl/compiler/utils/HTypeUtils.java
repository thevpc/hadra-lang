package net.hl.compiler.utils;

import net.thevpc.jeep.*;
import net.thevpc.jeep.util.JTypeUtils;
import net.hl.compiler.ast.ElementTypeAndConstraint;
import net.hl.compiler.ast.InitValueConstraint;
import net.hl.lang.Tuple;
import net.hl.lang.TupleN;

import java.util.Arrays;

public class HTypeUtils {

    public static boolean isTupleType(JTypePattern t) {
        return t != null && t.isType() && isTupleType(t.getType());
    }

    public static boolean isTupleType(JType t) {
        if (tupleTypeBase(t.getTypes()).isAssignableFrom(t)) {
            return true;
        }
        // a parameterized Tuple2<int,int> built on the fly may not carry its supertypes: the name decides
        JType raw = t.getRawType();
        return raw != null && raw.getName().matches("net\\.hl\\.lang\\.Tuple(\\d+|N)?");
    }

    public static JType[] tupleArgTypes(JType t) {
        if (!isTupleType(t)) {
            throw new IllegalArgumentException("Expected Tuple Type : " + t.getName());
        }
        JType n = t;
        while (n != null) {
            JType r = n.getRawType();
            if (r.getName().startsWith("net.hl.lang.Tuple")) {
                String s = r.getName().substring("net.hl.lang.Tuple".length());
                if (s.equals("N")) {
                    return new JType[0];
                }
                int i = -1;
                try {
                    i = Integer.parseInt(s);
                } catch (Exception ex) {
                    //ignore
                }
                if (i < 0) {
                    throw new IllegalArgumentException("Expected a valid Tuple Type : " + t.getName());
                }
                if (i <= Tuple.MAX_ELEMENTS) {
                    JType[] e = new JType[i];
                    if (t.isRawType()) {
                        Arrays.fill(e, JTypeUtils.forObject(t.getTypes()));
                        return e;
                    }
                    return t.getActualTypeArguments();
                }
            }
            n = n.getSuperType();
        }
        throw new IllegalArgumentException("Expected a valid Tuple Type : " + t.getName());
    }

    public static JType tupleTypeBase(JTypes t) {
        return t.forName("net.hl.lang.Tuple");
    }

    public static JType tupleType(JTypes t, JType... others) {
        if (others.length > Tuple.MAX_ELEMENTS) {
            return t.forName(TupleN.class.getName());
        } else {
            JType raw = (JType) t.forName("net.hl.lang.Tuple" + others.length);
            if (others.length > 0) {
                return raw.parametrize(others);
            }
            return raw;
        }
    }

    public static JType tupleTypeForCount(int count, JTypes types) {
        if (count > Tuple.MAX_ELEMENTS) {
            return types.forName(TupleN.class.getName());
        } else {
            return types.forName("net.hl.lang.Tuple" + count);
        }
    }

    public static JType[] extractLambdaArgTypes(JType type) {
        JMethod[] jMethods = type.getDeclaredMethods();
        if (jMethods.length > 1) {
            jMethods = Arrays.stream(type.getDeclaredMethods()).filter(x -> !x.isDefault()
                    && !x.isStatic()
                    && !JTypeUtils.isObjectMethodRedeclaration(x)
                    && x.isPublic()
                    && !x.isSynthetic()
            ).toArray(JMethod[]::new);
        }
        if (jMethods.length == 1) {
            return jMethods[0].getArgTypes();
        } else {
            return null;
        }
    }

    /**
     * The first type argument {@code T} that {@code type} gives to the generic type named
     * {@code rawName}, looked for through the supertypes: {@code ArrayList<String>} is an
     * {@code Iterable<String>}. A raw type (or a wildcard without an upper bound) gives Object.
     */
    public static JType typeArgumentOf(JType type, String rawName, JTypes types) {
        JType found = findParameterized(type, rawName, 0);
        JType object = JTypeUtils.forObject(types);
        if (found == null) {
            return object;
        }
        JType[] a = found.getActualTypeArguments();
        if (a.length == 0 || a[0] == null) {
            return object;
        }
        JType t = a[0];
        if (t instanceof net.thevpc.jeep.JTypeVariable) {
            net.thevpc.jeep.JTypeVariable v = (net.thevpc.jeep.JTypeVariable) t;
            if (v.getName().startsWith("?")) {
                JType[] up = v.upperBounds();
                return up != null && up.length > 0 && up[0] != null ? up[0] : object;
            }
            if (isDeclaredInSource(v)) {
                return v;// `fun <A> f(List<A> xs) { for (x in xs) … }`: the element is an A, whatever A is bounded by
            }
            JType[] up = v.upperBounds();
            return up != null && up.length > 0 && up[0] != null ? up[0] : object;
        }
        return t;
    }

    /** a type variable of the project's own code (as opposed to the free variable of a library type, which stands for "anything") */
    static boolean isDeclaredInSource(net.thevpc.jeep.JTypeVariable v) {
        Object d = v.getDeclaration();
        JType owner = null;
        if (d instanceof net.thevpc.jeep.JMethod) {
            owner = ((net.thevpc.jeep.JMethod) d).getDeclaringType();
        } else if (d instanceof JType) {
            owner = (JType) d;
        }
        // (the variable of a source function (`fun <A> …`) has no declaration object; the free variable of a library type belongs to its host class)
        return d == null || owner instanceof net.hl.compiler.core.invokables.JTypeFromHIndex || owner instanceof net.hl.compiler.core.types.HType;
    }

    public static JType findParameterized(JType type, String rawName, int depth) {
        if (type == null || depth > 32) {
            return null;
        }
        JType raw = type.getRawType() == null ? type : type.getRawType();
        if (raw.getName().equals(rawName)) {
            return type;
        }
        for (JType parent : type.getParents()) {
            JType r = findParameterized(parent, rawName, depth + 1);
            if (r != null) {
                return r;
            }
        }
        return null;
    }

    public static ElementTypeAndConstraint resolveIterableComponentType(JType valType, JTypes types) {
        if (valType.isArray()) {
            JType ta = valType;
            return new ElementTypeAndConstraint(
                    (ta.componentType()),
                    InitValueConstraint.ITERABLE
            );
        } else if (types.forName("java.lang.CharSequence").isAssignableFrom(valType)) {
            return new ElementTypeAndConstraint(
                    JTypeUtils.forChar(types),
                    InitValueConstraint.ITERABLE
            );
        } else if (types.forName("net.hl.lang.IntRange").isAssignableFrom(valType)) {
            return new ElementTypeAndConstraint(
                    JTypeUtils.forInt(types),
                    InitValueConstraint.ITERABLE
            );
        } else if (types.forName("java.lang.Iterable").isAssignableFrom(valType)) {
            return new ElementTypeAndConstraint(
                    typeArgumentOf(valType, "java.lang.Iterable", types),
                    InitValueConstraint.ITERABLE
            );
        } else if (types.forName("java.util.Iterator").isAssignableFrom(valType)) {
            return new ElementTypeAndConstraint(
                    typeArgumentOf(valType, "java.util.Iterator", types),
                    InitValueConstraint.ITERATOR
            );
        } else if (types.forName("java.util.stream.BaseStream").isAssignableFrom(valType)) {
            if (types.forName("java.util.stream.Stream").isAssignableFrom(valType)) {
                if (types.forName("java.util.stream.Stream").equals(valType.getRawType())) {
                    JType[] a = valType.getActualTypeArguments();
                    if (a.length == 0) {
                        valType = (JTypeUtils.forObject(types));
                    } else {
                        valType = (JType) a[0];
                    }
                } else {
                    throw new JFixMeLaterException();
                }
            } else if (types.forName("java.util.stream.IntStream").isAssignableFrom(valType)) {
                valType = JTypeUtils.forInt(types);
            } else if (types.forName("java.util.stream.LongStream").isAssignableFrom(valType)) {
                valType = JTypeUtils.forLong(types);
            } else if (types.forName("java.util.stream.DoubleStream").isAssignableFrom(valType)) {
                valType = JTypeUtils.forDouble(types);
            } else {
                throw new JFixMeLaterException();
            }
            return new ElementTypeAndConstraint(
                    valType,
                    InitValueConstraint.ITERATOR
            );
        }
        return null;
    }
}
