// SPDX-License-Identifier: GPL-3.0-or-later
package org.delos.backend;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** GUI-free control plane. The worker exclusively owns media buffers and gameplay input. */
public final class Backend implements AutoCloseable {
    public static final int API_MAJOR = 1;
    public enum State { VALIDATING, CONNECTING, STREAMING, STOPPING, ENDED }
    public enum Code { UNSUPPORTED, INVALID_REQUEST, BUSY, START_FAILED, WORKER_FAILED, CLEANUP_FAILED }
    public record Error(Code code, String stage, String message) {}
    public record Statistics(Long decodedFrames, Long presentedFrames, Long droppedFrames,
                             Double decodeMs, Double presentationMs, Double audioLatencyMs) {}
    public record Capabilities(Set<String> codecs, Set<String> hardwareApis, boolean readiness,
                               boolean statistics, Set<String> liveControls, boolean remoteQuit) {
        public Capabilities { codecs = Set.copyOf(codecs); hardwareApis = Set.copyOf(hardwareApis); liveControls = Set.copyOf(liveControls); }
    }
    public record Configuration(int width, int height, int fps, int bitrateKbps, String codec,
                                boolean softwareDecode, boolean fullscreen, boolean pacing, int audioChannels) {
        public Configuration {
            if (width < 1 || height < 1 || fps < 1 || bitrateKbps < 1 || !Set.of(2,6,8).contains(audioChannels))
                throw new IllegalArgumentException("Invalid stream configuration");
            Objects.requireNonNull(codec);
        }
    }
    public record Request(int major, String host, int port, int appId, String appTitle, Configuration configuration) {
        public Request {
            if (major != API_MAJOR || host == null || host.isBlank() || port < 1 || port > 65535 || appId < 1 || appTitle == null || appTitle.isBlank())
                throw new IllegalArgumentException("Invalid request or unsupported API major");
            Objects.requireNonNull(configuration);
        }
    }
    public record Event(long sequence, long monotonicNanos, State state, Error error) {}
    public record Result(boolean cancelled, Error error) {}
    public interface Running extends AutoCloseable {
        int waitFor() throws Exception;
        Path logFile();
        default String failureMessage() throws Exception { return null; }
        @Override void close() throws Exception;
    }
    public interface Driver {
        Capabilities capabilities();
        Running launch(Request request, AtomicBoolean cancelled) throws Exception;
        default void quitRemoteApp(Request request) throws Exception { throw new UnsupportedOperationException("Remote quit unavailable"); }
    }
    public static Capabilities legacyCapabilities() {
        // Hardware API names are candidates, deliberately not advertised as verified capabilities.
        return new Capabilities(Set.of("H264", "HEVC"), Set.of(), false, false, Set.of(), false);
    }
    private final Driver driver;
    private Session active;
    private boolean closed;
    public Backend(Driver driver) { this.driver = Objects.requireNonNull(driver); }
    public Capabilities capabilities() { return driver.capabilities(); }
    public synchronized Session start(Request request) {
        if (closed) throw new IllegalStateException("Backend closed");
        if (active != null) throw new IllegalStateException("Backend busy");
        if (!capabilities().codecs().contains(request.configuration().codec())) throw new UnsupportedOperationException("Unsupported codec");
        active = new Session(request);
        active.thread.start();
        return active;
    }
    public Error liveControl(String name, Object value) {
        return new Error(Code.UNSUPPORTED, "control", "Pinned worker has no live control IPC");
    }
    public void quitRemoteApp(Request request) throws Exception {
        if (!capabilities().remoteQuit()) throw new UnsupportedOperationException("Remote quit unavailable");
        driver.quitRemoteApp(request);
    }
    @Override public void close() { Session current; synchronized (this) { closed = true; current = active; } if (current != null) current.close(); }

    public final class Session implements AutoCloseable {
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private final CompletableFuture<Running> started = new CompletableFuture<>();
        private final CompletableFuture<Result> completion = new CompletableFuture<>();
        private final ArrayList<Event> events = new ArrayList<>();
        private final Thread thread;
        private volatile Running running;
        private volatile Throwable startFailure;
        private boolean cleaning;
        private Session(Request request) {
            thread = new Thread(() -> execute(request), "delos-backend-session");
            thread.setDaemon(false);
        }
        private synchronized void emit(State state, Error error) { events.add(new Event(events.size()+1L, System.nanoTime(), state, error)); }
        public synchronized List<Event> events() { return List.copyOf(events); }
        public void awaitStarted() throws Exception {
            try { started.get(); } catch (ExecutionException e) { if (e.getCause() instanceof Exception x) throw x; throw e; }
        }
        public Throwable startFailure() { return startFailure; }
        public boolean isDone() { return completion.isDone(); }
        public Result await() throws InterruptedException, ExecutionException { return completion.get(); }
        public Path getLogFile() { Running r = running; return r == null ? null : r.logFile(); }
        private void execute(Request request) {
            Error error = null;
            emit(State.VALIDATING, null);
            try {
                if (!cancelled.get()) {
                    running = driver.launch(request, cancelled);
                    if (!cancelled.get()) {
                        emit(State.CONNECTING, null); // Process creation is not stream readiness.
                        started.complete(running);
                        int status = running.waitFor();
                        String detail = running.failureMessage();
                        if (!cancelled.get() && (status != 0 || detail != null))
                            error = new Error(Code.WORKER_FAILED, "worker", detail == null ? "Worker exited with status " + status : detail);
                    }
                }
            } catch (Exception failure) {
                startFailure = failure;
                if (!cancelled.get()) error = new Error(started.isDone() ? Code.WORKER_FAILED : Code.START_FAILED,
                        started.isDone() ? "worker" : "launch", "Backend operation failed; inspect private diagnostics");
                started.completeExceptionally(failure);
            } finally {
                synchronized (this) { cleaning = true; Thread.interrupted(); } // No cancellation interrupt during cleanup.
                emit(State.STOPPING, null);
                if (running != null) try { running.close(); } catch (Exception failure) {
                    error = new Error(Code.CLEANUP_FAILED, "cleanup", "Worker cleanup failed");
                }
                started.completeExceptionally(new CancellationException("Session cancelled"));
                emit(State.ENDED, error);
                synchronized (Backend.this) { if (active == this) active = null; }
                completion.complete(new Result(cancelled.get(), error));
            }
        }
        /** Nonblocking cancellation; completion is emitted only after owned resources are closed. */
        @Override public synchronized void close() {
            if (completion.isDone() || cleaning) return;
            if (cancelled.compareAndSet(false, true)) thread.interrupt();
        }
    }
}
