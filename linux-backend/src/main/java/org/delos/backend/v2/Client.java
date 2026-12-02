// SPDX-License-Identifier: GPL-3.0-or-later
package org.delos.backend.v2;
import static org.delos.backend.v2.Api.*;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
/** Standalone control client; no Compose, discovery UI or per-frame JNI. */
public final class Client {
  private static final com.google.gson.Gson JSON =
      new com.google.gson.GsonBuilder().serializeNulls().create();
  public static void main(String[] args) throws Exception {
    if (args.length == 0 || args[0].equals("help")) {
      System.out.println(
          "capabilities | probe --worker PATH [--seconds 3] | prepare-profile --output PATH "
          + "--client-cert PEM --client-key PKCS8 --server-cert PEM --client-id-file PATH "
          + "--server-id UUID --host HOST --app-id ID --title TITLE | stream --worker PATH "
          + "--profile PATH --server-id UUID --host HOST --app-id ID --title TITLE [--codec H264 "
          + "--fps 60 --width 1920 --height 1080 --bitrate 20000 --seconds N --logs DIR]. During "
          + "stream: gui, gameplay, disconnect on stdin.");
      return;
    }
    Map<String, String> opts = new HashMap<>();
    for (int i = 1; i < args.length; i += 2) {
      if (i + 1 >= args.length || !args[i].startsWith("--")
          || opts.put(args[i].substring(2), args[i + 1]) != null)
        throw new IllegalArgumentException("Invalid options");
    }
    if (args[0].equals("prepare-profile")) {
      Profiles.prepare(opts);
      System.out.println("Private paired profile prepared; pairing itself was not performed.");
      return;
    }
    Path executable = Path.of(opts.getOrDefault(
        "worker", System.getProperty("delos.experimental.worker", "delos-stream-worker-ipc1")));
    Path logDir = Path.of(opts.getOrDefault("logs",
        Path.of(System.getenv().getOrDefault(
                    "XDG_STATE_HOME", System.getProperty("user.home") + "/.local/state"),
                "delos-backend-experimental", "logs")
            .toString()));
    boolean probe = args[0].equals("probe");
    if (!probe && !args[0].equals("capabilities") && !args[0].equals("stream"))
      throw new IllegalArgumentException("Unknown command");
    if (!Set.of("worker", "logs", "profile", "host", "server-id", "port", "app-id", "title",
                "codec", "decoder", "fps", "width", "height", "bitrate", "pacing", "channels",
                "windowed", "seconds")
            .containsAll(opts.keySet()))
      throw new IllegalArgumentException("Unknown client option");
    if (opts.containsKey("windowed") && !Set.of("true", "false").contains(opts.get("windowed")))
      throw new IllegalArgumentException("Invalid windowed value");
    var driver =
        new IpcWorkerDriver(executable, logDir, ref -> Path.of(required(opts, "profile")), probe);
    try (var backend = new BackendService(driver)) {
      if (args[0].equals("capabilities")) {
        System.out.println(JSON.toJson(driver.capabilities()));
        return;
      }
      var options = new Options(integer(opts, "width", 1920), integer(opts, "height", 1080),
          new Rate(integer(opts, "fps", 60), 1), integer(opts, "bitrate", 20000),
          opts.getOrDefault("codec", "H264"), opts.getOrDefault("decoder", "AUTO"), "AUTO",
          opts.getOrDefault("pacing", "FRAME_PACING"),
          !opts.getOrDefault("windowed", "false").equals("true"), false, "AUTO", "FIT", "AUTO",
          "AUTO", integer(opts, "channels", 2), "AUTO", Map.of());
      var request = new StartRequest(UUID.randomUUID().toString(),
          new HostRef(probe ? "fixture" : required(opts, "server-id"),
              probe ? "fixture.invalid" : required(opts, "host"), integer(opts, "port", 47989)),
          new CredentialRef("paired-profile"),
          new AppRef(probe ? 42 : Integer.parseInt(required(opts, "app-id")), "",
              probe ? "Protocol probe" : required(opts, "title")),
          options, "standalone-client", ConflictPolicy.ASK);
      BackendService.Handle handle;
      try {
        handle = backend.start(request).toCompletableFuture().get();
      } catch (ExecutionException e) {
        Throwable cause = e.getCause();
        if (cause instanceof Rejected rejected) {
          System.out.println(JSON.toJson(rejected.failure()));
          System.exit(2);
          return;
        }
        throw e;
      }
      Thread hook = new Thread(() -> {
        try {
          backend.closeAsync().toCompletableFuture().get(10, TimeUnit.SECONDS);
        } catch (Exception ignored) {
        }
      });
      Runtime.getRuntime().addShutdownHook(hook);
      Thread input = new Thread(() -> {
        try {
          var reader = new java.io.BufferedReader(new java.io.InputStreamReader(System.in));
          String line;
          while ((line = reader.readLine()) != null) {
            if (line.equals("disconnect")) {
              handle.disconnect(UUID.randomUUID().toString());
              break;
            }
            if (line.equals("gui") || line.equals("gameplay")) {
              String mode = line.toUpperCase(Locale.ROOT);
              if (mode.equals("GAMEPLAY"))
                Thread.sleep(2000);
              var result =
                  handle.applyControl(UUID.randomUUID().toString(), new Control("inputMode", mode))
                      .toCompletableFuture()
                      .get();
              System.out.println(JSON.toJson(result));
            }
          }
        } catch (Exception ignored) {
        }
      }, "backend-console");
      input.setDaemon(true);
      if (!probe)
        input.start();
      int seconds = integer(opts, "seconds", probe ? 3 : 0);
      if (seconds < 0 || seconds > 86400)
        throw new IllegalArgumentException("Invalid duration");
      long stopAt =
          seconds == 0 ? Long.MAX_VALUE : System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
      long sequence = 0;
      String sample = null;
      try {
        while (!handle.completion().toCompletableFuture().isDone()) {
          var snapshot = handle.snapshot();
          if (snapshot.sequence() != sequence) {
            sequence = snapshot.sequence();
            print(snapshot);
          }
          var stats = handle.latestStatistics();
          if (stats != null && !stats.sampleId().equals(sample)) {
            sample = stats.sampleId();
            System.out.println(Wire.object("api", 2, "type", "statistics", "sessionId",
                snapshot.sessionId(), "data", JSON.toJsonTree(stats)));
          }
          if (System.nanoTime() >= stopAt)
            handle.disconnect("duration-limit");
          Thread.sleep(50);
        }
        print(handle.snapshot());
        var result = handle.completion().toCompletableFuture().get();
        System.out.println(
            Wire.object("api", 2, "type", "result", "data", JSON.toJsonTree(result)));
        if (result.outcome().equals("FAILED"))
          System.exit(1);
      } finally {
        backend.closeAsync().toCompletableFuture().get(10, TimeUnit.SECONDS);
        Runtime.getRuntime().removeShutdownHook(hook);
      }
    }
  }
  private static void print(Snapshot s) {
    System.out.println(Wire.object("api", 2, "type", "state", "sessionId", s.sessionId(),
        "generation", "" + s.generation(), "sequence", "" + s.sequence(), "state", s.state().name(),
        "connectionReady", s.connectionReady(), "firstDecodedFrame", s.firstDecodedFrame(),
        "firstPresentationSubmission", s.firstPresentationSubmission(), "focused", s.focused(),
        "menuRequestSerial", "" + s.menuRequestSerial(), "inputMode", s.inputMode().name(),
        "diagnosticRef", s.diagnosticRef(), "effective", JSON.toJsonTree(s.effective())));
  }
  static String required(Map<String, String> options, String key) {
    return Objects.requireNonNull(options.get(key), "Missing --" + key);
  }
  private static int integer(Map<String, String> options, String key, int value) {
    return Integer.parseInt(options.getOrDefault(key, "" + value));
  }
}
