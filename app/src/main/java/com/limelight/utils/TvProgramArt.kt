package com.limelight.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.core.graphics.withClip
import androidx.core.graphics.withTranslation
import com.limelight.R
import com.limelight.nvstream.http.NvApp
import com.limelight.shell.data.App
import com.limelight.shell.data.ArtKind
import com.limelight.shell.data.BundledArtwork
import com.limelight.shell.data.artworkFile
import com.limelight.shell.data.imageBounds
import com.limelight.shell.data.sampleSize
import com.limelight.shell.ui.hsl
import com.limelight.shell.ui.placeholderHue
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The 16:9 card of a game in the TV home screen row ([TvChannelHelper]): the wide art the library's first tile shows (a host
 * utility's built-in art, else the SteamGridDB wide cover), whole, on a blur of its own colors (wide covers are 920 x 430, wider
 * than 16:9, and often carry the game's name at an edge); without one the library's placeholder colors with the
 * game's name and, when the PC sent one, its box art. Kept as files/tvchannel/<pc>/<app>/card.jpg, which
 * [com.limelight.PosterContentProvider] serves to the launcher.
 */
object TvProgramArt {
    const val WIDTH = 960
    const val HEIGHT = 540
    const val DIR = "tvchannel"
    private const val CARD = "card.jpg"
    private const val INSET = 48f
    /** The width the backdrop of [widen] is reduced to before it is drawn back up. */
    private const val BLUR_WIDTH = 24
    /** Black at 40 % over the backdrop, so the image itself stands out. */
    private const val BACKDROP_DIM = 0x66000000
    /** The widest the box art of a title card may be, as a share of the card. */
    private const val POSTER_SHARE = .4f

    /** The cards of the PC [pcUuid]. @throws IllegalArgumentException for an invalid PC id */
    @JvmStatic
    fun pcDir(filesDir: File, pcUuid: String): File = File(File(filesDir, DIR), HostIds.requireUuid(pcUuid))

    /** The card of one game, whether or not it exists. @throws IllegalArgumentException for an invalid PC id */
    @JvmStatic
    fun file(filesDir: File, pcUuid: String, appId: Int): File = File(HostIds.appDir(File(filesDir, DIR), pcUuid, appId), CARD)

    /**
     * Draws and stores the card of [app] of the PC [pcUuid] and returns where its picture came from. An image that cannot be
     * decoded counts as missing, so the next source is tried.
     *
     * @throws IOException when the card cannot be written
     */
    @JvmStatic
    @Throws(IOException::class)
    fun render(context: Context, pcUuid: String, app: NvApp): TvRecentGames.ArtSource {
        val name = app.appName.orEmpty()
        val bundled = BundledArtwork.assetPath(App(app.appId, name, app.isHdrSupported, false, app), ArtKind.WIDE)
        val wide = artworkFile(context.filesDir, pcUuid, app.appId, ArtKind.WIDE).takeIf { it.isFile && it.length() > 0 }
        val poster = CacheHelper.openPath(false, context.cacheDir, "boxart", pcUuid, "${app.appId}.png").takeIf { it.isFile && it.length() > 0 }
        var source = TvRecentGames.artSource(bundled != null, wide != null, poster != null)
        val card = when (source) {
            TvRecentGames.ArtSource.BUNDLED_WIDE -> context.assets.open(bundled!!).use { BitmapFactory.decodeStream(it) }?.let(::widen)
            TvRecentGames.ArtSource.WIDE -> decode(wide!!, WIDTH, 1)?.let(::widen)
            else -> null
        } ?: run {
            val box = poster?.let { decode(it, 1, HEIGHT) }
            source = if (box != null) TvRecentGames.ArtSource.POSTER_CARD else TvRecentGames.ArtSource.TITLE_CARD
            titleCard(context, name, box).also { box?.recycle() }
        }
        try {
            write(card, file(context.filesDir, pcUuid, app.appId))
        } finally {
            card.recycle()
        }
        return source
    }

