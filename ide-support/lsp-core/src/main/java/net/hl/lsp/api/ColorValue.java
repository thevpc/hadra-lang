package net.hl.lsp.api;

import java.util.Objects;

/**
 * Normalized RGBA color with each component in the {@code 0..1} range, matching
 * the LSP {@code Color} value model.
 */
public record ColorValue(double red, double green, double blue, double alpha) {

    public ColorValue {
        red = clamp(red);
        green = clamp(green);
        blue = clamp(blue);
        alpha = clamp(alpha);
    }

    public static ColorValue of(int red, int green, int blue) {
        return of(red, green, blue, 255);
    }

    public static ColorValue of(int red, int green, int blue, int alpha) {
        return new ColorValue(
                clampByte(red) / 255.0,
                clampByte(green) / 255.0,
                clampByte(blue) / 255.0,
                clampByte(alpha) / 255.0);
    }

    public int red8() {
        return toByte(red);
    }

    public int green8() {
        return toByte(green);
    }

    public int blue8() {
        return toByte(blue);
    }

    public int alpha8() {
        return toByte(alpha);
    }

    public int rgb24() {
        return (red8() << 16) | (green8() << 8) | blue8();
    }

    public int argb32() {
        return (alpha8() << 24) | rgb24();
    }

    /**
     * CSS-style hex representation: {@code #RRGGBB}, or {@code #RRGGBBAA} when
     * the color is not fully opaque.
     */
    public String hex() {
        String value = String.format("#%02X%02X%02X", red8(), green8(), blue8());
        if (alpha8() != 255) {
            value += String.format("%02X", alpha8());
        }
        return value;
    }

    public String rgbText() {
        return "rgb(" + red8() + ", " + green8() + ", " + blue8() + ")";
    }

    public String rgbaText() {
        return String.format("rgba(%d, %d, %d, %d)", red8(), green8(), blue8(), alpha8());
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof ColorValue other)) {
            return false;
        }
        return red8() == other.red8()
                && green8() == other.green8()
                && blue8() == other.blue8()
                && alpha8() == other.alpha8();
    }

    @Override
    public int hashCode() {
        return Objects.hash(red8(), green8(), blue8(), alpha8());
    }

    private static double clamp(double value) {
        if (!Double.isFinite(value)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, value));
    }

    private static int clampByte(int value) {
        return Math.max(0, Math.min(255, value));
    }

    private static int toByte(double value) {
        return (int) Math.round(clamp(value) * 255.0);
    }
}
