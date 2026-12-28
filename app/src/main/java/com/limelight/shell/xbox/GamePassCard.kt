package com.limelight.shell.xbox

import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale as scaled
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import com.limelight.R
import com.limelight.shell.platform.LocalConfiguration
import com.limelight.shell.platform.stringResource
import com.limelight.shell.screens.BlurredRoundRect
import com.limelight.shell.screens.PlayEffect
import com.limelight.shell.ui.Cue
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.GameArt
import com.limelight.shell.ui.GlassRole
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.PlaceholderArt
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.TvLook
import com.limelight.shell.ui.Unbounded
import com.limelight.shell.ui.animateFocusScale
import com.limelight.shell.ui.animateLabelSlide
import com.limelight.shell.ui.glass
import com.limelight.shell.ui.glassHalo
import com.limelight.shell.ui.focusEffects
import com.limelight.shell.ui.hsl
import com.limelight.shell.ui.px
import com.limelight.shell.ui.rememberPressPulse
import com.limelight.shell.ui.stageUnit
import com.limelight.shell.ui.textResources
import com.limelight.shell.ui.tpx
import java.text.NumberFormat

/** A whole number with the app language's own grouping: 48 250. */
@Composable
internal fun groupedNumber(value: Int): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(value, locale) { NumberFormat.getIntegerInstance(locale).format(value) }
}

/** "11 h 20 min". */
@Composable
internal fun xboxTime(minutes: Int): String = stringResource(R.string.xbox_time, minutes / 60, minutes % 60)

/** The tile for [player]: its texts as measured once for the line's layout ([GamePassCardFit]) and for drawing. */
internal class GamePassTile(val player: XboxPlayer, val name: String, val go: String, val games: String?, val score: String?, val hours: String?, val texts: GamePassCardFit.Texts) {
    val covers: List<GameArt> get() = player.covers.take(COVERS)
}

@Composable
internal fun rememberGamePassTile(player: XboxPlayer): GamePassTile {
    val c = GamePassCardFit
    val res = textResources()
    val name = player.gamertag ?: stringResource(R.string.xbox_account)
    val go = stringResource(if (player.played || player.covers.isEmpty()) R.string.xbox_card_open else R.string.xbox_card_choose)
    val score = player.gamerscore?.let { groupedNumber(it) }
    val games = player.games?.let { res.getQuantityString(R.plurals.xbox_card_games, it, it) }
    val hours = player.playtime?.let { xboxTime(it.left) }
    val measurer = rememberTextMeasurer()
    val k = LocalStage.current.dpPerPx * LocalDensity.current.density
    val glyph = LocalStage.current.textPx(GLYPH) + c.READING_GAP
    val styles = TileStyles.now()
    fun text(text: String?, style: TextStyle, mark: Float = 0f) = if (text == null) c.NONE
        else measurer.measure(text, style, softWrap = false, maxLines = 1).size.let { GamePassCardFit.Text(it.width / k + 1f + mark, it.height / k) }
    return remember(player, name, go, games, hours, score, k, styles) {
        GamePassTile(player, name, go, games, score, hours, GamePassCardFit.Texts(text(name, styles.name), text(player.plan, styles.plan), text(score, styles.reading, glyph),
            text(games, styles.reading, glyph), text(hours, styles.reading, glyph), text(go, styles.go, glyph)))
    }
}

private data class TileStyles(val name: TextStyle, val plan: TextStyle, val reading: TextStyle, val go: TextStyle) {
    companion object {
        @Composable
        fun now(): TileStyles {
            val colors = LocalDelosColors.current
            return TileStyles(
                name = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 26.tpx, lineHeight = 1.2.em),
                plan = TextStyle(color = colors.text2, fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = 22.tpx, lineHeight = 1.2.em),
                reading = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx, lineHeight = 1.2.em, fontFeatureSettings = "tnum"),
                go = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 24.tpx, lineHeight = 1.2.em),
            )
        }
    }
}

