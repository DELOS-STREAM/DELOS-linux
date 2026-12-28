package com.limelight.shell.screens

import com.limelight.shell.platform.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import com.limelight.shell.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.limelight.R
import com.limelight.shell.data.LocalArtwork
import com.limelight.shell.data.PhoneKeyPage
import com.limelight.shell.data.PhoneKeyReceiver
import com.limelight.shell.data.SteamGridDbClient
import com.limelight.shell.data.qrCode
import com.limelight.shell.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.IOException
import java.net.Inet4Address
import java.util.concurrent.TimeUnit
import kotlin.math.floor

@Composable
internal fun PhoneKeyScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val res = textResources()
    val artwork = LocalArtwork.current
    val colors = LocalDelosColors.current
    var round by remember { mutableIntStateOf(0) }
    val status = remember(round) { MutableStateFlow<PhoneKeyReceiver.State?>(null) }
    val state by status.collectAsState()
    var receiver by remember(round) { mutableStateOf<PhoneKeyReceiver?>(null) }
    var seconds by remember(round) { mutableIntStateOf(300) }
    // Idle Wi-Fi power saving slows a handheld's replies to a crawl (the page took seconds to minutes on the Odin): keep the radio
    // fully on while the screen waits for the phone, with the same locks a stream holds
    DisposableEffect(Unit) {
        val release = holdWifi(context)
        onDispose { release() }
    }
    DisposableEffect(round, artwork, res) {
        val address = localAddress(context)
        val deviceName = deviceName(context)
        val phone = PhoneKeyPage(res, deviceName, colors.baseHue, colors.accentHue, colors.accent2Hue,
            if (colors.dark) colors.bg.phoneCss() else "#0b0f17", colors.accent.phoneCss(), colors.onAccent.phoneCss()) {
            phoneFont(context, "unbounded", "Unbounded", "600") + phoneFont(context, "figtree", "Figtree", "100 900") // l10n-ignore
        }
        val session = address?.let {
            try {
                PhoneKeyReceiver.open(it, phone::render,
                    { key -> SteamGridDbClient(key, artwork.http).acceptsKey() },
                    { key -> artwork.apiKey = key }, { status.value = it })
            } catch (_: IOException) { null }
        }
        receiver = session
        onDispose { session?.close() }
    }
    LaunchedEffect(receiver, state) {
        val session = receiver ?: return@LaunchedEffect
        if (state == PhoneKeyReceiver.State.SAVED || state == PhoneKeyReceiver.State.EXPIRED) return@LaunchedEffect
        while (true) {
            val remaining = session.endsAt - TimeUnit.NANOSECONDS.toMillis(System.nanoTime())
            seconds = ((remaining + 999).coerceAtLeast(0) / 1000).toInt()
            if (remaining <= 0) break
            delay(((remaining - 1) % 1000) + 1)
        }
    }
    val liveCode = receiver != null && (state == null || state == PhoneKeyReceiver.State.REJECTED)
    val (message, glyph, tint) = when {
        receiver == null -> Triple(R.string.phone_key_no_network, Symbols.WARNING, colors.status.warn)
        state == PhoneKeyReceiver.State.CHECKING -> Triple(R.string.phone_key_checking, null, colors.text2)
        state == PhoneKeyReceiver.State.SAVED -> Triple(R.string.phone_key_saved, Symbols.CHECK_CIRCLE, colors.status.ok)
        state == PhoneKeyReceiver.State.REJECTED -> Triple(R.string.phone_key_rejected, Symbols.WARNING, colors.status.warn)
        state == PhoneKeyReceiver.State.EXPIRED -> Triple(R.string.phone_key_expired, Symbols.TIMER, colors.status.warn)
        else -> Triple(R.string.phone_key_waiting, null, colors.text2)
    }
    // A saved key ends the screen like the tutorial ends: the green tick, then back to Settings on its own
    if (state == PhoneKeyReceiver.State.SAVED) {
        val entrance = rememberEntrance(round)
        LaunchedEffect(Unit) {
            delay(SAVED_BACK_MS)
            onBack()
        }
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            SuccessCheck(entrance)
            BasicText(res.getString(R.string.phone_key_page_saved), Modifier.padding(top = 40.px).graphicsLayer { stagger(entrance(), 400f) },
                style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = 64.tpx, textAlign = TextAlign.Center))
            BasicText(res.getString(R.string.phone_key_saved), Modifier.padding(top = 22.px).widthIn(max = 1100.px).graphicsLayer { stagger(entrance(), 480f) },
                style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 28.tpx, textAlign = TextAlign.Center))
        }
        return
    }
    val action = remember { FocusRequester() }
    InitialFocus(action)
    val url = receiver?.url
    val steps: @Composable () -> Unit = {
        PhoneStep(1, res.getString(R.string.phone_key_step_open), url)
        PhoneStep(2, res.getString(R.string.phone_key_step_paste))
        PhoneStep(3, res.getString(R.string.phone_key_step_save))
    }
    // [probe]: measured only, with a still glyph in the spinner's place (as tall as the tallest glyph, and no animation that is never seen)
    val statusLines: @Composable (Boolean) -> Unit = { probe ->
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.px)) {
            Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.px)) {
                if (glyph == null && !probe) Spinner(30f) else Symbol(glyph ?: Symbols.TIMER, 34.tpx, tint)
                BasicText(res.getString(message), style = TextStyle(color = tint, fontFamily = Figtree, fontSize = 26.tpx, textAlign = TextAlign.Center))
            }
            if (receiver != null && state != PhoneKeyReceiver.State.SAVED && state != PhoneKeyReceiver.State.EXPIRED) {
                val remaining = res.getString(R.string.phone_key_countdown, seconds / 60, seconds % 60)
                BasicText(remaining, style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 22.tpx))
            }
        }
    }
    val expired = state == PhoneKeyReceiver.State.EXPIRED
    QrPage(res.getString(R.string.phone_key_title), res.getString(R.string.phone_key_note), url, liveCode, steps, statusLines) { modifier ->
        PillButton(res.getString(when {
            expired -> R.string.phone_key_renew
            receiver == null -> R.string.shell_hint_back
            else -> R.string.pairing_cancel
        }), if (expired) Symbols.KEY else Symbols.CLOSE, { if (expired) round++ else { receiver?.close(); onBack() } }, modifier.focusRequester(action))
    }
}

