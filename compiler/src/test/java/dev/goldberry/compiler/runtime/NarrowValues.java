package dev.goldberry.compiler.runtime;

/// Narrow fields, calls and arrays shared by the HotSpot and worker tests.
final class NarrowValues {
    private static byte octet;
    private static short word;
    private static char unit;
    private static boolean odd;
    private static Failure saved;

    private NarrowValues() {}

    static final class Failure extends RuntimeException {
        final byte octet;
        final short word;
        final char unit;
        final boolean odd;

        Failure(byte octet, short word, char unit, boolean odd) {
            this.octet = octet;
            this.word = word;
            this.unit = unit;
            this.odd = odd;
        }
    }

    static int run(int op, int x) {
        return switch (op) {
            case 0 -> {
                saved = new Failure((byte) x, (short) x, (char) x, (x & 1) != 0);
                octet = next(saved.octet);
                word = next(saved.word);
                unit = next(saved.unit);
                odd = !saved.odd;
                yield 1;
            }
            case 1 -> matches(x, saved.octet, saved.word, saved.unit, saved.odd)
                    && matches(x + 1, octet, word, unit, odd) ? 1 : 0;
            case 2 -> arrays(x);
            case 3 -> mismatched(x);
            default -> -1;
        };
    }

    private static byte next(byte value) { return ++value; }
    private static short next(short value) { return ++value; }
    private static char next(char value) { return ++value; }

    private static boolean matches(int x, int b, int s, int c, boolean flag) {
        return b == x << 24 >> 24 && s == x << 16 >> 16 && c == (x & 0xffff) && flag == ((x & 1) != 0);
    }

    private static int arrays(int x) {
        byte[] bytes = {(byte) x, 0};
        short[] shorts = {(short) x, 0};
        char[] chars = {(char) x, 0};
        boolean[] flags = {(x & 1) != 0, (x & 1) == 0};
        var b = bytes.clone();
        var s = shorts.clone();
        var c = chars.clone();
        var z = flags.clone();
        System.arraycopy(bytes, 0, b, 1, 1);
        System.arraycopy(shorts, 0, s, 1, 1);
        System.arraycopy(chars, 0, c, 1, 1);
        System.arraycopy(flags, 0, z, 1, 1);
        return b.getClass() == byte[].class && s.getClass() == short[].class
                && c.getClass() == char[].class && z.getClass() == boolean[].class
                && matches(x, b[0], s[0], c[0], z[0]) && matches(x, b[1], s[1], c[1], z[1])
                && bytes[1] == 0 && shorts[1] == 0 && chars[1] == 0 && flags[1] != z[1] ? 1 : 0;
    }

    private static int mismatched(int x) {
        try {
            if (x == 0) System.arraycopy(new boolean[1], 0, new byte[1], 0, 1);
            else System.arraycopy(new char[1], 0, new short[1], 0, 1);
            return 0;
        } catch (ArrayStoreException _) {
            return 1;
        }
    }
}
