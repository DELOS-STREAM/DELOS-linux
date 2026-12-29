package com.limelight.shell.xbox

import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import com.limelight.R
import com.limelight.shell.ContextMenu
import com.limelight.shell.LocalShell
import com.limelight.shell.platform.stringResource
import com.limelight.shell.ui.*
import com.limelight.xbox.CloudGame
import com.limelight.xbox.CloudPicture
import com.limelight.xbox.XboxLibrary
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** The dark glass on a cover, in every theme. */
private val OnCover = Color(0x8C050A14)
private val Lime = Color(0xFF9BF00B)
private val Amber = Color(0xFFFFD08A)

/** What a cover says about its game, in its corner. */
internal enum class CloudMark(val label: Int, val icon: String, val warns: Boolean) {
    GOING(R.string.xbox_cloud_mark_going, Symbols.SCHEDULE, true),
    LEAVING(R.string.xbox_cloud_shelf_leaving, Symbols.SCHEDULE, true),
    NEW(R.string.xbox_cloud_mark_new, Symbols.SPARKLE, false);

    companion object {
        fun of(id: String, catalog: CloudCatalog, changes: CloudChanges): CloudMark? = when {
            id in changes.going -> GOING
            catalog.isLeaving(id) -> LEAVING
            catalog.isNew(id) -> NEW
            else -> null
        }
    }
}

/** A game's key in [HeroBitmaps]: its cover's hues and its background. */
internal fun cloudKey(id: String) = "xbox/$id"

/** The hue of the placeholder art of the game [id]: always the same one. */
internal fun cloudHue(id: String): Float = Math.floorMod(id.hashCode(), 360).toFloat()

