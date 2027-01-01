package dev.goldberry.compiler.runtime;

/// Class identity and metadata shared by the HotSpot and native worker tests.
final class ClassMirrors {
    private static Class<?> saved;
    private static int initialized;

    private ClassMirrors() {}

    interface Marker {}

    static class Failure extends RuntimeException implements Marker {
        static { initialized++; }
    }

    static int run(int op, int x) {
        return switch (op) {
            case 0 -> remember();
            case 1 -> recover();
            case 2 -> primitives();
            case 3 -> arrays(x);
            case 4 -> ownership();
            case 5 -> missing(x);
            default -> -1;
        };
    }

    private static int remember() {
        if (saved != null) return 0;
        saved = Failure.class;
        var matrix = Failure[][].class;
        return saved == matrix.getComponentType().getComponentType()
                && matrix.getTypeName().equals("dev.goldberry.compiler.runtime.ClassMirrors$Failure[][]")
                && matrix.descriptorString().equals("[[Ldev/goldberry/compiler/runtime/ClassMirrors$Failure;")
                && saved.getName().equals("dev.goldberry.compiler.runtime.ClassMirrors$Failure")
                && saved.getSuperclass() == RuntimeException.class && !saved.isInterface()
                && Marker.class.isInterface() && Marker.class.getSuperclass() == null
                && Marker.class.isAssignableFrom(saved) && initialized == 0 ? 1 : 0;
    }

    private static int recover() {
        if (initialized != 0) return 0;
        Throwable failure = new Failure();
        return initialized == 1 && saved == failure.getClass() && saved.equals(Failure.class)
                && Marker.class.isInstance(failure) && !saved.isInstance(null)
                && !saved.isAssignableFrom(RuntimeException.class)
                && saved.getClass() == Class.class && "text".getClass() == String.class
                && failure.getStackTrace()[0].getClass() == StackTraceElement.class ? 1 : 0;
    }

    private static int primitives() {
        return boolean.class == boolean[].class.getComponentType() && byte.class == byte[].class.getComponentType()
                && char.class == char[].class.getComponentType() && short.class == short[].class.getComponentType()
                && int.class == int[].class.getComponentType() && long.class == long[].class.getComponentType()
                && float.class == float[].class.getComponentType() && double.class == double[].class.getComponentType()
                && void.class == Void.TYPE && void.class.isPrimitive() && void.class.getName().equals("void")
                && int.class.isPrimitive() && int.class.getSuperclass() == null && !int.class.isArray()
                && int.class.isAssignableFrom(int.class) && !long.class.isAssignableFrom(int.class)
                && !Object.class.isAssignableFrom(int.class) && !int.class.isInstance("int") ? 1 : 0;
    }

    private static int arrays(int x) {
        Object value = x == 0 ? new byte[1] : x == 1 ? new int[1] : new Failure[1];
        Class<?> type = value.getClass();
        if (!type.isArray() || type.isPrimitive() || type.getSuperclass() != Object.class
                || !type.isInstance(value) || !Cloneable.class.isAssignableFrom(type)) return 0;
        if (x == 0) return type == byte[].class && type.getName().equals("[B") ? 1 : 0;
        if (x == 1) return type == int[].class && !Object[].class.isAssignableFrom(type) ? 1 : 0;
        return type == Failure[].class && type.componentType() == saved
                && type.getName().equals("[Ldev.goldberry.compiler.runtime.ClassMirrors$Failure;")
                && Throwable[].class.isAssignableFrom(type) && Marker[].class.isAssignableFrom(type) ? 1 : 0;
    }

    private static int ownership() {
        var app = ClassMirrors.class;
        return app.getClassLoader() != null && app.getClassLoader() == Failure[].class.getClassLoader()
                && String.class.getClassLoader() == null && int.class.getClassLoader() == null
                && app.getModule() == Failure[].class.getModule() && app.getModule().getName() == null
                && app.getModule().getClassLoader() == app.getClassLoader()
                && app.getModule() != Object.class.getModule() && byte[].class.getModule() == void.class.getModule()
                && String.class.getModule().getName().equals("java.base") ? 1 : 0;
    }

    private static int missing(int x) {
        try {
            if (x == 0) {
                Throwable absent = null;
                absent.getClass();
            } else {
                Object.class.isAssignableFrom(null);
            }
            return 0;
        } catch (NullPointerException failure) {
            return failure.getClass() == NullPointerException.class ? 1 : 0;
        }
    }
}
