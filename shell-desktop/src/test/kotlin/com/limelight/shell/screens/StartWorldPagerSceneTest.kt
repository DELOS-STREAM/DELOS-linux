package com.limelight.shell.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.unit.Density
import com.limelight.shell.ps.PsDesktopStreams
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.side.PlatformSide.PC
import com.limelight.shell.side.PlatformSide.PLAYSTATION
import com.limelight.shell.side.ShellSide
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Every swipe turns the start screen's side and commits it (the commit plays the tab's sound), also one that begins while the last still glides. */
@OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
class StartWorldPagerSceneTest {
    private val launch = PsDesktopStreams.launch
    private val turns = ArrayList<PlatformSide>()
    private var time = 0L
    private lateinit var scene: ImageComposeScene

    @BeforeTest
    fun start() {
        PsDesktopStreams.launch = { _, _, _ -> }
        ShellSide.set(PC)
        scene = ImageComposeScene(1000, 500, Density(1f)) {
            StartWorldPager(onCommit = { if (it != ShellSide.active.value) { turns += it; ShellSide.set(it) } }, overlay = {}) { Box(Modifier.fillMaxSize()) }
        }
        frames(2)
    }

    @AfterTest
    fun close() {
        scene.close()
        ShellSide.endSwipe()
        ShellSide.set(PC)
        PsDesktopStreams.launch = launch
    }

    private fun frames(count: Int) = repeat(count) {
        time += 16
        scene.render(time * 1_000_000)
    }

    private fun touch(type: PointerEventType, x: Float) {
        scene.sendPointerEvent(type, listOf(ComposeScenePointer(PointerId(1), Offset(x, 250f), type != PointerEventType.Release, PointerType.Touch)), timeMillis = time)
        frames(1)
    }

    /** A quick swipe over half the page. */
    private fun swipe(from: Float, to: Float) {
        touch(PointerEventType.Press, from)
        for (step in 1..6) touch(PointerEventType.Move, from + (to - from) * step / 6f)
        touch(PointerEventType.Release, to)
    }

    @Test
    fun `swipes one after another each turn the side`() {
        swipe(800f, 300f)
        frames(40)
        swipe(300f, 800f)
        frames(40)
        assertEquals(listOf(PLAYSTATION, PC), turns)
    }

    @Test
    fun `swipes in one direction go round, also in quick succession`() {
        swipe(300f, 800f)
        frames(40)
        swipe(300f, 800f)
        frames(3)
        swipe(300f, 800f)
        frames(40)
        assertEquals(listOf(PLAYSTATION, PC, PLAYSTATION), turns)
    }

    @Test
    fun `a swipe during the last one's glide loses neither`() {
        swipe(800f, 300f)
        frames(3)
        swipe(300f, 800f)
        frames(3)
        swipe(800f, 300f)
        frames(40)
        assertEquals(listOf(PLAYSTATION, PC, PLAYSTATION), turns)
        assertEquals(PLAYSTATION, ShellSide.active.value)
    }
}
