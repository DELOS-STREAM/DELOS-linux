// SPDX-License-Identifier: GPL-3.0-or-later
package org.delos.backend.v2;

import java.util.concurrent.*;

public final class WorkerProcessOwnerTest {
  public static void main(String[] args) throws Exception {
    int passed = 0;
    WorkerProcessOwner cancelled = new WorkerProcessOwner(new ProcessBuilder("/usr/bin/sleep", "20"));
    cancelled.terminate(true);
    cancelled.start();
    try { cancelled.process(); throw new AssertionError("Cancelled launch created child"); }
    catch (CancellationException expected) { }
    cancelled.awaitExit(2000);
    if (cancelled.isAlive()) throw new AssertionError();
    System.out.println("PASS owner cancellation before process creation"); passed++;
    WorkerProcessOwner missing = new WorkerProcessOwner(new ProcessBuilder("/nonexistent/delos-test"));
    missing.start();
    try { missing.process(); throw new AssertionError("Missing executable succeeded"); }
    catch (java.io.IOException expected) { }
    missing.awaitExit(2000);
    System.out.println("PASS owner launch failure closes ownership"); passed++;
    for (int i = 0; i < 8; i++) {
      WorkerProcessOwner owner = new WorkerProcessOwner(new ProcessBuilder("/usr/bin/sleep", "20"));
      owner.start();
      Process child = owner.process();
      owner.terminate(i % 2 == 0);
      owner.awaitExit(2000);
      if (owner.isAlive() || child.isAlive()) throw new AssertionError("Owner or child leaked");
    }
    System.out.println("PASS owner repeated graceful/forced cancellation and thread reaping"); passed++;
    System.out.println("Worker owner tests: " + passed + ", failures: 0");
  }
}