/**
 * The Game Pass tile of the XBOX start side (owner, 2026-12-27; docs/DESIGN_SYSTEM.md, "Game Pass tile"): the player with his picture, plan and
 * readings, the covers of the games he played last and the call to action, as one element that opens the library. Nothing inside takes the
 * focus; it wears Play's focus effect with its own corners. [room] is its size ([XboxLineFit]), [fit] what stands in it ([GamePassCardFit]).
 */
@Composable
internal fun GamePassCard(tile: GamePassTile, room: GamePassCardFit.Room, fit: GamePassCardFit.Fit, modifier: Modifier, onFocus: () -> Unit, onOpen: () -> Unit) {
    val c = GamePassCardFit
    val reduced = LocalReducedMotion.current
    var look by remember { mutableStateOf(false) }
    val pulse = rememberPressPulse()
    val scale = animateFocusScale(look, pulse.pressed, c.FOCUS_SCALE, focusMillis = Motion.ROW_FOCUS)
    val label = stringResource(R.string.xbox_card_label)
    Box(
        modifier
            .focusEffects(
                // The growth, the squeeze, the ring and the light are drawn below, as Play's
                onClick = onOpen, corner = c.RADIUS, focusScale = 1f, press = false, pressPulse = pulse, ring = null, glow = null, clickCue = Cue.OPEN,
                onFocusChange = { if (it) onFocus() }, onLookChange = { look = it },
            )
            .clearAndSetSemantics { contentDescription = label; role = Role.Button; onClick { onOpen(); true } }
            .size(room.width.px, room.height.px)
            .graphicsLayer {
                val s = scale.value * (1f - (1f - c.PRESS_SCALE) * pulse.amount)
                scaleX = s
                scaleY = s
            },
    ) {
        PlayEffect(look, look && LocalWindowInfo.current.isWindowFocused, reduced, corner = c.RADIUS)
        CardSurface(tile.covers.firstOrNull()?.hue2, plain = false, press = { pulse.amount })
        CardRing(look, reduced)
        if (room.low) LowParts(tile, room, fit, look) else TallParts(tile, room, fit, look)
    }
}

private const val COVERS = 3

/** The focus ring, 4 px wide and 2 outside, with the card's corner: Play's shared ring drawn for a card. */
@Composable
private fun BoxScope.CardRing(shown: Boolean, reduced: Boolean) {
    val c = GamePassCardFit
    val k = stageUnit()
    val color = LocalDelosColors.current.accent
    val fade by androidx.compose.animation.core.animateFloatAsState(if (shown) 1f else 0f,
        if (reduced) androidx.compose.animation.core.snap() else tween(Motion.FADE, easing = Motion.Ease), label = "cardRing")
    Box(Modifier.matchParentSize().drawBehind {
        if (fade <= 0f) return@drawBehind
        val out = (c.RING_GAP + c.RING / 2f) * k
        drawRoundRect(color, Offset(-out, -out), Size(size.width + 2f * out, size.height + 2f * out), CornerRadius(c.RADIUS * k + out), Stroke(c.RING * k), alpha = fade)
    })
}

/**
 * The shared large glass (on a TV its plate) with the card's own light in it: green from the top left, the first cover's second colour
 * ([hue]) from the bottom right. [plain]: without a subscription the green is weaker and no cover gives a colour.
 */
