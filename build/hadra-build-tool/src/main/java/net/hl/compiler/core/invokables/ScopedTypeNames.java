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
        if (!(name instanceof JTypeName)) {
            // a bounded wildcard written in the text: let the types decide
            return types.forName(name.name());
        }
        JTypeName tn = (JTypeName) name;
        JType base;
        JType v = tn.vars().length == 0 ? variables.apply(tn.rawType().name()) : null;
        if (v != null) {
            base = v;
        } else {
            JType raw = types.forName(tn.rawType().name());
            JTypeNameOrVariable[] args = tn.vars();
            if (args.length > 0) {
                JType[] actual = new JType[args.length];
                for (int i = 0; i < actual.length; i++) {
                    actual[i] = resolve(args[i], variables, types);
                }
                base = raw.parametrize(actual);
            } else {
                base = raw;
            }
        }
        return tn.isArray() ? base.toArray(tn.arrayDimension()) : base;
    }
}
