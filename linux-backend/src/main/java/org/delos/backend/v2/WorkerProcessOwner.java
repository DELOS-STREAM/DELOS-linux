// SPDX-License-Identifier: GPL-3.0-or-later
package org.delos.backend.v2;

import java.io.IOException;
import java.util.concurrent.*;

/** The Linux parent-death guard follows the creating thread, not the whole JVM.
 * This session-owned thread creates the child and stays alive until it is reaped.
 * Cached launch/control executors never own the native process lifetime. */
final class WorkerProcessOwner {
  private final ProcessBuilder builder;
  private final CompletableFuture<Process> launched = new CompletableFuture<>();
  private final CompletableFuture<Void> reaped = new CompletableFuture<>();
  private final Thread thread;
  private volatile Process process;
  private boolean started, stopRequested, forceRequested;

  WorkerProcessOwner(ProcessBuilder builder) {
    this.builder = builder;
    thread = new Thread(this::own, "delos-worker-owner");
    thread.setDaemon(true);
  }
  synchronized void start() {
    if (started) throw new IllegalStateException("Owner already started");
    started = true;
    try { thread.start(); }
    catch (Throwable error) {
      launched.completeExceptionally(error);
      reaped.complete(null);
      throw error;
    }
  }
  Process process() throws Exception {
    try { return launched.get(); }
    catch (ExecutionException error) {
      if (error.getCause() instanceof Exception cause) throw cause;
      throw new CompletionException(error.getCause());
    }
  }
  synchronized boolean isAlive() { return started && !reaped.isDone(); }
  synchronized void terminate(boolean force) {
    stopRequested = true;
    forceRequested |= force;
    stopChild();
  }
  private void stopChild() {
    if (process != null && process.isAlive()) {
      if (forceRequested) process.destroyForcibly();
      else process.destroy();
    }
  }
  private void own() {
    try {
      synchronized (this) {
        if (stopRequested) throw new CancellationException("Launch cancelled");
      }
      Process child = builder.start();
      synchronized (this) {
        process = child;
        if (stopRequested) stopChild();
      }
      launched.complete(child);
      // Do not let an interruption retire the Linux parent thread while its child lives.
      for (;;) {
        try { child.waitFor(); break; }
        catch (InterruptedException interrupted) { terminate(true); }
      }
    } catch (Throwable error) {
      launched.completeExceptionally(error);
    } finally {
      // A failed handoff must also retain ownership until the child has been reaped.
      Process child = process;
      if (child != null && child.isAlive()) {
        child.destroyForcibly();
        for (;;) {
          try { child.waitFor(); break; }
          catch (InterruptedException ignored) { }
        }
      }
      reaped.complete(null);
    }
  }
  void awaitExit(long timeoutMs) throws Exception {
    thread.join(timeoutMs);
    if (thread.isAlive()) throw new IOException("Worker owner death unconfirmed");
  }
}
