package net.hl.lang.ext;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/** The everyday collection helpers a script expects without a stream: `xs.filter(x -> …)`, `xs.map(…)`, `xs.join(", ")`, `ns.sum()`. */
public class CollectionExtensions {
    public static <T> List<T> filter(Collection<T> items, Predicate<T> keep) {
        List<T> out = new ArrayList<>();
        for (T item : items) {
            if (keep.test(item)) {
                out.add(item);
            }
        }
        return out;
    }

    public static <T, R> List<R> map(Collection<T> items, Function<T, R> f) {
        List<R> out = new ArrayList<>(items.size());
        for (T item : items) {
            out.add(f.apply(item));
        }
        return out;
    }

    public static String join(Collection<?> items, String separator) {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (Object item : items) {
            if (!first) {
                sb.append(separator);
            }
            first = false;
            sb.append(item);
        }
        return sb.toString();
    }
}
