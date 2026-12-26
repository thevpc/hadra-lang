package net.hl.lang.ext;

import net.hl.lang.IntToDoubleFunction;

import java.util.Arrays;

/** `long[4] q(0)` allocates and fills; `long[12] m((i) -> i * 100L)` generates (the `int` forms live in {@link IntExtensions}). */
public class FillExtensions {
    public static long[] newPrimitiveLongArray(int size, long value) {
        long[] v = new long[size];
        Arrays.fill(v, value);
        return v;
    }

    public static long[] newPrimitiveLongArray(int size, java.util.function.IntToLongFunction filler) {
        long[] v = new long[size];
        for (int i = 0; i < size; i++) {
            v[i] = filler.applyAsLong(i);
        }
        return v;
    }

    public static double[] newPrimitiveDoubleArray(int size, double value) {
        double[] v = new double[size];
        Arrays.fill(v, value);
        return v;
    }

    public static double[] newPrimitiveDoubleArray(int size, IntToDoubleFunction filler) {
        double[] v = new double[size];
        for (int i = 0; i < size; i++) {
            v[i] = filler.applyAsDouble(i);
        }
        return v;
    }

    public static float[] newPrimitiveFloatArray(int size, float value) {
        float[] v = new float[size];
        Arrays.fill(v, value);
        return v;
    }

    public static short[] newPrimitiveShortArray(int size, short value) {
        short[] v = new short[size];
        Arrays.fill(v, value);
        return v;
    }

    public static byte[] newPrimitiveByteArray(int size, byte value) {
        byte[] v = new byte[size];
        Arrays.fill(v, value);
        return v;
    }

    public static char[] newPrimitiveCharArray(int size, char value) {
        char[] v = new char[size];
        Arrays.fill(v, value);
        return v;
    }

    public static boolean[] newPrimitiveBooleanArray(int size, boolean value) {
        boolean[] v = new boolean[size];
        Arrays.fill(v, value);
        return v;
    }

    /** `a[1..3]` on a `long[]`: a copy of the slice, a reversed range reads backwards */
    public static long[] getAt(long[] array, net.hl.lang.IntRange range) {
        int from = range.lowerValueInclusive();
        int to = range.upperValueExclusive();
        if (from >= to) {
            return new long[0];
        }
        if (range.reversedOrder()) {
            long[] a = new long[to - from];
            for (int i = 0; i < a.length; i++) {
                a[i] = array[to - i - 1];
            }
            return a;
        }
        return Arrays.copyOfRange(array, from, to);
    }

    public static double[] getAt(double[] array, net.hl.lang.IntRange range) {
        int from = range.lowerValueInclusive();
        int to = range.upperValueExclusive();
        if (from >= to) {
            return new double[0];
        }
        if (range.reversedOrder()) {
            double[] a = new double[to - from];
            for (int i = 0; i < a.length; i++) {
                a[i] = array[to - i - 1];
            }
            return a;
        }
        return Arrays.copyOfRange(array, from, to);
    }

    public static long sum(long[] array) {
        long s = 0;
        for (long v : array) {
            s += v;
        }
        return s;
    }

    public static double sum(double[] array) {
        double s = 0;
        for (double v : array) {
            s += v;
        }
        return s;
    }
}
