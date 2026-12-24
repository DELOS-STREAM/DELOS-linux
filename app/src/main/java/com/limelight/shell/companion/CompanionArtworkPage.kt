package com.limelight.shell.companion

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.limelight.R
import com.limelight.shell.platform.stringResource
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.px
import com.limelight.shell.ui.tpx

/** Where the picture and its facts lie: beside each other (a cover), or the facts under a wide picture. */
internal data class ArtworkPlace(val beside: Boolean, val width: Float, val height: Float)

/** The picture of the artwork page: as large as the page allows in the picture's own ratio, never cropped. */
internal object ArtworkFit {
    /** A picture wider than this (width / height) stands over its facts. */
    const val WIDE = 1.2f

    /** The gap between the picture and the facts beside it. */
    const val GAP = 40f

    /** What the facts keep: their column's least width beside a picture, and the height of a row of them under one. */
    const val FACTS_WIDTH = 420f
    const val FACTS_ROW = 150f

    /** At most this many facts. */
    const val FACTS = 4

    /** The picture of [ratio] in [width] x [height] with [facts] facts (none: the picture alone); a zero box for an empty area or a bad ratio. */
    fun place(width: Float, height: Float, ratio: Float, facts: Int): ArtworkPlace {
        if (width <= 0f || height <= 0f || ratio <= 0f || !ratio.isFinite()) return ArtworkPlace(true, 0f, 0f)
        val beside = ratio <= WIDE
        val rows = (facts + 1) / 2
        val w = if (beside && facts > 0) width - GAP - FACTS_WIDTH else width
        val h = if (!beside && facts > 0) height - rows * (FACTS_ROW + CompanionCanvas.GAP) else height
        val fitted = minOf(w, h * ratio)
        return ArtworkPlace(beside, fitted, fitted / ratio)
    }
}

/**
 * The image the artwork screen has focused (docs/DUAL_SCREEN.md): the picture the main display already decoded, at its own ratio and never cropped, with what
 * is known about it, and "Use this image", which runs what A runs on the tile ([onUse]); [inUse]: it is the one in use already, the button says so.
 */
@Immutable
internal data class ArtworkPage(
    val image: ImageBitmap?,
    /** The ratio of a picture that has not arrived yet (the tab's own shape); the bitmap's own ratio wins. */
    val placeholderRatio: Float,
    /** What is known about the picture, the most telling first ([ArtworkFit.FACTS] are shown). */
    val facts: List<CompanionFact>,
    val inUse: Boolean,
    /** What A does on the tile; null for the built-in artwork of a utility app, which is read-only (no button). */
    val onUse: (() -> Unit)?,
) : CompanionPage {
    // One key for every image: moving the focus updates the page, it does not turn
    override val key: String get() = "artwork"

    @Composable
    override fun Content() = CompanionFullPage {
        val ratio = image?.let { it.width.toFloat() / it.height.coerceAtLeast(1) } ?: placeholderRatio
        val shown = facts.take(ArtworkFit.FACTS)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val place = ArtworkFit.place(maxWidth.units(), maxHeight.units(), ratio, shown.size)
            when {
                shown.isEmpty() -> Picture(place)
                place.beside -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(ArtworkFit.GAP.px), verticalAlignment = Alignment.CenterVertically) {
                    Picture(place)
                    CompanionFacts(shown, Modifier.weight(1f).fillMaxHeight(), columns = 1)
                }
                else -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(CompanionCanvas.GAP.px), horizontalAlignment = Alignment.CenterHorizontally) {
                    Picture(place)
                    CompanionFacts(shown, Modifier.weight(1f), columns = if (shown.size == 1) 1 else 2)
                }
            }
        }
        onUse?.let {
            CompanionActions(listOf(
                if (inUse) CompanionAction(stringResource(R.string.artwork_in_use), Symbols.CHECK_CIRCLE, {}, enabled = false)
                else CompanionAction(stringResource(R.string.companion_art_use), Symbols.IMAGE, it, primary = true),
            ))
        }
    }

    @Composable
    private fun Picture(place: ArtworkPlace) {
        // The tile under it shows through a logo's clear parts
        Box(Modifier.size(place.width.px, place.height.px).clip(RoundedCornerShape(34.px)).background(LocalCompanionFills.current.tile), contentAlignment = Alignment.Center) {
            if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) else Symbol(Symbols.IMAGE, 120.tpx, LocalDelosColors.current.text3)
        }
    }
}