/**
 * A page around a QR code for the phone (the SteamGridDB key, a TV's log): [title] and [note], the code of [url] (dimmed while not
 * [active]) beside a card with the numbered [steps] ([PhoneStep]), the [status] lines (their argument: measured only) and the page's
 * [button], which takes the modifier it is given. Its sizes come from [PhoneKeyLayout].
 */
@Composable
internal fun QrPage(
    title: String, note: String, url: String?, active: Boolean, steps: @Composable () -> Unit,
    status: @Composable (Boolean) -> Unit = {}, button: @Composable (Modifier) -> Unit,
) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    // A smaller title than the shared Heading: the QR code and the steps are the point of this screen. The content area keeps it clear of
    // the status bar (docs/DESIGN_SYSTEM.md L2: no inset of its own)
    val head: @Composable () -> Unit = {
        Column(Modifier.staggerEntrance(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(PhoneKeyLayout.HEAD_GAP.px)) {
            BasicText(title, style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 42.tpx, textAlign = TextAlign.Center))
            BasicText(note, Modifier.widthIn(max = 1100.px), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 24.tpx, textAlign = TextAlign.Center))
        }
    }
    SubcomposeLayout(Modifier.fillMaxSize()) { constraints ->
        // Stage px → layout px
        val k = stage.dpPerPx * density
        val stacked = constraints.maxWidth / k < 1412f
        // A full-size stage's column fits its area (L4, L12): the parts as drawn (never placed, so never seen), measured for the fit; a
        // compact stage's column scrolls as it always did
        val fit = if (stage.compact) PhoneKeyLayout.Fit.FULL else {
            val parts = subcompose(PhoneKeySlot.PROBE) {
                CompositionLocalProvider(LocalEntranceStagger provides remember { EntranceStagger(enabled = false) }) {
                    head()
                    Column(Modifier.width((PhoneKeyLayout.STEPS_WIDTH - 2f * PhoneKeyLayout.STEPS_PAD_H).px), verticalArrangement = Arrangement.spacedBy(PhoneKeyLayout.STEP_GAP.px)) { steps() }
                    Box { status(true) }
                }
            }.map { it.measure(Constraints(maxWidth = constraints.maxWidth)).height / k }
            PhoneKeyLayout.fit(stage.contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR).height, parts[0], parts[1], parts[2])
        }
        val shown = subcompose(PhoneKeySlot.SHOWN) {
            CenterColumn(gap = fit.gap) {
                head()
                val body: @Composable () -> Unit = {
                    QrCard(url, active, fit.qr)
                    val card = RoundedCornerShape(32.px)
                    Column(
                        // At least as tall as the QR card beside it, taller where its steps need it (a longer translation, a larger interface)
                        Modifier.width(PhoneKeyLayout.STEPS_WIDTH.px).heightIn(min = fit.qr.px).glassHalo(card).clip(card).glass(GlassRole.PANEL, colors.surface, card).border(1.px, colors.line, card)
                            .padding(horizontal = PhoneKeyLayout.STEPS_PAD_H.px, vertical = PhoneKeyLayout.STEPS_PAD_V.px),
                        verticalArrangement = Arrangement.spacedBy(PhoneKeyLayout.STEP_GAP.px, Alignment.CenterVertically),
                    ) { steps() }
                }
                if (stacked) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(32.px)) { body() }
                else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(56.px)) { body() }
                status(false)
                // The pill keeps its focus gap ([PhoneKeyLayout.GAP]) where the gaps above it tighten
                button(Modifier.padding(top = (PhoneKeyLayout.GAP - fit.gap).px))
            }
        }.single().measure(Constraints.fixed(constraints.maxWidth, constraints.maxHeight))
        layout(constraints.maxWidth, constraints.maxHeight) { shown.place(0, 0) }
    }
}

