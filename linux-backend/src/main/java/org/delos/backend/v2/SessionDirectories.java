// SPDX-License-Identifier: GPL-3.0-or-later
package org.delos.backend.v2;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;
/** Private runtime leases permit conservative orphan cleanup without touching live sessions. */
final class SessionDirectories {
  private SessionDirectories() {}
  static Path parent() {
    String runtime = System.getenv("XDG_RUNTIME_DIR");
    if (runtime != null && runtime.length() < 55) {
      Path p = Path.of(runtime);
      try {
        if (!Files.isSymbolicLink(p)
            && Files.getOwner(p).equals(Files.getOwner(Path.of(System.getProperty("user.home"))))
            && Files.getPosixFilePermissions(p).equals(
                PosixFilePermissions.fromString("rwx------")))
          return p;
      } catch (Exception ignored) {
      }
    }
    return Path.of(System.getProperty("java.io.tmpdir"));
  }
  static Path create() throws Exception {
    reap();
    Path path = Files.createTempDirectory(parent(), "delos-ipc-",
        PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
    lease(path, null);
    return path;
  }
  static void lease(Path root, Process child) throws Exception {
    var properties = new Properties();
    var owner = ProcessHandle.current();
    properties.setProperty("supervisor", Long.toString(owner.pid()));
    properties.setProperty("supervisorStart", owner.info().startInstant().orElseThrow().toString());
    properties.setProperty("worker", child == null ? "0" : Long.toString(child.pid()));
    properties.setProperty(
        "workerStart", child == null ? "" : child.info().startInstant().orElseThrow().toString());
    Path temporary = Files.createTempFile(root, "lease-", ".tmp",
        PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
    try (var writer = Files.newBufferedWriter(temporary)) {
      properties.store(writer, "DELOS IPC session lease v1");
    }
    Files.move(temporary, root.resolve(".lease"), StandardCopyOption.ATOMIC_MOVE,
        StandardCopyOption.REPLACE_EXISTING);
  }
  static int reap() throws Exception {
    int removed = 0, scanned = 0;
    var expectedOwner = Files.getOwner(Path.of(System.getProperty("user.home")));
    try (var dirs = Files.newDirectoryStream(parent(), "delos-ipc-*")) {
      for (Path root : dirs) {
        if (++scanned > 64)
          break;
        try {
          if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)
              || !Files.getOwner(root).equals(expectedOwner)
              || !Files.getPosixFilePermissions(root).equals(
                  PosixFilePermissions.fromString("rwx------")))
            continue;
          Path lease = root.resolve(".lease");
          if (!Files.isRegularFile(lease, LinkOption.NOFOLLOW_LINKS) || Files.size(lease) > 4096)
            continue;
          var props = new Properties();
          try (var reader = Files.newBufferedReader(lease)) {
            props.load(reader);
          }
          long supervisor = Long.parseLong(props.getProperty("supervisor")),
               worker = Long.parseLong(props.getProperty("worker"));
          if (supervisor <= 0 || worker <= 0
              || alive(supervisor, props.getProperty("supervisorStart"))
              || alive(worker, props.getProperty("workerStart")))
            continue;
          delete(root);
          removed++;
        } catch (Exception ignored) {
        }
      }
    }
    return removed;
  }
  private static boolean alive(long pid, String start) {
    try {
      String stat = Files.readString(Path.of("/proc", Long.toString(pid), "stat"));
      if (stat.charAt(stat.lastIndexOf(')') + 2) == 'Z')
        return false;
    } catch (Exception ignored) {
    }
    return ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false);
  }

  static void delete(Path root) throws Exception {
    try (var paths = Files.walk(root)) {
      for (Path file : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
    }
  }
}