@Composable
private fun BoxScope.CardSurface(hue: Float?, plain: Boolean, press: () -> Float) {
    val colors = LocalDelosColors.current
    val dark = colors.dark
    val k = stageUnit()
    val shape = RoundedCornerShape(GamePassCardFit.RADIUS.px)
    Box(Modifier.matchParentSize().drawWithCache {
        val shadow = BlurredRoundRect()
        onDrawBehind {
            // box-shadow 0 26 50 -30; none on a TV (BlurredRoundRect)
            shadow.draw(this, 30f * k, 56f * k, size.width - 30f * k, size.height - 4f * k, 4f * k,
                if (dark) Color.Black.copy(alpha = .87f) else Color(0xFF0D140C).copy(alpha = .5f), 25f * k)
        }
    })
    Box(Modifier.matchParentSize().glassHalo(shape).clip(shape).glass(GlassRole.PANEL, colors.surface, shape).drawWithCache {
        val green = if (dark) Color(0xFF1B6A1A).copy(alpha = if (plain) .4f else .5f) else Color(0xFFB9E0A2).copy(alpha = .63f)
        val tint = hue?.let { if (dark) hsl(it, 60f, 40f, .34f) else hsl(it, 70f, 70f, .4f) }
        onDrawBehind {
            ellipse(Offset.Zero, size.width * .9f, size.height * .9f, green, .75f)
            if (tint != null && !plain) ellipse(Offset(size.width, size.height), size.width * .8f, size.height * .8f, tint, .75f)
            val amount = press()
            if (amount > 0f) drawRect(Color.Black.copy(alpha = .2f * amount))
        }
    }.border(1.px, colors.line, shape))
}

/** CSS `radial-gradient([rx] [ry] at [center], [color], transparent [end])`: a circle of light squeezed to an ellipse. */
private fun DrawScope.ellipse(center: Offset, rx: Float, ry: Float, color: Color, end: Float) {
    scaled(scaleX = 1f, scaleY = ry / rx, pivot = center) {
        drawRect(Brush.radialGradient(0f to color, end to color.copy(alpha = 0f), 1f to color.copy(alpha = 0f), center = center, radius = rx),
            topLeft = Offset(center.x - rx, center.y - rx), size = Size(2f * rx, 2f * rx))
    }
}

/** Upright: from the top the player, the covers over the whole width, the readings, the call to action; without covers the picture takes their room. */
@Composable
private fun TallParts(tile: GamePassTile, room: GamePassCardFit.Room, fit: GamePassCardFit.Fit, focused: Boolean) {
    val c = GamePassCardFit
    val styles = TileStyles.now()
    if (fit.covers == 0) {
        Column(Modifier.size(room.width.px, room.height.px).padding(room.pad.px), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(c.GAP.px)) {
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                val k = LocalStage.current.dpPerPx
                PlayerPicture(tile.player, minOf(maxHeight.value / k, room.innerWidth * .5f))
            }
            NameAndPlan(tile, fit.plan, styles, Alignment.CenterHorizontally)
            Readings(tile, fit, styles)
            Action(tile, styles, focused)
        }
        return
    }
    Column(Modifier.size(room.width.px, room.height.px).padding(room.pad.px), verticalArrangement = Arrangement.SpaceBetween) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(c.GAP.px)) {
            PlayerPicture(tile.player, c.PICTURE)
            NameAndPlan(tile, fit.plan, styles, Alignment.Start)
        }
        Covers(tile, fit)
        Column(verticalArrangement = Arrangement.spacedBy(c.BAR_GAP.px)) {
            Readings(tile, fit, styles)
            tile.player.playtime?.takeIf { fit.bar }?.let { PlaytimeBar(it.share, Modifier.fillMaxWidth()) }
        }
        Action(tile, styles, focused)
    }
}

/** Low, as high as a circle: the picture, the texts, and the covers where there is room. */
@Composable
private fun LowParts(tile: GamePassTile, room: GamePassCardFit.Room, fit: GamePassCardFit.Fit, focused: Boolean) {
    val c = GamePassCardFit
    val styles = TileStyles.now()
    Row(Modifier.size(room.width.px, room.height.px).padding(room.pad.px), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(c.GAP.px)) {
        PlayerPicture(tile.player, room.inner)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(c.LINE.px)) {
            NameAndPlan(tile, fit.plan, styles, Alignment.Start)
            Readings(tile, fit, styles)
            Action(tile, styles, focused)
        }
        if (fit.covers > 0) Covers(tile, fit)
    }
}

