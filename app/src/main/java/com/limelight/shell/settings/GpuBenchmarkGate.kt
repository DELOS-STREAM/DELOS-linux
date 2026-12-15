package com.limelight.shell.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/**
 * The GPU benchmark never runs while a stream runs (owner, 2026-12-14): its full load beside a stream's decoding, DELOS Pearl and
 * DELOS Tide makes the picture stutter and measures the chip wrong. Each platform says when a stream runs ([stream]: Android's
 * DelosStreamActivity for PC and PlayStation streams, the desktop's StreamSession.instance); a benchmark ([run]) waits until none
 * runs, is stopped when one starts and runs again once it has ended.
 */
object GpuBenchmarkGate {
    private data class State(val starts: Long, val streaming: Boolean)

    // How many streams started so far, and whether one runs now
    private val state = MutableStateFlow(State(0, false))

    /** A stream started ([running] true) or the stream that ran ended (false). Any thread. */
    @JvmStatic
    fun stream(running: Boolean) {
        state.update { State(if (running) it.starts + 1 else it.starts, running) }
    }

    /**
     * Runs [benchmark] (blocking) once no stream runs and gives it the check to make before each of its steps: false once a stream
     * started, and the benchmark stops. A run a stream started into is dropped and made again after that stream.
     */
    suspend fun <T> run(benchmark: (keepGoing: () -> Boolean) -> T): T {
        while (true) {
            val at = state.first { !it.streaming }.starts
            val result = benchmark { state.value.starts == at }
            if (state.value.starts == at) return result
        }
    }
}
