// SPDX-License-Identifier: GPL-3.0-or-later
package org.delos.backend.v2;
import static org.delos.backend.v2.Api.*;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Consumer;
/** Application-owned asynchronous service. Admission is shared across instances in this JVM. */
public final class BackendService implements AutoCloseable {
  public interface Run {
    boolean isAlive();
    default boolean sessionEnded() {
      return false;
    }
    Integer exitCode();
    void terminate(boolean force);
    void cleanup() throws Exception;
    default ControlResult control(Control control) throws Exception {
      return new ControlResult("UNSUPPORTED", control.value(), null, "Control unavailable");
    }
  }
  public interface Driver {
    Capabilities capabilities();
    Run launch(Context context) throws Exception;
    default void validate(StartRequest request) {}
  }
  public record Deadlines(Duration start, Duration stop, Duration reap, Duration cleanup) {
    public Deadlines {
      for (Duration d : List.of(start, stop, reap, cleanup))
        if (d.isNegative() || d.isZero())
          throw new IllegalArgumentException("Invalid deadline");
    }
    public static Deadlines defaults() {
      return new Deadlines(Duration.ofSeconds(30), Duration.ofSeconds(2), Duration.ofSeconds(2),
          Duration.ofSeconds(2));
    }
  }
  private static final AtomicReference<Object> ADMISSION = new AtomicReference<>();
  private static final AtomicLong GENERATION = new AtomicLong();
  private final Driver driver;
  private final Deadlines deadlines;
  private final ExecutorService io = Executors.newCachedThreadPool(r -> {
    Thread t = new Thread(r, "delos-backend-io");
    t.setDaemon(true);
    return t;
  });
  private final ExecutorService controlsIo =
      new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(32), r -> {
        Thread t = new Thread(r, "delos-controls");
        t.setDaemon(true);
        return t;
      });
  private final LinkedHashMap<String, Handle> starts = new LinkedHashMap<>();
  private boolean closed;
  public BackendService(Driver driver) {
    this(driver, Deadlines.defaults());
  }
  public BackendService(Driver driver, Deadlines deadlines) {
    this.driver = Objects.requireNonNull(driver);
    this.deadlines = deadlines;
  }
  public CompletionStage<Capabilities> queryCapabilities() {
    return CompletableFuture.completedFuture(driver.capabilities());
  }
  public synchronized CompletionStage<Handle> start(StartRequest request) {
    try {
      Objects.requireNonNull(request);
      Handle old = starts.get(request.operationId());
      if (old != null) {
        if (!old.request.equals(request))
          throw reject("INVALID_REQUEST", "admission", "Operation ID reused");
        return CompletableFuture.completedFuture(old);
      }
      if (closed)
        throw reject("CLOSED", "admission", "Backend closed");
      driver.validate(request);
      if (driver.capabilities().paths().stream().noneMatch(
              p -> p.codec().equals(request.options().codec())))
        throw reject("UNSUPPORTED", "capabilities", "Unsupported codec");
      Handle handle = new Handle(request);
      if (!ADMISSION.compareAndSet(null, handle))
        throw reject("BUSY", "admission", "Session active or cleanup unconfirmed");
      starts.put(request.operationId(), handle);
      if (starts.size() > 64)
        starts.remove(starts.keySet().iterator().next());
      Thread supervisor = new Thread(handle::supervise, "delos-backend-supervisor");
      supervisor.setDaemon(true);
      supervisor.start();
      return CompletableFuture.completedFuture(handle);
    } catch (Throwable failure) {
      return CompletableFuture.failedFuture(failure);
    }
  }
  public CompletionStage<ControlResult> quitRemoteApplication(
      HostRef host, AppRef app, String operationId) {
    return CompletableFuture.completedFuture(
        new ControlResult("UNSUPPORTED", Integer.toString(app.appId()), null,
            "Host termination service not configured; disconnect leaves host app running"));
  }
  public synchronized CompletionStage<ControlResult> recoverCleanup(String sessionId) {
    Handle h =
        starts.values().stream().filter(x -> x.id.equals(sessionId)).findFirst().orElse(null);
    if (h == null)
      return CompletableFuture.failedFuture(
          reject("INVALID_REQUEST", "cleanup", "Unknown session"));
    if (ADMISSION.get() != h)
      return CompletableFuture.completedFuture(
          new ControlResult("APPLIED", sessionId, null, "No quarantine"));
    if (h.run == null || h.run.isAlive())
      return CompletableFuture.completedFuture(
          new ControlResult("UNCONFIRMED", sessionId, null, "Worker ownership unresolved"));
    if (!h.cleanupRunning.compareAndSet(false, true))
      return CompletableFuture.completedFuture(
          new ControlResult("BUSY", sessionId, null, "Cleanup already in progress"));
    return CompletableFuture
        .supplyAsync(
            ()
                -> {
              try {
                h.run.cleanup();
                ADMISSION.compareAndSet(h, null);
                return new ControlResult("APPLIED", sessionId, null, "Cleanup confirmed");
              } catch (Throwable e) {
                return new ControlResult("CLEANUP_FAILED", sessionId, null, "Cleanup still failed");
              } finally {
                h.cleanupRunning.set(false);
              }
            },
            io)
        .orTimeout(deadlines.cleanup().toMillis(), TimeUnit.MILLISECONDS);
  }
  public synchronized CompletionStage<Void> closeAsync() {
    closed = true;
    List<CompletableFuture<Result>> pending = new ArrayList<>();
    for (Handle h : starts.values())
      if (!h.completion.isDone())
        pending.add(h.disconnect("shutdown").toCompletableFuture());
    return CompletableFuture.allOf(pending.toArray(CompletableFuture[] ::new)).thenRun(() -> {
      controlsIo.shutdownNow();
      io.shutdown();
    });
  }
  @Override
  public void close() {
    closeAsync();
  }
  private static Rejected reject(String code, String stage, String message) {
    return new Rejected(code, stage, message);
  }
  private static Failure failure(String code, String stage) {
    return new Failure(code, stage, false, "Backend operation failed; inspect private diagnostics");
  }
  public final class Context {
    private final Handle handle;
    private final AtomicReference<Runnable> abort = new AtomicReference<>(() -> {});
    private Context(Handle handle) {
      this.handle = handle;
    }
    public Snapshot handleSnapshot() {
      return handle.snapshot();
    }
    public StartRequest request() {
      return handle.request;
    }
    public String sessionId() {
      return handle.id;
    }
    public long generation() {
      return handle.generation;
    }
    public boolean cancelled() {
      return handle.cancelled.get();
    }
    public void onAbort(Runnable action) {
      abort.set(action);
      if (cancelled())
        action.run();
    }
    public void connecting(String diagnostic) {
      handle.diagnostic = diagnostic;
      handle.state(State.CONNECTING);
    }
    public void ready(Map<String, String> effective) {
      synchronized (handle) {
        if (handle.terminal() || handle.cancelled.get() || !handle.failures.isEmpty())
          return;
        var merged = new HashMap<>(handle.effective);
        merged.putAll(effective);
        handle.effective = Map.copyOf(merged);
        handle.connected = true;
        handle.decoded = true;
        handle.submitted = true;
        if (handle.run != null)
          handle.state(State.STREAMING);
      }
    }
    public void facts(
        boolean connected, Map<String, String> effective, Boolean focused, InputMode mode) {
      synchronized (handle) {
        if (handle.terminal())
          return;
        var merged = new HashMap<>(handle.effective);
        merged.putAll(effective);
        boolean changed = handle.connected != connected || !handle.effective.equals(merged)
            || !Objects.equals(handle.focus, focused) || handle.mode != mode;
        handle.connected = connected;
        handle.effective = Map.copyOf(merged);
        handle.focus = focused;
        handle.mode = mode;
        if (changed)
          handle.event(EventKind.STATE_UPDATED);
      }
    }
    public void decodedFrame(boolean decoded) {
      synchronized (handle) {
        if (!handle.terminal() && decoded && !handle.decoded) {
          handle.decoded = true;
          handle.event(EventKind.STATE_UPDATED);
        }
      }
    }
    public void audioReady(Boolean ready) {
      synchronized (handle) {
        if (!handle.terminal() && !Objects.equals(handle.audio, ready)) {
          handle.audio = ready;
          handle.event(EventKind.STATE_UPDATED);
        }
      }
    }
    public void statistics(Statistics value) {
      if (!handle.terminal())
        handle.statistics.set(value);
    }
    public void menuRequested() {
      synchronized (handle) {
        if (!handle.terminal()) {
          handle.mode = InputMode.GUI;
          handle.menuRequestSerial++;
          handle.event(EventKind.MENU_REQUESTED);
        }
      }
    }
    public void failed(Failure failure) {
      synchronized (handle) {
        if (!handle.terminal() && handle.failures.size() < 32)
          handle.failures.add(failure);
      }
    }
    private void abort() {
      try {
        abort.get().run();
      } catch (Throwable ignored) {
      }
    }
  }
  public final class Handle {
    private final StartRequest request;
    private final String id = UUID.randomUUID().toString();
    private final long generation = GENERATION.incrementAndGet();
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private final AtomicBoolean cleanupRunning = new AtomicBoolean();
    private final CompletableFuture<Result> completion = new CompletableFuture<>();
    private final AtomicReference<Statistics> statistics = new AtomicReference<>();
    private final ArrayDeque<Event> events = new ArrayDeque<>();
    private final List<Observer> observers = new ArrayList<>();
    private final List<Failure> failures = new ArrayList<>();
    private final LinkedHashMap<String, Map.Entry<Control, CompletableFuture<ControlResult>>>
        controls = new LinkedHashMap<>();
    private final Context context = new Context(this);
    private volatile Run run;
    private State state = State.VALIDATING;
    private long sequence, menuRequestSerial;
    private Map<String, String> effective = Map.of();
    private boolean connected, decoded, submitted;
    private Boolean focus, audio;
    private InputMode mode = InputMode.GAMEPLAY;
    private String diagnostic;
    private Result result;
    private Handle(StartRequest request) {
      this.request = request;
      event();
    }
    private synchronized boolean terminal() {
      return state == State.ENDED;
    }
    private synchronized void state(State value) {
      if (state == State.ENDED || state == value)
        return;
      if (state == State.STOPPING && value != State.ENDED)
        return;
      if (state == State.STREAMING && value == State.CONNECTING)
        return;
      state = value;
      event();
    }
    private synchronized void event() {
      event(EventKind.LIFECYCLE);
    }
    private synchronized void event(EventKind kind) {
      events.addLast(new Event(++sequence, state, kind, System.nanoTime()));
      while (events.size() > 64) events.removeFirst();
      notifyAll();
    }
    public synchronized Snapshot snapshot() {
      return new Snapshot(id, generation, sequence, state, request, effective, connected, decoded,
          submitted, audio, mode, focus, menuRequestSerial, diagnostic, result);
    }
    public Statistics latestStatistics() {
      return statistics.get();
    }
    public CompletionStage<Result> completion() {
      return completion;
    }
    public synchronized Update changes(long after) {
      boolean gap = after < 0 || after > sequence
          || (!events.isEmpty() && after < events.getFirst().sequence() - 1);
      return new Update(
          snapshot(), events.stream().filter(e -> e.sequence() > after).toList(), gap);
    }
    public synchronized AutoCloseable watch(long after, Consumer<Update> listener) {
      if (observers.size() >= 8)
        throw reject("BUSY", "observe", "Subscriber limit");
      Observer observer = new Observer(after, listener);
      observers.add(observer);
      observer.thread.start();
      return observer;
    }
    public CompletionStage<Result> disconnect(String operationId) {
      Api.text(operationId);
      if (!completion.isDone()) {
        cancelled.set(true);
        context.abort();
      }
      return completion;
    }
    public synchronized CompletionStage<ControlResult> applyControl(
        String operationId, Control control) {
      Api.text(operationId);
      var old = controls.get(operationId);
      if (old != null) {
        if (!old.getKey().equals(control))
          return CompletableFuture.failedFuture(
              reject("INVALID_REQUEST", "control", "Operation ID conflict"));
        return old.getValue();
      }
      if (terminal() || cancelled.get())
        return CompletableFuture.failedFuture(reject("ENDED", "control", "Session ended"));
      if (run == null || !driver.capabilities().controls().contains(control.name()))
        return CompletableFuture.completedFuture(
            new ControlResult("UNSUPPORTED", control.value(), null, "Control unavailable"));
      if (controls.values().stream().filter(e -> !e.getValue().isDone()).count() >= 32)
        return CompletableFuture.failedFuture(reject("BUSY", "control", "Pending control limit"));
      long expires = System.nanoTime() + deadlines.stop().toNanos();
      CompletableFuture<ControlResult> future;
      try {
        future = CompletableFuture
                     .supplyAsync(
                         ()
                             -> {
                           if (terminal() || cancelled.get() || System.nanoTime() > expires)
                             throw reject("EXPIRED", "control", "Control deadline expired");
                           try {
                             return run.control(control);
                           } catch (Throwable e) {
                             throw new CompletionException(e);
                           }
                         },
                         controlsIo)
                     .orTimeout(deadlines.stop().toMillis(), TimeUnit.MILLISECONDS);
      } catch (RejectedExecutionException full) {
        return CompletableFuture.failedFuture(reject("BUSY", "control", "Control executor full"));
      }
      controls.put(operationId, Map.entry(control, future));
      if (controls.size() > 64) {
        var it = controls.entrySet().iterator();
        while (it.hasNext())
          if (it.next().getValue().getValue().isDone()) {
            it.remove();
            break;
          }
      }
      return future;
    }
    private void supervise() {
      boolean quarantined = false;
      Integer exit = null;
      CompletableFuture<Run> launch = CompletableFuture.supplyAsync(() -> {
        try {
          return driver.launch(context);
        } catch (Throwable e) {
          throw new CompletionException(e);
        }
      }, io);
      try {
        long deadline = System.nanoTime() + deadlines.start().toNanos();
        while (run == null) {
          if (launch.isDone()) {
            run = launch.get();
            break;
          }
          if (cancelled.get() || System.nanoTime() >= deadline) {
            if (!cancelled.get())
              add(failure("START_TIMEOUT", "launch"));
            context.abort();
            quarantined = true;
            break;
          }
          try {
            run = launch.get(25, TimeUnit.MILLISECONDS);
          } catch (TimeoutException ignored) {
          }
        }
        if (quarantined) {
          add(failure("CLEANUP_UNCONFIRMED", "launch"));
          launch.whenComplete((late, error) -> {
            if (late != null) {
              run = late;
              late.terminate(true);
              boolean dead = waitDead(late, deadlines.reap());
              if (!cleanupRunning.compareAndSet(false, true))
                return;
              try {
                late.cleanup();
                if (dead)
                  ADMISSION.compareAndSet(this, null);
              } catch (Throwable ignored) {
              } finally {
                cleanupRunning.set(false);
              }
            } else
              ADMISSION.compareAndSet(this, null);
          });
        } else {
          state(State.CONNECTING);
          if (snapshot().firstPresentationSubmission() && !hasFailures())
            state(State.STREAMING);
          long readyDeadline = System.nanoTime() + deadlines.start().toNanos();
          while (run.isAlive() && !cancelled.get() && !run.sessionEnded() && !hasFailures()) {
            if (driver.capabilities().readiness() && snapshot().state() != State.STREAMING
                && System.nanoTime() > readyDeadline) {
              add(failure("READINESS_TIMEOUT", "connection"));
              cancelled.set(true);
              break;
            }
            Thread.sleep(20);
          }
          // Preserve an already observed exit failure even when disconnect races it.
          Integer exitBeforeStop = run.exitCode();
          if (cancelled.get() || hasFailures())
            stopRun(run);
          else if (run.sessionEnded() && !waitDead(run, deadlines.stop())) {
            run.terminate(true);
            waitDead(run, deadlines.reap());
            add(failure("SHUTDOWN_TIMEOUT", "worker"));
          }
          exit = run.exitCode();
          if (!cancelled.get() && !hasFailures() && snapshot().firstPresentationSubmission()
              && !run.sessionEnded())
            add(failure("WORKER_UNEXPECTED_EXIT", "worker"));
          if (exit != null && exit != 0 && (!cancelled.get() || exitBeforeStop != null))
            add(failure("WORKER_FAILED", "worker"));
          if (failures.isEmpty() && !cancelled.get() && driver.capabilities().readiness()
              && !snapshot().firstPresentationSubmission())
            add(failure("NO_VIDEO", "readiness"));
        }
      } catch (Throwable error) {
        Throwable cause = error;
        while ((cause instanceof ExecutionException || cause instanceof CompletionException)
            && cause.getCause() != null)
          cause = cause.getCause();
        if (!cancelled.get())
          add(cause instanceof Rejected rejected ? rejected.failure()
                                                 : failure("INTERNAL", "driver"));
        context.abort();
      } finally {
        state(State.STOPPING);
        if (run != null) {
          try {
            if (run.isAlive())
              stopRun(run);
            if (run.isAlive()) {
              quarantined = true;
              add(failure("REAP_FAILED", "cleanup"));
            }
            if (!cleanupRunning.compareAndSet(false, true))
              throw new IllegalStateException("Cleanup already running");
            CompletableFuture<Void> clean = CompletableFuture.runAsync(() -> {
              try {
                run.cleanup();
              } catch (Throwable e) {
                throw new CompletionException(e);
              } finally {
                cleanupRunning.set(false);
              }
            }, io);
            clean.get(deadlines.cleanup().toMillis(), TimeUnit.MILLISECONDS);
          } catch (Throwable error) {
            quarantined = true;
            add(failure("CLEANUP_FAILED", "cleanup"));
          }
        }
        synchronized (this) {
          result = new Result(!failures.isEmpty() ? "FAILED"
                  : cancelled.get()               ? "CANCELLED"
                                                  : "COMPLETED",
              exit, failures);
          state(State.ENDED);
        }
        if (!quarantined)
          ADMISSION.compareAndSet(this, null);
        completion.complete(result);
      }
    }
    private synchronized boolean hasFailures() {
      return !failures.isEmpty();
    }
    private synchronized void add(Failure failure) {
      if (failures.size() < 32)
        failures.add(failure);
    }
    private void stopRun(Run current) {
      current.terminate(false);
      if (!waitDead(current, deadlines.stop())) {
        current.terminate(true);
        waitDead(current, deadlines.reap());
      }
    }
    private boolean waitDead(Run current, Duration timeout) {
      long end = System.nanoTime() + timeout.toNanos();
      while (current.isAlive() && System.nanoTime() < end) {
        try {
          Thread.sleep(10);
        } catch (InterruptedException e) {
          Thread.interrupted();
        }
      }
      return !current.isAlive();
    }
    private final class Observer implements AutoCloseable {
      private long after;
      private final Consumer<Update> listener;
      private volatile boolean stopped;
      private final Thread thread;
      Observer(long after, Consumer<Update> listener) {
        this.after = after;
        this.listener = listener;
        thread = new Thread(this::pump, "delos-backend-observer");
        thread.setDaemon(true);
      }
      void pump() {
        try {
          while (!stopped) {
            Update update;
            synchronized (Handle.this) {
              while (sequence <= after && !stopped && state != State.ENDED) Handle.this.wait();
              if (stopped)
                return;
              update = changes(after);
            }
            listener.accept(update);
            after = update.snapshot().sequence();
            if (update.snapshot().state() == State.ENDED)
              return;
          }
        } catch (Throwable ignored) {
        } finally {
          close();
          synchronized (Handle.this) {
            observers.remove(this);
          }
        }
      }
      public void close() {
        stopped = true;
        synchronized (Handle.this) {
          Handle.this.notifyAll();
        }
        if (Thread.currentThread() != thread)
          thread.interrupt();
      }
    }
  }
}
