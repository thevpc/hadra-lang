package net.hl.lang.ext;

/**
 * Array literals ({@code [1,2,3]}) are boxed arrays; a declaration with a primitive array type converts them.
 * The compiler looks the conversion up by name: {@code newPrimitive<Type>Array(Boxed[])}. A null element is an
 * error, as it would be for an unboxing in Java.
 */
public class PrimitiveArrayExtensions {
    public static int[] newPrimitiveIntArray(Integer[] a) {
        int[] r = new int[a.length];
        for (int i = 0; i < r.length; i++) {
            r[i] = a[i];
        }
        return r;
    }

    public static long[] newPrimitiveLongArray(Long[] a) {
        long[] r = new long[a.length];
        for (int i = 0; i < r.length; i++) {
            r[i] = a[i];
        }
        return r;
    }

    public static double[] newPrimitiveDoubleArray(Double[] a) {
        double[] r = new double[a.length];
        for (int i = 0; i < r.length; i++) {
            r[i] = a[i];
        }
        return r;
    }

    public static float[] newPrimitiveFloatArray(Float[] a) {
        float[] r = new float[a.length];
        for (int i = 0; i < r.length; i++) {
            r[i] = a[i];
        }
        return r;
    }

    public static short[] newPrimitiveShortArray(Short[] a) {
        short[] r = new short[a.length];
        for (int i = 0; i < r.length; i++) {
            r[i] = a[i];
        }
        return r;
    }

    public static byte[] newPrimitiveByteArray(Byte[] a) {
        byte[] r = new byte[a.length];
        for (int i = 0; i < r.length; i++) {
            r[i] = a[i];
        }
        return r;
    }

    public static char[] newPrimitiveCharArray(Character[] a) {
        char[] r = new char[a.length];
        for (int i = 0; i < r.length; i++) {
            r[i] = a[i];
        }
        return r;
    }

    public static boolean[] newPrimitiveBooleanArray(Boolean[] a) {
        boolean[] r = new boolean[a.length];
        for (int i = 0; i < r.length; i++) {
            r[i] = a[i];
        }
        return r;
    }

}
