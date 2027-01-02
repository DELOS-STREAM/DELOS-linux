package com.limelight.binding.audio;

import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.audiofx.AudioEffect;
import android.os.Build;
import android.media.AudioDeviceCallback;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.limelight.LimeLog;
import com.limelight.nvstream.av.audio.AudioRenderer;
import com.limelight.nvstream.jni.MoonBridge;

import java.util.function.IntSupplier;

public class AndroidAudioRenderer implements AudioRenderer {

    private final Context context;
    private final boolean enableAudioFx;
    /** Audio the connection still holds ahead of this renderer, in ms (moonlight-common-c's queue, or a PlayStation jitter queue). */
    private final IntSupplier pendingAudioMs;

    /** Delos: the sound stays on the device, not on a DualSense plugged in by USB (whose audio interface Android routes to). */
    private final boolean soundOnDevice;

    private AudioTrack track;
    private final VolumeController volume;
    private volatile float lastGain = Float.NaN;
    /** Delos: silent behind a start's loader, rising with its opening ({@link LaunchSound}); on the samples, so for every output alike. */
    private final LaunchFade launchFade = new LaunchFade();

    private final boolean lowLatencyAudio;
    private long aaudio;
    private MoonBridge.AudioConfiguration aaudioConfiguration;
    private int aaudioRate, aaudioSamplesPerFrame;
    private AudioDeviceCallback deviceCallback;
    private volatile boolean forceAudioTrack;

    private static native long openAAudio(int rate);
    private static native boolean writeAAudio(long handle, short[] samples, float gain);
    private static native int takeLowestAAudio(long handle);
    private static native int burstAAudio(long handle);
    private static native void closeAAudio(long handle);

    /** Delos: how much sound waits; a stall's backlog goes again, and an output that runs dry gets a little more. */
    private AudioBacklog backlog;
    private int trackUnderruns;
    /** Delos: what the output takes at once. */
    private float aaudioBlockMs, trackBlockMs;
    /** Delos: the frames written to [track]; wraps as its playback head does. */
    private int trackWritten;

    public AndroidAudioRenderer(Context context, boolean enableAudioFx, IntSupplier pendingAudioMs,
                                boolean soundOnDevice, boolean lowLatencyAudio) {
        this.lowLatencyAudio = lowLatencyAudio;
        this.context = context;
        this.enableAudioFx = enableAudioFx;
        this.pendingAudioMs = pendingAudioMs;
        this.soundOnDevice = soundOnDevice;
        this.volume = VolumeController.get(context);
    }

    /**
     * Delos: while a DualSense is plugged in, the track plays on the device's own output ({@link DeviceOutput}). Runs again on every
     * routing change, so plugging the controller or headphones in or out mid-stream is followed.
     */
    private void keepSoundOffController(AudioTrack t) {
        AudioDeviceInfo wanted = DeviceOutput.INSTANCE.offDualSense(context);
        AudioDeviceInfo current = t.getPreferredDevice();
        if ((wanted == null ? current != null : current == null || current.getId() != wanted.getId())) {
            t.setPreferredDevice(wanted);
            lastGain = Float.NaN;
            LimeLog.info("Stream sound " + (wanted == null ? "follows the system routing" : "kept on " + wanted.getProductName() + " (DualSense plugged in)"));
        }
        // A track the system restored after a device change keeps its old route and ignores the preferred device (the controller
        // plugged in again mid-stream): the writing thread builds a new one
        AudioDeviceInfo routed = t.getRoutedDevice();
        if (wanted != null && routed != null && routed.getId() != wanted.getId()) rebuildWanted = true;
    }

    /** Delos: the playing track is on the wrong output; playDecodedAudio replaces it (on the thread that writes to it). */
    private volatile boolean rebuildWanted;
    private long lastRebuildMs;
    private int trackChannelConfig, trackSampleRate, trackBufferSize;
    private boolean trackLowLatency;

