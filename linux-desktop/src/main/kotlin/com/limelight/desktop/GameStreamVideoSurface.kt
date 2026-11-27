// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.tpx
import com.limelight.desktop.nativeapi.FfmpegVideoRenderer

/** Full-window video surface. `Fit` preserves source aspect ratio and letterboxes against black. */
@Composable
fun GameStreamVideoSurface(renderer: FfmpegVideoRenderer, modifier: Modifier = Modifier.fillMaxSize()) {
    val frame by renderer.frame.collectAsState()
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        if (frame == null) {
            BasicText("WAITING FOR VIDEO", style = TextStyle(color = Color.White.copy(alpha = .72f), fontFamily = Figtree, fontSize = 15.tpx))
        } else {
            Image(
                bitmap = frame!!.image,
                contentDescription = "DELOS game stream",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        }
    }
}
