package com.limelight.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The ANR thread dump an ApplicationExitInfo gives, cut to what tells why the main thread stopped answering. */
class AnrTraceTest {
    private fun dump(vararg threads: String) = (listOf(
        "",
        "----- pid 4621 at 2026-12-06 13:35:10.123456789+0100 -----",
        "Cmd line: io.github.meitoncz.delos",
        "",
        "DALVIK THREADS (3):",
    ) + threads.flatMap { it.trimIndent().lines() + "" } + "----- end 4621 -----").asSequence()

    private val signalCatcher = """
        "Signal Catcher" daemon prio=10 tid=7 Runnable
          | group="system" sCount=0 ucsCount=0 flags=0 obj=0x13340288 self=0xb400007a1c4567c0
          native: #00 pc 00000000005374cc  /apex/com.android.art/lib64/libart.so (art::DumpNativeStack+108)
    """

    @Test
    fun aBlockedMainThreadComesWithTheThreadHoldingItsLock() {
        val main = """
            "main" prio=5 tid=1 Blocked
              | group="main" sCount=1 ucsCount=0 flags=1 obj=0x72a1b4f8 self=0xb400007a1c401380
              | sysTid=4621 nice=-10 cgrp=top-app sched=0/0 handle=0x7b2e5c34f8
              at com.limelight.computers.ComputerManagerService.getComputer(ComputerManagerService.java:410)
              - waiting to lock <0x0d8a2c11> (a java.util.LinkedList) held by thread 23
              at com.limelight.shell.data.PcRepository.refresh(PcRepository.kt:120)
              native: #00 pc 000000000004e0b8  /apex/com.android.runtime/lib64/bionic/libc.so (syscall+24)
              at android.os.Handler.dispatchMessage(Handler.java:106)
        """
        val holder = """
            "Polling thread for <pc-1>" prio=5 tid=23 Native
              | group="main" sCount=1 ucsCount=0 flags=1 obj=0x13380000 self=0xb400007a1c5f0000
              native: #00 pc 00000000000a1b2c  /apex/com.android.runtime/lib64/bionic/libc.so (recvfrom+4)
              at java.net.SocketInputStream.socketRead0(Native method)
              - locked <0x0d8a2c11> (a java.util.LinkedList)
              at com.limelight.nvstream.http.NvHTTP.getServerInfo(NvHTTP.java:372)
        """
        val text = AnrTrace.mainThread(dump(main, signalCatcher, holder))

        assertEquals(
            """
            "main" prio=5 tid=1 Blocked
              at com.limelight.computers.ComputerManagerService.getComputer(ComputerManagerService.java:410)
              - waiting to lock <0x0d8a2c11> (a java.util.LinkedList) held by thread 23
              at com.limelight.shell.data.PcRepository.refresh(PcRepository.kt:120)
              at android.os.Handler.dispatchMessage(Handler.java:106)

            "Polling thread for <pc-1>" prio=5 tid=23 Native
              at java.net.SocketInputStream.socketRead0(Native method)
              - locked <0x0d8a2c11> (a java.util.LinkedList)
              at com.limelight.nvstream.http.NvHTTP.getServerInfo(NvHTTP.java:372)
            """.trimIndent(),
            text,
        )
        assertFalse("Signal Catcher" in text)
    }

    @Test
    fun aHolderListedBeforeTheMainThreadIsStillFound() {
        val holder = """
            "pool-3-thread-1" prio=5 tid=12 Runnable
              at com.limelight.Foo.slow(Foo.kt:3)
        """
        val main = """
            "main" prio=5 tid=1 Blocked
              - waiting to lock <0x1> (a java.lang.Object) held by thread 12
              at com.limelight.Foo.fast(Foo.kt:9)
        """
        val text = AnrTrace.mainThread(dump(holder, main))
        assertTrue(text, text.startsWith("\"main\" prio=5 tid=1 Blocked"))
        assertTrue(text, text.endsWith("\"pool-3-thread-1\" prio=5 tid=12 Runnable\n  at com.limelight.Foo.slow(Foo.kt:3)"))
    }

    @Test
    fun aMainThreadThatWaitsForNoLockStandsAlone() {
        val main = """
            "main" prio=5 tid=1 Native
              at android.os.BinderProxy.transactNative(Native method)
              at android.os.BinderProxy.transact(BinderProxy.java:662)
        """
        assertEquals(
            "\"main\" prio=5 tid=1 Native\n  at android.os.BinderProxy.transactNative(Native method)\n  at android.os.BinderProxy.transact(BinderProxy.java:662)",
            AnrTrace.mainThread(dump(signalCatcher, main)),
        )
    }

    @Test
    fun aDumpWithoutAMainThreadGivesNothing() {
        assertEquals("", AnrTrace.mainThread(dump(signalCatcher)))
        assertEquals("", AnrTrace.mainThread(emptySequence()))
    }

    @Test
    fun aDeepStackIsCut() {
        val frames = (1..200).joinToString("\n") { "  at com.limelight.Deep.f$it(Deep.kt:$it)" }
        val text = AnrTrace.mainThread(dump("\"main\" prio=5 tid=1 Runnable\n$frames"))
        assertEquals(1 + AnrTrace.MAX_THREAD_LINES, text.lines().size)
    }
}
