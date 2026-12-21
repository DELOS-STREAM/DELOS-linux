package com.limelight.shell.ui

import android.annotation.SuppressLint
import com.limelight.shell.platform.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.os.CombinedVibration
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.View
import androidx.annotation.RequiresApi
import com.limelight.R
import com.limelight.binding.audio.DualSenseHaptics
import com.limelight.binding.audio.PcmPlayback
import com.limelight.binding.audio.VolumeController
import com.limelight.binding.input.razer.RazerHapticsOutput
import java.util.concurrent.Executors
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.collect

/** Whether the "Haptics" rows show: Android vibrates the device and connected controllers, so always (desktop: Feedback.kt). */
@androidx.compose.runtime.Composable
internal fun uiHapticsAvailable(): Boolean = true

/**
 * UI sounds (res/raw/ui_<cue>.wav and its takes ui_<cue>_v2..v4.wav, synthesized by tools/sounds/make_ui_sounds.py), the
 * intro's sound track and haptics. Created by the activity, released in onDestroy. While a DualSense is plugged in by USB,
 * the sounds stay on the device ([com.limelight.binding.audio.DeviceOutput]), not on the controller's speaker.
 */
class Feedback(private val context: Context) {
    private val appContext = context.applicationContext
    var soundsEnabled = true
        set(value) { field = value; updateHold() }
    var hapticsEnabled: Boolean
        get() = haptics.enabled
        set(value) { haptics.enabled = value; updateKishi() }

    /** The view used for haptic feedback; set by the activity once the content view exists. */
    var view: View? = null

    // USAGE_GAME plays on the media stream, so the volume keys and a muted media volume apply. The earlier
    // USAGE_ASSISTANCE_SONIFICATION used the system stream, which ignores the media volume.
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private val volume = VolumeController.get(appContext)
    private val audioWorkers = Executors.newFixedThreadPool(6)
    // Restarting a cue's track is three calls into the audio service: on the main thread they held up the frame of every focus
    // move (measured on the Odin in the stream menu: a 30 ms frame per move). One thread, so the cues keep their order.
    private val cuePlayer = Executors.newSingleThreadExecutor()