@Composable
private fun NameAndPlan(tile: GamePassTile, plan: Boolean, styles: TileStyles, align: Alignment.Horizontal) = Column(horizontalAlignment = align, verticalArrangement = Arrangement.spacedBy(GamePassCardFit.LINE.px)) {
    BasicText(tile.name, style = styles.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (plan) BasicText(tile.player.plan.orEmpty(), style = styles.plan, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Covers(tile: GamePassTile, fit: GamePassCardFit.Fit) = Row(horizontalArrangement = Arrangement.spacedBy(GamePassCardFit.COVER_GAP.px)) {
    tile.covers.take(fit.covers).forEach { CardCover(it, fit.cover) }
}

@Composable
private fun Readings(tile: GamePassTile, fit: GamePassCardFit.Fit, styles: TileStyles) {
    if (!fit.score && !fit.games && !fit.hours) return
    val colors = LocalDelosColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GamePassCardFit.READINGS_GAP.px)) {
        if (fit.score && tile.score != null) Reading(tile.score, styles.reading) { ScoreMark() }
        if (fit.games && tile.games != null) Reading(tile.games, styles.reading) { Symbol(Symbols.CLOUD, GLYPH.tpx, colors.accentText, filled = true) }
        if (fit.hours && tile.hours != null) Reading(tile.hours, styles.reading) { Symbol(Symbols.TIMER, GLYPH.tpx, colors.accentText, filled = true) }
    }
}

@Composable
private fun Action(tile: GamePassTile, styles: TileStyles, focused: Boolean) {
    val k = LocalStage.current.dpPerPx * LocalDensity.current.density
    val slide by animateLabelSlide(focused, 6f, Motion.ROW_FOCUS)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GamePassCardFit.READING_GAP.px)) {
        BasicText(tile.go, Modifier.weight(1f, fill = false), style = styles.go, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Symbol(Symbols.CHEVRON_RIGHT, GLYPH.tpx, LocalDelosColors.current.accentText, modifier = Modifier.graphicsLayer { translationX = slide * k })
    }
}

private const val GLYPH = 26f

@Composable
private fun Reading(text: String, style: TextStyle, mark: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GamePassCardFit.READING_GAP.px)) {
        mark()
        BasicText(text, style = style, maxLines = 1, softWrap = false)
    }
}

/** Gamerscore's mark: a "G" on a small disc. */
@Composable
private fun ScoreMark() {
    val colors = LocalDelosColors.current
    Box(Modifier.size(LocalStage.current.textPx(GLYPH).px).clip(CircleShape).background(colors.accent), contentAlignment = Alignment.Center) {
        BasicText("G", style = TextStyle(color = colors.onAccent, fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = 16.tpx)) // l10n-ignore
    }
}

/** How much of the month's hours is left: the fill's green running into the progress colour. */
@Composable
internal fun PlaytimeBar(share: Float, modifier: Modifier = Modifier) {
    val colors = LocalDelosColors.current
    Box(modifier.height(8.px).clip(CircleShape).background(colors.text.copy(alpha = .16f))) {
        Box(Modifier.fillMaxWidth(share).height(8.px).clip(CircleShape).background(Brush.horizontalGradient(listOf(colors.fill, colors.progress))))
    }
}

/** The player's picture, or a person's outline where the account has none, in a circle [side] px across. */
@Composable
internal fun PlayerPicture(player: XboxPlayer?, side: Float) {
    val colors = LocalDelosColors.current
    val picture = player?.picture
    Box(Modifier.size(side.px).clip(CircleShape).background(colors.fill.copy(alpha = .4f)), contentAlignment = Alignment.Center) {
        if (picture == null) Symbol(Symbols.PERSON, (side / 2f).tpx, colors.accentText, filled = true)
        else Image(picture, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(side.px))
    }
}

@Composable
private fun CardCover(art: GameArt, cover: GamePassCardFit.Text) {
    val shape = RoundedCornerShape(GamePassCardFit.COVER_RADIUS.px)
    val size = Modifier.size(cover.width.px, cover.height.px).clip(shape)
    val image = art.image
    if (image != null) Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = size)
    else PlaceholderArt(art.hue, art.hue2, art.icon, size, glyphSize = cover.height * .72f, glyphRight = -cover.height * .1f, glyphTop = .34f, glyphAlpha = .3f)
}
