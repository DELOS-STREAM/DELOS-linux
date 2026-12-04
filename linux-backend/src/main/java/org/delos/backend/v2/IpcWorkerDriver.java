// SPDX-License-Identifier: GPL-3.0-or-later
package org.delos.backend.v2;
import static org.delos.backend.v2.Api.*;

import com.google.gson.*;
import java.net.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import jdk.net.ExtendedSocketOptions;
/** Real experimental worker adapter; pinned profile trust, no Compose/desktop models. */
public final class IpcWorkerDriver implements BackendService.Driver {
  public interface Credentials {
    Path resolve(CredentialRef ref) throws Exception;
  }
  private final Path worker, logs;
  private final Credentials credentials;
  private final boolean probe;
  public IpcWorkerDriver(Path worker, Path logs, Credentials credentials) {
    this(worker, logs, credentials, false);
  }
  IpcWorkerDriver(Path worker, Path logs, Credentials credentials, boolean probe) {
    this.worker = worker;
    this.logs = logs;
    this.credentials = credentials;
    this.probe = probe;
  }
  public Capabilities capabilities() {
    return new Capabilities(
        List.of(new CodecPath("H264", "UNKNOWN", 8, "AUTO", "AUTO", Evidence.UNKNOWN),
            new CodecPath("HEVC", "UNKNOWN", 8, "AUTO", "AUTO", Evidence.UNKNOWN)),
        true, true, probe ? Set.of("inputMode", "probeExit", "probeFailure") : Set.of("inputMode"),
        false,
        Map.of("HDR", "Not enabled in this adapter", "PyroWave/SGSR",
            "Isolated experimental extensions", "remoteQuit", "Host service not configured",
            "GPU/panel/audio timing", "No measurement source"));
  }
  public void validate(StartRequest r) {
    var o = r.options();
    if (!r.app().uuid().isBlank() || o.hdr() || o.fps().denominator() != 1
        || !Set.of("AUTO", "SOFTWARE").contains(o.decoder()) || !o.renderer().equals("AUTO")
        || !Set.of("FRAME_PACING", "VSYNC").contains(o.pacing()) || !o.display().equals("AUTO")
        || !o.scaling().equals("FIT") || !o.vrr().equals("AUTO") || !o.colorRange().equals("AUTO")
        || !o.audioRoute().equals("AUTO") || !o.extensions().isEmpty()
        || r.conflictPolicy() == ConflictPolicy.QUIT_AND_LAUNCH)
      throw new Rejected(
          "UNSUPPORTED", "configuration", "Requested policy requires an unimplemented capability");
  }
  public BackendService.Run launch(BackendService.Context context) throws Exception {
    Path root = SessionDirectories.create();
    IpcRun run = new IpcRun(context, root, probe);
    String startupStage = "worker-launch";
    try {
      Path verifiedWorker = WorkerArtifact.verify(worker);
      var r = context.request();
      var o = r.options();
      if (!probe) {
        Path original = credentials.resolve(r.credential());
        try {
          validateProfile(original, r);
        } catch (Exception invalid) {
          throw new Rejected("PROFILE_INVALID", "credentials",
              "Private profile is unavailable, unsafe, or does not match the selected host/app");
        }
        Path profile =
            Files.createDirectories(root.resolve("config/Moonlight Game Streaming Project"))
                .resolve("Moonlight.conf");
        Files.copy(original, profile);
        Files.setPosixFilePermissions(profile, PosixFilePermissions.fromString("rw-------"));
      }
      Files.createDirectories(
          logs, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
      if (!Files.getPosixFilePermissions(logs).equals(PosixFilePermissions.fromString("rwx------")))
        throw new Rejected(
            "LOG_DIRECTORY_UNSAFE", "diagnostics", "Log directory must be owner-private");
      Path log = Files.createTempFile(logs, "experimental-", ".log",
          PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
      run.log = log;
      Path socket = root.resolve("control");
      run.server = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
      run.server.bind(UnixDomainSocketAddress.of(socket));
      Files.setPosixFilePermissions(socket, PosixFilePermissions.fromString("rw-------"));
      run.server.configureBlocking(false);
      List<String> argv = new ArrayList<>(List.of(verifiedWorker.toString(), "stream",
          r.host().address(), r.app().title(), "--resolution", o.width() + "x" + o.height(),
          "--fps", "" + o.fps().numerator(), "--bitrate", "" + o.bitrateKbps(), "--display-mode",
          o.fullscreen() ? "fullscreen" : "windowed", "--video-codec",
          o.codec().equals("H264") ? "H.264" : "HEVC", "--video-decoder",
          o.decoder().equals("SOFTWARE") ? "software" : "auto", "--audio-config",
          switch (o.audioChannels()) {
            case 6 -> "5.1-surround";
            case 8 -> "7.1-surround";
            default -> "stereo";
          },
          "--delos-worker", "--vsync",
          o.pacing().equals("FRAME_PACING") ? "--frame-pacing" : "--no-frame-pacing", "--no-hdr"));
      ProcessBuilder builder = new ProcessBuilder(argv)
                                   .directory(root.toFile())
                                   .redirectErrorStream(true)
                                   .redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()));
      builder.environment().put("DELOS_EXPERIMENTAL_IPC", "1");
      builder.environment().put("DELOS_IPC_PARENT_PID", "" + ProcessHandle.current().pid());
      if (probe)
        builder.environment().put("DELOS_IPC_PROBE", "1");
      else
        builder.environment().remove("DELOS_IPC_PROBE");
      for (String dir : List.of("CONFIG", "CACHE", "DATA"))
        builder.environment().put(
            "XDG_" + dir + "_HOME", root.resolve(dir.toLowerCase()).toString());
      if (context.cancelled())
        throw new InterruptedException("Launch cancelled");
      Files.writeString(log, "DELOS environment: " + environmentEvidence(builder.environment()) + "\n",
          StandardOpenOption.APPEND);
      run.owner = new WorkerProcessOwner(builder);
      context.onAbort(() -> run.terminate(true));
      run.owner.start();
      run.process = run.owner.process();
      SessionDirectories.lease(root, run.process);
      context.onAbort(() -> run.terminate(true));
      context.connecting(log.getFileName().toString());
      context.facts(false, Map.of("workerPid", "" + run.process.pid()), null, InputMode.GAMEPLAY);
      byte[] random = new byte[32];
      new SecureRandom().nextBytes(random);
      String token = HexFormat.of().formatHex(random);
      var bootstrap = Wire.object("socket", socket.toString(), "token", token, "sessionId",
          context.sessionId(), "generation", "" + context.generation());
      try (var stdin = run.process.getOutputStream()) {
        stdin.write((bootstrap + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
      }
      startupStage = "ipc-connect";
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
      SocketChannel channel = null;
      while (channel == null && System.nanoTime() < deadline && !context.cancelled()
          && run.process.isAlive()) {
        channel = run.server.accept();
        if (channel == null)
          Thread.sleep(5);
      }
      if (channel == null) {
        if (context.cancelled()) throw new InterruptedException("Launch cancelled");
        if (!run.process.isAlive()) throw new Rejected("WORKER_EXITED", "worker-exit", "Worker exited before IPC connection");
        throw new Rejected("IPC_CONNECT_TIMEOUT", "ipc-connect", "IPC socket connection timeout");
      }
      startupStage = "ipc-authentication";
      var peer = channel.getOption(ExtendedSocketOptions.SO_PEERCRED);
      if (!peer.user().getName().equals(Files.getOwner(root).getName())) {
        channel.close();
        throw new Rejected("IPC_AUTH_FAILED", "ipc-authentication", "IPC peer mismatch");
      }
      run.channel = new Wire.Channel(channel);
      JsonObject hello = run.channel.read(5000);
      run.validate(hello);
      if (!Wire.string(hello, "type").equals("hello")
          || !Wire.string(hello.getAsJsonObject("payload"), "token").equals(token))
        throw new Rejected("IPC_AUTH_FAILED", "ipc-authentication", "IPC authentication failed");
      run.reader = new Thread(run::readLoop, "delos-worker-ipc");
      run.reader.setDaemon(true);
      run.reader.start();
      startupStage = "ipc-start";
      var ack = run.call("start",
          Wire.object("appId", r.app().appId(), "uuid", r.app().uuid(), "startupOptions",
              new Gson().toJsonTree(r.options())));
      if (!Wire.string(ack, "status").equals("APPLIED"))
        throw new java.io.IOException("Worker rejected start");
      context.onAbort(() -> {});
      return run;
    } catch (Throwable failure) {
      run.diagnostic(failure);
      if (run.owner != null) {
        if (!context.cancelled())
          context.failed(failure instanceof Rejected rejected ? rejected.failure() :
              new Failure("START_FAILED", startupStage, false,
                  "Experimental worker setup failed; inspect private diagnostics"));
        run.terminate(true);
        return run;
      }
      run.cleanup();
      if (failure instanceof Exception e)
        throw e;
      throw (Error) failure;
    }
  }
  static Map<String, String> environmentEvidence(Map<String, String> env) {
    var result = new TreeMap<String, String>();
    // Never dump the process environment: it may contain credentials.
    for (String key : List.of("WAYLAND_DISPLAY", "DISPLAY", "XDG_RUNTIME_DIR",
        "SDL_VIDEODRIVER", "QT_QPA_PLATFORM", "WAYLAND_SOCKET", "SDL_VIDEO_DRIVER"))
      result.put(key, env.getOrDefault(key, "").isEmpty() ? "unset" : "set");
    String runtime = env.getOrDefault("XDG_RUNTIME_DIR", "");
    String display = env.getOrDefault("WAYLAND_DISPLAY", "");
    try {
      String identity = runtime + "\n" + display + "\n" + env.getOrDefault("DISPLAY", "");
      result.put("displayIdentity", HexFormat.of().formatHex(
          java.security.MessageDigest.getInstance("SHA-256").digest(
              identity.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
      Path socket = Path.of(display);
      if (!socket.isAbsolute()) socket = Path.of(runtime).resolve(socket);
      result.put("waylandSocketExists", "" + (!display.isEmpty() && Files.exists(socket)));
      result.put("runtimeDirectoryExists", "" + (!runtime.isEmpty() && Files.isDirectory(Path.of(runtime))));
    } catch (Exception ignored) { result.put("displayCheck", "unavailable"); }
    return result;
  }
  static void validateProfile(Path profile, StartRequest request) throws Exception {
    if (!Files.isRegularFile(profile, LinkOption.NOFOLLOW_LINKS)
        || Files.size(profile) > 1024 * 1024)
      throw new java.io.IOException("Invalid credential profile");
    if (Files.getPosixFilePermissions(profile).stream().anyMatch(
            p -> p.name().startsWith("GROUP_") || p.name().startsWith("OTHERS_")))
      throw new java.io.IOException("Credential profile must be owner-private");
    Map<String, String> values = new HashMap<>();
    String section = "";
    for (String line : Files.readAllLines(profile)) {
      if (line.startsWith("[") && line.endsWith("]")) {
        section = line;
        continue;
      }
      int eq = line.indexOf('=');
      if (eq > 0
          && values.putIfAbsent(section + line.substring(0, eq), line.substring(eq + 1)) != null)
        throw new java.io.IOException("Duplicate profile key");
    }
    if (!Objects.equals(values.get("[hosts]1\\uuid"), request.host().id())
        || !Objects.equals(values.get("[General]quitAppAfter"), "false")
        || !Objects.equals(values.get("[hosts]size"), "1")
        || !Objects.equals(values.get("[hosts]1\\manualaddress"), request.host().address())
        || !Objects.equals(values.get("[hosts]1\\manualport"), "" + request.host().port())
        || !Objects.equals(values.get("[hosts]1\\apps\\1\\id"), "" + request.app().appId())
        || !Objects.equals(values.get("[hosts]1\\apps\\size"), "1"))
      throw new java.io.IOException("Credential profile/host/app mismatch");
  }
  private static final class IpcRun implements BackendService.Run {
    private final BackendService.Context context;
    private final Path root;
    private final boolean probe;
    private Path log;
    private volatile Process process;
    private volatile WorkerProcessOwner owner;
    private final AtomicBoolean disconnectRequested = new AtomicBoolean();
    private volatile Wire.Channel channel;
    private volatile ServerSocketChannel server;
    private Thread reader;
    private final AtomicBoolean stopping = new AtomicBoolean(), nativeEnded = new AtomicBoolean();
    private long lastSequence;
    private final ConcurrentHashMap<String, CompletableFuture<JsonObject>> pending =
        new ConcurrentHashMap<>();
    IpcRun(BackendService.Context context, Path root, boolean probe) {
      this.context = context;
      this.root = root;
      this.probe = probe;
    }
    private void diagnostic(Throwable failure) {
      if (log != null)
        try (var writer =
                 new java.io.PrintWriter(Files.newBufferedWriter(log, StandardOpenOption.APPEND))) {
          failure.printStackTrace(writer);
        } catch (Exception ignored) {
        }
    }
    public boolean isAlive() {
      return owner != null && owner.isAlive();
    }
    public boolean sessionEnded() {
      return nativeEnded.get();
    }
    public Integer exitCode() {
      if (process == null || process.isAlive())
        return null;
      if (reader != null && Thread.currentThread() != reader)
        try {
          reader.join(250);
          if (reader.isAlive())
            context.failed(new Failure(
                "IPC_DRAIN_TIMEOUT", "transport", false, "Final worker events were not drained"));
        } catch (InterruptedException error) {
          Thread.currentThread().interrupt();
        }
      return process.exitValue();
    }
    void validate(JsonObject frame) throws Exception {
      if (frame == null || !frame.has("major")
          || new java.math.BigDecimal(frame.get("major").getAsString()).intValueExact() != 1
          || !Wire.string(frame, "sessionId").equals(context.sessionId())
          || !Wire.string(frame, "generation").equals("" + context.generation()))
        throw new java.io.IOException("Invalid protocol identity");
      long seq = Long.parseLong(Wire.string(frame, "sequence"));
      if (seq <= lastSequence)
        throw new java.io.IOException("Stale protocol sequence");
      lastSequence = seq;
    }
    void send(String type, String requestId, JsonObject payload) throws Exception {
      channel.write(
          Wire.object("major", 1, "minor", 0, "type", type, "requestId", requestId, "sessionId",
              context.sessionId(), "generation", "" + context.generation(), "payload", payload));
    }
    JsonObject call(String type, JsonObject payload) throws Exception {
      if (pending.size() >= 32)
        throw new java.io.IOException("Pending IPC budget");
      String id = UUID.randomUUID().toString();
      var future = new CompletableFuture<JsonObject>();
      pending.put(id, future);
      try {
        send(type, id, payload);
        return future.get(1500, TimeUnit.MILLISECONDS);
      } finally {
        pending.remove(id);
      }
    }
    void readLoop() {
      try {
        while (!stopping.get()) {
          JsonObject frame = channel.read(200);
          if (frame == null)
            continue;
          validate(frame);
          String type = Wire.string(frame, "type");
          JsonObject data = frame.getAsJsonObject("payload");
          if (data == null)
            throw new java.io.IOException("Missing payload");
          switch (type) {
            case "result" -> {
              var future = pending.get(Wire.string(frame, "requestId"));
              if (future != null)
                future.complete(data);
            }
            case "state" -> {
              if (Wire.string(data, "state").equals("ENDED")) {
                if (!disconnectRequested.get() && !probe)
                  context.failed(new Failure("WORKER_UNEXPECTED_EXIT", "worker", false,
                      "Native session ended without an API disconnect"));
                nativeEnded.set(true);
                break;
              }
              if (!Wire.string(data, "state").equals("STREAMING")
                  || !data.get("connectionReady").getAsBoolean()
                  || !data.get("firstDecodedFrame").getAsBoolean()
                  || !data.get("firstPresentationSubmission").getAsBoolean())
                throw new java.io.IOException("Invalid readiness");
              context.ready(
                  Map.of("presentationEvidence", Wire.string(data, "presentationEvidence")));
            }
            case "statistics" -> {
              Map<String, Metric> metrics = new HashMap<>();
              for (var entry : data.entrySet()) {
                String key = entry.getKey();
                JsonElement value = entry.getValue();
                if (Set.of("decodedFrames", "submittedFrames", "droppedFrames", "renderCallUs",
                           "audioLatencyMs", "gpuMs")
                        .contains(key))
                  metrics.put(key,
                      new Metric(value.isJsonNull() ? null : value.getAsString(),
                          key.endsWith("Ms")       ? "ms"
                              : key.endsWith("Us") ? "us"
                                                   : "frames",
                          value.isJsonNull() ? "unavailable" : "native-cumulative"));
              }
              context.decodedFrame(new java.math.BigInteger(
                  Wire.string(data, "decodedFrames")).signum() > 0);
              context.statistics(new Statistics(
                  Wire.string(frame, "monotonicNs"), Wire.string(frame, "clockDomain"), metrics));
              Map<String, String> effective = new HashMap<>();
              for (String key : List.of("decoder", "renderer", "hardwareDecode", "windowId",
                       "displayBackend", "captureActive", "videoWidth", "videoHeight", "targetFps",
                       "videoFormat", "audioChannels", "audioRate"))
                if (data.has(key) && !data.get(key).isJsonNull()
                    && !data.get(key).getAsString().isEmpty())
                  effective.put(key, data.get(key).getAsString());
              if (data.has("audioReady") && !data.get("audioReady").isJsonNull())
                context.audioReady(data.get("audioReady").getAsBoolean());
              context.facts(data.get("connectionReady").getAsBoolean(), effective,
                  data.get("focused").getAsBoolean(),
                  InputMode.valueOf(Wire.string(data, "inputMode")));
            }
            case "menuRequested" -> context.menuRequested();
            case "error" -> {
              Map<String, String> details = new HashMap<>();
              if (data.has("details")) {
                for (var field : data.getAsJsonObject("details").entrySet()) {
                  if (details.size() >= 16 || !field.getValue().isJsonPrimitive())
                    throw new java.io.IOException("Invalid error details");
                  details.put(field.getKey(), field.getValue().getAsString());
                }
              }
              String code = Wire.string(data, "code");
              context.failed(
                  new Failure(code, Wire.string(data, "stage"), code.equals("HOST_CONFLICT"),
                      "Native session failed; inspect private diagnostics", details));
            }
            default -> throw new java.io.IOException("Unknown mandatory worker message");
          }
        }
      } catch (Throwable error) {
        if (!stopping.get() && !context.cancelled()
            && !(error instanceof java.io.EOFException && nativeEnded.get())) {
          diagnostic(error);
          context.failed(new Failure("IPC_FAILED", "transport", false, "Experimental IPC failed"));
          terminate(true);
        }
      } finally {
        pending.values().forEach(
            f -> f.completeExceptionally(new java.io.IOException("Worker IPC closed")));
      }
    }
    public ControlResult control(Control control) throws Exception {
      if (probe && Set.of("probeExit", "probeFailure").contains(control.name())
          && control.value().equals("true")) {
        var result = call(control.name(), Wire.object());
        return new ControlResult(Wire.string(result, "status"), control.value(), null,
            "Explicit offline probe operation");
      }
      if (!control.name().equals("inputMode")
          || !Set.of("GUI", "GAMEPLAY").contains(control.value()))
        return new ControlResult("UNSUPPORTED", control.value(), null, "Unsupported control/value");
      var result = call("inputMode", Wire.object("mode", control.value()));
      String status = Wire.string(result, "status");
      String applied = result.has("mode") ? Wire.string(result, "mode") : null;
      if (applied != null) {
        var snapshot = context.handleSnapshot();
        context.facts(snapshot.connectionReady(),
            Map.of("captureActive",
                result.has("captureActive") ? result.get("captureActive").getAsString()
                                            : "unknown"),
            result.has("focused") ? result.get("focused").getAsBoolean() : null,
            InputMode.valueOf(applied));
      }
      return new ControlResult(
          status, control.value(), applied, status.equals("APPLIED") ? null : status);
    }
    public void terminate(boolean force) {
      disconnectRequested.set(true);
      if (force) {
        stopping.set(true);
        if (owner != null) owner.terminate(true);
        closeSocket();
      } else if (channel != null) {
        try {
          send("disconnect", UUID.randomUUID().toString(), Wire.object());
        } catch (Exception ignored) {
          if (owner != null) owner.terminate(false);
        }
      } else if (owner != null)
        owner.terminate(false);
    }
    private void closeSocket() {
      try {
        if (channel != null)
          channel.close();
      } catch (Exception ignored) {
      }
      try {
        if (server != null)
          server.close();
      } catch (Exception ignored) {
      }
    }
    public void cleanup() throws Exception {
      stopping.set(true);
      closeSocket();
      if (reader != null && Thread.currentThread() != reader)
        reader.join(500);
      if (isAlive())
        throw new java.io.IOException("Worker death unconfirmed");
      if (owner != null) owner.awaitExit(500);
      try (var paths = Files.walk(root)) {
        for (Path file : paths.sorted(Comparator.reverseOrder()).toList())
          Files.deleteIfExists(file);
      }
    }
  }
}
