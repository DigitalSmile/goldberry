package dev.goldberry.guest.probe.protocol;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/// One controller connection to one disposable engine. Only the controller
/// writes protocol records. The engine's standard streams carry its private
/// capability greeting followed by the test guest's one-byte serial messages.
public final class WorkerSession {
    private enum State { CONNECTING, IDLE, STARTING, READY, STOPPING, CLOSING }
    private sealed interface Input {
        record Command(String line) implements Input {}
        record Greeting(String features) implements Input {}
        record ByteRead(int value) implements Input {}
        record Stopped(int status) implements Input {}
        record Failure(String reason) implements Input {}
        record Disconnected() implements Input {}
    }

    private final String prefix;
    private final PrintStream events;
    private final ArrayBlockingQueue<Input> mailbox = new ArrayBlockingQueue<>(16);
    private int received;
    private int sent;
    private State state = State.CONNECTING;
    private boolean echoed;

    public WorkerSession(String job, PrintStream events) {
        if (!job.matches("[A-Za-z0-9_-]{1,64}")) {
            throw new IllegalArgumentException("Expected a worker job ID of up to 64 ASCII letters, digits, _ or -.");
        }
        prefix = "GBW/1 " + job + " ";
        this.events = events;
    }

    /// Supervise a started child until it exits, even when the client disappears.
    /// All terminal messages follow reaping the native process.
    public boolean run(Process engine, InputStream commands, OutputStream errors) throws InterruptedException {
        // An unresponsive client can block a write to stdout. Keep the final
        // process guard independent of both the writer and the control loop.
        var job = new FutureTask<>(() -> supervise(engine, commands, errors));
        Thread.startVirtualThread(job);
        try {
            return job.get(65, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            return false;
        } catch (ExecutionException e) {
            throw new IllegalStateException("Worker supervision failed", e.getCause());
        } finally {
            job.cancel(true);
            if (engine.isAlive()) {
                engine.destroyForcibly().waitFor();
            }
        }
    }

    private boolean supervise(Process engine, InputStream commands, OutputStream errors) throws InterruptedException {
        // Never pass the client's error descriptor to a native grandchild.
        // A client may wait for EOF on that pipe before reaping a dead parent.
        var diagnostics = Thread.startVirtualThread(() -> {
            try (var input = engine.getErrorStream()) {
                input.transferTo(errors);
            } catch (IOException e) {
                if (engine.isAlive()) {
                    report("NATIVE_WORKER_EXITED");
                }
            }
        });
        var client = Thread.ofVirtual().unstarted(() -> readCommands(commands));
        var serial = Thread.startVirtualThread(() -> readEngine(engine));
        String failure;
        try {
            failure = control(engine, client);
        } catch (IOException e) {
            failure = "NATIVE_WORKER_EXITED";
        } finally {
            client.interrupt();
            serial.interrupt();
            if (engine.isAlive()) {
                engine.destroyForcibly();
            }
            engine.waitFor();
            diagnostics.join();
        }
        if (failure != null) {
            emit("FAILURE " + failure);
        }
        emit("EXIT " + engine.exitValue());
        return failure == null;
    }

    private String control(Process engine, Thread client) throws IOException, InterruptedException {
        // The deadline covers the whole fixture, including a client that only pings.
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (true) {
            long remaining = deadline - System.nanoTime();
            var next = remaining > 0 ? mailbox.poll(remaining, TimeUnit.NANOSECONDS) : null;
            switch (next) {
                case null -> {
                    return state == State.STARTING ? "GUEST_BOOT_TIMEOUT" : "SESSION_TIMEOUT";
                }
                case Input.Greeting(String features) -> {
                    state = State.IDLE;
                    emit("CAPABILITIES " + features);
                    // No client request can overtake the capability record.
                    client.start();
                }
                case Input.Command(String line) -> {
                    var header = prefix + (++received) + " ";
                    if (!line.startsWith(header)) {
                        return "INVALID_REQUEST";
                    }
                    var command = line.substring(header.length());
                    if (command.equals("CANCEL")) {
                        return "CANCELLED";
                    } else if (command.equals("PING")) {
                        emit("PONG " + state);
                    } else if (command.equals("START") && state == State.IDLE) {
                        send(engine, 'S', State.STARTING);
                    } else if (command.equals("STOP") && state == State.IDLE) {
                        send(engine, 'Q', State.CLOSING);
                    } else if (command.equals("STOP") && state == State.READY) {
                        send(engine, 'G', State.STOPPING);
                    } else {
                        return "INVALID_REQUEST";
                    }
                }
                case Input.ByteRead(int value) -> {
                    if (state == State.STARTING && value == 'R') {
                        state = State.READY;
                        emit("STATE READY");
                    } else if (state == State.STOPPING && !echoed && value == 'G') {
                        echoed = true;
                    } else {
                        return "INVALID_SERIAL_REPLY";
                    }
                }
                case Input.Stopped(int status) -> {
                    return (echoed || state == State.CLOSING) && status == 0 ? null : "NATIVE_WORKER_EXITED";
                }
                case Input.Failure(String reason) -> {
                    return reason;
                }
                case Input.Disconnected() -> {
                    if (state != State.STOPPING && state != State.CLOSING) {
                        return "CLIENT_DISCONNECTED";
                    }
                }
            }
            if (events.checkError()) {
                return "CLIENT_DISCONNECTED";
            }
        }
    }

    private void send(Process engine, int token, State target) throws IOException {
        var input = engine.getOutputStream();
        input.write(token);
        input.flush();
        state = target;
        emit("STATE " + state);
    }

    private void emit(String event) {
        events.println(prefix + (++sent) + " " + event);
        events.flush();
    }

    private void readEngine(Process engine) {
        try {
            var serial = engine.getInputStream();
            var greeting = line(serial);
            if ("ACCELERATOR_UNAVAILABLE".equals(greeting)) {
                mailbox.put(new Input.Failure(greeting));
                return;
            }
            if (greeting == null || !greeting.matches("1 [A-Z0-9_]+(,[A-Z0-9_]+)*")) {
                mailbox.put(new Input.Failure("RUNTIME_PACKAGE_INCOMPATIBLE"));
                return;
            }
            mailbox.put(new Input.Greeting(greeting));
            for (int token; (token = serial.read()) != -1;) {
                mailbox.put(new Input.ByteRead(token));
            }
            mailbox.put(new Input.Stopped(engine.waitFor()));
        } catch (IOException e) {
            report("NATIVE_WORKER_EXITED");
        } catch (InterruptedException ignored) {
            // The session has ended.
        }
    }

    private void readCommands(InputStream commands) {
        try {
            for (String command; (command = line(commands)) != null;) {
                mailbox.put(new Input.Command(command));
            }
            mailbox.put(new Input.Disconnected());
        } catch (IOException e) {
            report("INVALID_REQUEST");
        } catch (InterruptedException ignored) {
            // The session has ended.
        }
    }

    private void report(String reason) {
        try {
            mailbox.put(new Input.Failure(reason));
        } catch (InterruptedException ignored) {
            // The session has ended.
        }
    }

    private static String line(InputStream input) throws IOException {
        var text = new StringBuilder();
        for (int b; (b = input.read()) != -1;) {
            if (b == '\n') {
                return text.toString();
            }
            if (b < ' ' || b > '~' || text.length() >= 128) {
                throw new IOException("Invalid protocol line");
            }
            text.append((char) b);
        }
        if (!text.isEmpty()) {
            throw new EOFException("Truncated protocol line");
        }
        return null;
    }
}