    /** Delos: the same track anew, on the device's own output, replacing [track]; at most once a second. */
    private void rebuildTrack() {
        rebuildWanted = false;
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastRebuildMs < 1000) return;
        lastRebuildMs = now;
        try {
            AudioTrack fresh = createAudioTrack(trackChannelConfig, trackSampleRate, trackBufferSize, trackLowLatency);
            AudioTrack old = track;
            fresh.setPreferredDevice(DeviceOutput.INSTANCE.offDualSense(context));
            fresh.addOnRoutingChangedListener((android.media.AudioRouting.OnRoutingChangedListener) router -> keepSoundOffController(fresh), null);
            fresh.play();
            track = fresh;
            trackUnderruns = 0;
            trackWritten = 0;
            lastGain = Float.NaN;
            old.pause();
            old.flush();
            old.release();
            LimeLog.info("Stream sound track rebuilt on " + (fresh.getPreferredDevice() == null ? "the system routing" : fresh.getPreferredDevice().getProductName()));
        } catch (Exception e) {
            LimeLog.warning("Stream sound track rebuild failed: " + e);
        }
    }


    private AudioTrack createAudioTrack(int channelConfig, int sampleRate, int bufferSize, boolean lowLatency) {
        AudioAttributes.Builder attributesBuilder = new AudioAttributes.Builder(SurroundAuto.getAttributes());
        AudioFormat format = new AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(channelConfig)
                .build();

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            // Use FLAG_LOW_LATENCY on L through N
            if (lowLatency) {
                attributesBuilder.setFlags(AudioAttributes.FLAG_LOW_LATENCY);
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AudioTrack.Builder trackBuilder = new AudioTrack.Builder()
                    .setAudioFormat(format)
                    .setAudioAttributes(attributesBuilder.build())
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(bufferSize);

            // Use PERFORMANCE_MODE_LOW_LATENCY on O and later
            if (lowLatency) {
                trackBuilder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY);
            }

            return trackBuilder.build();
        }
        else {
            return new AudioTrack(attributesBuilder.build(),
                    format,
                    bufferSize,
                    AudioTrack.MODE_STREAM,
                    AudioManager.AUDIO_SESSION_ID_GENERATE);
        }
    }

    @Override
    public int setup(MoonBridge.AudioConfiguration audioConfiguration, int sampleRate, int samplesPerFrame) {
        backlog = new AudioBacklog(sampleRate, audioConfiguration.channelCount);
        if (AudioBackendChoice.useAAudio(lowLatencyAudio, audioConfiguration.channelCount, enableAudioFx,
                Build.VERSION.SDK_INT, () -> startAAudio(sampleRate))) {
            aaudioConfiguration = audioConfiguration;
            aaudioRate = sampleRate;
            aaudioSamplesPerFrame = samplesPerFrame;
            publishReading(audioConfiguration.channelCount);
            return 0;
        }
        int result = setupAudioTrack(audioConfiguration, sampleRate, samplesPerFrame);
        if (result == 0) publishReading(audioConfiguration.channelCount);
        return result;
    }

    /** Delos: the sound's channels and whether the system spatializes it, for the statistics overlay; kept current while it plays. */
    private int readingChannels;
    private Object spatialListener;
    // AudioManager.getSpatializer() returns a new Spatializer each call; a listener is removed only from the one it was added to
    private Object spatializer;

    private void publishReading(int channels) {
        readingChannels = channels;
        updateReading();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && spatialListener == null) {
            android.media.Spatializer.OnSpatializerStateChangedListener listener = new android.media.Spatializer.OnSpatializerStateChangedListener() {
                @Override public void onSpatializerEnabledChanged(android.media.Spatializer s, boolean enabled) { updateReading(); }
                @Override public void onSpatializerAvailableChanged(android.media.Spatializer s, boolean available) { updateReading(); }
            };
            android.media.Spatializer s = context.getSystemService(AudioManager.class).getSpatializer();
            s.addOnSpatializerStateChangedListener(context.getMainExecutor(), listener);
            spatializer = s;
            spatialListener = listener;
        }
    }

    private void updateReading() {
        // AAudio and a low-latency stereo track never reach the spatializer (AOSP excludes fast stereo)
        boolean fastStereo = aaudio != 0 || (readingChannels == 2 && trackLowLatency);
        int mask = readingChannels == 8 ? 0x18fc : readingChannels == 6 ? AudioFormat.CHANNEL_OUT_5POINT1 : AudioFormat.CHANNEL_OUT_STEREO;
        boolean spatial = !fastStereo && SurroundAuto.spatializes(context.getSystemService(AudioManager.class), mask);
        SurroundAuto.setReading(new AudioReading(readingChannels, spatial));
    }

    private boolean startAAudio(int sampleRate) {
        // AudioTrack can reroute away from USB DualSense when that option is enabled.
        if (soundOnDevice && DeviceOutput.INSTANCE.offDualSense(context) != null) return false;
        System.loadLibrary("moonlight-core");
        aaudio = openAAudio(sampleRate);
        if (aaudio == 0) {
            LimeLog.info("AAudio setup unavailable; using AudioTrack");
            return false;
        }
        aaudioBlockMs = burstAAudio(aaudio) * 1000f / sampleRate;
        LimeLog.info("Stream audio: AAudio low latency, stereo " + sampleRate + " Hz");
        if (soundOnDevice) {
            deviceCallback = new AudioDeviceCallback() {
                @Override public void onAudioDevicesAdded(AudioDeviceInfo[] added) {
                    if (DeviceOutput.INSTANCE.offDualSense(context) != null) forceAudioTrack = true;
                }
            };
            context.getSystemService(AudioManager.class).registerAudioDeviceCallback(
                    deviceCallback, new Handler(Looper.getMainLooper()));
        }
        return true;
    }

    private void releaseAAudio() {
        if (deviceCallback != null) {
            context.getSystemService(AudioManager.class).unregisterAudioDeviceCallback(deviceCallback);
            deviceCallback = null;
        }
        closeAAudio(aaudio);
        aaudio = 0;
    }

    private int setupAudioTrack(MoonBridge.AudioConfiguration audioConfiguration, int sampleRate, int samplesPerFrame) {
        int channelConfig;
        int bytesPerFrame;

        switch (audioConfiguration.channelCount)
        {
            case 2:
                channelConfig = AudioFormat.CHANNEL_OUT_STEREO;
                break;
            case 4:
                channelConfig = AudioFormat.CHANNEL_OUT_QUAD;
                break;
            case 6:
                channelConfig = AudioFormat.CHANNEL_OUT_5POINT1;
                break;
            case 8:
                // AudioFormat.CHANNEL_OUT_7POINT1_SURROUND isn't available until Android 6.0,
                // yet the CHANNEL_OUT_SIDE_LEFT and CHANNEL_OUT_SIDE_RIGHT constants were added
                // in 5.0, so just hardcode the constant so we can work on Lollipop.
                channelConfig = 0x000018fc; // AudioFormat.CHANNEL_OUT_7POINT1_SURROUND
                break;
            default:
                LimeLog.severe("Decoder returned unhandled channel count");
                return -1;
        }

        LimeLog.info("Audio channel config: "+String.format("0x%X", channelConfig));

        bytesPerFrame = audioConfiguration.channelCount * samplesPerFrame * 2;

        // We're not supposed to request less than the minimum
        // buffer size for our buffer, but it appears that we can
        // do this on many devices and it lowers audio latency.
        // We'll try the small buffer size first and if it fails,
        // use the recommended larger buffer size.

        for (int i = 0; i < 4; i++) {
            boolean lowLatency;
            int bufferSize;

            // We will try:
            // 1) Small buffer, low latency mode
            // 2) Large buffer, low latency mode
            // 3) Small buffer, standard mode
            // 4) Large buffer, standard mode

            switch (i) {
                case 0:
                case 1:
                    lowLatency = true;
                    break;
                case 2:
                case 3:
                    lowLatency = false;
                    break;
                default:
                    // Unreachable
                    throw new IllegalStateException();
            }

            switch (i) {
                case 0:
                case 2:
                    bufferSize = bytesPerFrame * 2;
                    break;

                case 1:
                case 3:
                    // Try the larger buffer size
                    bufferSize = Math.max(AudioTrack.getMinBufferSize(sampleRate,
                            channelConfig,
                            AudioFormat.ENCODING_PCM_16BIT),
                            bytesPerFrame * 2);

                    // Round to next frame
                    bufferSize = (((bufferSize + (bytesPerFrame - 1)) / bytesPerFrame) * bytesPerFrame);
                    break;
                default:
                    // Unreachable
                    throw new IllegalStateException();
            }

            // Skip low latency options if hardware sample rate doesn't match the content
            if (AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC) != sampleRate && lowLatency) {
                continue;
            }

            // Skip low latency options when using audio effects, since low latency mode
            // precludes the use of the audio effect pipeline (as of Android 13).
            if (enableAudioFx && lowLatency) {
                continue;
            }

            try {
                track = createAudioTrack(channelConfig, sampleRate, bufferSize, lowLatency);
                if (soundOnDevice) {
                    final AudioTrack created = track;
                    keepSoundOffController(created);
                    created.addOnRoutingChangedListener((android.media.AudioRouting.OnRoutingChangedListener) router -> keepSoundOffController(created), null);
                }
                track.play();
                trackChannelConfig = channelConfig;
                trackSampleRate = sampleRate;
                trackBufferSize = bufferSize;
                trackLowLatency = lowLatency;
                trackWritten = 0;
                // The buffer holds at least two of the mixer's blocks, which are 20 ms long without low latency; a large one holds more
                trackBlockMs = Math.min(20f, track.getBufferSizeInFrames() * 500f / sampleRate);

                // Successfully created working AudioTrack. We're done here.
                // Public AudioTrack APIs expose the granted performance mode, not AudioFlinger's raw output flags.
                LimeLog.info("Stream audio: AudioTrack performance=" + track.getPerformanceMode()
                        + " requestedLowLatency=" + lowLatency + " bufferFrames=" + track.getBufferSizeInFrames());
                break;
            } catch (Exception e) {
                // Try to release the AudioTrack if we got far enough
                e.printStackTrace();
                try {
                    if (track != null) {
                        track.release();
                        track = null;
                    }
                } catch (Exception ignored) {}
            }
        }

        if (track == null) {
            // Couldn't create any audio track for playback
            return -2;
        }

        return 0;
    }

    /** Delos: the sound [track] still holds, in ms, the least since the last write; negative before it plays. */
    private float trackWaitingMs() {
        int head = track.getPlaybackHeadPosition();
        return head == 0 ? -1 : (trackWritten - head) * 1000f / trackSampleRate;
    }

    @Override
    public void playDecodedAudio(short[] audioData) {
        int pending = pendingAudioMs.getAsInt();
        long now = SystemClock.uptimeMillis();
        boolean room = backlog.takes(pending, now);
        if (aaudio != 0) {
            AudioBackendChoice.Step step = AudioBackendChoice.aaudioWrite(forceAudioTrack, room, () -> {
                int lowest = takeLowestAAudio(aaudio);
                float lowestMs = lowest * 1000f / aaudioRate;
                short[] played = backlog.play(audioData, lowestMs, lowestMs, aaudioBlockMs, lowest == 0, now);
                launchFade.apply(played, aaudioConfiguration.channelCount, aaudioRate, System.nanoTime());
                return writeAAudio(aaudio, played, volume.getGain());
            });
            if (step != AudioBackendChoice.Step.FALL_BACK) return;
            releaseAAudio();
            LimeLog.info("AAudio route changed or stopped; using AudioTrack");
            setupAudioTrack(aaudioConfiguration, aaudioRate, aaudioSamplesPerFrame);
            updateReading();
        }
        if (track == null) return;
        // Only queue a limited pending audio data in addition to what AudioTrack is buffering for us.
        if (room) {
            if (rebuildWanted) rebuildTrack();
            // The write below blocks, so a backlog waits in front of this renderer, and what the track holds tells how near it is to running dry
            int underruns = track.getUnderrunCount();
            float waiting = trackWaitingMs();
            short[] played = backlog.play(audioData, pending, waiting < 0 ? -1 : waiting + pending, trackBlockMs, underruns != trackUnderruns, now);
            trackUnderruns = underruns;
            launchFade.apply(played, track.getChannelCount(), trackSampleRate, System.nanoTime());
            float gain = volume.getGain();
            if (gain != lastGain) {
                track.setVolume(Math.min(1f, gain));
                lastGain = gain;
            }
            if (gain > 1f) {
                for (int i = 0; i < played.length; i++) {
                    played[i] = VolumeLevels.amplified(played[i], gain);
                }
            }
            // This will block until the write is completed. That can cause a backlog
            // of pending audio data, so we do the above check to be able to bound
            // latency in that situation.
            int written = track.write(played, 0, played.length);
            if (written > 0) trackWritten += written / track.getChannelCount();
        }
        else {
            LimeLog.info("Too much pending audio data: " + pending + " ms");
        }
    }

    @Override
    public void start() {
        if (enableAudioFx) {
            // Open an audio effect control session to allow equalizers to apply audio effects
            Intent i = new Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION);
            i.putExtra(AudioEffect.EXTRA_AUDIO_SESSION, track.getAudioSessionId());
            i.putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.getPackageName());
            i.putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_GAME);
            context.sendBroadcast(i);
        }
    }

    @Override
    public void stop() {
        if (enableAudioFx) {
            // Close our audio effect control session when we're stopping
            Intent i = new Intent(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION);
            i.putExtra(AudioEffect.EXTRA_AUDIO_SESSION, track.getAudioSessionId());
            i.putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.getPackageName());
            context.sendBroadcast(i);
        }
    }

    @Override
    public void cleanup() {
        SurroundAuto.setReading(null);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && spatialListener != null) {
            ((android.media.Spatializer) spatializer)
                    .removeOnSpatializerStateChangedListener((android.media.Spatializer.OnSpatializerStateChangedListener) spatialListener);
            spatialListener = null;
            spatializer = null;
        }
        if (aaudio != 0) releaseAAudio();
        if (track == null) return;
        // Immediately drop all pending data
        track.pause();
        track.flush();

        track.release();
    }
}
