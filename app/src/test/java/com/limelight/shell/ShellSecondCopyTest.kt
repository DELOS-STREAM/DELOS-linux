package com.limelight.shell

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.limelight.ShortcutTrampoline
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAppTask

/**
 * DELOS started by name (a frontend) and then by its icon, or the other way round: Android compares the two starts, finds them different and
 * puts a second shell over the first one, or over its running stream. That copy ends at once and what was open comes back.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [com.limelight.shadows.ShadowMoonBridge::class, com.limelight.shadows.ShadowGameManager::class])
class ShellSecondCopyTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val icon = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClass(app, ShellActivity::class.java)

    /** Whether a shell started into a task that [base] began ends itself. */
    private fun ends(base: ComponentName): Boolean {
        val controller = Robolectric.buildActivity(ShellActivity::class.java, icon)
        shadowOf(controller.get()).setIsTaskRoot(false)
        val task = ShadowAppTask.newInstance()
        val info = ActivityManager.RecentTaskInfo().apply { taskId = controller.get().taskId; baseActivity = base }
        shadowOf(task).setTaskInfo(info)
        // Android lists an app only the tasks it began itself
        shadowOf(app.getSystemService(ActivityManager::class.java)).setAppTasks(if (base.packageName == app.packageName) listOf(task) else emptyList())
        controller.create()
        return controller.get().isFinishing
    }

    @Test fun aSecondCopyOverARunningShellEnds() = assertTrue(ends(ComponentName(app, ShellActivity::class.java)))

    @Test fun aShellInsideAFrontendsTaskStays() = assertFalse(ends(ComponentName("org.example.frontend", "org.example.frontend.Main")))

    @Test fun onlyAStartThatBringsNothingMayEnd() {
        assertTrue(bringsNothing(app, icon))
        assertTrue("a frontend", bringsNothing(app, Intent(app, ShellActivity::class.java)))
        assertTrue("a TV's icon", bringsNothing(app, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)))
        assertFalse("a link", bringsNothing(app, Intent(Intent.ACTION_VIEW, Uri.parse("art://launch?host_uuid=7B0A3A5E-1C2D-4E5F-8A9B-0C1D2E3F4A5B&app_id=1"))))
        assertFalse("a PC's shortcut", bringsNothing(app, Intent().putExtra(ShortcutTrampoline.UUID_EXTRA, "7B0A3A5E-1C2D-4E5F-8A9B-0C1D2E3F4A5B")))
        val result = StreamResult(StreamResultKind.CONNECTION_LOST, "Title", "Sentence", null, "ABC-1", "Workstation", 42, "Game")
        assertFalse("a stream's result", bringsNothing(app, result.putInto(Intent())))
    }
}
