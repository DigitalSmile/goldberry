package dev.goldberry.compiler.runtime;

/// One application can carry a failure and its original Java frames across workers.
final class ThrowableDetails {
    static class Problem extends RuntimeException {
        private final int code;

        Problem(String message, int code, Throwable cause) {
            super(message, cause);
            this.code = code;
        }

        int code() { return code; }
    }

    static final class Failure extends Problem {
        final int[] values;

        private Failure(int code, Throwable cause) {
            super("invalid record", code, cause);
            values = new int[]{code + 1};
        }
    }

    static class BrokenRead {
        static int value = fail(11);
    }

    static class BrokenWrite {
        static int value = fail(12);
    }

    private static Problem saved;

    static int fail(int x) {
        var problem = new Failure(x, new IllegalArgumentException("invalid input"));
        problem.addSuppressed(new IllegalStateException("cleanup failed"));
        throw problem;
    }

    static int run(int operation, int x) {
        return switch (operation) {
            case 0 -> capture(x);
            case 1 -> inspect();
            case 2 -> fail(x);
            case 3 -> read(x);
            case 4 -> write(x);
            case 5 -> chain();
            case 6 -> throw saved;
            case 7 -> checked(x);
            case 8 -> override();
            case 9 -> customError();
            case 10 -> throw new ExceptionInInitializerError(new IllegalArgumentException("cause"));
            case 11 -> quiet();
            default -> -1;
        };
    }

    private static int capture(int x) {
        try {
            return fail(x);
        } catch (Problem problem) {
            saved = problem;
            return problem.code();
        } catch (RuntimeException _) {
            return -2;
        }
    }

    private static int inspect() {
        if (!(saved instanceof Failure failure)) return -3;
        if (!failure.getMessage().equals("invalid record")) return -4;
        if (!failure.getCause().getMessage().equals("invalid input")) return -5;
        var suppressed = failure.getSuppressed();
        if (suppressed.length != 1 || !suppressed[0].getMessage().equals("cleanup failed")) return -6;
        var trace = failure.getStackTrace();
        if (!trace[0].getMethodName().equals("fail") || !trace[0].getFileName().equals("ThrowableDetails.java")
                || trace[0].getLineNumber() <= 0 || !trace[1].getMethodName().equals("capture")) return -7;
        return failure.code() + failure.values[0];
    }

    private static int read(int x) {
        try {
            return BrokenRead.value;
        } catch (ExceptionInInitializerError failed) {
            return failed.getCause() instanceof Failure ? x + 1 : -8;
        } catch (NoClassDefFoundError _) {
            return x + 2;
        }
    }

    private static int write(int x) {
        try {
            BrokenWrite.value = x;
            return -9;
        } catch (ExceptionInInitializerError failed) {
            return failed.getCause() instanceof Failure ? x + 3 : -10;
        } catch (NoClassDefFoundError _) {
            return x + 4;
        }
    }

    private static int chain() {
        var cause = new IllegalArgumentException("invalid");
        var outer = new RuntimeException(cause);
        if (!outer.getMessage().equals("java.lang.IllegalArgumentException: invalid")) return -11;
        var second = new RuntimeException("hello");
        second.initCause(outer);
        try {
            second.addSuppressed(second);
            return -12;
        } catch (IllegalArgumentException _) {
            return second.getCause() == outer ? second.getMessage().length() : -13;
        }
    }

    static final class Checked extends Exception {
        Checked() { super("checked"); }
    }

    private static void raise() throws Checked { throw new Checked(); }

    private static int checked(int x) {
        try {
            raise();
            return -14;
        } catch (Checked error) {
            return x + error.getMessage().length();
        }
    }

    static final class Specific extends RuntimeException {
        @Override public String getMessage() { return "overridden"; }
    }

    private static int override() {
        Throwable value = new Specific();
        return value.getMessage().length();
    }

    static final class Fatal extends Error {}
    static class Holder {
        static int value = fatal();
        static int fatal() { throw new Fatal(); }
    }

    private static int customError() {
        try {
            return Holder.value;
        } catch (Fatal error) {
            var trace = error.getStackTrace();
            return trace[2].getMethodName().equals("customError") ? 99 : -15;
        }
    }

    private static final class Quiet extends RuntimeException {
        private final int value;
        Quiet(int value) {
            super("silent", null, false, false);
            this.value = value;
        }
    }

    private static int quiet() {
        var error = new Quiet(17);
        error.addSuppressed(new Exception());
        return error.value - error.getSuppressed().length - error.getStackTrace().length;
    }
}
