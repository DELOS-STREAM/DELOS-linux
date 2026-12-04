// SPDX-License-Identifier: GPL-3.0-or-later
package org.delos.backend.v2;
import static org.delos.backend.v2.Api.*;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
public final class ServiceTest {
  static int passed;
  interface Test {
    void run() throws Exception;
  }
  static void test(String name, Test test) throws Exception {
    test.run();
    passed++;
    System.out.println("PASS v2 " + name);
  }
  static void check(boolean value) {
    if (!value)
      throw new AssertionError();
  }
  static <T> T get(CompletionStage<T> stage) throws Exception {
    return stage.toCompletableFuture().get(4, TimeUnit.SECONDS);
  }
  static StartRequest request(String id) {
    return new StartRequest(id, new HostRef("fixture", "fixture.invalid", 47989),
        new CredentialRef("test"), new AppRef(42, "", "Fixture"), Options.baseline(), "revision",
        ConflictPolicy.ASK);
  }
  static class Fake implements BackendService.Driver, BackendService.Run {
    volatile boolean alive = true, failCleanup;
    boolean failLaunch, failExit, ready = true;
    AtomicInteger cleaned = new AtomicInteger();
    volatile BackendService.Context context;
    public Capabilities capabilities() {
      return new Capabilities(
          List.of(new CodecPath("H264", "UNKNOWN", 8, "AUTO", "AUTO", Evidence.UNKNOWN)), true,
          true, Set.of("inputMode"), false, Map.of());
    }
    public BackendService.Run launch(BackendService.Context context) {
      if (failLaunch)
        throw new LinkageError("private-launch-failure");
      this.context = context;
      context.connecting("fixture");
      if (ready)
        context.ready(Map.of("decoder", "fixture"));
      return this;
    }
    public boolean isAlive() {
      return alive;
    }
    public Integer exitCode() {
      if (failExit)
        throw new LinkageError("private-exit-failure");
      return alive ? null : 0;
    }
    public void terminate(boolean force) {
      alive = false;
    }
    public void cleanup() {
      cleaned.incrementAndGet();
      if (failCleanup)
        throw new LinkageError("private-cleanup-failure");
    }
    public ControlResult control(Control control) {
      return new ControlResult("APPLIED", control.value(), control.value(), null);
    }
  }
  static void ready(BackendService.Handle h) throws Exception {
    long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
    while (h.snapshot().state() != State.STREAMING && !h.completion().toCompletableFuture().isDone()
        && System.nanoTime() < end)
      Thread.sleep(5);
    check(h.snapshot().state() == State.STREAMING);
  }
  static void rejected(CompletionStage<?> stage, String code) throws Exception {
    try {
      get(stage);
      throw new AssertionError();
    } catch (ExecutionException e) {
      check(e.getCause() instanceof Rejected);
      check(((Rejected) e.getCause()).failure().code().equals(code));
    }
  }
  public static void main(String[] args) throws Exception {
    test("LinkageError launch cannot report success", () -> {
      Fake f = new Fake();
      f.failLaunch = true;
      try (var b = new BackendService(f)) {
        var h = get(b.start(request("fatal")));
        var result = get(h.completion());
        check(result.outcome().equals("FAILED"));
        check(!result.toString().contains("private-launch"));
      }
    });
    test("native failure before readiness rejects late ready and reaps worker", () -> {
      Fake f = new Fake() {
        public BackendService.Run launch(BackendService.Context c) {
          ready = false;
          super.launch(c);
          c.failed(new Failure("CONNECTION_FAILED", "native-connection", false, "fixture"));
          c.ready(Map.of());
          return this;
        }
      };
      try (var b = new BackendService(f)) {
        var h = get(b.start(request("native-error")));
        check(get(h.completion()).outcome().equals("FAILED"));
        check(!h.snapshot().firstPresentationSubmission());
        check(!f.alive && f.cleaned.get() == 1);
      }
    });
    test("failure after readiness promptly disconnects and releases admission", () -> {
      Fake f = new Fake();
      try (var b = new BackendService(f)) {
        var h = get(b.start(request("running-error")));
        ready(h);
        f.context.failed(new Failure("CONNECTION_FAILED", "native-connection", false, "fixture"));
        check(get(h.completion()).outcome().equals("FAILED"));
        check(!f.alive && f.cleaned.get() == 1);
        var next = get(b.start(request("after-error")));
        get(next.disconnect("stop"));
      }
    });
    test("disconnect racing an existing nonzero exit preserves failure", () -> {
      var entered = new CountDownLatch(1);
      var release = new CountDownLatch(1);
      Fake f = new Fake() {
        public Integer exitCode() {
          entered.countDown();
          try { if (!release.await(2, TimeUnit.SECONDS)) throw new AssertionError(); }
          catch (InterruptedException e) { throw new AssertionError(e); }
          return 9;
        }
      };
      try (var b = new BackendService(f)) {
        var h = get(b.start(request("exit-disconnect-race")));
        ready(h); f.alive = false;
        check(entered.await(2, TimeUnit.SECONDS));
        var stopped = h.disconnect("stop");
        release.countDown();
        var result = get(stopped);
        check(result.outcome().equals("FAILED"));
        check(result.failures().stream().anyMatch(e -> e.code().equals("WORKER_FAILED")));
        check(f.cleaned.get() == 1);
      } finally { release.countDown(); }
    });
    test("zero exit without video cannot complete successfully", () -> {
      Fake f = new Fake(); f.ready = false; f.alive = false;
      try (var b = new BackendService(f)) {
        var h = get(b.start(request("empty-exit")));
        check(get(h.completion()).failures().stream().anyMatch(e -> e.code().equals("NO_VIDEO")));
      }
    });
    test("display diagnostics whitelist and distinguish compositor identities", () -> {
      var env = new HashMap<String, String>();
      env.put("SECRET_TOKEN", "private-value");
      env.put("WAYLAND_DISPLAY", "wayland-fixture-a");
      var first = IpcWorkerDriver.environmentEvidence(env);
      check(!first.toString().contains("private-value"));
      check(!first.toString().contains("wayland-fixture-a"));
      check(first.get("WAYLAND_DISPLAY").equals("set"));
      check(first.get("XDG_RUNTIME_DIR").equals("unset"));
      env.put("WAYLAND_DISPLAY", "wayland-fixture-b");
      check(!first.get("displayIdentity").equals(IpcWorkerDriver.environmentEvidence(env).get("displayIdentity")));
    });
    test("acknowledged native end and cleanup", () -> {
      Fake f = new Fake() {
        public boolean sessionEnded() { return !alive; }
      };
      try (var b = new BackendService(f)) {
        var h = get(b.start(request("normal")));
        ready(h);
        f.alive = false;
        check(get(h.completion()).outcome().equals("COMPLETED"));
        check(f.cleaned.get() == 1);
        check(h.snapshot().terminal() != null);
      }
    });
    test("unexpected zero exit after streaming cannot report completed", () -> {
      Fake f = new Fake();
      try (var b = new BackendService(f)) {
        var h = get(b.start(request("unexpected-zero")));
        ready(h);
        f.alive = false;
        var result = get(h.completion());
        check(result.outcome().equals("FAILED"));
        check(result.failures().stream().anyMatch(e -> e.code().equals("WORKER_UNEXPECTED_EXIT")));
        check(f.cleaned.get() == 1);
      }
    });
    test("LinkageError exit cannot report success", () -> {
      Fake f = new Fake();
      f.failExit = true;
      try (var b = new BackendService(f)) {
        var h = get(b.start(request("fatal-exit")));
        ready(h);
        f.alive = false;
        check(get(h.completion()).outcome().equals("FAILED"));
      }
    });
    test("application scoped admission across instances", () -> {
      Fake f = new Fake();
      try (var a = new BackendService(f); var b = new BackendService(new Fake())) {
        var h = get(a.start(request("first")));
        ready(h);
        rejected(b.start(request("second")), "BUSY");
        check(get(h.disconnect("stop")).outcome().equals("CANCELLED"));
      }
    });
    test("start idempotency", () -> {
      Fake f = new Fake();
      try (var b = new BackendService(f)) {
        var h = get(b.start(request("same")));
        check(get(b.start(request("same"))) == h);
        ready(h);
        get(h.disconnect("stop"));
      }
    });
    test("operation ID conflict", () -> {
      Fake f = new Fake();
      try (var b = new BackendService(f)) {
        var h = get(b.start(request("collision")));
        var base = request("collision");
        var changed = new StartRequest(base.operationId(), base.host(), base.credential(),
            new AppRef(43, "", "Other"), base.options(), base.settingsRevision(),
            base.conflictPolicy());
        rejected(b.start(changed), "INVALID_REQUEST");
        get(h.disconnect("stop"));
      }
    });
    test("observation cancellation preserves stream", () -> {
      Fake f = new Fake();
      try (var b = new BackendService(f)) {
        var h = get(b.start(request("observe")));
        ready(h);
        var subscription = h.watch(0, u -> {});
        subscription.close();
        check(f.alive);
        get(h.disconnect("stop"));
      }
    });
    test("slow observer cannot block lifecycle", () -> {
      Fake f = new Fake();
      CountDownLatch gate = new CountDownLatch(1);
      try (var b = new BackendService(f)) {
        var h = get(b.start(request("slow")));
        ready(h);
        var sub = h.watch(0, u -> {
          try {
            gate.await();
          } catch (Exception ignored) {
          }
        });
        get(h.disconnect("stop"));
        gate.countDown();
        sub.close();
        check(h.snapshot().state() == State.ENDED);
      }
    });
    test("bounded replay and gap detection", () -> {
      Fake f = new Fake();
      try (var b = new BackendService(f)) {
        var h = get(b.start(request("replay")));
        ready(h);
        for (int i = 0; i < 100; i++) f.context.menuRequested();
        check(h.changes(0).resync());
        check(h.changes(0).events().size() == 64);
        get(h.disconnect("stop"));
      }
    });
    test("typed control idempotency and conflicts", () -> {
      Fake f = new Fake();
      try (var b = new BackendService(f)) {
        var h = get(b.start(request("control")));
        ready(h);
        var control = new Control("inputMode", "GUI");
        check(get(h.applyControl("one", control)).status().equals("APPLIED"));
        check(get(h.applyControl("one", control)).applied().equals("GUI"));
        rejected(h.applyControl("one", new Control("inputMode", "GAMEPLAY")), "INVALID_REQUEST");
        get(h.disconnect("stop"));
      }
    });
    test("unsupported controls and host quit explicit", () -> {
      Fake f = new Fake();
      try (var b = new BackendService(f)) {
        var h = get(b.start(request("unsupported")));
        ready(h);
        check(get(h.applyControl("x", new Control("bitrate", "5"))).status().equals("UNSUPPORTED"));
        check(get(b.quitRemoteApplication(request("x").host(), request("x").app(), "quit"))
                .status()
                .equals("UNSUPPORTED"));
        get(h.disconnect("stop"));
      }
    });
    test("cleanup failure quarantines then explicit recovery", () -> {
      Fake f = new Fake();
      f.failCleanup = true;
      try (var b = new BackendService(f); var other = new BackendService(new Fake())) {
        var h = get(b.start(request("quarantine")));
        ready(h);
        check(get(h.disconnect("stop")).outcome().equals("FAILED"));
        rejected(other.start(request("blocked")), "BUSY");
        f.failCleanup = false;
        check(get(b.recoverCleanup(h.snapshot().sessionId())).status().equals("APPLIED"));
      }
    });
    test("readiness timeout is a failure", () -> {
      Fake f = new Fake();
      f.ready = false;
      var d = new BackendService.Deadlines(Duration.ofMillis(120), Duration.ofMillis(50),
          Duration.ofMillis(50), Duration.ofMillis(100));
      try (var b = new BackendService(f, d)) {
        var h = get(b.start(request("timeout")));
        check(get(h.completion())
                .failures()
                .stream()
                .anyMatch(x -> x.code().equals("READINESS_TIMEOUT")));
      }
    });
    test("late generation events ignored", () -> {
      Fake f = new Fake();
      try (var b = new BackendService(f)) {
        var h = get(b.start(request("late")));
        ready(h);
        get(h.disconnect("stop"));
        long seq = h.snapshot().sequence();
        f.context.ready(Map.of());
        f.context.menuRequested();
        check(h.snapshot().sequence() == seq);
      }
    });
    test("metric sample does not grow event history", () -> {
      Fake f = new Fake();
      try (var b = new BackendService(f)) {
        var h = get(b.start(request("metric")));
        ready(h);
        long seq = h.snapshot().sequence();
        for (int i = 0; i < 100; i++)
          f.context.statistics(new Statistics("" + i, "fixture",
              Map.of("frames", new Metric("9007199254740993", "frames", "fixture"))));
        check(h.snapshot().sequence() == seq);
        check(h.latestStatistics().metrics().get("frames").value().equals("9007199254740993"));
        get(h.disconnect("stop"));
      }
    });
    test("shutdown is explicit and bounded", () -> {
      Fake f = new Fake();
      var b = new BackendService(f);
      var h = get(b.start(request("shutdown")));
      ready(h);
      get(b.closeAsync());
      check(!f.alive);
      rejected(b.start(request("closed")), "CLOSED");
    });
    test("late launch stays quarantined until reaped", () -> {
      CountDownLatch release = new CountDownLatch(1);
      Fake f = new Fake() {
        public BackendService.Run launch(BackendService.Context c) {
          while (release.getCount() > 0) try {
              release.await();
            } catch (InterruptedException ignored) {
            }
          return super.launch(c);
        }
      };
      var d = new BackendService.Deadlines(Duration.ofMillis(100), Duration.ofMillis(50),
          Duration.ofMillis(50), Duration.ofMillis(100));
      try (var b = new BackendService(f, d); var other = new BackendService(new Fake())) {
        var h = get(b.start(request("late-start")));
        check(get(h.completion()).outcome().equals("FAILED"));
        rejected(other.start(request("quarantined")), "BUSY");
        release.countDown();
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (f.cleaned.get() == 0 && System.nanoTime() < end) Thread.sleep(5);
        check(f.cleaned.get() > 0);
        BackendService.Handle next = null;
        while (next == null && System.nanoTime() < end) {
          try {
            next = get(other.start(request("after-late-cleanup")));
          } catch (ExecutionException pending) {
            Thread.sleep(5);
          }
        }
        check(next != null);
        ready(next);
        get(next.disconnect("stop"));
      }
    });
    test("cancellation during launch cleans a late resource", () -> {
      CountDownLatch started = new CountDownLatch(1);
      Fake f = new Fake() {
        public BackendService.Run launch(BackendService.Context c) {
          started.countDown();
          while (!c.cancelled()) Thread.onSpinWait();
          return super.launch(c);
        }
      };
      try (var b = new BackendService(f)) {
        var h = get(b.start(request("cancel-launch")));
        check(started.await(1, TimeUnit.SECONDS));
        var result = get(h.disconnect("stop"));
        check(!result.outcome().equals("COMPLETED"));
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (f.cleaned.get() == 0 && System.nanoTime() < end) Thread.sleep(5);
        check(f.cleaned.get() == 1);
      }
    });
    test("primary and cleanup failures both preserved", () -> {
      Fake f = new Fake();
      f.failExit = true;
      f.failCleanup = true;
      try (var b = new BackendService(f)) {
        var h = get(b.start(request("both-errors")));
        ready(h);
        f.alive = false;
        check(get(h.completion()).failures().size() >= 2);
        f.failCleanup = false;
        get(b.recoverCleanup(h.snapshot().sessionId()));
      }
    });
    test("late observer receives retained terminal snapshot", () -> {
      Fake f = new Fake();
      try (var b = new BackendService(f)) {
        var h = get(b.start(request("terminal-watch")));
        ready(h);
        get(h.disconnect("stop"));
        CountDownLatch seen = new CountDownLatch(1);
        var sub = h.watch(h.snapshot().sequence(), update -> {
          if (update.snapshot().terminal() != null)
            seen.countDown();
        });
        check(seen.await(1, TimeUnit.SECONDS));
        sub.close();
      }
    });
    test("typed setup failures survive async boundary", () -> {
      Fake f = new Fake() {
        public BackendService.Run launch(BackendService.Context context) {
          throw new Rejected("PROFILE_INVALID", "credentials", "Invalid private profile");
        }
      };
      try (var b = new BackendService(f)) {
        var h = get(b.start(request("typed")));
        check(get(h.completion()).failures().get(0).code().equals("PROFILE_INVALID"));
      }
    });
    test("decoded readiness remains independent of presentation", () -> {
      Fake f = new Fake();
      f.ready = false;
      try (var b = new BackendService(f)) {
        var h = get(b.start(request("decode-progress")));
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (f.context == null && System.nanoTime() < until) Thread.sleep(5);
        check(f.context != null);
        f.context.decodedFrame(true);
        check(h.snapshot().firstDecodedFrame());
        check(!h.snapshot().firstPresentationSubmission());
        check(h.snapshot().state() != State.STREAMING);
        f.context.decodedFrame(false);
        check(h.snapshot().firstDecodedFrame());
        get(h.disconnect("done"));
      }
    });
    test("unsupported codec rejected before launch", () -> {
      Fake f = new Fake();
      try (var b = new BackendService(f)) {
        var r = request("codec");
        var o = r.options();
        var unsupported =
            new Options(o.width(), o.height(), o.fps(), o.bitrateKbps(), "AV1", o.decoder(),
                o.renderer(), o.pacing(), o.fullscreen(), o.hdr(), o.display(), o.scaling(),
                o.vrr(), o.colorRange(), o.audioChannels(), o.audioRoute(), o.extensions());
        rejected(b.start(new StartRequest(r.operationId(), r.host(), r.credential(), r.app(),
                     unsupported, r.settingsRevision(), r.conflictPolicy())),
            "UNSUPPORTED");
        check(f.context == null);
      }
    });
    test("blocked cleanup cannot multiply recovery threads", () -> {
      CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
      AtomicInteger calls = new AtomicInteger();
      Fake f = new Fake() {
        public void cleanup() {
          calls.incrementAndGet();
          entered.countDown();
          while (release.getCount() > 0) try {
              release.await();
            } catch (InterruptedException ignored) {
            }
          super.cleanup();
        }
      };
      var limits = new BackendService.Deadlines(Duration.ofSeconds(1), Duration.ofMillis(50),
          Duration.ofMillis(50), Duration.ofMillis(100));
      try (var backend = new BackendService(f, limits)) {
        var h = get(backend.start(request("blocked-cleanup")));
        ready(h);
        get(h.disconnect("stop"));
        check(entered.getCount() == 0);
        for (int i = 0; i < 5; i++)
          check(get(backend.recoverCleanup(h.snapshot().sessionId())).status().equals("BUSY"));
        check(calls.get() == 1);
        release.countDown();
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        String result = "BUSY";
        while (result.equals("BUSY") && System.nanoTime() < end) {
          result = get(backend.recoverCleanup(h.snapshot().sessionId())).status();
          if (result.equals("BUSY"))
            Thread.sleep(5);
        }
        check(result.equals("APPLIED"));
      } finally {
        release.countDown();
      }
    });
    System.out.println("API2 service tests: " + passed + ", failures: 0");
  }
}
