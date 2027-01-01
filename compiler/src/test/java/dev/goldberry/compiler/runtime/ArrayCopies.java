package dev.goldberry.compiler.runtime;

/// Shared HotSpot and worker cases for System.arraycopy and array clone.
final class ArrayCopies {
    private ArrayCopies() {}

    static int run(int op, int x) {
        return switch (op) {
            case 0 -> right();
            case 1 -> left();
            case 2 -> range(x, 0, 1);
            case 3 -> range(0, x, 1);
            case 4 -> range(0, 0, x);
            case 5 -> range(2, 2, x);
            case 6 -> wrongKind(x);
            case 7 -> missing(x);
            case 8 -> cloneUnderPressure(x);
            case 9 -> checked(x);
            case 10 -> references();
            case 11 -> narrowed();
            case 12 -> mixed(x);
            case 13 -> nonArray(x);
            default -> -1;
        };
    }

    private static int right() {
        int[] values = {1, 2, 3, 4};
        System.arraycopy(values, 0, values, 1, 3);
        return values[0] * 1000 + values[1] * 100 + values[2] * 10 + values[3];
    }

    private static int left() {
        byte[] source = {1, -2, 3, 4};
        var copy = source.clone();
        System.arraycopy(copy, 1, copy, 0, 3);
        return copy != source && source[0] == 1 && copy[0] == -2 && copy[1] == 3 && copy[2] == 4 && copy[3] == 4 ? 1 : 0;
    }

    private static int range(int from, int to, int count) {
        int[] target = {7, 8};
        try {
            System.arraycopy(new int[]{1, 2}, from, target, to, count);
            return target[0] * 10 + target[1];
        } catch (IndexOutOfBoundsException _) {
            return -(target[0] * 10 + target[1]);
        }
    }

    private static int wrongKind(int x) {
        try {
            if (x == 0) System.arraycopy(new int[1], 0, new byte[1], 0, 0);
            else System.arraycopy(new Throwable[1], 0, new int[1], 0, x);
            return 0;
        } catch (ArrayStoreException _) {
            return 1;
        }
    }

    private static int missing(int x) {
        int[] absent = null;
        try {
            if (x == 0) System.arraycopy(absent, -1, new int[1], 0, 0);
            else if (x == 1) System.arraycopy(new int[1], 0, absent, -1, 0);
            else return absent.clone().length;
            return 0;
        } catch (NullPointerException _) {
            return 1;
        }
    }

    private static int cloneUnderPressure(int n) {
        int[] source = new int[n];
        source[n - 1] = 42;
        int ignored = new int[1280].length;
        try {
            var copy = source.clone();
            return copy[copy.length - 1];
        } catch (OutOfMemoryError _) {
            return -5;
        }
    }

    private static int checked(int count) {
        var old = new IllegalStateException();
        var first = new ArithmeticException();
        Throwable[] source = {old, first, null, new Error(), first};
        Throwable[] target = new RuntimeException[]{old, old, old, old, old};
        int result = 1;
        try {
            System.arraycopy(source, 1, target, 1, count);
        } catch (ArrayStoreException _) {
            result = 2;
        }
        return target[0] == old && target[1] == first && target[2] == null
                && target[3] == old && target[4] == old ? result : 0;
    }

    private static int references() {
        var first = new ArithmeticException();
        var second = new IllegalStateException();
        Throwable[] source = new RuntimeException[]{first, second, null};
        var copy = source.clone();
        System.arraycopy(copy, 0, copy, 1, 2);
        if (source == copy || source[1] != second || source[2] != null
                || copy[0] != first || copy[1] != first || copy[2] != second) return 0;
        try {
            copy[0] = new Error();
            return 0;
        } catch (ArrayStoreException _) {
            return copy[0] == first ? 1 : 0;
        }
    }

    static class Failure extends RuntimeException {}
    static class Child extends Failure {}

    private static int narrowed() {
        var child = new Child();
        Object[] source = {child, new int[0]};
        Object[] target = new Failure[2];
        try {
            System.arraycopy(source, 0, target, 0, 2);
            return 0;
        } catch (ArrayStoreException _) {
            return target[0] == child && target[1] == null && target.clone() instanceof Failure[] ? 1 : 0;
        }
    }

    private static int mixed(int x) {
        Object source = x == 0 ? new int[]{42} : new byte[]{1};
        int[] destination = new int[1];
        System.arraycopy(source, 0, destination, 0, 1);
        return destination[0];
    }

    private static int nonArray(int x) {
        try {
            System.arraycopy("text", 0, x == 0 ? null : new int[0], 0, 0);
            return 0;
        } catch (NullPointerException _) {
            return 1;
        } catch (ArrayStoreException _) {
            return 2;
        }
    }
}
