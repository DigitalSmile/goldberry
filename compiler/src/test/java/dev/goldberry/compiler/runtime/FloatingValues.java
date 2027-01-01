package dev.goldberry.compiler.runtime;

/// Floating-point cases shared by the HotSpot and worker tests.
final class FloatingValues {
    private static float single;
    private static double wide;
    private static Failure saved;

    private FloatingValues() {}

    static final class Failure extends RuntimeException {
        final float value;
        final double other;

        Failure(float value, double other) {
            this.value = value;
            this.other = other;
        }
    }

    static int run(int op, int x) {
        return switch (op) {
            case 0 -> {
                single = Float.intBitsToFloat(x);
                wide = Double.longBitsToDouble(x);
                saved = new Failure(Float.intBitsToFloat(0x7fc00000 | x),
                        Double.longBitsToDouble(0x7ff8000000000000L | x));
                yield 1;
            }
            case 1 -> fields();
            case 2 -> zeros(x);
            case 3 -> products(x);
            case 4 -> remainder(x);
            case 5 -> rounding(x);
            case 6 -> 1 / ((int) (float) x - 16_777_216);
            default -> -1;
        };
    }

    private static int fields() {
        float f = saved.value;
        double d = saved.other;
        return Float.floatToRawIntBits(single * 2) == 2 && Double.doubleToRawLongBits(wide * 2) == 2
                && Float.floatToRawIntBits(f) == 0x7fc00001 && Float.floatToIntBits(f) == 0x7fc00000
                && Double.doubleToRawLongBits(d) == 0x7ff8000000000001L
                && Double.doubleToLongBits(d) == 0x7ff8000000000000L
                && !(f >= 0) && !(0 >= d) && !(d < 0) && !(0 < f) && (int) f == 0 && (long) d == 0
                && Float.floatToIntBits(Math.min(1f, f)) == 0x7fc00000
                && Double.doubleToLongBits(Math.max(d, 1.0)) == 0x7ff8000000000000L ? 1 : 0;
    }

    private static int zeros(int x) {
        float f = x == 0 ? 0.0f : -0.0f;
        double d = x == 0 ? -0.0 : 0.0;
        return f == d && 1f / f == (x == 0 ? Float.POSITIVE_INFINITY : Float.NEGATIVE_INFINITY)
                && 1.0 / d == (x == 0 ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY)
                && Float.floatToRawIntBits(Math.min(f, -f)) == Integer.MIN_VALUE
                && Float.floatToRawIntBits(Math.max(f, -f)) == 0
                && Double.doubleToRawLongBits(Math.min(d, -d)) == Long.MIN_VALUE
                && Double.doubleToRawLongBits(Math.max(d, -d)) == 0 ? 1 : 0;
    }

    private static float product(float a, float b) { return a * b - 1f; }
    private static double product(double a, double b) { return a * b - 1.0; }

    private static int products(int x) {
        float f = x * 0x1p-13f;
        double d = x * 0x1p-27;
        return product(1f + f, 1f - f) == 0f && Math.fma(1f + f, 1f - f, -1f) == -0x1p-26f
                && product(1.0 + d, 1.0 - d) == 0.0 && Math.fma(1.0 + d, 1.0 - d, -1.0) == -0x1p-54 ? 1 : 0;
    }

    private static int remainder(int x) {
        float f = -5.5f % x;
        double d = -5.5 % x;
        if (x != 0) return f == -1.5f && d == -1.5 ? 1 : 0;
        return f != f && d != d && (int) (1f / x) == Integer.MAX_VALUE
                && (long) (-1.0 / x) == Long.MIN_VALUE && (byte) (1.0 / x) == -1 ? 1 : 0;
    }

    private static int rounding(int x) {
        long integral = (1L << 53) + (x & 1);
        return (double) (float) x == 16_777_216.0 && (float) (x * 0x1p-24) == 1f
                && (double) integral == 0x1p53 ? 1 : 0;
    }
}