/** [QrPage]'s subcomposition slots. */
private enum class PhoneKeySlot { PROBE, SHOWN }

/** One numbered step of a [QrPage], with the address to type where there is one. */
@Composable
internal fun PhoneStep(number: Int, text: String, url: String? = null) {
    val colors = LocalDelosColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(20.px)) {
        // The step number: a small accent disc, like the selected badge of a device circle
        Box(Modifier.size(44.px).clip(CircleShape).background(colors.accent), contentAlignment = Alignment.Center) {
            BasicText(number.toString(), style = TextStyle(color = colors.onAccent, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 20.tpx))
        }
        Column(Modifier.padding(top = 6.px), verticalArrangement = Arrangement.spacedBy(14.px)) {
            BasicText(text, style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 24.tpx))
            if (url != null) {
                val shape = RoundedCornerShape(18.px)
                BasicText(url, Modifier.glassHalo(shape).clip(shape).glass(GlassRole.BADGE, colors.surface2, shape).border(1.px, colors.line, shape).padding(horizontal = 20.px, vertical = 12.px),
                    style = TextStyle(color = colors.accent2Text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx, fontFeatureSettings = "tnum"))
            }
        }
    }
}

/** The QR code on its light card, [side] across; [pad]: the card's margin round the code, which carries its own quiet zone. */
@Composable
internal fun QrCard(url: String?, active: Boolean, side: Float, pad: Float = 26f) {
    val code = remember(url) { url?.let(::qrCode) }
    val shape = RoundedCornerShape(32.px)
    Canvas(Modifier.size(side.px).alpha(if (active) 1f else .25f).clip(shape).background(Color(0xFFF4F1EA)).padding(pad.px)) {
        if (code != null) {
            val cell = floor(size.minDimension / code.width).coerceAtLeast(1f)
            val inset = floor((size.minDimension - code.width * cell) / 2f)
            for (y in 0 until code.height) for (x in 0 until code.width) if (code[x, y]) {
                drawRect(Color.Black, Offset(inset + x * cell, inset + y * cell), Size(cell, cell))
            }
        }
    }
}

