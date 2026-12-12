package com.limelight.diag

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowActivityManager.ApplicationExitInfoBuilder

/** The system's exit records as the detector reads them: an ANR not offered yet brings its main thread's stack (#185). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class ProblemExitsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val dump = "DALVIK THREADS (2):\n\"main\" prio=5 tid=1 Blocked\n  | sysTid=1\n  at com.limelight.Foo.wait(Foo.kt:7)\n\n"

    private fun addExit(reason: Int, at: Long, description: String) {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        shadowOf(manager).addApplicationExitInfo(
            ApplicationExitInfoBuilder.newBuilder().setProcessName(context.packageName).setPid(42).setReason(reason)
                .setTimestamp(at).setDescription(description).setTraceInputStream(dump.byteInputStream()).build(),
        )
    }

    @Test
    fun aNewAnrComesWithTheMainThreadStack() {
        addExit(ApplicationExitInfo.REASON_ANR, 2_000, "user request after error")
        val record = exitRecords(context, newerThanMs = 1_000).single()
        assertEquals(ExitKind.ANR, record.kind)
        assertEquals("user request after error", record.description)
        assertEquals("\"main\" prio=5 tid=1 Blocked\n  at com.limelight.Foo.wait(Foo.kt:7)", record.stack)
    }

    @Test
    fun anAnrAlreadyOfferedAndOtherExitsReadNoDump() {
        addExit(ApplicationExitInfo.REASON_ANR, 2_000, "old")
        addExit(ApplicationExitInfo.REASON_CRASH_NATIVE, 3_000, "signal 11")
        val records = exitRecords(context, newerThanMs = 2_000).associateBy { it.kind }
        assertEquals("", records.getValue(ExitKind.ANR).stack)
        assertEquals("", records.getValue(ExitKind.NATIVE_CRASH).stack)
    }
}
