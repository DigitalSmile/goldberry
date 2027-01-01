package dev.goldberry.compiler.runtime;

/// One worker exercises repeated entry, class initialization and protected calls.
final class WorkerState {
    private static final int[] TABLE = new int[1];
    private static int total;
    private static int cleanups;
    private static ArithmeticException saved;

    private WorkerState() {}

    static int run(int op, int x) {
        return switch (op) {
            case 0 -> ++TABLE[0] * 100 + (total += x);
            case 1 -> ordered(x);
            case 2 -> rethrow(x);
            case 3 -> replace(x);
            case 4 -> catchNull();
            case 5 -> initialize();
            case 6 -> OtherBroken.read();
            case 7 -> divide(x);
            case 8 -> exhaust(x);
            case 9 -> explicit();
            case 10 -> throw null;
            case 11 -> cleanups;
            case 12 -> index(x);
            case 13 -> override(x);
            case 14 -> constructError();
            case 15 -> x == 0 ? Left.value : Right.value;
            case 16 -> Child.read();
            case 17 -> rotate(x);
            default -> -1;
        };
    }

    private static int rotate(int x) {
        var type = Integer.TYPE;
        pressure();
        if (type == null || type != int.class || type == (Object) Long.TYPE || "int".equals(type)) return -1;
        return Integer.rotateLeft(x, 1);
    }

    static int divide(int divisor) {
        return 42 / divisor;
    }

    private static int ordered(int divisor) {
        try {
            return divide(divisor);
        } catch (ArithmeticException _) {
            return 42;
        } catch (RuntimeException _) {
            return -1;
        }
    }

    private static int pressure() {
        return new int[2048].length;
    }

    private static int rethrow(int divisor) {
        try {
            try {
                return divide(divisor);
            } catch (ArithmeticException failure) {
                pressure();
                saved = failure;
                throw failure;
            } finally {
                cleanups++;
                pressure();
            }
        } catch (ArithmeticException again) {
            pressure();
            return again == saved ? 77 : -1;
        }
    }

    private static int replace(int size) {
        int[] values = {44};
        try {
            values = new int[size];
            return 44 / size;
        } catch (RuntimeException _) {
            pressure();
            return values.length == 0 ? 33 : values[0];
        }
    }

    private static int catchNull() {
        try {
            throw null;
        } catch (NullPointerException _) {
            return 66;
        }
    }

    static class Broken {
        static int value = divide(0);
        static int read() { return value; }
    }

    static class OtherBroken {
        static int value = divide(0);
        static int read() { return value; }
    }

    static class Left {
        static int value = Right.value + 1;
    }

    static class Right {
        static int value = Left.value + 1;
    }

    static class Child extends OtherBroken {
        static int read() { return 9; }
    }

    private static int initialize() {
        try {
            return Broken.read();
        } catch (ExceptionInInitializerError _) {
            return 7;
        } catch (NoClassDefFoundError _) {
            return 8;
        }
    }

    private static int exhaust(int size) {
        try {
            return new int[size].length;
        } catch (OutOfMemoryError _) {
            return 55;
        }
    }

    private static int explicit() {
        var original = new ArithmeticException();
        try {
            throw original;
        } catch (RuntimeException failure) {
            return original == failure ? 91 : -1;
        }
    }

    private static int index(int x) {
        int[] values = x < 0 ? null : TABLE;
        try {
            return values[x];
        } catch (IndexOutOfBoundsException | NullPointerException _) {
            return 32;
        }
    }

    private static int override(int x) {
        try {
            return divide(x);
        } finally {
            if (x == 0) return 127;
        }
    }

    private static int constructError() {
        new OutOfMemoryError();
        return 42;
    }
}
