// SPDX-License-Identifier: GPL-3.0-or-later
package org.delos.backend.v2;
import static org.delos.backend.v2.Api.*;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
public final class NativeWorkerTest {
  private static int passed;
  private static void check(boolean value) {
    if (!value)
      throw new AssertionError();
  }
  private static <T> T get(CompletionStage<T> stage) throws Exception {
    return stage.toCompletableFuture().get(10, TimeUnit.SECONDS);
  }
  private static boolean live(long pid) {
    try {
      String stat = Files.readString(Path.of("/proc", Long.toString(pid), "stat"));
      if (stat.charAt(stat.lastIndexOf(')') + 2) == 'Z')
        return false;
    } catch (Exception ignored) {
    }
    return ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false);
  }
  private static Path lease(long pid) throws Exception {
    try (var paths = Files.newDirectoryStream(SessionDirectories.parent(), "delos-ipc-*")) {
      for (Path root : paths) {
        Path file = root.resolve(".lease");
        if (!Files.isRegularFile(file))
          continue;
        var p = new Properties();
        try (var reader = Files.newBufferedReader(file)) {
          p.load(reader);
        }
        if (p.getProperty("worker", "").equals(Long.toString(pid)))
          return root;
      }
    }
    throw new AssertionError("No owned worker lease");
  }
  public static void main(String[] args) throws Exception {
    Path worker = Path.of(args[0]).toAbsolutePath();
    Path logs = Files.createTempDirectory("delos-native-test-logs-");
    var driver = new IpcWorkerDriver(
        worker, logs, ref -> { throw new AssertionError("Probe read credentials"); }, true);
    try (var service = new BackendService(driver)) {
      var handle = get(service.start(ServiceTest.request("native-probe")));
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(7);
      while (handle.latestStatistics() == null
          && !handle.completion().toCompletableFuture().isDone() && System.nanoTime() < deadline)
        Thread.sleep(10);
      check(handle.snapshot().state() == State.CONNECTING);
      check(!handle.snapshot().firstPresentationSubmission());
      passed++;
      System.out.println("PASS native authenticated handshake without fake readiness");
      var stats = handle.latestStatistics();
      check(stats != null);
      check(stats.metrics().get("decodedFrames").value().equals("0"));
      check(stats.metrics().get("submittedFrames").value().equals("0"));
      check(stats.metrics().get("gpuMs").value() == null);
      passed++;
      System.out.println("PASS native telemetry and unavailable metric semantics");
      check(get(handle.applyControl("capture", new Control("inputMode", "GUI")))
              .status()
              .equals("NOT_READY"));
      passed++;
      System.out.println("PASS native input ownership rejects missing session");
      long pid = Long.parseLong(handle.snapshot().effective().get("workerPid"));
      Path directory = lease(pid);
      var result = get(handle.disconnect("stop"));
      check(result.failures().isEmpty());
      check(!live(pid));
      check(!Files.exists(directory));
      passed++;
      System.out.println("PASS native disconnect, child reaping and profile cleanup");
    }
    for (String operation : List.of("probeExit", "probeFailure")) {
      try (var service = new BackendService(
               new IpcWorkerDriver(worker, logs, ref -> { throw new AssertionError(); }, true))) {
        var handle = get(service.start(ServiceTest.request(operation)));
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (handle.latestStatistics() == null
            && !handle.completion().toCompletableFuture().isDone() && System.nanoTime() < deadline)
          Thread.sleep(10);
        check(get(handle.applyControl("finish", new Control(operation, "true")))
                .status()
                .equals("APPLIED"));
        var ended = get(handle.completion());
        check(ended.failures().stream().noneMatch(f -> f.code().startsWith("IPC_")));
        if (operation.equals("probeExit"))
          check(ended.failures().stream().anyMatch(f -> f.code().equals("NO_VIDEO")));
        else
          check(ended.failures().stream().anyMatch(f
              -> f.code().equals("HOST_CONFLICT") && f.details().get("currentAppId").equals("43")));
        passed++;
        System.out.println(
            "PASS native terminal-event draining " + operation + " (fixture, no media)");
      }
    }
    for (int i = 0; i < 3; i++) {
      try (var service = new BackendService(driver)) {
        var handle = get(service.start(ServiceTest.request("repeat-" + i)));
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(7);
        while (handle.latestStatistics() == null && !handle.completion().toCompletableFuture().isDone()
            && System.nanoTime() < deadline) Thread.sleep(10);
        check(handle.latestStatistics() != null);
        long pid = Long.parseLong(handle.snapshot().effective().get("workerPid"));
        Path directory = lease(pid);
        if (i == 0) {
          ProcessHandle.of(pid).orElseThrow().destroyForcibly();
          check(get(handle.completion()).outcome().equals("FAILED"));
        } else check(get(handle.disconnect("repeat-stop")).outcome().equals("CANCELLED"));
        check(!live(pid) && !Files.exists(directory));
      }
    }
    check(Thread.getAllStackTraces().keySet().stream().noneMatch(t -> t.getName().equals("delos-worker-owner")));
    passed++;
    System.out.println("PASS native unexpected worker death, repeated sessions and owner cleanup");
    for (boolean force : List.of(true, false)) {
    Process supervisor =
        new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin/java").toString(),
            "-Xmx128m", "--add-modules", "jdk.net", "-cp", System.getProperty("java.class.path"),
            "org.delos.backend.v2.Client", "probe", "--worker", worker.toString(), "--logs",
            logs.toString(), "--seconds", "30")
            .redirectError(logs.resolve("supervisor.stderr").toFile())
            .start();
    long child = 0;
    Path abandoned = null;
    try {
      var reader = supervisor.inputReader();
      long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
      while (child == 0 && System.nanoTime() < end) {
        if (reader.ready()) {
          String line = reader.readLine();
          if (line == null)
            break;
          var json = Wire.parse(line.getBytes(java.nio.charset.StandardCharsets.UTF_8));
          if (json.has("effective") && json.getAsJsonObject("effective").has("workerPid"))
            child =
                Long.parseLong(json.getAsJsonObject("effective").get("workerPid").getAsString());
        } else
          Thread.sleep(10);
      }
      check(child > 0);
      abandoned = lease(child);
      if (force) supervisor.destroyForcibly();
      else supervisor.destroy();
      check(supervisor.waitFor(2, TimeUnit.SECONDS));
      end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
      while (live(child) && System.nanoTime() < end) Thread.sleep(20);
      check(!live(child));
      passed++;
      System.out.println("PASS native backend termination force=" + force);
      SessionDirectories.reap();
      check(!Files.exists(abandoned));
      passed++;
      System.out.println("PASS conservative abandoned-session cleanup");
    } finally {
      if (supervisor.isAlive())
        supervisor.destroyForcibly();
      if (child > 0 && live(child))
        ProcessHandle.of(child).ifPresent(ProcessHandle::destroyForcibly);
    }
    }
    System.out.println("Native IPC tests: " + passed
        + ", failures: 0; probe mode only, no streaming host/display");
  }
}