    /** The output DELOS's own sounds go to (null: the system's routing), followed as devices come and go. */
    @Volatile private var output: AudioDeviceInfo? = volume.preferredDevice()
    private val main = Handler(Looper.getMainLooper())
    private val rerouteLater = Runnable { reroute() }
    // A track re-pointed after a device change kept playing on the controller (restored by the system on the old route), so the
    // tracks are built anew instead, once the audio policy has settled
    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) { scheduleReroute(); closePadHaptics() }
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) { scheduleReroute(); closePadHaptics() }
    }
    init { audioManager?.registerAudioDeviceCallback(devices, main) }

    private fun scheduleReroute() {
        main.removeCallbacks(rerouteLater)
        main.postDelayed(rerouteLater, REROUTE_DELAY_MS)
    }

    fun reroute() {
        val next = volume.preferredDevice()
        if (next?.id == output?.id) return
        output = next
        runCatching { cuePlayer.execute { releaseTracks(); if (tracksKept) prewarm() } }
        releaseHold()
        updateHold()
        intro?.route(output)
    }

    private var intro: PcmPlayback? = null
    private val introClip by lazy { decode(R.raw.intro_fx) }

    /**
     * The intro's sound track (owner's res/raw/intro_fx.wav, 13.2 s). The intro is timed to it, so the sound is its clock
     * ([introPositionMs]): start-up stalls and the audio output's latency cannot pull the two apart. Not with the UI sounds
     * off. It plays to its end, also into the screen after the intro; leaving the app stops it. Returns whether it plays.
     */
    fun playIntro(): Boolean {
        stopIntro()
        if (!soundsEnabled) return false
        val clip = introClip ?: return false
        intro = PcmPlayback(clip.pcm, clip.format, attributes, volume, audioWorkers).apply {
            route(output)
            play()
        }
        return intro != null
    }

    /**
     * Where the intro's sound is now, in milliseconds of what has reached the speaker (0 until it is heard), or null once it
     * has ended or when it does not play. Between the player's timestamps it runs on the system clock, so it moves smoothly.
     */
    fun introPositionMs(): Float? {
        return intro?.positionMs()
    }

    fun stopIntro() {
        intro?.release()
        intro = null
    }

    /** One UI sound decoded once: float PCM and its format. */
    private class Clip(val pcm: FloatArray, val format: AudioFormat)

    /**
     * Every take of each cue (ui_<cue>.wav, then ui_<cue>_v2.wav …), padded with silence to the longest, so one static track
     * holds any of them. A random one plays each time, so a repeated action does not sound mechanical (owner, 2026-11-27).
     */
    private val clips: Map<Cue, List<Clip>> = Cue.entries.mapNotNull { cue ->
        val base = "ui_" + cue.name.lowercase()
        val takes = (1..MAX_TAKES).mapNotNull { n ->
            val res = appContext.resources.getIdentifier(if (n == 1) base else "${base}_v$n", "raw", appContext.packageName)
            if (res == 0) null else decode(res)
        }
        val longest = takes.maxOfOrNull { it.pcm.size } ?: return@mapNotNull null
        cue to takes.map { if (it.pcm.size == longest) it else Clip(it.pcm.copyOf(longest), it.format) }
    }.toMap()

    /**
     * A cue's static track (restarted from its start on every play; a streaming track per cue dropped the short sounds on the
     * Odin), 16-bit, with the volume controller's gain: attenuation as the track volume, amplification in the PCM written for
     * the take that plays. Low latency: on the game usage Android put the cues on its deep-buffer output (about 150 ms of mixed
     * audio ahead of the speaker), where a restart could not take back what was already mixed: the old start and the new one
     * played on top of each other, and only the first cue after a pause sounded as the file does (owner, 2026-11-27).
     */
    private inner class CueTrack(private val takes: List<Clip>) {
        private val pcm16 = ShortArray(takes[0].pcm.size)
        val bytes = pcm16.size * 2
        private val frames = pcm16.size / takes[0].format.channelCount
        val track: android.media.AudioTrack = android.media.AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(takes[0].format.sampleRate).setChannelMask(takes[0].format.channelMask).build())
            .setTransferMode(android.media.AudioTrack.MODE_STATIC)
            .setPerformanceMode(android.media.AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .setBufferSizeInBytes(bytes)
            .build()
            .also { it.preferredDevice = output }
        private var loaded = 1f
        private var loadedTake = 0

        // A static track has no state to stop or play from until its data is written (stop() threw, and no cue played at all)
        init {
            val src = takes[0].pcm
            for (i in src.indices) pcm16[i] = (src[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            if (track.write(pcm16, 0, pcm16.size) < 0) { track.release(); error("static data refused") }
        }
        private var last = 0

        fun play(gain: Float) {
            runCatching {
                track.stop()
                // A random take, never the one just played (owner, 2026-11-27: random beats a fixed cycle of four)
                val take = if (takes.size < 2) 0 else (last + 1 + kotlin.random.Random.nextInt(takes.size - 1)) % takes.size
                last = take
                val wanted = maxOf(1f, gain)
                if (wanted != loaded || take != loadedTake) {
                    val src = takes[take].pcm
                    for (i in src.indices) pcm16[i] = ((src[i] * wanted).coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                    track.write(pcm16, 0, pcm16.size)
                    loaded = wanted
                    loadedTake = take
                }
                track.setVolume(minOf(1f, gain))
                track.reloadStaticData()
                track.play()
            }
        }

        /** How long the take that plays still sounds (0 when it has ended or none plays). */
        fun remainingMs(): Long = runCatching {
            cueRemainingMs(track.playState == android.media.AudioTrack.PLAYSTATE_PLAYING, frames, track.playbackHeadPosition, track.sampleRate)
        }.getOrDefault(0L)

        fun release() = track.release()
    }

    /**
     * The cues' tracks, made when a cue first plays and the least recently played released past [TRACK_BUDGET_BYTES]: the static
     * buffers live in the app's shared audio memory, and with all twenty made at once the stream window ran out of it (Android
     * refused the last tracks, status -12: the context menu's close cue never played in the stream menu, owner 2026-11-27).
     * Touched only on [cuePlayer].
     */
    private val tracks = LinkedHashMap<Cue, CueTrack>(16, 0.75f, true)
    private var trackBytes = 0

    private fun trackFor(cue: Cue): CueTrack? {
        tracks[cue]?.let { return it }
        val takes = clips[cue] ?: return null
        while (tracks.isNotEmpty() && trackBytes + takes[0].pcm.size * 2 > TRACK_BUDGET_BYTES) releaseOldest()
        var made = runCatching { CueTrack(takes) }.getOrNull()
        // Refused anyway (the stream's own audio shares that memory): room is made until it fits
        while (made == null && tracks.isNotEmpty()) {
            releaseOldest()
            made = runCatching { CueTrack(takes) }.getOrNull()
        }
        if (made == null) {
            android.util.Log.w("Feedback", "no audio track for $cue")
            return null
        }
        tracks[cue] = made
        trackBytes += made.bytes
        return made
    }

    private fun releaseOldest() {
        val (cue, track) = tracks.entries.first()
        track.release()
        trackBytes -= track.bytes
        tracks.remove(cue)
    }

    private fun releaseTracks() {
        tracks.values.forEach { it.release() }
        tracks.clear()
        trackBytes = 0
    }

    /** The cues of every screen are ready before their first use. */
    private fun prewarm() = PREWARM.forEach { trackFor(it) }

    /** Whether the cues' tracks are kept ready; see [keepTracks]. */
    @Volatile private var tracksKept = true

    /**
     * Whether the cues' tracks are kept ready (the default) or released while the window is in the background (#299). Every cue
     * track asks for low latency, and Android gives each such track one of the few fast-mixer places of the output (eight, one of
     * them the normal mixer's) from its creation until its release, played or not. The shell's idle tracks held them while a
     * stream played, so the stream's own sound missed the low-latency path: on a Lenovo Legion tablet it went through the
     * device's processing for ordinary tracks and became much quieter over a minute, while the cues stayed loud. A cue still
     * sounding (the stream's start, as the stream covers the shell) is let finish; the tracks are made again on return. Sounds
     * asked for in the background are not played.
     */
    fun keepTracks(on: Boolean) {
        tracksKept = on
        runCatching { cuePlayer.execute { if (on) prewarm() else releaseWhenQuiet() } }
    }

    private fun releaseWhenQuiet() {
        val ringing = tracks.values.maxOfOrNull { it.remainingMs() } ?: 0L
        if (ringing > 0) Thread.sleep(ringing)
        if (!tracksKept) releaseTracks()
    }

    private val routeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    init {
        runCatching { cuePlayer.execute { prewarm() } }
        routeScope.launch { volume.state.map { it.preferredId }.distinctUntilChanged().collect { reroute() } }
    }

    /** A 16- or 24-bit PCM WAV in res/raw as float PCM. */
    private fun decode(res: Int): Clip? = runCatching {
        val bytes = appContext.resources.openRawResource(res).use { it.readBytes() }
        val b = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        var channels = 2; var rate = 48_000; var bits = 16
        var data: FloatArray? = null
        b.position(12)
        while (b.remaining() >= 8 && data == null) {
            val id = String(bytes, b.position(), 4, Charsets.US_ASCII); b.position(b.position() + 4)
            val size = b.int
            val start = b.position()
            when (id) {
                "fmt " -> { b.short; channels = b.short.toInt(); rate = b.int; b.int; b.short; bits = b.short.toInt() }
                "data" -> {
                    val step = bits / 8
                    data = FloatArray(size / step) { i ->
                        val o = start + i * step
                        if (step == 3) ((bytes[o].toInt() and 0xFF) or ((bytes[o + 1].toInt() and 0xFF) shl 8) or (bytes[o + 2].toInt() shl 16)) / 8388608f
                        else b.getShort(o) / 32768f
                    }
                }
            }
            b.position(start + size + (size and 1))
        }
        val pcm = data ?: return@runCatching null
        Clip(pcm, AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(rate)
            .setChannelMask(if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO).build())
    }.getOrNull()

    private val vibrator: Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else context.getSystemService(Vibrator::class.java)

    /**
     * Proper haptic actuators (LRAs) report their resonant frequency and play the system's short,
     * crisp effects well. Plain rumble motors (e.g. the AYN Odin) report none: the system ticks are
     * too short to be felt on them, so they get longer, stronger pulses instead. The frequency can only
     * be read on Android 14+; older versions always get the pulses, which also work on LRAs.
     */
    private val rumbleMotorOnly: Boolean =
        vibrator?.hasVibrator() == true &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || vibrator.resonantFrequency.isNaN())

    private var focusSilenced = true

    /** The next focus change is not announced: the initial focus of a screen is silent, like in the prototype. */
    fun silenceNextFocus() {
        focusSilenced = true
    }

    private var focusQuietUntil = 0L

    /**
     * Every focus change for the next [ms] is not announced: a screen's first focus settling (a layout that tries its variants
     * moves the focus several times before it rests; owner, 2026-12-16: the tutorial buzzed ten times on opening).
     */
    fun silenceFocusFor(ms: Long) {
        focusQuietUntil = android.os.SystemClock.uptimeMillis() + ms
    }

    /** Called whenever an element gains focus. */
    fun focusMoved() {
        if (android.os.SystemClock.uptimeMillis() < focusQuietUntil) { focusSilenced = false; return }
        if (focusSilenced) focusSilenced = false else play(Cue.MOVE)
    }

    /** When each cue last played (uptime ms), to drop a second request that arrives on top of the first. */
    private val lastPlayed = LongArray(Cue.entries.size)

    /**
     * Plays [cue]. The same cue asked for again within [REPEAT_GUARD_MS] is dropped: one focus change can report twice (a focus
     * passing through a container on its way), and restarting the cue's track a few milliseconds into it left the stopped start
     * and the new one overlapping, a quieter, hollow double of the sound (owner, 2026-11-27).
     */
    fun play(cue: Cue) {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastPlayed[cue.ordinal] < REPEAT_GUARD_MS) {
            android.util.Log.d("Feedback", "dropped a repeat of $cue after ${now - lastPlayed[cue.ordinal]} ms")
            return
        }
        lastPlayed[cue.ordinal] = now
        if (soundsEnabled && tracksKept) {
            val gain = volume.gain
            runCatching { cuePlayer.execute { trackFor(cue)?.play(gain) } } // refused after release()
        }
        haptics.play(cue)
    }

    /**
     * The device's output closes 2 s after the last sound (Android's standby) and the Odin's speaker then played the first cue
     * after a pause louder than the next ones (owner, 2026-11-25). While the shell is in the foreground a silent looping track
     * keeps the output open, so every cue sounds the same. Not with the UI sounds off.
     */
    fun holdOutput(on: Boolean) {
        holdWanted = on
        updateHold()
    }

    private var holdWanted = false
    private var hold: android.media.AudioTrack? = null

    private fun updateHold() {
        if (!(holdWanted && soundsEnabled)) { releaseHold(); return }
        if (hold != null) return
        hold = runCatching {
            val frames = 4_800
            android.media.AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(48_000)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setTransferMode(android.media.AudioTrack.MODE_STATIC)
                // The same output as the cues (low latency), so it is that output the silence keeps open
                .setPerformanceMode(android.media.AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .setBufferSizeInBytes(frames * 4)
                .build()
                .apply {
                    preferredDevice = output
                    write(ShortArray(frames * 2), 0, frames * 2)
                    setLoopPoints(0, frames, -1)
                    play()
                }
        }.getOrNull()
    }

    private fun releaseHold() {
        hold?.release()
        hold = null
    }

    fun release() {
        stopIntro()
        main.removeCallbacks(rerouteLater)
        audioManager?.unregisterAudioDeviceCallback(devices)
        inputManager?.unregisterInputDeviceListener(pads)
        watchKishi(false)
        closePadHaptics()
        runCatching { cuePlayer.execute { releaseTracks() } }
        releaseHold()
        audioWorkers.shutdown()
        cuePlayer.shutdown()
        routeScope.cancel()
    }

    /** [haptic] as the system's touch feedback, where the device cannot compose primitives ([primitivesFor]). */
    private fun feedbackFor(haptic: CueHaptic): Int {
        val r = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        return when (haptic) {
            CueHaptic.TICK -> HapticFeedbackConstants.CLOCK_TICK
            CueHaptic.CLICK -> if (r) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
            CueHaptic.SOFT -> if (r) HapticFeedbackConstants.GESTURE_END else HapticFeedbackConstants.KEYBOARD_RELEASE
            CueHaptic.DOUBLE -> if (r) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
            CueHaptic.SWIPE -> if (r) HapticFeedbackConstants.GESTURE_START else HapticFeedbackConstants.CLOCK_TICK
        }
    }

    /**
     * [haptic] on a proper haptic actuator: the system's composed primitives when the vibrator plays every one the feel
     * needs ([primitivesFor]), else its touch feedback.
     */
    // The primitives are Composition.PRIMITIVE_* constants carried in CuePrimitive, which lint cannot follow
    @SuppressLint("WrongConstant")
    private fun actuator(haptic: CueHaptic) {
        val v = vibrator
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && v != null) {
            val primitives = primitivesFor(haptic)
            if (v.arePrimitivesSupported(*primitives.map { it.primitive }.toIntArray()).all { it }) {
                val composition = VibrationEffect.startComposition()
                primitives.forEach { composition.addPrimitive(it.primitive, it.scale, it.delayMs) }
                vibrate(v, composition.compose())
                return
            }
        }
        view?.performHapticFeedback(feedbackFor(haptic))
    }

    /** The rumble motor fallback ([CueHaptics.buzzFor]) on the device's vibrator. */
    private fun pulse(haptic: CueHaptic) {
        val v = vibrator ?: return
        vibrate(v, CueHaptics.buzzFor(haptic).effect(v.hasAmplitudeControl()))
    }

    /** Touch usage: follows the system's touch feedback intensity, like the regular haptics. */
    private fun vibrate(v: Vibrator, effect: VibrationEffect) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build())
        }
    }

    private val haptics = CueHaptics(
        device = { haptic -> if (rumbleMotorOnly) pulse(haptic) else actuator(haptic) },
        controllers = ::controllerRumblers,
    )

    /**
     * The connected game controllers with a vibrator (Android 12+, where an input device exposes its vibrators), found once and
     * found again when a device comes, goes or changes. Built-in controls (a handheld's own pad) are left out: the device's
     * vibration already covers them. A USB controller run by DELOS's own driver is not an input device and is not reached
     * (see [CueHaptics]).
     */
    @Volatile private var padRumblers: List<Rumbler>? = null
    private val inputManager = appContext.getSystemService(InputManager::class.java)
    private val pads = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) { padRumblers = null }
        override fun onInputDeviceRemoved(deviceId: Int) { padRumblers = null }
        override fun onInputDeviceChanged(deviceId: Int) { padRumblers = null }
    }
    init { inputManager?.registerInputDeviceListener(pads, main) }

    private fun controllerRumblers(): List<Rumbler> {
        val pads = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) emptyList()
            else padRumblers ?: findControllerRumblers().also { padRumblers = it }
        return pads + listOfNotNull(dualSenseVoiceCoils(), kishiPulses())
    }

    /**
     * A DualSense on USB is no input device with a vibrator (DELOS's driver or the kernel's HID driver owns it), but its USB
     * audio interface carries the voice coils (channels 3-4, [DualSenseHaptics]): a cue plays there as its tones
     * ([voiceCoilTones]), the crisp taps its actuators are made for. The output is opened on the first cue and closed when audio devices change.
     */
    private var padHaptics: DualSenseHaptics? = null
    private var padHapticsTried = false

    private fun dualSenseVoiceCoils(): Rumbler? {
        if (DualSenseHaptics.device(appContext) == null) return null
        return Rumbler { haptic ->
            synchronized(this) {
                if (!padHapticsTried) { padHapticsTried = true; padHaptics = DualSenseHaptics.open(appContext) }
                padHaptics?.playSynthesized(voiceCoilBurst(haptic))
            }
        }
    }

    private fun closePadHaptics() = synchronized(this) {
        padHaptics?.close()
        padHaptics = null
        padHapticsTried = false
    }

    /**
     * A wired Razer Kishi V3 Pro (XL) lists no vibrator: its motors sit behind its own haptics interface
     * ([RazerHapticsOutput]), which the cues hold while [watchKishi] is on and the haptics are on, so each pulse of a cue
     * plays there as its Kishi clicks ([CueHaptics.kishiClicks]). Held only then: the interface stays free for other apps while DELOS is in the background.
     */
    private var kishi: RazerHapticsOutput.Hold? = null
    private var kishiWanted = false

    /** Whether the cues may hold a Kishi's haptics: on while the screen that plays them is in front. */
    fun watchKishi(on: Boolean) {
        kishiWanted = on
        updateKishi()
    }

    private fun updateKishi() {
        if (kishiWanted && haptics.enabled) {
            if (kishi == null) kishi = RazerHapticsOutput.acquire(context)
        } else {
            kishi?.close()
            kishi = null
        }
    }

    private fun kishiPulses(): Rumbler? {
        val hold = kishi
        if (hold == null || !hold.ready) return null
        return Rumbler { haptic -> hold.click(CueHaptics.kishiClicks(haptic, hold.playsWaveform)) }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun findControllerRumblers(): List<Rumbler> = InputDevice.getDeviceIds().toList().mapNotNull { id ->
        val device = InputDevice.getDevice(id) ?: return@mapNotNull null
        val pad = device.supportsSource(InputDevice.SOURCE_GAMEPAD) || device.supportsSource(InputDevice.SOURCE_JOYSTICK)
        if (!pad || device.isVirtual || !device.isExternal) return@mapNotNull null
        val manager = device.vibratorManager
        val ids = manager.vibratorIds
        if (ids.isEmpty()) return@mapNotNull null
        val amplitudeControl = ids.all { manager.getVibrator(it).hasAmplitudeControl() }
        Rumbler { haptic -> runCatching { manager.vibrate(CombinedVibration.createParallel(CueHaptics.buzzFor(haptic).effect(amplitudeControl))) } }
    }

    /** The buzz as a one-time waveform; without amplitude control "on" is the vibrator's default strength. */
    private fun Buzz.effect(amplitudeControl: Boolean): VibrationEffect = VibrationEffect.createWaveform(
        timings,
        if (amplitudeControl) amplitudes else IntArray(amplitudes.size) { if (amplitudes[it] == 0) 0 else VibrationEffect.DEFAULT_AMPLITUDE },
        -1,
    )

    private companion object {
        /** How long after a device comes or goes the sounds are rerouted: the audio policy switches its routes first. */
        const val REROUTE_DELAY_MS = 400L
        /** A repeat of the same cue closer than this is one event reported twice (one frame); a held D-pad repeats slower. */
        const val REPEAT_GUARD_MS = 35L
        /** Static buffer memory the cue tracks may hold together (16-bit; all twenty cues need about 1.7 MB). */
        const val TRACK_BUDGET_BYTES = 512 * 1024
        /** Made at once: the cues of moving around and of the popups. */
        val PREWARM = listOf(Cue.MOVE, Cue.SELECT, Cue.BACK, Cue.MENU_OPEN, Cue.MENU_CLOSE, Cue.STEP)
        /** Takes per cue the generator writes (ui_<cue>.wav … ui_<cue>_v4.wav); fewer files are fine. */
        const val MAX_TAKES = 4
    }
}

