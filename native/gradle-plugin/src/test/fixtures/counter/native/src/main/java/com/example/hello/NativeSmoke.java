package com.example.hello;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;

import dev.goldberry.bind.runtime.BoundModel;

/// Exercises the standalone counter with registrations from three metadata sources.
public final class NativeSmoke {

    public static void main(String[] args) throws ReflectiveOperationException, IOException {
        if (args.length == 1) {
            Hello.main(args);
            return;
        }
        var app = new Hello();
        boolean expectWoven = args[0].equals("--woven");
        for (var model : app.models()) {
            if (BoundModel.class.isInstance(model) != expectWoven) {
                throw new AssertionError("Unexpected weaving for " + model.getClass().getName());
            }
        }
        app.verifyCounter(Integer.parseUnsignedInt(args[3], 16), args[4]);
        var message = Class.forName(args[1]);
        var registered = message.getDeclaredMethod(args[2]).invoke(null);
        var external = message.getDeclaredMethod("external").invoke(null);
        try (var resource = NativeSmoke.class.getResourceAsStream(args[5])) {
            if (resource == null) {
                throw new AssertionError("Missing smoke resource " + args[5]);
            }
            var text = new String(resource.readAllBytes(), UTF_8).strip();
            System.out.printf("Counter smoke passed [%s, %s, %s]%n", registered, external, text);
        }
    }

    public static final class Message {
        public static String original() {
            return "original registration";
        }

        public static String revised() {
            return "revised registration";
        }

        public static String external() {
            return "external registration";
        }
    }
}
