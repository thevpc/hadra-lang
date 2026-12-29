package net.hl.compiler.core.invokables;

import net.thevpc.jeep.*;

import java.util.function.Function;

/**
 * Resolves the type names the index stores as text ({@code java.util.List<T>}, {@code T[]}) when some of the names
 * are type variables of the method or class being rebuilt, which {@code JTypes.forName} cannot know.
 */
final class ScopedTypeNames {
    private ScopedTypeNames() {
    }

    static JType resolve(String text, Function<String, JType> variables, JTypes types) {
        if (text.indexOf('<') < 0 && text.indexOf('[') < 0) {
            JType v = variables.apply(text);
            return v != null ? v : types.forName(text);
        }
        return resolve(types.parseName(text), variables, types);
    }

    static JType resolve(JTypeNameOrVariable name, Function<String, JType> variables, JTypes types) {
        return resolve(name, variables, null, types);
    }

    /** {@code typeLookup} resolves the other names (imports, the project's own classes); without it they are looked up by full name */
    static JType resolve(JTypeNameOrVariable name, Function<String, JType> variables, Function<String, JType> typeLookup, JTypes types) {
        if (name instanceof net.thevpc.jeep.core.types.JTypeNameBounded) {
            // `? extends CharSequence` written in the text: a wildcard with its bounds (which may mention variables too)
            net.thevpc.jeep.core.types.JTypeNameBounded b = (net.thevpc.jeep.core.types.JTypeNameBounded) name;
            JTypeName[] lower = b.getLowerBound() == null ? new JTypeName[0] : b.getLowerBound();
            JTypeName[] upper = b.getUpperBound() == null ? new JTypeName[0] : b.getUpperBound();
            JType[] lowerTypes = new JType[lower.length];
            for (int i = 0; i < lower.length; i++) {
                lowerTypes[i] = resolve(lower[i], variables, typeLookup, types);
            }
            JType[] upperTypes = new JType[upper.length];
            for (int i = 0; i < upper.length; i++) {
                upperTypes[i] = resolve(upper[i], variables, typeLookup, types);
            }
            return ((net.thevpc.jeep.impl.JTypesSPI) types).createVarType0(b.name(), lowerTypes, upperTypes, null);
        }
        if (!(name instanceof JTypeName)) {
            return types.forName(name.name());
        }
        JTypeName tn = (JTypeName) name;
        JType base;
        JType v = tn.vars().length == 0 ? variables.apply(tn.rawType().name()) : null;
        if (v != null) {
            base = v;
        } else {
            JType raw = typeLookup == null ? null : typeLookup.apply(tn.rawType().name());
            if (raw == null) {
                raw = types.forName(tn.rawType().name());
            }
            JTypeNameOrVariable[] args = tn.vars();
            if (args.length > 0) {
                JType[] actual = new JType[args.length];
                for (int i = 0; i < actual.length; i++) {
                    actual[i] = resolve(args[i], variables, typeLookup, types);
                }
                base = raw.parametrize(actual);
            } else {
                base = raw;
            }
        }
        return tn.isArray() ? base.toArray(tn.arrayDimension()) : base;
    }
}