    /** [file] decoded at about the size it is drawn ([width] x [height] at least); null when it cannot be decoded. */
    private fun decode(file: File, width: Int, height: Int): Bitmap? {
        val bounds = imageBounds(file.path)
        if (bounds.width <= 0 || bounds.height <= 0) return null
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.width, bounds.height, width, height) }
        return BitmapFactory.decodeFile(file.path, options)
    }

    /**
     * [image] whole, as large as the card allows, centered on the same image cropped to fill the card, blurred and dimmed, so the
     * bands beside it carry its colors; [image] is recycled.
     */
    private fun widen(image: Bitmap): Bitmap {
        val card = createBitmap(WIDTH, HEIGHT)
        val canvas = Canvas(card)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        // Halving step by step averages the pixels; drawn back up with filtering, the tiny image is a soft blur
        var small = image
        while (small.width / 2 >= BLUR_WIDTH && small.height >= 2) {
            val half = small.scale(small.width / 2, small.height / 2)
            if (small !== image) small.recycle()
            small = half
        }
        val fill = max(WIDTH.toFloat() / small.width, HEIGHT.toFloat() / small.height)
        val w = (WIDTH / fill).toInt().coerceIn(1, small.width)
        val h = (HEIGHT / fill).toInt().coerceIn(1, small.height)
        val left = (small.width - w) / 2
        val top = (small.height - h) / 2
        canvas.drawBitmap(small, Rect(left, top, left + w, top + h), Rect(0, 0, WIDTH, HEIGHT), paint)
        if (small !== image) small.recycle()
        canvas.drawColor(BACKDROP_DIM)
        val fit = min(WIDTH.toFloat() / image.width, HEIGHT.toFloat() / image.height)
        val fw = image.width * fit
        val fh = image.height * fit
        canvas.drawBitmap(image, null, RectF((WIDTH - fw) / 2, (HEIGHT - fh) / 2, (WIDTH + fw) / 2, (HEIGHT + fh) / 2), paint)
        image.recycle()
        return card
    }

    /** The library's placeholder art ([com.limelight.shell.ui.PlaceholderArt]) with [title] and, at the right, [poster]. */
    private fun titleCard(context: Context, title: String, poster: Bitmap?): Bitmap {
        val card = createBitmap(WIDTH, HEIGHT)
        val canvas = Canvas(card)
        val hue = placeholderHue(title)
        val hue2 = (hue + 35f) % 360f
        val w = WIDTH.toFloat()
        val h = HEIGHT.toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        // CSS linear-gradient(165deg, …): the gradient line through the center reaches the corners
        val a = Math.toRadians(165.0)
        val dx = sin(a).toFloat()
        val dy = -cos(a).toFloat()
        val half = (abs(w * dx) + abs(h * dy)) / 2f
        paint.shader = LinearGradient(w / 2 - dx * half, h / 2 - dy * half, w / 2 + dx * half, h / 2 + dy * half,
            hsl(hue, 58f, 24f).toArgb(), hsl(hue2, 50f, 10f).toArgb(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        glow(canvas, paint, w * .18f, h * .92f, hsl(hue, 85f, 48f, .9f).toArgb(), hsl(hue, 85f, 48f, 0f).toArgb(), .58f)
        glow(canvas, paint, w * .74f, h * .22f, hsl(hue2, 90f, 66f, .95f).toArgb(), hsl(hue2, 90f, 66f, 0f).toArgb(), .42f)
        paint.shader = null

        var textRight = w - INSET
        if (poster != null) {
            // As tall as the card allows, at most POSTER_SHARE of its width (a landscape box art leaves room for the name)
            val scale = min(w * POSTER_SHARE / poster.width, (h - 2 * INSET) / poster.height)
            val pw = poster.width * scale
            val ph = poster.height * scale
            val box = RectF(w - INSET - pw, (h - ph) / 2, w - INSET, (h + ph) / 2)
            canvas.withClip(Path().apply { addRoundRect(box, 16f, 16f, Path.Direction.CW) }) {
                drawBitmap(poster, null, box, Paint(Paint.FILTER_BITMAP_FLAG))
            }
            textRight = box.left - INSET
        }

        val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = if (poster != null) 52f else 64f
            typeface = ResourcesCompat.getFont(context, R.font.unbounded)?.let { Typeface.create(it, 600, false) }
            setShadowLayer(20f, 0f, 4f, 0x73000000)
        }
        val width = max(1, (textRight - INSET).toInt())
        val layout = StaticLayout.Builder.obtain(title, 0, title.length, text, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(3)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
        canvas.withTranslation(INSET, h - INSET - min(layout.height.toFloat(), h - 2 * INSET)) { layout.draw(this) }
        return card
    }

    /** A CSS radial-gradient(circle at [x] [y], [inner], [outer] at [stop]) reaching the farthest corner. */
    private fun glow(canvas: Canvas, paint: Paint, x: Float, y: Float, inner: Int, outer: Int, stop: Float) {
        val w = canvas.width.toFloat()
        val h = canvas.height.toFloat()
        val r = max(max(hypot(x, y), hypot(w - x, y)), max(hypot(x, h - y), hypot(w - x, h - y)))
        paint.shader = RadialGradient(x, y, r, intArrayOf(inner, outer, outer), floatArrayOf(0f, stop, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
    }

    /** Writes [card] as a JPEG to [file] through a temporary file, so the launcher never reads half a card. */
    private fun write(card: Bitmap, file: File) {
        val dir = file.parentFile!!
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Cannot create $dir") // l10n-ignore
        val temp = File(dir, "$CARD.tmp")
        FileOutputStream(temp).use { out ->
            if (!card.compress(Bitmap.CompressFormat.JPEG, 88, out)) throw IOException("Cannot encode the card") // l10n-ignore
        }
        if (!temp.renameTo(file)) {
            temp.delete()
            throw IOException("Cannot store $file") // l10n-ignore
        }
    }
}
