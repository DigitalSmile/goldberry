package dev.goldberry.compiler.runtime;

/// Exercises the worker's 16 MiB budget at calls and loop joins.
final class ArrayLifetime {
    private ArrayLifetime() {}

    static int replace(int n, int x) {
        int[] current = new int[2_097_152];
        current[0] = x;
        for (int i = 0; i < n; i++) current = advance(current);
        return current[0];
    }

    private static int[] advance(int[] previous) {
        int value = previous[0];
        // Both frames must release the previous array before this allocation.
        int[] next = new int[2_097_152];
        next[0] = value + 1;
        return next;
    }

    static int swap(int n, int x) {
        int[] a = filled(x);
        int[] b = filled(2 * x);
        for (int i = 0; i < n; i++) {
            int[] temp = a;
            a = b;
            b = temp;
            a[0] += filled(i)[0];
        }
        return 100 * a[0] + b[0];
    }

    private static int[] filled(int value) {
        if (value < 0) return null;
        int[] result = new int[1_048_576];
        result[0] = value;
        return result;
    }

    static final class Table {
        private static final int[] VALUES = new int[1_048_576];

        static {
            VALUES[0] = 37;
        }

        static int read(int size, int x) {
            for (int i = 0; i < 4; i++) {
                int[] scratch = new int[size];
                scratch[0] = i;
                x += scratch[0];
            }
            return VALUES[0] + x;
        }
    }
}
