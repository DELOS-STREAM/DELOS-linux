package com.limelight.shell.screens

import com.limelight.shell.platform.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.limelight.shell.platform.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.limelight.R
import com.limelight.shell.data.YouTubeEmbeds
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.Unbounded
import com.limelight.shell.ui.px
import com.limelight.shell.ui.tpx
import java.util.Locale
import org.json.JSONObject


/** Without any word from the player this long after it began to load, the video counts as failed. */
internal const val LOAD_TIMEOUT_MS = 15_000L

/** A YouTube video id as IGDB stores it; anything else is never put into the player's page. */
private val VIDEO_ID = Regex("[A-Za-z0-9_-]{6,20}")

/** [seconds] as `m:ss`, or `h:mm:ss` from an hour on. */
internal fun videoTime(seconds: Float): String {
    val total = seconds.toInt().coerceAtLeast(0)
    val h = total / 3600
    val m = total / 60 % 60
    val s = total % 60
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%d:%02d", m, s)
}

/**
 * The page of the in-app player: YouTube's IFrame player API in privacy-enhanced mode (youtube-nocookie.com), inline, without YouTube's
 * own controls (the viewer's dock drives it), related videos only from the same channel, no annotations. [origin] is the app's identity
 * (`https://<application id>`), the page's base URL and so the Referer YouTube requires of embedding apps. The page reports to
 * `DelosPlayer.post`: `ready` (with `glass`: whether it can blur behind an element), `status` every 500 ms and on every change (with
 * the loaded fraction and the volume), `error` with the player's code (-1: the API did not load). Null for an id that is no YouTube id.
 *
 * The dock's glass over the video lives in this page: `glass(on, rects, blur)` places one element per rectangle (`[x, y, w, h, corner]`
 * in device pixels) with a real backdrop blur of `blur` device pixels over the player and fades them in (420 ms) or out (240 ms) by their own opacity. A blur in
 * the app's views cannot sample the web view's video.
 */
internal fun youTubePlayerHtml(videoId: String, origin: String): String? {
    if (!VIDEO_ID.matches(videoId)) return null
    return """
        <!DOCTYPE html><html><head><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1">
        <style>html,body{margin:0;height:100%;background:#000;overflow:hidden}#p{position:absolute;inset:0;width:100%;height:100%}
        .g{position:absolute;pointer-events:none;opacity:0;background:rgba(10,16,32,.2);transition:opacity .24s cubic-bezier(.5,0,.75,0)}
        .g.on{opacity:1;transition:opacity .42s cubic-bezier(.16,1,.3,1)}</style></head>
        <body><div id="p"></div><script>
        var player,ready=false,panes=[];
        function post(o){DelosPlayer.post(JSON.stringify(o));}
        function status(){if(!ready||!player.getPlayerState)return;post({type:'status',state:player.getPlayerState(),time:player.getCurrentTime()||0,duration:player.getDuration()||0,muted:player.isMuted(),loaded:player.getVideoLoadedFraction()||0,volume:player.getVolume()});}
        function setPlaybackAllowed(allowed,wanted){if(!ready)return;if(allowed&&wanted)player.playVideo();else player.pauseVideo();}
        function glass(on,rects,blur){var d=window.devicePixelRatio||1,f='blur('+blur/d+'px) saturate(1.8) brightness(.86)';
          while(panes.length<rects.length){var e=document.createElement('div');e.className='g';document.body.appendChild(e);panes.push(e);}
          panes.forEach(function(e,i){var r=rects[i];if(r){e.style.left=r[0]/d+'px';e.style.top=r[1]/d+'px';e.style.width=r[2]/d+'px';e.style.height=r[3]/d+'px';e.style.borderRadius=r[4]/d+'px';e.style.backdropFilter=f;e.style.webkitBackdropFilter=f;}
            e.classList.toggle('on',on&&!!r);});}
        function onYouTubeIframeAPIReady(){
          player=new YT.Player('p',{host:'https://www.youtube-nocookie.com',videoId:'$videoId',
            playerVars:{playsinline:1,rel:0,controls:0,fs:0,disablekb:1,iv_load_policy:3,autoplay:0,enablejsapi:1,origin:'$origin'},
            events:{onReady:function(){ready=true;post({type:'ready',glass:CSS.supports('backdrop-filter','blur(1px)')||CSS.supports('-webkit-backdrop-filter','blur(1px)')});status();setInterval(status,500);},
                    onStateChange:function(){status();},
                    onError:function(e){post({type:'error',code:e.data});}}});
        }
        </script><script src="https://www.youtube.com/iframe_api" onerror="post({type:'error',code:-1})"></script></body></html>
    """.trimIndent()
}

