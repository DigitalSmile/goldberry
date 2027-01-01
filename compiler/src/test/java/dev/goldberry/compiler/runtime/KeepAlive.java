package dev.goldberry.compiler.runtime;

/// The caller's array must survive a collection in the helper.
public final class KeepAlive {
    private KeepAlive() {}

    /// Returns twice `x` for one element and `x` for longer arrays.
    public static int run(int n, int x) {
        int[] first = new int[n];
        first[0] = x;
        int other = helper(n, x);
        return first[0] + other;
    }

    static int helper(int n, int x) {
        int[] second = new int[n];
        second[n - 1] = x;
        return second[0];
    }

    // Reusing the allocation site must not lose the array held only by a loop phi.
    static int loop(int n, int x) {
        int[] first = null;
        for (int i = 0; i < n; i++) {
            int[] next = new int[262144];
            next[0] = x + i;
            if (i == 0) first = next;
        }
        return read(first, n);
    }

    static int read(int[] first, int n) {
        int[] last = new int[n];
        return first[0] + last.length;
    }
}
