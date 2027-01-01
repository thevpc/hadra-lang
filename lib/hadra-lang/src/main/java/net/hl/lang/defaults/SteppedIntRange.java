package net.hl.lang.defaults;

import net.hl.lang.IntRange;

import java.util.stream.IntStream;

/** `1..9 step 2` is [1,3,5,7,9]; `1..9 count 3` is [1,5,9]. A reversed range walks down. */
public class SteppedIntRange extends DefaultIntRange {
    private final int[] values;

    private SteppedIntRange(IntRange base, int[] values) {
        super(base.startValue(), base.endValue(), base.isLowerExclusive() && !base.reversedOrder() || base.isUpperExclusive() && base.reversedOrder(),
                base.isUpperExclusive() && !base.reversedOrder() || base.isLowerExclusive() && base.reversedOrder());
        this.values = values;
    }

    public static IntRange step(IntRange base, int step) {
        if (step <= 0) {
            throw new IllegalArgumentException("step must be positive: " + step);
        }
        int lo = base.lowerValueInclusive();
        int hi = base.upperValueInclusive();
        int n = hi < lo ? 0 : (hi - lo) / step + 1;
        int[] v = new int[n];
        for (int i = 0; i < n; i++) {
            v[i] = base.reversedOrder() ? hi - i * step : lo + i * step;
        }
        return new SteppedIntRange(base, v);
    }

    /**
     * `1..9 by 2` is [1,3,5,7,9]; `9..1 by -1` is [9,8,7,6,5,4,3,2,1]. The step sign selects the direction:
     * a step pointing away from the range end gives an empty range, and zero is an error.
     */
    public static IntRange by(IntRange base, int step) {
        if (step == 0) {
            throw new IllegalArgumentException("step must not be zero");
        }
        boolean reversed = base.reversedOrder();
        if ((reversed && step > 0) || (!reversed && step < 0)) {
            return new SteppedIntRange(base, new int[0]);
        }
        int magnitude = Math.abs(step);
        int lo = base.lowerValueInclusive();
        int hi = base.upperValueInclusive();
        int n = hi < lo ? 0 : (hi - lo) / magnitude + 1;
        int[] v = new int[n];
        for (int i = 0; i < n; i++) {
            v[i] = reversed ? hi - i * magnitude : lo + i * magnitude;
        }
        return new SteppedIntRange(base, v);
    }

    public static IntRange count(IntRange base, int count) {
        if (count <= 0) {
            throw new IllegalArgumentException("count must be positive: " + count);
        }
        int lo = base.lowerValueInclusive();
        int hi = base.upperValueInclusive();
        int[] v = new int[count];
        for (int i = 0; i < count; i++) {
            int offset = count == 1 ? 0 : (int) Math.round((double) (hi - lo) * i / (count - 1));
            v[i] = base.reversedOrder() ? hi - offset : lo + offset;
        }
        return new SteppedIntRange(base, v);
    }

    @Override
    public IntStream stream() {
        return IntStream.of(values);
    }

    @Override
    public int size() {
        return values.length;
    }

    @Override
    public int[] toIntArray() {
        return values.clone();
    }

    @Override
    public boolean contains(int value) {
        for (int v : values) {
            if (v == value) {
                return true;
            }
        }
        return false;
    }
}
