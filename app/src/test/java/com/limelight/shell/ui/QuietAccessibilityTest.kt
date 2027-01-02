package com.limelight.shell.ui

import android.app.Application
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import android.accessibilityservice.AccessibilityServiceInfo
import android.view.accessibility.AccessibilityEvent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

/** Which accessibility services Compose's events are for ([followsContent]), and that one that comes later gets them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class QuietAccessibilityTest {
    private val reads = AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT or AccessibilityServiceInfo.CAPABILITY_CAN_PERFORM_GESTURES

    /** A handheld's launcher that watches which app is in front, though it may read windows too. */
    @Test
    fun aServiceThatWatchesWindowsDoesNot() {
        assertFalse(followsContent(reads, AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOWS_CHANGED))
        assertFalse(followsContent(reads, 0))
    }

    /** A game assistant without the right to read windows. */
    @Test
    fun aServiceThatMayNotReadDoesNot() = assertFalse(followsContent(0, AccessibilityEvent.TYPES_ALL_MASK))

    /** TalkBack, Switch Access and Voice Access ask for every event, others for the focus, clicks or content alone. */
    @Test
    fun aServiceThatFollowsTheScreenDoes() {
        assertTrue(followsContent(reads, AccessibilityEvent.TYPES_ALL_MASK))
        assertTrue(followsContent(reads, AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED))
        assertTrue(followsContent(reads, AccessibilityEvent.TYPE_VIEW_FOCUSED))
        assertTrue(followsContent(reads, AccessibilityEvent.TYPE_VIEW_CLICKED or AccessibilityEvent.TYPE_WINDOWS_CHANGED))
    }

    private fun service(events: Int) = AccessibilityServiceInfo().apply {
        eventTypes = events
        ReflectionHelpers.callInstanceMethod<Any?>(this, "setCapabilities", ReflectionHelpers.ClassParameter.from(Int::class.javaPrimitiveType!!, reads))
    }
    private val launcher = service(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
    private val switchAccess = service(AccessibilityEvent.TYPES_ALL_MASK)

    private fun composeView(view: View): View? = if (view.javaClass.simpleName == "AndroidComposeView") view
        else (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { composeView(group.getChildAt(it)) } }

    private fun idle(ms: Long = 100) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** Whether Compose sends its events, in a window in front beside [launcher]; [later] connects [switchAccess] with the window still in front. */
    private fun hears(later: (ComponentActivity, () -> Unit) -> Unit): Pair<Boolean, Boolean> {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val manager = activity.getSystemService(AccessibilityManager::class.java)
        val system = shadowOf(manager)
        system.setEnabledAccessibilityServiceList(listOf(launcher))
        system.setEnabled(true)
        activity.setContent { QuietAccessibility() }
        idle()
        val delegate = ReflectionHelpers.getField<Any>(composeView(activity.window.decorView)!!, "composeAccessibilityDelegate")
        fun sends() = delegate.javaClass.methods.first { it.name.startsWith("isEnabled") }.invoke(delegate) as Boolean
        val before = sends()
        later(activity) { system.setEnabledAccessibilityServiceList(listOf(launcher, switchAccess)) }
        idle()
        return before to sends()
    }

    /** Both volume keys switch Switch Access or Voice Access on without the window losing the focus, and accessibility is on already. */
    @Test
    fun aServiceSwitchedOnByAShortcutIsHeardAtOnce() {
        val (before, after) = hears { _, connect -> connect() }
        assertFalse(before)
        assertTrue(after)
    }

    /** Before Android 13 only the setting tells, and the service connects a moment after it. */
    @Test
    @Config(sdk = [31])
    fun beforeAndroid13TheSettingTellsOfIt() {
        val (before, after) = hears { activity, connect ->
            val uri = Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            activity.contentResolver.notifyChange(uri, null)
            idle(500)
            connect()
            idle(5_000)
        }
        assertFalse(before)
        assertTrue(after)
    }
}
