package dev.goldberry.prototype;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarFile;

/// The JVM can discover bindings reflectively. Both Counter classes need woven bindings in Native Image.
final class CounterJar {
    public static void main(String[] args) throws IOException {
        check(Path.of(args[0]));
    }

    static void check(Path path) throws IOException {
        try (var jar = new JarFile(path.toFile())) {
            for (var type : List.of("Counter", "Counter$Commands")) {
                var entry = jar.getJarEntry("com/example/hello/" + type + ".class");
                if (entry == null) throw new IOException("Missing " + type + " in " + path);
                try (var input = jar.getInputStream(entry)) {
                    if (!woven(input.readAllBytes())) {
                        throw new IOException("Unwoven " + type + " in " + path
                                + ". Run goldberryNativeApplicationJar and use build/goldberry/native-application/hello.jar");
                    }
                }
            }
        }
    }

    static boolean woven(byte[] bytes) {
        return ClassFile.of().parse(bytes).interfaces().stream()
                .anyMatch(type -> type.asInternalName().equals("dev/goldberry/bind/runtime/BoundModel"));
    }
}
