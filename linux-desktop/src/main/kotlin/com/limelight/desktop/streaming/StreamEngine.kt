// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

/**
 * How DELOS for Linux streams. The in-process engine is the default (owner, 2026-12-04): DELOS streams in its own window with
 * its own interface, as on every platform. The Moonlight worker stays only as the reference to measure against, chosen with
 * DELOS_STREAM_ENGINE=worker or -Ddelos.stream.engine=worker, until what makes it fast is ported to the engine; then it goes.
 */
enum class StreamEngine {
    /** The bundled Moonlight Qt process, in its own window. */
    WORKER,

    /** The shared MoonBridge core in DELOS's process, in DELOS's window with DELOS's stream interface. */
    NATIVE;

    companion object {
        /** The engine the environment chooses ([property] wins over [environment]); anything but "worker" is the engine. */
        fun selected(
            property: String? = System.getProperty("delos.stream.engine"),
            environment: String? = System.getenv("DELOS_STREAM_ENGINE"),
        ): StreamEngine = if ((property ?: environment)?.trim().equals("worker", ignoreCase = true)) WORKER else NATIVE
    }
}