/**
 * One video of the viewer, as the dock and the keys see it: what the player reports and the commands of the controls. [started]: its
 * first picture is on screen, so the thumbnail gives way. [error] is the player's error code (-1: it did not load); the viewer then
 * shows why instead of the player. [loaded] is the buffered fraction, [volume] 0–100. A Steam trailer plays natively
 * ([NativeVideoPlayer]), a YouTube video in YouTube's IFrame player ([YouTubeVideoPlayer]).
 */
@Stable
internal abstract class OverviewVideoPlayer {
    var started by mutableStateOf(false)
        protected set
    var playing by mutableStateOf(false)
        protected set
    var muted by mutableStateOf(false)
        protected set
    var time by mutableFloatStateOf(0f)
        protected set
    var duration by mutableFloatStateOf(0f)
        protected set
    var loaded by mutableFloatStateOf(0f)
        protected set
    var volume by mutableIntStateOf(100)
        protected set
    var error by mutableStateOf<Int?>(null)
        protected set
    var ended by mutableStateOf(false)
        protected set

    /** The app is in front ([value]) or not; leaving it pauses the video, and it stays paused on return. */
    abstract fun setActive(value: Boolean)

    /** The viewer moved on or closed: the player lets go of everything it holds; no command works after. */
    abstract fun release()

    abstract fun togglePlay()

    abstract fun pause()

    abstract fun seekBy(seconds: Int)

    /** Jumps to [fraction] of the video (a tap on the progress track). */
    abstract fun seekTo(fraction: Float)

    abstract fun toggleMute()

    /** Sets the volume (0–100); any volume above 0 turns the sound on. */
    abstract fun changeVolume(value: Int)
}

/**
 * A YouTube video in the in-app player (the fallback for a game without Steam trailers): the page's reports ([receive]) and the
 * commands, sent to it through the IFrame API. It plays in a window of its own ([OverviewPlayerWindow]); [started]: it has played, so
 * the web view shows instead of the thumbnail.
 */
@Stable
internal class YouTubeVideoPlayer(val videoId: String) : OverviewVideoPlayer() {
    /** The page can blur behind the dock's glass (CSS `backdrop-filter`); until it says so, and if it cannot, the dock is tinted darker over the video. */
    var glassSupported by mutableStateOf(false)
        private set

    /** The page has reported at least once. */
    var heard = false
        private set
    internal var web: PlayerWeb? = null
    private var active = false
    private var wantsPlayback = true
    private var released = false

    /** When the slider last set the volume: a report older than the change does not move the slider back. */
    private var volumeSetAt = 0L
    private var glassScript: String? = null

    /** Backgrounding revokes autoplay too, including an iframe whose onReady arrives later. */
    override fun setActive(value: Boolean) {
        active = value && !released
        if (!active) {
            wantsPlayback = false
            playing = false
        }
        applyPlayback()
    }

    private fun applyPlayback() {
        web?.evaluateJavascript("if(window.setPlaybackAllowed){setPlaybackAllowed($active,$wantsPlayback)}", null)
    }

    override fun release() {
        setActive(false)
        released = true
        web = null
    }

    override fun togglePlay() {
        if (!active || released || error != null) return
        wantsPlayback = !playing
        if (wantsPlayback && ended) run("player.seekTo(0,true)")
        playing = wantsPlayback
        applyPlayback()
    }

    override fun pause() {
        wantsPlayback = false
        playing = false
        applyPlayback()
    }

    override fun seekBy(seconds: Int) {
        time = (time + seconds).coerceIn(0f, if (duration > 0f) duration else Float.MAX_VALUE)
        run("player.seekTo(Math.max(0,player.getCurrentTime()+($seconds)),true)")
    }