/**
 * The [QrPage]'s column on a full-size stage (stage pixels): the title and its note, the QR card beside the steps card, the
 * status lines and the pill, [GAP] apart, centred in the content area. The steps card is at least as tall as the QR card and grows
 * with its steps ([stepsHeight]); nothing in it is cut. Where the column is taller than the area ([fit]; 16:10 at 120 %), the gaps
 * around the cards give way first, down to [GAP_FLOOR] (L4), then the QR card gets smaller, down to [QR_MIN] and never under the steps
 * card's own height (L12); the gap above the pill keeps [GAP], its focus gap.
 */
internal object PhoneKeyLayout {
    const val GAP = 36f

    /** The least gap above and under the cards: the heading's own spacing (as the device page's and the benchmark's `FLOOR_HEAD`). */
    const val GAP_FLOOR = 22f
    const val HEAD_GAP = 14f
    const val QR = 360f

    /** The QR card's least size (L12). */
    const val QR_MIN = 280f
    const val STEPS_WIDTH = 900f
    const val STEPS_PAD_H = 52f
    const val STEPS_PAD_V = 44f
    const val STEP_GAP = 26f

    /** The [gap] above and under the cards and the QR card's [qr] size. */
    data class Fit(val gap: Float, val qr: Float) {
        companion object {
            val FULL = Fit(GAP, QR)
        }
    }

    /** The steps card's height for steps [steps] tall together (their gaps included) beside a QR card [qr] high. */
    fun stepsHeight(steps: Float, qr: Float = QR): Float = maxOf(qr, steps + 2f * STEPS_PAD_V)

    /**
     * The column's height: the title and note [head] tall, the cards with steps [steps] tall, the status lines [status] tall and the pill,
     * with [fit]'s gaps and QR card.
     */
    fun blockHeight(head: Float, steps: Float, status: Float, fit: Fit = Fit.FULL): Float =
        head + fit.gap + stepsHeight(steps, fit.qr) + fit.gap + status + GAP + PILL_HEIGHT

    /** The gaps and QR card for an [area] high content area: today's where the column fits, else tighter gaps, then a smaller QR card. */
    fun fit(area: Float, head: Float, steps: Float, status: Float): Fit {
        val over = blockHeight(head, steps, status) - area
        if (over <= 0f) return Fit.FULL
        val gap = maxOf(GAP_FLOOR, GAP - over / 2f)
        val left = over - 2f * (GAP - gap)
        val qr = (QR - left.coerceAtLeast(0f)).coerceAtLeast(maxOf(QR_MIN, minOf(QR, steps + 2f * STEPS_PAD_V)))
        return Fit(gap, qr)
    }
}

/** How long the saved tick stays before the screen goes back to Settings. */
private const val SAVED_BACK_MS = 2_600L

private fun Color.phoneCss() = "#%06x".format(java.util.Locale.ROOT, toArgb() and 0xffffff)

/**
 * A font for the phone page, inlined so the page makes no other request: woff2 subsets in assets/phone-key (Latin, Latin
 * Extended, Cyrillic; Unbounded fixed at its SemiBold weight), about 90 KB instead of the app's 550 KB TTFs, so the page
 * loads quickly over a slow Wi-Fi link. Other scripts fall back to the phone's own fonts.
 */
private fun phoneFont(context: Context, file: String, name: String, weight: String): String {
    val data = java.util.Base64.getEncoder().encodeToString(com.limelight.shell.data.openAsset(context, "phone-key/$file.woff2").use { it.readBytes() })
    return "@font-face{font-family:$name;src:url(data:font/woff2;base64,$data) format('woff2');font-weight:$weight;font-display:swap}"
}
