package com.limelight.shell.settings

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** The GPU benchmark never runs beside a stream: it waits for the stream to end, and one a stream starts into runs again after it. */
class GpuBenchmarkGateTest {
    @Before fun noStream() = GpuBenchmarkGate.stream(false)

    @Test fun `a benchmark waits while a stream runs and runs once it ended`() = runBlocking {
        GpuBenchmarkGate.stream(true)
        val runs = AtomicInteger()
        val benchmark = async(Dispatchers.Default) { GpuBenchmarkGate.run { keepGoing -> runs.incrementAndGet(); keepGoing() } }
        assertNull(withTimeoutOrNull(200) { benchmark.await() })
        assertEquals(0, runs.get())
        GpuBenchmarkGate.stream(false)
        assertTrue(benchmark.await())
        assertEquals(1, runs.get())
    }

    @Test fun `a stream that starts stops the benchmark and it runs again after the stream`() = runBlocking {
        val goOn = mutableListOf<Boolean>()
        val result = GpuBenchmarkGate.run { keepGoing ->
            if (goOn.isEmpty()) {
                GpuBenchmarkGate.stream(true)
                goOn += keepGoing()
                GpuBenchmarkGate.stream(false)
                "stopped"
            } else {
                goOn += keepGoing()
                "measured"
            }
        }
        assertEquals("measured", result)
        assertEquals(listOf(false, true), goOn)
    }

    @Test fun `a run a stream came and went during is dropped even when it never checked`() = runBlocking {
        var runs = 0
        val result = GpuBenchmarkGate.run { _ ->
            runs++
            if (runs == 1) {
                GpuBenchmarkGate.stream(true)
                GpuBenchmarkGate.stream(false)
            }
            runs
        }
        assertEquals(2, result)
    }
}
