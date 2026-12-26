package net.hl.lang;

import java.util.stream.IntStream;

public interface IntRange extends ComparableRange<Integer>, Iterable<Integer> {
    int startValue();
    int endValue();

    boolean isLowerInclusive();
    boolean isLowerExclusive();
    boolean isUpperInclusive();
    boolean isUpperExclusive();

    int lowerValueInclusive();
    int lowerValueExclusive();
    int lowerValue();
    int upperValue();
    int upperValueInclusive();
    int upperValueExclusive();
    boolean reversedOrder();

    IntStream stream();

    int size();

    int[] toIntArray();

    boolean contains(int value);

    /** `case 0..<100` over a `long` subject */
    default boolean contains(long value) {
        return value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE && contains((int) value);
    }

    /** a range is iterable, so it can be the domain of a quantifier or any Iterable parameter */
    @Override
    default java.util.Iterator<Integer> iterator() {
        return stream().iterator();
    }
}