/** A game's upright cover, or its name on a colour of its own until the picture is there, and where there is none. */
@OptIn(ExperimentalAnimationApi::class)
@Composable
internal fun CloudCoverArt(library: XboxLibrary, game: CloudGame, width: Float, modifier: Modifier = Modifier, lifted: Boolean = false) {
    val pixels = (width * TILE_SCALE * stageUnit()).roundToInt()
    val cover by rememberCloudPicture(library, game.cover, CloudPicture.COVER, pixels)
    // A cover that was here from the first frame, as most are while the list runs, needs no fade and none of its layers
    val atOnce = remember(game.id) { cover != null }
    if (atOnce) cover?.let { Image(it, null, modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    else updateTransition(cover, label = "cloudCover").Crossfade(modifier, animationSpec = tween(400), contentKey = { it != null }) { picture ->
        // The name on a cover without a picture makes way for the chip under it
        val lift by animateFloatAsState(if (lifted) 60f else 0f, tween(Motion.FADE, easing = Motion.Ease), label = "coverTitle")
        if (picture != null) Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else {
            val hue = cloudHue(game.id)
            PlaceholderArt(hue, (hue + 40f) % 360f, Symbols.CLOUD, Modifier.fillMaxSize(), glyphSize = width * .9f, glyphRight = -width * .1f,
                title = game.name, titleSize = if (width < SMALL) 22f else 24f, titleInset = if (width < SMALL) 16f else 22f, titleBottom = lift + if (width < SMALL) 16f else 22f, titleFit = true)
        }
    }
}

/**
 * A cover of the grid. One the account cannot play lies under a veil with the plan's crown, which says so in words while it has the focus.
 * [hint]: X opens the game's page from here ([CloudInfoHint]).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CloudCover(
    library: XboxLibrary, game: CloudGame, mark: CloudMark?, layout: XboxCloudLayout, lent: Boolean, menu: ContextMenu?, modifier: Modifier, hint: Boolean,
    onFocused: () -> Unit, onInfo: () -> Unit, onClick: () -> Unit,
) {
    val outside = stringResource(R.string.xbox_cloud_outside)
    var look by remember { mutableStateOf(false) }
    // The chip and its glass are made for the first focus: most covers only pass by
    var visited by remember { mutableStateOf(false) }
    val small = layout.coverWidth < SMALL
    val art = if (visited) remember { HazeState() } else null
    val shape = RoundedCornerShape(CORNER.px)
    val info = stringResource(R.string.overview_game_info)
    val marked = mark?.let { stringResource(it.label) }
    Box(modifier
        .graphicsLayer { alpha = if (lent) 0f else 1f }
        .focusEffects(onClick, CORNER, ring = RING, glow = GLOW, clickCue = Cue.OPEN, contextMenu = menu, onFocusChange = { if (it) onFocused() }, onLookChange = { look = it; if (it) visited = true }, onTouchTap = { it })
        .size(layout.coverWidth.px, layout.coverHeight.px)
        .clip(shape)
        .semantics {
            contentDescription = listOfNotNull(game.name, marked, outside.takeUnless { game.playable }).joinToString(", ")
            if (hint) customActions = listOf(CustomAccessibilityAction(info) { onInfo(); true })
        }) {
        CloudCoverArt(library, game, layout.coverWidth, Modifier.matchParentSize().then(if (look && art != null && !TvLook.on) Modifier.hazeSource(art) else Modifier), lifted = look && hint)
        if (!game.playable) {
            val veil by animateFloatAsState(if (look) .2f else .54f, tween(Motion.FADE), label = "veil")
            Box(Modifier.matchParentSize().graphicsLayer { alpha = veil }.background(Color(0xFF060A06)))
        }
        if (mark != null || !game.playable) FlowRow(Modifier.padding(12.px), horizontalArrangement = Arrangement.spacedBy(8.px), verticalArrangement = Arrangement.spacedBy(8.px)) {
            if (mark != null) CoverPill(mark.icon, marked.takeUnless { small }, if (mark.warns) Amber else Lime)
            if (!game.playable) CoverPill(Symbols.PLAN, outside.takeIf { look && !small }, Amber)
        }
        if (visited) {
            // The chip keeps the same room to the cover's sides as to its lower edge, or it leaves its words out
            val measurer = rememberTextMeasurer()
            val k = stageUnit()
            val chip = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx)
            val words = remember(info, layout, k, chip) { measurer.measure(info, chip).size.width / k + CHIP_EXTRA + 2 * FocusSpacing.AIR <= layout.coverWidth }
            CloudInfoHint(look && hint, words, art, onInfo, Modifier.align(Alignment.BottomCenter).padding(bottom = FocusSpacing.AIR.px))
        }
    }
}

@Composable
private fun CoverPill(icon: String, label: String?, tint: Color) {
    Row(Modifier.height(38.px).clip(CircleShape).background(Color(0xD9060A06)).padding(start = 8.px, end = if (label == null) 8.px else 13.px),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.px)) {
        Symbol(icon, 22.tpx, tint, filled = true)
        if (label != null) BasicText(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = Color.White, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx))
    }
}

/**
 * "X Game info" on the focused game: Home's chip ([com.limelight.shell.screens.GameInfoHint]) with X's cap, because Down leads to the next row
 * here. It comes once the focus rests, and leaves with it. A finger taps it; a cover too narrow for the words keeps the cap alone.
 */
@Composable
internal fun CloudInfoHint(visible: Boolean, words: Boolean, art: HazeState?, onOpen: () -> Unit, modifier: Modifier, height: Float = 46f) {
    val rested = remember { mutableStateOf(false) }
    val still = LocalReducedMotion.current || TvLook.on
    LaunchedEffect(visible) {
        if (visible) delay(HINT_RESTS)
        rested.value = visible
    }
    val shown by animateFloatAsState(if (rested.value) 1f else 0f, tween(if (TvLook.on) 0 else if (rested.value) Motion.FADE else Motion.INFO_OUT, easing = Motion.Ease), label = "cloudInfo")
    val rise by animateFloatAsState(if (rested.value) 0f else 8f, tween(if (still) 0 else 500, easing = EaseOut), label = "cloudInfoRise")
    if (!visible && shown == 0f) return
    val kind = ControllerGlyphs.kind
    val touch = kind == InputKind.TOUCH || kind == InputKind.POINTER
    // A TV's remote has no X: its menu key opens the options, with Game info in them
    if (!touch && ControllerGlyphs.remote != null) return
    val k = stageUnit()
    val label = stringResource(R.string.overview_game_info)
    Row(modifier.graphicsLayer { alpha = shown; translationY = rise * k }
        .clip(CircleShape).glass(GlassRole.CONTROL, OnCover, RoundedCornerShape(999f), art)
        .then(if (touch) Modifier.pointerInput(onOpen) { detectTapGestures { onOpen() } } else Modifier)
        .height(height.px).padding(start = 8.px, end = if (words) 18.px else 8.px),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.px)) {
        if (touch) Symbol(Symbols.INFO, 28.tpx, Color.White, filled = true) else CompositionLocalProvider(LocalDelosColors provides LocalDelosColors.current.copy(text = Color.White)) { GlyphButton(Glyph.X, if (height < 46f) 28 else 32) }
        if (words) BasicText(label, maxLines = 1, softWrap = false, style = TextStyle(color = Color.White, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx))
    }
}

/** A game played last as a wide picture with its name and when that was. */
@Composable
internal fun CloudRecentCard(library: XboxLibrary, game: CloudGame, played: String?, time: String?, width: Float, height: Float, menu: ContextMenu?, lent: Boolean, modifier: Modifier,
                             onFocused: () -> Unit, onInfo: () -> Unit, onClick: () -> Unit) {
    val details by rememberCloudDetails(library, game.id)
    val wide by rememberCloudPicture(library, details?.wide, CloudPicture.WIDE, (width * stageUnit()).roundToInt())
    var look by remember { mutableStateOf(false) }
    val art = remember { HazeState() }
    val line = TextStyle(color = Color(0xFFDFE5DC), fontFamily = Figtree, fontSize = 22.tpx)
    // The chip says its words where they leave the day free; on a small card with a long word for the day it keeps the cap alone
    val measurer = rememberTextMeasurer()
    val label = stringResource(R.string.overview_game_info)
    val k = stageUnit()
    val name = TextStyle(color = Color.White, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = XboxCloudLayout.CARD_NAME.tpx)
    // A card too low for two lines says its name alone: the hint bar tells of X
    val over = remember(height, k, name) { height - FocusSpacing.AIR - CARD_CHIP - CAPTION_GAP - measurer.measure(label, name).size.height / k }
    val low = over < FocusSpacing.AIR / 2
    val words = !low && remember(played, label, width, k, line) {
        fun wide(text: String, style: TextStyle) = measurer.measure(text, style).size.width / k
        2 * FocusSpacing.AIR + wide(played.orEmpty(), line) + 16f + CHIP_EXTRA + wide(label, line.copy(fontWeight = FontWeight.SemiBold)) <= width
    }
    Box(modifier
        .graphicsLayer { alpha = if (lent) 0f else 1f }
        .focusEffects(onClick, CORNER, focusScale = 1.03f, ring = RING, glow = GLOW, clickCue = Cue.OPEN, contextMenu = menu, onFocusChange = { if (it) onFocused() }, onLookChange = { look = it }, onTouchTap = { it })
        .size(width.px, height.px)
        .clip(RoundedCornerShape(CORNER.px))
        .semantics {
            contentDescription = game.name
            customActions = listOf(CustomAccessibilityAction(label) { onInfo(); true })
        }) {
        Crossfade(wide, Modifier.matchParentSize().then(if (look && !TvLook.on) Modifier.hazeSource(art) else Modifier), animationSpec = tween(400), label = "cloudWide") { picture ->
            if (picture != null) Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else cloudHue(game.id).let { PlaceholderArt(it, (it + 40f) % 360f, Symbols.CLOUD, Modifier.fillMaxSize(), glyphSize = height) }
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(CAPTION).padding(start = FocusSpacing.AIR.px, end = FocusSpacing.AIR.px, top = (if (low) height - FocusSpacing.AIR - CARD_CHIP else over).coerceIn(0f, 46f).px, bottom = FocusSpacing.AIR.px), verticalArrangement = Arrangement.spacedBy(CAPTION_GAP.px)) {
            Box(if (low) Modifier.height(CARD_CHIP.px) else Modifier, contentAlignment = Alignment.CenterStart) { BasicText(game.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = name) }
            // As high as the chip that comes beside it at the line's end: a clear gap stays under the name
            if (!low) Box(Modifier.height(CARD_CHIP.px), contentAlignment = Alignment.CenterStart) {
                // The time makes way for the chip; the day stays free beside it
                val quiet by animateFloatAsState(if (look) 0f else 1f, tween(Motion.FADE, easing = Motion.Ease), label = "cardTime")
                Row {
                    if (played != null) BasicText(played, maxLines = 1, style = line)
                    if (time != null) BasicText(if (played != null) " · $time" else time, Modifier.graphicsLayer { alpha = quiet }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = line)
                }
            }
        }
        if (!low) CloudInfoHint(look, words, art, onInfo, Modifier.align(Alignment.BottomEnd).padding(end = FocusSpacing.AIR.px, bottom = FocusSpacing.AIR.px), CARD_CHIP)
    }
}

private val CAPTION = Brush.verticalGradient(0f to Color.Transparent, .62f to Color(0xE6040704), 1f to Color(0xE6040704))

internal const val CORNER = 22f
internal val RING = FocusRing(4f, 3f)
private val GLOW = FocusGlow(0f, 50f, -8f)
private const val TILE_SCALE = 1.055f

/** Covers narrower than this say their marks with the icon alone. */
private const val SMALL = 215f

/** The info chip without its words: the cap, the gap and the padding. */
private const val CHIP_EXTRA = 66f
private const val HINT_RESTS = 240L

/** The chip on a wide card, in the line under the name. */
private const val CARD_CHIP = 36f
private const val CAPTION_GAP = 10f