/**
 * How long a cue's static track still sounds: [frames] in the take, [head] the frames already played at [sampleRate]. A stopped
 * track, or one whose head has reached the end, sounds no more.
 */
internal fun cueRemainingMs(playing: Boolean, frames: Int, head: Int, sampleRate: Int): Long =
    if (!playing || head >= frames || sampleRate <= 0) 0L else (frames - head) * 1000L / sampleRate

/** One primitive of a composed feel: [delayMs] after the one before. */
internal class CuePrimitive(val primitive: Int, val scale: Float, val delayMs: Int = 0)

/**
 * A feel as the system's composed primitives (Android 11+, a proper haptic actuator), each different from the others: a
 * tick a single tick; a click a click followed by a low tick (a two-stage thunk); a soft click a gentle quick rise landing
 * on a low tick; a double two clicks [CueHaptics.DOUBLE_GAP_MS] apart (a click lasts about 20 ms); a swipe a full quick rise
 * and a quick fall.
 */
internal fun primitivesFor(haptic: CueHaptic): List<CuePrimitive> = when (haptic) {
    CueHaptic.TICK -> listOf(CuePrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1f))
    CueHaptic.CLICK -> listOf(CuePrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1f),
        CuePrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 1f, 10))
    CueHaptic.SOFT -> listOf(CuePrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.35f),
        CuePrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.8f))
    CueHaptic.DOUBLE -> listOf(CuePrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1f),
        CuePrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1f, CueHaptics.DOUBLE_GAP_MS - 20))
    CueHaptic.SWIPE -> listOf(CuePrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 1f),
        CuePrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_FALL, 0.5f))
}
