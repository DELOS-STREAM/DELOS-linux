package com.limelight.shell

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.WindowRecomposerPolicy
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ApplicationProvider
import com.limelight.computers.ComputerManagerService
import com.limelight.shadows.Pads
import com.limelight.shadows.ShadowInputDevices
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import java.io.File

/** A screen of the catalogue the layout sweep draws (tools/layout/screens.txt): its name and the intent that opens it. */
internal class CatalogueScreen(val name: String, val extras: String) {
    fun intent(): Intent = Intent(ApplicationProvider.getApplicationContext(), ShellActivity::class.java).also { intent ->
        val words = extras.trim().split(Regex("\\s+"))
        for (i in words.indices step 3) {
            val (kind, key, value) = words.subList(i, i + 3)
            when (kind) {
                "--es" -> intent.putExtra(key, value)
                "--ez" -> intent.putExtra(key, value.toBoolean())
                "--ei" -> intent.putExtra(key, value.toInt())
                "--ef" -> intent.putExtra(key, value.toFloat())
                else -> error("$name: $kind")
            }
        }
    }

    override fun toString() = name

    companion object {
        val all: List<CatalogueScreen> by lazy {
            generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "tools/layout/screens.txt") }.first(File::isFile).readLines()
                .filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('|').let { (name, extras) -> CatalogueScreen(name.trim(), extras) } }
        }

        operator fun get(name: String) = all.first { it.name == name }
    }
}

/** The real shell on [screen], with the invented PCs, consoles and games of the previews. [run] lets time pass, [press] is a pad's button. */
@OptIn(InternalComposeUiApi::class)
internal class ShownScreen(screen: CatalogueScreen, input: String = "controller", tv: Boolean = false) : AutoCloseable {
    private val time = TestRecomposer()
    private val controller: ActivityController<ShellActivity>
    val activity: ShellActivity
    private val bitmap by lazy { Bitmap.createBitmap(activity.window.decorView.width, activity.window.decorView.height, Bitmap.Config.ARGB_8888) }

    init {
        WindowRecomposerPolicy.setFactory { time.recomposer }
        if (input == "controller") Pads.connect(PAD, "Xbox Wireless Controller", 0x045e, 0x0b13)
        // No service finds PCs here: the repository has the previews' ones
        val app = ApplicationProvider.getApplicationContext<Application>()
        ComponentName(app, ComputerManagerService::class.java).let {
            shadowOf(app).setComponentNameAndServiceForBindService(it, null)
            shadowOf(app).declareComponentUnbindable(it)
        }
        controller = Robolectric.buildActivity(ShellActivity::class.java, screen.intent().putExtra("preview_input", input).putExtra("preview_tv", tv)).setup().windowFocusChanged(true)
        activity = controller.get()
        run(1500)
        settle { true }
    }

    /** Lets [millis] pass; the window is laid out for every frame, as its drawing does on a device. */
    fun run(millis: Int) = time.run(millis) { if (!activity.isDestroyed) roots(activity.window.decorView).forEach { it.measureAndLayoutForTest() } }

    /**
     * Until the focus stays where it is and is [fine], for at most six seconds of the screen's time. What a screen reads from the disk comes from
     * other threads, in their own time, which [run] alone does not wait for.
     */
    fun settle(fine: (List<SemanticsNode>) -> Boolean) {
        var last: Any? = null
        var still = 0
        repeat(60) {
            val now = focusedNodes
            still = if (now.map { it.id to it.boundsInRoot } == last && fine(now)) still + 1 else 0
            if (still == 3) return
            last = now.map { it.id to it.boundsInRoot }
            Thread.sleep(3)
            run(96)
        }
    }

    fun draw() = activity.window.decorView.draw(Canvas(bitmap))

    fun save(path: String) = File(path).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }

    fun press(code: Int, millis: Int = 500) {
        val now = android.os.SystemClock.uptimeMillis()
        activity.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, 0, PAD, 0, 0, InputDevice.SOURCE_GAMEPAD))
        run(48)
        activity.dispatchKeyEvent(KeyEvent(now, now + 60, KeyEvent.ACTION_UP, code, 0, 0, PAD, 0, 0, InputDevice.SOURCE_GAMEPAD))
        run(millis)
    }

    val nodes: List<SemanticsNode> get() = roots(activity.window.decorView).flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false) }

    val focusedNodes get() = nodes.filter { it.config.getOrNull(SemanticsProperties.Focused) == true }

    /** What has the focus now, where it lies and what it says; empty: nothing. */
    val focused: List<String> get() = focusedNodes.map { "${it.boundsInRoot} ${texts(it)}" }

    fun texts(node: SemanticsNode): List<String> = node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + node.children.flatMap(::texts)

    private fun roots(view: View): List<RootForTest> =
        (if (view is RootForTest) listOf(view) else emptyList()) + (if (view is ViewGroup) (0 until view.childCount).flatMap { roots(view.getChildAt(it)) } else emptyList())

    override fun close() {
        controller.pause().stop().destroy()
        run(32)
        ShadowInputDevices.CONNECTED.clear()
    }

    private companion object { const val PAD = 1 }
}
