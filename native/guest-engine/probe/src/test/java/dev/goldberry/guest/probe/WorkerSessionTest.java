package dev.goldberry.guest.probe;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/// Drives the control pipe across a process boundary. A fake engine
/// isolates protocol errors and failures from the real boot fixtures.
final class WorkerSessionTest implements AutoCloseable {
    private final EngineChecks.Worker worker;
    private final BufferedReader events;
    private final OutputStream commands;
    private int sent;
    private int received;

    public static void main(String[] args) throws IOException, InterruptedException {
        if (args[0].equals("engine")) {
            simulate(args[1]);
            return;
        }
        Class<?> entry = args[0].equals("real") ? EngineWorker.class : WorkerSessionTest.class;
        if (!EngineWorkerTest.checks(entry).session("test", args[1])) {
            System.exit(1);
        }
    }

    private static void simulate(String scenario) throws IOException {
        if (scenario.equals("unsupported")) {
            System.out.println("ACCELERATOR_UNAVAILABLE");
            return;
        }
        System.out.println(scenario.equals("incompatible") ? "2 X86_64,TCG" : "1 X86_64,TCG");
        if (System.in.read() == 'S') {
            if (scenario.equals("crash")) {
                System.exit(33);
            }
            System.out.write(scenario.equals("bad-serial") ? '!' : 'R');
            System.out.flush();
            int stop = System.in.read();
            if (!scenario.equals("no-echo")) {
                System.out.write(stop);
                System.out.flush();
            }
        }
    }

    static void check() throws IOException, InterruptedException {
        lifecycle("fake", "ok");
        try (var client = new WorkerSessionTest("fake", "inspect")) {
            client.send("STOP");
            client.expect("CAPABILITIES 1 X86_64,TCG");
            client.expect("STATE CLOSING");
            client.finish(true);
        }
        for (var request : new String[]{"GBW/2 test 1 START", "GBW/1 wrong 1 START", "GBW/1 test 2 START",
                "GBW/1 test 1 EXEC", "a".repeat(129), "GBW/1 test 1 START\0"}) {
            try (var client = new WorkerSessionTest("fake", "ok")) {
                client.write(request);
                client.fail("INVALID_REQUEST");
            }
        }
        try (var client = new WorkerSessionTest("fake", "incompatible")) {
            client.fail("RUNTIME_PACKAGE_INCOMPATIBLE");
        }
        try (var client = new WorkerSessionTest("fake", "unsupported")) {
            client.fail("ACCELERATOR_UNAVAILABLE");
        }
        try (var client = new WorkerSessionTest("fake", "crash")) {
            client.start();
            client.fail("NATIVE_WORKER_EXITED");
        }
        try (var client = new WorkerSessionTest("fake", "bad-serial")) {
            client.start();
            client.fail("INVALID_SERIAL_REPLY");
        }
        try (var client = new WorkerSessionTest("fake", "no-echo")) {
            client.ready();
            client.send("STOP");
            client.expect("STATE STOPPING");
            client.fail("NATIVE_WORKER_EXITED");
        }
        try (var client = new WorkerSessionTest("fake", "ok")) {
            client.ready();
            client.commands.close();
            client.fail("CLIENT_DISCONNECTED");
        }
        System.out.println("Worker protocol, capability checks, disconnect and failure handling passed");
    }

    static void real(String profile) throws IOException, InterruptedException {
        lifecycle("real", profile);
        System.out.println(profile + " controlled shutdown and cancellation passed");
    }

    private static void lifecycle(String kind, String profile) throws IOException, InterruptedException {
        try (var stopped = new WorkerSessionTest(kind, profile);
                var cancelled = new WorkerSessionTest(kind, profile)) {
            stopped.ready();
            cancelled.ready();
            cancelled.send("CANCEL");
            cancelled.fail("CANCELLED");
            stopped.send("PING");
            stopped.expect("PONG READY");
            stopped.send("STOP");
            stopped.expect("STATE STOPPING");
            stopped.finish(true);
        }
    }

    private WorkerSessionTest(String kind, String profile) throws IOException {
        worker = EngineWorkerTest.checks(WorkerSessionTest.class).start(kind, profile);
        events = worker.process().inputReader(StandardCharsets.US_ASCII);
        commands = worker.process().getOutputStream();
        if (!profile.equals("incompatible") && !profile.equals("unsupported") && !profile.equals("inspect")) {
            var features = profile.equals("arm-tcg") ? "AARCH64,TCG(,HVF)?,VMAPPLE" : "X86_64,TCG";
            expect("CAPABILITIES 1 " + features);
        }
    }

    private void send(String command) throws IOException {
        write("GBW/1 test " + (++sent) + " " + command);
    }

    private void write(String line) throws IOException {
        commands.write((line + "\n").getBytes(StandardCharsets.US_ASCII));
        commands.flush();
    }

    private void expect(String message) throws IOException {
        var expected = "GBW/1 test " + (++received) + " " + message;
        var actual = events.readLine();
        if (actual == null || !actual.matches(expected)) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }

    private void start() throws IOException {
        send("START");
        expect("STATE STARTING");
    }

    private void ready() throws IOException {
        start();
        expect("STATE READY");
    }

    private void fail(String reason) throws IOException, InterruptedException {
        expect("FAILURE " + reason);
        finish(false);
    }

    private void finish(boolean success) throws IOException, InterruptedException {
        expect(success ? "EXIT 0" : "EXIT [0-9]+");
        worker.expectExit(success ? 0 : 1);
        if (events.readLine() != null) {
            throw new AssertionError("Unexpected event after exit");
        }
    }

    @Override
    public void close() {
        worker.close();
    }
}
