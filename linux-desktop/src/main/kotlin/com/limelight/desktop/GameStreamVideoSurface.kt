// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.tpx
import com.limelight.desktop.nativeapi.FfmpegVideoRenderer
import com.limelight.desktop.input.VideoPointerMapper
import kotlinx.coroutines.delay

/** Full-window video surface. `Fit` preserves source aspect ratio and letterboxes against black. */
@Composable
fun GameStreamVideoSurface(
    renderer: FfmpegVideoRenderer,
    modifier: Modifier = Modifier.fillMaxSize(),
    onMousePosition: (Int, Int, Int, Int) -> Unit = { _, _, _, _ -> },
    onMouseButton: (Int, Boolean) -> Unit = { _, _ -> },
    onMouseScroll: (Int) -> Unit = {},
) {
    val frame by renderer.frame.collectAsState()
    val decoderStatus by renderer.decoderStatus.collectAsState()
    val showDiagnostics = java.lang.Boolean.getBoolean("delos.video.diagnosticOverlay")
    androidx.compose.runtime.LaunchedEffect(renderer) {
        while (true) {
            delay(5_000)
            renderer.logRenderCounters()
        }
    }
    androidx.compose.runtime.DisposableEffect(renderer) {
        renderer.attachComposeSurface()
        onDispose {
            renderer.logRenderCounters()
            renderer.detachComposeSurface()
        }
    }
    var viewSize by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(IntSize.Zero) }
    var previousButtons by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val latestFrame by androidx.compose.runtime.rememberUpdatedState(frame)
    val latestSize by androidx.compose.runtime.rememberUpdatedState(viewSize)
    val latestMousePosition by androidx.compose.runtime.rememberUpdatedState(onMousePosition)
    val latestMouseButton by androidx.compose.runtime.rememberUpdatedState(onMouseButton)
    val latestMouseScroll by androidx.compose.runtime.rememberUpdatedState(onMouseScroll)
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            for ((mask, button) in listOf(1 to 1, 2 to 3, 4 to 2)) {
                if (previousButtons and mask != 0) latestMouseButton(button, false)
            }
            previousButtons = 0
        }
    }
    val pointerModifier = Modifier.onSizeChanged { viewSize = it }.pointerInput(Unit) {
        awaitEachGesture {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull() ?: break
                val currentFrame = latestFrame
                if (currentFrame != null) {
                    VideoPointerMapper.map(change.position.x, change.position.y, latestSize.width.toFloat(), latestSize.height.toFloat(), currentFrame.width, currentFrame.height)
                        ?.let { latestMousePosition(it.x, it.y, currentFrame.width, currentFrame.height) }
                }
                val awt = event.nativeEvent as? java.awt.event.MouseEvent
                if (awt is java.awt.event.MouseWheelEvent) {
                    val scroll = VideoPointerMapper.wheelRotationToMoonlight(awt.preciseWheelRotation)
                    if (scroll != 0) latestMouseScroll(scroll)
                }
                if (awt != null && (awt.id == java.awt.event.MouseEvent.MOUSE_PRESSED || awt.id == java.awt.event.MouseEvent.MOUSE_RELEASED)) {
                    val mapped = when (awt.button) {
                        java.awt.event.MouseEvent.BUTTON1 -> 1 to 1
                        java.awt.event.MouseEvent.BUTTON3 -> 2 to 3
                        java.awt.event.MouseEvent.BUTTON2 -> 4 to 2
                        else -> null
                    }
                    if (mapped != null) {
                        val (mask, button) = mapped
                        val down = awt.id == java.awt.event.MouseEvent.MOUSE_PRESSED
                        if ((previousButtons and mask != 0) != down) latestMouseButton(button, down)
                        previousButtons = if (down) previousButtons or mask else previousButtons and mask.inv()
                    }
                }
                change.consume()
                if (event.changes.none { it.pressed }) break
            }
        }
    }
    Box(modifier.then(pointerModifier).background(Color.Black), contentAlignment = Alignment.Center) {
        if (frame == null) {
            BasicText("WAITING FOR VIDEO", style = TextStyle(color = Color.White.copy(alpha = .72f), fontFamily = Figtree, fontSize = 15.tpx))
        } else {
            Image(
                bitmap = frame!!.image,
                contentDescription = "DELOS game stream",
                modifier = Modifier.fillMaxSize().drawWithContent {
                    val drawing = frame
                    drawing?.let(renderer::beginComposeDraw)
                    try {
                        drawContent()
                        drawing?.let(renderer::recordComposeDraw)
                    } finally {
                        drawing?.let(renderer::endComposeDraw)
                    }
                },
                contentScale = ContentScale.Fit,
            )
        }
        if (showDiagnostics && frame != null) {
            BasicText(
                "frame=${frame!!.frameNumber}  ${frame!!.width}x${frame!!.height}  composeDraw=${renderer.composeDrawsPerSecond()}/s\n$decoderStatus  render=${System.getenv("SKIKO_RENDER_API") ?: "Skiko auto"}  drops=${renderer.renderCounters().dropped}\nCompose draw only; compositor presentation is not observable here",
                Modifier.align(Alignment.TopStart).background(Color.Black.copy(alpha = .72f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                style = TextStyle(color = Color.White, fontFamily = Figtree, fontSize = 12.tpx),
            )
        }
    }
}
