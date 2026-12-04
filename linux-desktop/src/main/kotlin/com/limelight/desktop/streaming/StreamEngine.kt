// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

/**
 * How DELOS for Linux streams. The Moonlight worker stays the default until an A/B on the Steam Deck shows the in-process engine at
 * least as smooth (DELOS-STREAM/DELOS-linux#3); the engine is chosen with DELOS_STREAM_ENGINE=native or -Ddelos.stream.engine=native.
 */
enum class StreamEngine {
    /** The bundled Moonlight Qt process, in its own window. */
    WORKER,

    /** The shared MoonBridge core in DELOS's process, in DELOS's window with DELOS's stream interface. */
    NATIVE;

    companion object {
        /** The engine the environment chooses ([property] wins over [environment]); anything but "native" is the worker. */
        fun selected(
            property: String? = System.getProperty("delos.stream.engine"),
            environment: String? = System.getenv("DELOS_STREAM_ENGINE"),
        ): StreamEngine = if ((property ?: environment)?.trim().equals("native", ignoreCase = true)) NATIVE else WORKER
    }
}