    override fun seekTo(fraction: Float) {
        if (duration <= 0f) return
        time = fraction.coerceIn(0f, 1f) * duration
        run("player.seekTo($time,true)")
    }

    override fun toggleMute() {
        muted = !muted
        run(if (muted) "player.mute()" else "player.unMute()")
    }

    override fun changeVolume(value: Int) {
        val v = value.coerceIn(0, 100)
        volume = v
        volumeSetAt = SystemClock.uptimeMillis()
        if (v > 0 && muted) muted = false
        run("player.setVolume($v);" + if (v > 0) "player.unMute()" else "")
    }

    /**
     * The dock's glass in the page: [rects] (`x, y, w, h, corner` in the web view's pixels) shown when [on]. Sent again once the page is
     * ready, so a call made while it loads is not lost.
     */
    fun glass(on: Boolean, rects: List<FloatArray>, blur: Float) {
        val list = rects.joinToString(",", "[", "]") { r -> r.joinToString(",", "[", "]") { it.toInt().toString() } }
        val script = "if(window.glass){glass($on,$list,${blur.toInt()})}"
        if (script == glassScript) return
        glassScript = script
        web?.evaluateJavascript(script, null)
    }

    private fun run(js: String) {
        web?.evaluateJavascript("if(window.player&&player.getPlayerState){$js}", null)
    }

    /** The player failed with [code]: no more commands; an error that stays removes the video from the carousel. */
    fun fail(code: Int) {
        if (error != null || released) return
        pause()
        error = code
        YouTubeEmbeds.playerError(videoId, code)
    }

    /** A report of the page (main thread). */
    fun receive(message: String) {
        if (released || error != null) return
        val json = runCatching { JSONObject(message) }.getOrNull() ?: return
        heard = true
        when (json.optString("type")) {
            "ready" -> {
                glassSupported = json.optBoolean("glass", false)
                glassScript?.let { web?.evaluateJavascript(it, null) }
                applyPlayback()
            }
            "error" -> fail(json.optInt("code", -1))
            "status" -> {
                // -1 unstarted, 0 ended, 1 playing, 2 paused, 3 buffering, 5 cued
                val state = json.optInt("state", -1)
                playing = active && wantsPlayback && (state == 1 || state == 3)
                ended = state == 0
                if (state == 1 && active && wantsPlayback) started = true
                if ((state == 1 || state == 3) && (!active || !wantsPlayback)) applyPlayback()
                time = json.optDouble("time", 0.0).toFloat()
                duration = json.optDouble("duration", 0.0).toFloat()
                muted = json.optBoolean("muted", muted)
                loaded = json.optDouble("loaded", 0.0).toFloat().coerceIn(0f, 1f)
                if (SystemClock.uptimeMillis() - volumeSetAt > 1_500L) volume = json.optInt("volume", volume).coerceIn(0, 100)
            }
        }
    }
}

/**
 * Instead of a video the player cannot play: the thumbnail dimmed, why, and nothing to press (videos never leave the app). [steam]: a
 * Steam trailer, which Steam could not deliver; else the YouTube player's [code] tells whether the owner blocks it.
 */
@Composable
internal fun VideoError(code: Int, steam: Boolean, modifier: Modifier) {
    val text = TextStyle(color = Color.White, fontFamily = Figtree, fontSize = 22.tpx, textAlign = TextAlign.Center)
    Box(modifier.background(Color.Black.copy(alpha = .62f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(horizontal = 80.px),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.px),
        ) {
            Symbol(Symbols.WARNING, 56.tpx, Color.White)
            BasicText(
                stringResource(R.string.overview_video_unavailable),
                style = text.copy(fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = 30.tpx),
            )
            BasicText(
                stringResource(when {
                    steam -> R.string.overview_video_failed_steam
                    YouTubeEmbeds.blockedByOwner(code) -> R.string.overview_video_blocked
                    else -> R.string.overview_video_failed
                }),
                style = text.copy(color = Color.White.copy(alpha = .8f)),
            )
        }
    }
}
