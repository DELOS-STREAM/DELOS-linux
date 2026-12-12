package com.limelight.binding.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.Spatializer
import android.os.Build
import com.limelight.LimeLog
import com.limelight.nvstream.jni.MoonBridge

/**
 * The **Auto** surround setting of a PC stream (`list_audio_config` = `auto`): at stream start it asks the PC for as many channels
 * as the device can play. 7.1 when the output has at least eight channels (HDMI, USB, a receiver) or Android's spatializer can
 * render 7.1 (spatial audio on headphones or the built-in speakers), 5.1 for six, stereo otherwise.
 */
object SurroundAuto {
    /** The renderer's own attributes: what the spatializer is asked about. */
    @JvmStatic
    val attributes: AudioAttributes by lazy { AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build() }

    private const val MASK_71 = 0x18fc // AudioFormat.CHANNEL_OUT_7POINT1_SURROUND

    /** The stream's live sound; null while no PC stream plays. */
    @JvmStatic
    @Volatile
    var reading: AudioReading? = null

    /**
     * What Auto gives: [routeChannels] is the most the output accepts (0 when unknown), the flags the spatializer's answers. The
     * reading is spatial when the system spatializes the chosen layout.
     */
    @JvmStatic
    fun decide(routeChannels: Int, spatializes71: Boolean, spatializes51: Boolean): AudioReading = when {
        routeChannels >= 8 || spatializes71 -> AudioReading(8, spatializes71)
        routeChannels >= 6 || spatializes51 -> AudioReading(6, spatializes51)
        else -> AudioReading(2, false)
    }

    /** What Auto gives on the device's current output: used at stream start and by the setting's preview. */
    @JvmStatic
    fun current(context: Context): AudioReading {
        val am = context.getSystemService(AudioManager::class.java)
        val route = routeChannels(am)
        val sp71 = spatializes(am, MASK_71)
        val sp51 = spatializes(am, AudioFormat.CHANNEL_OUT_5POINT1)
        return decide(route, sp71, sp51).also {
            LimeLog.info("Auto surround: output channels $route, spatializes 7.1 $sp71 / 5.1 $sp51 -> $it")
        }
    }

    @JvmStatic
    fun configuration(context: Context): MoonBridge.AudioConfiguration {
        return when (current(context).channels) {
            8 -> MoonBridge.AUDIO_CONFIGURATION_71_SURROUND
            6 -> MoonBridge.AUDIO_CONFIGURATION_51_SURROUND
            else -> MoonBridge.AUDIO_CONFIGURATION_STEREO
        }
    }

    /** Whether the system spatializes this channel mask for DELOS's attributes now (false before Android 13). */
    @JvmStatic
    fun spatializes(am: AudioManager, channelMask: Int): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val s = am.spatializer
        if (s.immersiveAudioLevel == Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE || !s.isAvailable || !s.isEnabled) return false
        val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(48000).setChannelMask(channelMask).build()
        return s.canBeSpatialized(attributes, format)
    }

    /** The most channels the output that game sound goes to accepts; 0 when it does not say. */
    private fun routeChannels(am: AudioManager): Int {
        val devices = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            am.getAudioDevicesForAttributes(attributes).mapNotNull { a -> am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type == a.type && it.address == a.address } }
        } else {
            // Without the routing query: a connected multichannel output (HDMI, USB, digital line) is where Android sends the sound
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { it.type in MULTICHANNEL_TYPES }
        }
        return devices.maxOfOrNull { d -> d.channelCounts.maxOrNull() ?: 0 } ?: 0
    }

    private val MULTICHANNEL_TYPES = setOf(AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC, AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_LINE_DIGITAL)
}
