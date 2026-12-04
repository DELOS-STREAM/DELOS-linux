// SPDX-License-Identifier: GPL-3.0-or-later
package org.delos.backend.v2;
import com.google.gson.*;
import java.net.*;
import java.nio.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;
import java.util.concurrent.*;
/** Exercises the compiled worker parser directly, never a host or renderer. */
public final class NativeProtocolTest {
  static int passed;
  static Path executable;
  static final class Peer implements AutoCloseable {
    final Path root = Files.createTempDirectory("delos-native-wire-");
    final ServerSocketChannel server;
    final Process process;
    final WorkerProcessOwner owner;
    final SocketChannel socket;
    final Wire.Channel wire;
    Peer() throws Exception { this(true); }
    Peer(boolean probe) throws Exception { this(probe, null); }
    Peer(boolean probe, ExecutorService launcher) throws Exception {
      Files.setPosixFilePermissions(root, PosixFilePermissions.fromString("rwx------"));
      Path endpoint = root.resolve("socket");
      server = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
      server.bind(UnixDomainSocketAddress.of(endpoint));
      server.configureBlocking(false);
      var builder = new ProcessBuilder(executable.toString())
                        .redirectErrorStream(true)
                        .redirectOutput(root.resolve("worker.log").toFile());
      if (probe) builder.environment().put("DELOS_IPC_PROBE", "1");
      else {
        builder.environment().remove("DELOS_IPC_PROBE");
        builder.environment().put("QT_QPA_PLATFORM", "offscreen");
        builder.environment().put("DELOS_IPC_TEST_INIT_DELAY_MS", "10000");
      }
      builder.environment().put("DELOS_EXPERIMENTAL_IPC", "1");
      builder.environment().put("DELOS_IPC_PARENT_PID", "" + ProcessHandle.current().pid());
      if (launcher == null) {
        owner = new WorkerProcessOwner(builder);
        owner.start();
      } else {
        owner = launcher.submit(() -> {
          var o = new WorkerProcessOwner(builder);
          o.start();
          return o;
        }).get(2, TimeUnit.SECONDS);
      }
      process = owner.process();
      try (var stdin = process.getOutputStream()) {
        stdin.write((Wire.object("socket", endpoint.toString(), "token", "1".repeat(64),
                         "sessionId", "test-session", "generation", "1")
            + "\n")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
      }
      SocketChannel accepted = null;
      long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
      while (accepted == null && System.nanoTime() < end) {
        accepted = server.accept();
        if (accepted == null)
          Thread.sleep(5);
      }
      if (accepted == null) {
        process.destroyForcibly();
        throw new AssertionError("Missing native hello");
      }
      socket = accepted;
      wire = new Wire.Channel(socket);
      if (wire.read(2000) == null)
        throw new AssertionError("Missing hello");
    }
    JsonObject request(String type, String id, JsonObject payload) {
      return Wire.object("major", 1, "minor", 0, "type", type, "requestId", id, "sessionId",
          "test-session", "generation", "1", "payload", payload);
    }
    JsonObject result() throws Exception {
      long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
      while (System.nanoTime() < end) {
        JsonObject frame = wire.read(100);
        if (frame != null && Wire.string(frame, "type").equals("result"))
          return frame;
      }
      throw new AssertionError("No result");
    }
    void bytes(byte[] bytes) throws Exception {
      ByteBuffer buffer = ByteBuffer.wrap(bytes);
      while (buffer.hasRemaining()) {
        if (socket.write(buffer) == 0)
          Thread.sleep(1);
      }
    }
    void dead() throws Exception {
      if (!process.waitFor(3, TimeUnit.SECONDS))
        throw new AssertionError("Malformed frame did not stop worker");
      if (process.exitValue() == 0)
        throw new AssertionError("Malformed frame succeeded");
    }
    public void close() throws Exception {
      try {
        wire.close();
        server.close();
      } finally {
        if (process.isAlive()) {
          process.destroyForcibly();
          process.waitFor(2, TimeUnit.SECONDS);
        }
        owner.awaitExit(2000);
        SessionDirectories.delete(root);
      }
    }
  }
  public static void main(String[] args) throws Exception {
    executable = Path.of(args[0]).toAbsolutePath();
    // Retire the launch executor deterministically; only the owner may be the
    // native child's Linux creating thread. Keep the compiled guard armed.
    var launcher = new ThreadPoolExecutor(1, 1, 100, TimeUnit.MILLISECONDS,
        new SynchronousQueue<Runnable>());
    try (var service = new BackendService(new ServiceTest.Fake());
         Peer peer = new Peer(true, launcher)) {
      var session = ServiceTest.get(service.start(ServiceTest.request("sustained-streaming-fixture")));
      ServiceTest.ready(session);
      peer.wire.write(peer.request("start", "long-probe", Wire.object("appId", 42)));
      peer.result();
      // Retire only after the authenticated hello/start prove the guard is armed.
      launcher.allowCoreThreadTimeOut(true);
      long retire = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
      while (launcher.getPoolSize() != 0 && System.nanoTime() < retire) Thread.sleep(10);
      if (launcher.getPoolSize() != 0 || !peer.process.isAlive())
        throw new AssertionError("Launch retirement killed native owner");
      passed++;
      System.out.println("PASS native cached launch executor retirement preserves child");
      long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(65);
      int samples = 0;
      while (System.nanoTime() < end) {
        var frame = peer.wire.read(250);
        if (!peer.process.isAlive()) throw new AssertionError("Native owner died before 65 seconds");
        if (session.snapshot().state() != Api.State.STREAMING
            || session.completion().toCompletableFuture().isDone())
          throw new AssertionError("Streaming lifecycle ended before 65 seconds");
        if (frame != null && Wire.string(frame, "type").equals("statistics")) samples++;
      }
      if (samples < 60) throw new AssertionError("Sustained native telemetry missing");
      ServiceTest.get(session.disconnect("long-streaming-stop"));
      passed++;
      System.out.println("PASS service STREAMING lifecycle survives 65 seconds (service fixture, no media)");
      peer.wire.write(peer.request("disconnect", "long-stop", Wire.object()));
      if (!peer.process.waitFor(3, TimeUnit.SECONDS)) throw new AssertionError("Long probe did not stop");
      passed++;
      System.out.println("PASS native ownership survives 65 seconds (protocol fixture, no media)");
    } finally { launcher.shutdownNow(); }
    // Real entry path must authenticate before Qt/display/profile work. Delay start
    // deliberately, then cancel without starting any host or media fixture.
    try (Peer peer = new Peer(false)) {
      Thread.sleep(700);
      if (!peer.process.isAlive()) throw new AssertionError("Initialization ran before start");
      peer.wire.write(peer.request("disconnect", "cancel-before-start", Wire.object()));
      if (!peer.process.waitFor(4, TimeUnit.SECONDS)) throw new AssertionError("Cancellation stuck");
      String log = Files.readString(peer.root.resolve("worker.log"));
      if (log.contains("DELOS window:") || log.contains("first-decoded-frame") || log.contains("first-render-call-returned"))
        throw new AssertionError("Cancelled startup fabricated window/media evidence");
      if (!log.contains("stdin-bootstrap") || !log.contains("ipc-connected") || log.contains("qt-initialization"))
        throw new AssertionError("Early startup ordering/diagnostics");
      passed++;
    }
    try (Peer peer = new Peer(false)) {
      peer.wire.write(peer.request("start", "real-start", Wire.object("appId", 42)));
      if (!Wire.string(peer.result().getAsJsonObject("payload"), "status").equals("APPLIED"))
        throw new AssertionError("Real start rejected");
      Thread.sleep(300);
      peer.wire.write(peer.request("disconnect", "cancel-delayed", Wire.object()));
      if (!peer.process.waitFor(4, TimeUnit.SECONDS)) throw new AssertionError("Delayed init cancellation stuck");
      String log = Files.readString(peer.root.resolve("worker.log"));
      if (!log.contains("test-delayed-initialization") || log.contains("qt-initialization"))
        throw new AssertionError("Delay/cancel ordering");
      passed++;
    }
    try (Peer peer = new Peer()) {
      JsonObject start = peer.request("start", "one", Wire.object("appId", 42));
      peer.wire.write(start);
      if (!Wire.string(peer.result().getAsJsonObject("payload"), "status").equals("APPLIED"))
        throw new AssertionError();
      peer.wire.write(start);
      if (!Wire.string(peer.result().getAsJsonObject("payload"), "status").equals("APPLIED"))
        throw new AssertionError();
      passed++;
      start.getAsJsonObject("payload").addProperty("appId", 43);
      peer.wire.write(start);
      if (!Wire.string(peer.result().getAsJsonObject("payload"), "status")
              .equals("INVALID_REQUEST"))
        throw new AssertionError();
      passed++;
      peer.wire.write(peer.request("unknown", "two", Wire.object()));
      if (!Wire.string(peer.result().getAsJsonObject("payload"), "status").equals("UNSUPPORTED"))
        throw new AssertionError();
      passed++;
    }
    try (Peer peer = new Peer()) {
      var start = peer.request("start", "fraction", Wire.object("appId", 42.5));
      peer.wire.write(start);
      if (!Wire.string(peer.result().getAsJsonObject("payload"), "status")
              .equals("INVALID_REQUEST"))
        throw new AssertionError();
      passed++;
    }
    try (Peer peer = new Peer()) {
      var request = peer.request("start", "one", Wire.object("appId", 42));
      request.addProperty("major", 2);
      peer.wire.write(request);
      peer.dead();
      passed++;
    }
    try (Peer peer = new Peer()) {
      var request = peer.request("start", "one", Wire.object("appId", 42));
      request.addProperty("generation", "999");
      peer.wire.write(request);
      peer.dead();
      passed++;
    }
    try (Peer peer = new Peer()) {
      String json = peer.request("start", "one", Wire.object("appId", 42))
                        .toString()
                        .replace("\"major\":1", "\"major\":1,\"major\":1");
      peer.bytes((json + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
      peer.dead();
      passed++;
    }
    try (Peer peer = new Peer()) {
      peer.bytes(new byte[] {'{', '"', 'x', '"', ':', '"', (byte) 0xff, '"', '}', '\n'});
      peer.dead();
      passed++;
    }
    try (Peer peer = new Peer()) {
      byte[] frame = new byte[65536];
      Arrays.fill(frame, (byte) 'x');
      peer.bytes(frame);
      peer.dead();
      passed++;
    }
    System.out.println(
        "Native protocol tests: " + passed + ", failures: 0; compiled probe parser only");
  }
}
