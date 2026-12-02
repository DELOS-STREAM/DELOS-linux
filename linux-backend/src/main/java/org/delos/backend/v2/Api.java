// SPDX-License-Identifier: GPL-3.0-or-later
package org.delos.backend.v2;
import java.util.*;
/** Provisional API 2.0: no GUI objects or key material. */
public final class Api {
  private Api() {}
  public static final int MAJOR = 2;
  public enum State { VALIDATING, CONNECTING, STREAMING, STOPPING, ENDED }
  public enum Evidence { UNKNOWN, CANDIDATE, INITIALIZED, SESSION_CONFIRMED }
  public enum EventKind { LIFECYCLE, STATE_UPDATED, MENU_REQUESTED }
  public enum InputMode { GUI, GAMEPLAY }
  public enum ConflictPolicy { ASK, RESUME_SELECTED, QUIT_AND_LAUNCH }
  public record HostRef(String id, String address, int port) {
    public HostRef {
      text(id);
      text(address);
      if (port < 1 || port > 65535)
        throw new IllegalArgumentException("Invalid port");
    }
  }
  public record AppRef(int appId, String uuid, String title) {
    public AppRef {
      if (appId < 1)
        throw new IllegalArgumentException("Invalid app ID");
      text(title);
      uuid = uuid == null ? "" : uuid;
    }
  }
  public record CredentialRef(String id) {
    public CredentialRef {
      text(id);
    }
  }
  public record Rate(int numerator, int denominator) {
    public Rate {
      if (numerator < 1 || denominator < 1 || numerator / (double) denominator > 1000)
        throw new IllegalArgumentException("Invalid FPS");
    }
  }
  public record Options(int width, int height, Rate fps, int bitrateKbps, String codec,
      String decoder, String renderer, String pacing, boolean fullscreen, boolean hdr,
      String display, String scaling, String vrr, String colorRange, int audioChannels,
      String audioRoute, Map<String, String> extensions) {
    public Options {
      if (width < 1 || height < 1 || width > 16384 || height > 16384 || bitrateKbps < 1
          || bitrateKbps > 1000000 || !Set.of(2, 6, 8).contains(audioChannels))
        throw new IllegalArgumentException("Invalid options");
      Objects.requireNonNull(fps);
      for (String s :
          List.of(codec, decoder, renderer, pacing, display, scaling, vrr, colorRange, audioRoute))
        text(s);
      extensions = Map.copyOf(extensions);
      if (extensions.size() > 16)
        throw new IllegalArgumentException("Extension limit");
    }
    public static Options baseline() {
      return new Options(1920, 1080, new Rate(60, 1), 20000, "H264", "AUTO", "AUTO", "FRAME_PACING",
          true, false, "AUTO", "FIT", "AUTO", "AUTO", 2, "AUTO", Map.of());
    }
  }
  public record StartRequest(String operationId, HostRef host, CredentialRef credential, AppRef app,
      Options options, String settingsRevision, ConflictPolicy conflictPolicy) {
    public StartRequest {
      text(operationId);
      Objects.requireNonNull(host);
      Objects.requireNonNull(credential);
      Objects.requireNonNull(app);
      Objects.requireNonNull(options);
      text(settingsRevision);
      Objects.requireNonNull(conflictPolicy);
    }
  }
  public record CodecPath(String codec, String profile, int bitDepth, String decoder,
      String renderer, Evidence evidence) {}
  public record Capabilities(List<CodecPath> paths, boolean readiness, boolean telemetry,
      Set<String> controls, boolean remoteQuit, Map<String, String> unavailable) {
    public Capabilities {
      paths = List.copyOf(paths);
      controls = Set.copyOf(controls);
      unavailable = Map.copyOf(unavailable);
    }
  }
  public record Failure(
      String code, String stage, boolean recoverable, String message, Map<String, String> details) {
    public Failure {
      details = Map.copyOf(details);
      if (details.size() > 16)
        throw new IllegalArgumentException("Error detail limit");
    }
    public Failure(String code, String stage, boolean recoverable, String message) {
      this(code, stage, recoverable, message, Map.of());
    }
  }
  public static final class Rejected extends RuntimeException {
    private final Failure failure;
    public Rejected(String code, String stage, String message) {
      super(message);
      failure = new Failure(code, stage, true, message);
    }
    public Failure failure() {
      return failure;
    }
  }
  public record Control(String name, String value) {
    public Control {
      text(name);
      text(value);
    }
  }
  public record ControlResult(String status, String requested, String applied, String reason) {}
  public record Result(String outcome, Integer exitCode, List<Failure> failures) {
    public Result {
      failures = List.copyOf(failures);
    }
  }
  public record Snapshot(String sessionId, long generation, long sequence, State state,
      StartRequest requested, Map<String, String> effective, boolean connectionReady,
      boolean firstDecodedFrame, boolean firstPresentationSubmission, Boolean audioReady,
      InputMode inputMode, Boolean focused, long menuRequestSerial, String diagnosticRef,
      Result terminal) {
    public Snapshot {
      effective = Map.copyOf(effective);
    }
  }
  public record Event(long sequence, State state, EventKind kind, long serviceNanos) {}
  public record Update(Snapshot snapshot, List<Event> events, boolean resync) {
    public Update {
      events = List.copyOf(events);
    }
  }
  public record Metric(String value, String unit, String source) {}
  public record Statistics(String sampleId, String clockDomain, Map<String, Metric> metrics) {
    public Statistics {
      metrics = Map.copyOf(metrics);
      if (metrics.size() > 64)
        throw new IllegalArgumentException("Metric limit");
    }
  }
  static void text(String value) {
    if (value == null || value.isBlank() || value.length() > 4096
        || value.chars().anyMatch(Character::isISOControl))
      throw new IllegalArgumentException("Invalid text field");
  }
}
