// SPDX-License-Identifier: GPL-3.0-or-later
package org.delos.backend.v2;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
/** Prevents accidental execution of a legacy streaming binary before the IPC handshake. */
final class WorkerArtifact {
  private WorkerArtifact() {}
  static Path verify(Path requested) throws Exception {
    Path file = requested.toRealPath();
    Path sidecar = file.resolveSibling(file.getFileName() + ".sha256");
    if (!Files.isRegularFile(file) || !Files.isExecutable(file) || !Files.isRegularFile(sidecar)
        || Files.size(sidecar) > 1024)
      throw new Api.Rejected(
          "UNSUPPORTED_WORKER", "artifact", "Select a checksum-verified experimental IPC worker");
    String[] fields = Files.readString(sidecar).trim().split("\\s+");
    if (fields.length != 2 || !fields[0].matches("[0-9a-f]{64}")
        || !fields[1].equals(file.getFileName().toString()))
      throw new Api.Rejected(
          "UNSUPPORTED_WORKER", "artifact", "Invalid experimental worker sidecar");
    byte[] marker =
        "moonlight-6.2.0-delos-ipc1".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    int matched = 0;
    boolean found = false;
    MessageDigest hash = MessageDigest.getInstance("SHA-256");
    try (var input = Files.newInputStream(file)) {
      byte[] block = new byte[65536];
      int size;
      while ((size = input.read(block)) != -1) {
        hash.update(block, 0, size);
        if (!found)
          for (int i = 0; i < size; i++) {
            matched = block[i] == marker[matched] ? matched + 1 : block[i] == marker[0] ? 1 : 0;
            if (matched == marker.length) {
              found = true;
              break;
            }
          }
      }
    }
    if (!found || !HexFormat.of().formatHex(hash.digest()).equals(fields[0])
        || fields[0].equals("620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27"))
      throw new Api.Rejected("UNSUPPORTED_WORKER", "artifact",
          "Worker identity/checksum does not match the experimental IPC build");
    return file;
  }
}
