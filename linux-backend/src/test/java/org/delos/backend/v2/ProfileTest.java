// SPDX-License-Identifier: GPL-3.0-or-later
package org.delos.backend.v2;
import java.nio.file.*;
import java.util.*;
public final class ProfileTest {
  public static void main(String[] args) throws Exception {
    Path root = Files.createTempDirectory("delos-profile-test-");
    int passed = 0;
    try {
      Path cert = root.resolve("cert.pem"), key = root.resolve("key.pem"),
           log = root.resolve("openssl.log");
      Process process = new ProcessBuilder("openssl", "req", "-x509", "-newkey", "rsa:2048",
          "-nodes", "-subj", "/CN=DELOS-offline-fixture", "-keyout", key.toString(), "-out",
          cert.toString(), "-days", "1")
                            .redirectErrorStream(true)
                            .redirectOutput(log.toFile())
                            .start();
      if (!process.waitFor(10, java.util.concurrent.TimeUnit.SECONDS) || process.exitValue() != 0)
        throw new AssertionError("openssl fixture failed");
      Path id = root.resolve("id");
      Files.writeString(id, "offline-fixture-client");
      Path output = root.resolve("profile.conf");
      Map<String, String> options = new HashMap<>(Map.of("output", output.toString(), "client-cert",
          cert.toString(), "client-key", key.toString(), "server-cert", cert.toString(),
          "client-id-file", id.toString(), "server-id", "offline-host", "host", "fixture.invalid",
          "app-id", "42", "title", "Fixture"));
      Profiles.prepare(options);
      if ((Files.getPosixFilePermissions(output).stream().anyMatch(
              p -> p.name().startsWith("GROUP_") || p.name().startsWith("OTHERS_"))))
        throw new AssertionError();
      passed++;
      if (!Files.readString(output).contains("quitAppAfter=false"))
        throw new AssertionError();
      passed++;
      try {
        Profiles.prepare(options);
        throw new AssertionError("Overwrote profile");
      } catch (FileAlreadyExistsException expected) {
        passed++;
      }
      options.put("output", root.resolve("other.conf").toString());
      options.put("unknown", "x");
      try {
        Profiles.prepare(options);
        throw new AssertionError("Accepted unknown option");
      } catch (IllegalArgumentException expected) {
        passed++;
      }
      var request = ServiceTest.request("profile-load");
      var host = new Api.HostRef("offline-host", "fixture.invalid", 47989);
      var matched = new Api.StartRequest(request.operationId(), host, request.credential(),
          request.app(), request.options(), request.settingsRevision(), request.conflictPolicy());
      IpcWorkerDriver.validateProfile(output, matched);
      passed++;
      try {
        IpcWorkerDriver.validateProfile(output, request);
        throw new AssertionError("Accepted wrong host identity");
      } catch (java.io.IOException expected) {
        passed++;
      }
      System.out.println(
          "Profile tests: " + passed + ", failures: 0; generated offline certificates only");
    } finally {
      SessionDirectories.delete(root);
    }
  }
}
