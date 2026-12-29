package com.limelight.binding.video;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

import org.jcodec.codecs.h264.H264Utils;
import org.jcodec.codecs.h264.io.model.SeqParameterSet;
import org.jcodec.codecs.h264.io.model.VUIParameters;

import com.limelight.BuildConfig;
import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.diag.DiagLog;
import com.limelight.diag.StreamEvents;
import com.limelight.nvstream.av.video.VideoDecoderRenderer;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.preferences.PearlNet;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.preferences.UpscalerMode;
import com.limelight.utils.TrafficStatsHelper;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Activity;
import android.content.Context;
import android.media.MediaCodec;
import android.os.Bundle;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaCodec.BufferInfo;
import android.media.MediaCodec.CodecException;
import android.net.TrafficStats;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.os.SystemClock;
import android.util.Range;
import android.view.Choreographer;
import android.view.Surface;

import androidx.annotation.NonNull;
import androidx.annotation.RequiresApi;

public class MediaCodecDecoderRenderer extends VideoDecoderRenderer implements Choreographer.FrameCallback {
    // Latency profile: favor minimal end-to-end delay over absolute smoothness.
    // Set true to enable a 'latest-only' fast path in the render loop.
    private boolean preferLowerDelays = false;


    // Decode latency tracking: enqueue time (ns) per PTS (us), oldest first. Primitive arrays keep
    // the per-frame path free of boxing.
    private static final int ENQUEUE_TRACK_CAP = 256;
    private final long[] enqueuePtsUs = new long[ENQUEUE_TRACK_CAP];
    private final long[] enqueueNsOfPts = new long[ENQUEUE_TRACK_CAP];
    private int enqueueCount; // guarded by enqueuePtsUs

    // Output dequeue timeout in microseconds (DelosStreamActivity sets 500 with LFR, 2000 otherwise)
    private volatile int preferLowerDelaysTimeoutUs = 2000;
    public void setPreferLowerDelaysTimeoutUs(int us) { this.preferLowerDelaysTimeoutUs = Math.max(0, us); }


    // Helper: release with low-latency policy (immediate only when very near to now)
    private void releaseWithPolicy(int bufferIndex, long frameTimeNanos) {
        try {
            long now = System.nanoTime();
            boolean immediate = preferLowerDelays && (frameTimeNanos <= now + 300_000L);
            if (immediate) {
                videoDecoder.releaseOutputBuffer(bufferIndex, true);
            } else {
                videoDecoder.releaseOutputBuffer(bufferIndex, frameTimeNanos);
            }
        } catch (Throwable t) {
            try {
                // Fallback to immediate if timestamped release fails for any reason
                videoDecoder.releaseOutputBuffer(bufferIndex, true);
            } catch (Throwable ignored) { /* nothing else we can do for this frame */ }
        }
    }
    private int getOutputDequeueTimeoutUs(){ return preferLowerDelays ? Math.max(250, preferLowerDelaysTimeoutUs) : preferLowerDelaysTimeoutUs; }

    // Remember when the frame with this PTS went into the codec
    private void recordEnqueueTime(long presentationTimeUs, long enqueueNs) {
        synchronized (enqueuePtsUs) {
            if (enqueueCount == ENQUEUE_TRACK_CAP) {
                // Nothing came out for this many frames; forget the oldest
                System.arraycopy(enqueuePtsUs, 1, enqueuePtsUs, 0, ENQUEUE_TRACK_CAP - 1);
                System.arraycopy(enqueueNsOfPts, 1, enqueueNsOfPts, 0, ENQUEUE_TRACK_CAP - 1);
                enqueueCount--;
            }
            enqueuePtsUs[enqueueCount] = presentationTimeUs;
            enqueueNsOfPts[enqueueCount] = enqueueNs;
            enqueueCount++;
        }
    }

    // Update stats using real decode time: enqueue->dequeue, instead of uptime - PTS. dequeueNs is when
    // the frame left the codec; the caller stamps it before any pacer wait, so the figure is the
    // decoder's time, not decode plus pacing.
    private void updateDecodeLatencyStats(long presentationTimeUs, long dequeueNs) {
        synchronized (enqueuePtsUs) {
            // Submission times rise strictly with the PTS, so the table stays sorted
            int idx = Arrays.binarySearch(enqueuePtsUs, 0, enqueueCount, presentationTimeUs);
            if (idx >= 0) {
                long enqNs = enqueueNsOfPts[idx];
                // Also forget older entries: those frames were dropped and will never be presented
                int remaining = enqueueCount - (idx + 1);
                System.arraycopy(enqueuePtsUs, idx + 1, enqueuePtsUs, 0, remaining);
                System.arraycopy(enqueueNsOfPts, idx + 1, enqueueNsOfPts, 0, remaining);
                enqueueCount = remaining;
                long decMs = (dequeueNs - enqNs) / 1_000_000L;
                LatencyStages stages = latency;
                if (stages != null && decMs >= 0 && decMs < 1000) stages.record(LatencyStages.DECODE, dequeueNs - enqNs);
                if (decMs >= 0 && decMs < 1000) {
                    activeWindowVideoStats.decoderTimeMs += decMs;
                    if (!USE_FRAME_RENDER_TIME) {
                        activeWindowVideoStats.totalTimeMs += decMs;
                    }
                }
            }
        }
    }

    public void setPreferLowerDelays(boolean v) { this.preferLowerDelays = v; }


    private static final boolean USE_FRAME_RENDER_TIME = false;
    private static final boolean FRAME_RENDER_TIME_ONLY = USE_FRAME_RENDER_TIME && false;

    private MediaCodecInfo avcDecoder;
    private MediaCodecInfo hevcDecoder;
    private MediaCodecInfo av1Decoder;

    private final ArrayList<byte[]> vpsBuffers = new ArrayList<>();
    private final ArrayList<byte[]> spsBuffers = new ArrayList<>();
    private final ArrayList<byte[]> ppsBuffers = new ArrayList<>();
    private boolean submittedCsd;
    private volatile byte[] currentHdrMetadata;

    private int nextInputBufferIndex = -1;
    private ByteBuffer nextInputBuffer;

    private Context context;
    private Activity activity;
    // The stream's surface owner; null when the decoder runs without one
    private final StreamSurfaceHost surfaceHost;
    private volatile MediaCodec videoDecoder;
    private Thread rendererThread;
    // Delos: the callback adapter is adapted from Starwire/Artemide (GPL-3.0).
    private final AsyncCodecAdapter asyncCodec = new AsyncCodecAdapter();
    private boolean useAsyncCodec;
    private volatile CodecException pendingAsyncError;
    private final AsyncCodecAdapter.OutputRelease asyncRelease = (codec, index) -> codec.releaseOutputBuffer(index, false);
    private final AsyncCodecAdapter.Callbacks asyncCallbacks = new AsyncCodecAdapter.Callbacks() {
        @Override public void onOutputFormatChanged(MediaCodec codec, MediaFormat format) { outputFormat = format; }
        @Override public void onCodecError(MediaCodec codec, CodecException error) { pendingAsyncError = error; }
    };
    private int dequeueInput(int timeoutUs) {
        return useAsyncCodec ? asyncCodec.dequeueInputIndex(timeoutUs) : videoDecoder.dequeueInputBuffer(timeoutUs);
    }
    private int dequeueOutput(BufferInfo info, int timeoutUs) {
        CodecException error = pendingAsyncError;
        if (error != null) { pendingAsyncError = null; throw error; }
        return useAsyncCodec ? asyncCodec.dequeueOutputIndex(videoDecoder, info, timeoutUs, asyncRelease)
                : videoDecoder.dequeueOutputBuffer(info, timeoutUs);
    }
    private void detachAsyncCodec() {
        if (useAsyncCodec) asyncCodec.detach(videoDecoder, asyncRelease);
        pendingAsyncError = null;
    }
    private final NanoPacer nanoPacer = new NanoPacer();
    private final NanoPacer.LatestOutput nanoLatest = new NanoPacer.LatestOutput();
    private final NanoPacer.OutputCallbacks nanoCallbacks = new NanoPacer.OutputCallbacks() {
        @Override public int nextOutputIndex(BufferInfo info, int timeoutUs) { return dequeueOutput(info, timeoutUs); }
        @Override public void releaseOutputBuffer(int index, boolean render) { videoDecoder.releaseOutputBuffer(index, render); }
    };
    // Phase lock (#115): the Choreographer thread publishes refresh deadlines into phaseLock (its monitor is the short
    // state lock), the renderer thread holds the newest decoded frame and releases it outside that lock.
    private final PhaseLockDriver phaseLock = new PhaseLockDriver();
    private final PhaseLockDriver.Snapshot phaseSnapshot = new PhaseLockDriver.Snapshot();
    // Renderer thread only; codec recovery forgets the buffer while that thread is quiesced
    private int phaseHeldIndex = -1;
    private long phaseHeldPtsUs, phaseHeldDequeueNs;
    private PhaseLockFrameCallback phaseFrameCallback;
    private Object phaseVsyncCallback;
    // Fast V-Sync/Phase lock comparison figures (DelosPacing); null unless debug build or performance overlay
    private volatile PacingStats pacingStats;
    private final long[] phaseCounters = new long[PhaseLockDriver.C_COUNT];
    private final long[] phaseCountersLogged = new long[PhaseLockDriver.C_COUNT];
    // Render-time release (#173): Balanced, Smoothest video and Balanced with FPS limit release each decoded frame as it leaves
    // the codec, aimed at its refresh by the render timestamp; the Choreographer thread only publishes the refresh grid. The
    // presentation before #173 (Balanced's Choreographer queue, Smoothest's unbounded queue) stays for the A/B of debug builds.
    private final RefreshRelease refreshRelease = new RefreshRelease();
    private final RefreshRelease.Decision refreshDecision = new RefreshRelease.Decision();
    private final boolean legacyPacing;
    private RefreshFrameCallback refreshFrameCallback;
    // Legacy Balanced: when each queued buffer (by its index) left the codec and its PTS, for the A/B figures
    private static final int QUEUED_META = 64;
    private final long[] queuedPtsUs = new long[QUEUED_META];
    private final long[] queuedDequeueNs = new long[QUEUED_META];
    // The A/B measurement (StreamAb, debug builds): null while not armed
    private volatile AbFrames abFrames;
    private final StreamReceiveWindow statsReceive = new StreamReceiveWindow();
    private volatile AbRecorder abRecorder;
    private volatile String abSource = "gamestream";

    private boolean needsSpsBitstreamFixup, isExynos4;
    // Debug builds: the received bitstream for the DELOS Tide bench (StreamCapture), null unless armed
    private volatile StreamCapture streamCapture;
    private boolean adaptivePlayback, directSubmit, fusedIdrFrame;
    private boolean constrainedHighProfile;
    private boolean refFrameInvalidationAvc, refFrameInvalidationHevc, refFrameInvalidationAv1;
    private byte optimalSlicesPerFrame;
    private boolean refFrameInvalidationActive;
    private int initialWidth, initialHeight;
    // The output stage stands for a picture size the stream no longer has (changeSize); guarded by codecRecoveryMonitor
    private boolean outputOutdated;
    private boolean invertResolution;
    private int videoFormat;
    private volatile Surface renderTarget;
    private volatile DelosOutput output;
    // The complete times of the frames released to the output stage, for its client time (#191)
    private final ReleasedFrames releasedFrames = new ReleasedFrames();
    // DELOS Pearl's bit-rate input (#116): measured from the decode units' sizes, made per stream in setup()
    private volatile PearlQuality pearlQuality;
    // Per-frame stage times for measuring where the render path spends its time; null while not wanted
    private volatile LatencyStages latency;
    private volatile boolean outputFailed;
    private volatile boolean upscalerRequested;
    // Delos: live output switches (OutputStageSwitch) run on their own thread, off the UI and the codec's threads; made on first use
    private java.util.concurrent.ExecutorService outputSwitchExecutor;
    // The live output switch (OutputStageSwitch) and the stage it replaced until the new output shows a picture
    private final OutputStageSwitch<Surface, DelosOutput> outputSwitch = new OutputStageSwitch<>(new OutputSwitchHost());
    private volatile boolean outputHdrActive;
    // Delos: the Vulkan renderer of a PyroWave stream; MediaCodec stays unused while it exists. It presents on the window, or
    // into the DELOS output stage (output) while DELOS Pearl, Sharpen only or DELOS Tide run, and moves live (OutputStageSwitch)
    // Written by setup() and cleanup(), read by the stream menu, the stats thread and the HDR callback
    private volatile PyroWaveRenderer pyroWave;
    private Thread pyroWaveStatsThread;
    // Delos: when the drawn frames came, for the 1% low in the statistics (PyroWave keeps its own natively)
    private final FrameTimes frameTimes = new FrameTimes();
    private volatile boolean stopping;
    private volatile boolean firstFramePresented;
    private volatile DirectLaunchArrival directLaunchArrival;
    private volatile boolean decoderStarted;
    private volatile boolean launchArrivalRequested, launchArrivalReducedMotion;
    private volatile float launchArrivalProgress = -1f;
    // A missing backend is never marked prepared
    private final LaunchArrivalBackend launchBackend = new LaunchArrivalBackend();
    private boolean launchSurfaceChangeInProgress;
    private boolean codecRecoveryInProgress;
    private boolean firstCodecFrameRendered;
    private Boolean frameRenderedListenerEnabled;
    private Boolean pendingUpscalingAfterArrival;
    private CrashListener crashListener;
    private boolean reportedCrash;
    private int consecutiveCrashCount;
    private String glRenderer;
    private boolean foreground = true;
    private PerfOverlayListener perfListener;
    /** The stream's round trip for the stats ({@code (rttMs << 32) | varianceMs}, -1 unknown); set from the connection before it starts. */
    private volatile java.util.function.LongSupplier rttInfo = MoonBridge::getEstimatedRttInfo;

    private static final int CR_MAX_TRIES = 10;
    private static final int CR_RECOVERY_TYPE_NONE = 0;
    private static final int CR_RECOVERY_TYPE_FLUSH = 1;
    private static final int CR_RECOVERY_TYPE_RESTART = 2;
    private static final int CR_RECOVERY_TYPE_RESET = 3;
    private AtomicInteger codecRecoveryType = new AtomicInteger(CR_RECOVERY_TYPE_NONE);
    private final Object codecRecoveryMonitor = new Object();

    // Streaming threads that retain codec buffers must have a quiescence flag and call recovery
    // regularly. The temporary surface worker retains no buffers: its entire setOutputSurface
    // operation is serialized with reset/release by codecRecoveryMonitor instead.
    private static final int CR_FLAG_INPUT_THREAD = 0x1;
    private static final int CR_FLAG_RENDER_THREAD = 0x2;
    private static final int CR_FLAG_CHOREOGRAPHER = 0x4;
    private static final int CR_FLAG_ALL = CR_FLAG_INPUT_THREAD | CR_FLAG_RENDER_THREAD | CR_FLAG_CHOREOGRAPHER;
    private int codecRecoveryThreadQuiescedFlags = 0;
    private int codecRecoveryAttempts = 0;
    // Delos: why the pending codec recovery was asked for. Only for the log: a restart Delos asks for itself (new
    // HDR metadata from the host, an upscaler switch) must not read like a decoder failure.
    private volatile String codecRecoveryReason = "unknown";
    // Delos: SystemClock.uptimeMillis() of the host's last HDR mode message, 0 before the first
    private volatile long lastHdrModeChangeMs;
    // The size asked of an XBOX (askedSize), null for every other host
    private volatile int[] askedSize;
    // How often the decoder was started: a launch opens only on pictures of the decoder that stays (LaunchFlow)
    private volatile int decoderStarts;

    private MediaFormat inputFormat;
    private MediaFormat outputFormat;
    private MediaFormat configuredFormat;

    private boolean needsBaselineSpsHack;
    private SeqParameterSet savedSps;

    private RendererException initialException;
    private long initialExceptionTimestamp;
    private static final int EXCEPTION_REPORT_DELAY_MS = 3000;

    private VideoStats activeWindowVideoStats;
    private VideoStats lastWindowVideoStats;
    private VideoStats globalVideoStats;

    private volatile long lastTimestampUs;
    private long baseTimestampUs;
    // The frames' times are System.nanoTime's already (setFrameTimesAreNanoTime): nothing to normalize
    private boolean frameTimesAreNanoTime;
    // A console's stream (followArrivalRate): the rate its frames really arrive at, null on a PC's
    private boolean followsArrivalRate;
    private ArrivalRate arrivalRate;
    private int lastFrameNumber;
    private int refreshRate;
    private PreferenceConfiguration prefs;

    private long lastNetDataNum;
    private LinkedBlockingQueue<Integer> outputBufferQueue = new LinkedBlockingQueue<>();
    private static final int OUTPUT_BUFFER_QUEUE_LIMIT = 2;
    private long lastRenderedFrameTimeNanos;
    private HandlerThread choreographerHandlerThread;
    private Handler choreographerHandler;

    private int numSpsIn;
    private int numPpsIn;
    private int numVpsIn;
    private int numFramesIn;
    private int numFramesOut;

    private int targetFps = 0;

    private static final int ERROR_DECODER_REFUSED = -5;
    private volatile boolean decoderRefused;

    static MediaCodecInfo findAvcDecoder() {
        MediaCodecInfo decoder = MediaCodecHelper.findProbableSafeDecoder("video/avc", MediaCodecInfo.CodecProfileLevel.AVCProfileHigh);
        if (decoder == null) {
            decoder = MediaCodecHelper.findFirstDecoder("video/avc");
        }
        return decoder;
    }

    private boolean decoderCanMeetPerformancePoint(MediaCodecInfo.VideoCapabilities caps, PreferenceConfiguration prefs) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaCodecInfo.VideoCapabilities.PerformancePoint targetPerfPoint = new MediaCodecInfo.VideoCapabilities.PerformancePoint(initialWidth, initialHeight, Math.round(prefs.fps));
            List<MediaCodecInfo.VideoCapabilities.PerformancePoint> perfPoints = caps.getSupportedPerformancePoints();
            if (perfPoints != null) {
                for (MediaCodecInfo.VideoCapabilities.PerformancePoint perfPoint : perfPoints) {
                    // If we find a performance point that covers our target, we're good to go
                    if (perfPoint.covers(targetPerfPoint)) {
                        return true;
                    }
                }

                // We had performance point data but none met the specified streaming settings
                return false;
            }

            // Fall-through to try the Android M API if there's no performance point data
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                // We'll ask the decoder what it can do for us at this resolution and see if our
                // requested frame rate falls below or inside the range of achievable frame rates.
                Range<Double> fpsRange = caps.getAchievableFrameRatesFor(initialWidth, initialHeight);
                if (fpsRange != null) {
                    return prefs.fps <= fpsRange.getUpper();
                }

                // Fall-through to try the Android L API if there's no performance point data
            } catch (IllegalArgumentException e) {
                // Video size not supported at any frame rate
                return false;
            }
        }

        // As a last resort, we will use areSizeAndRateSupported() which is explicitly NOT a
        // performance metric, but it can work at least for the purpose of determining if
        // the codec is going to die when given a stream with the specified settings.
        return caps.areSizeAndRateSupported(initialWidth, initialHeight, prefs.fps);
    }

    private boolean decoderCanMeetPerformancePointWithHevcAndNotAvc(MediaCodecInfo hevcDecoderInfo, MediaCodecInfo avcDecoderInfo, PreferenceConfiguration prefs) {
        MediaCodecInfo.VideoCapabilities avcCaps = avcDecoderInfo.getCapabilitiesForType("video/avc").getVideoCapabilities();
        MediaCodecInfo.VideoCapabilities hevcCaps = hevcDecoderInfo.getCapabilitiesForType("video/hevc").getVideoCapabilities();

        return !decoderCanMeetPerformancePoint(avcCaps, prefs) && decoderCanMeetPerformancePoint(hevcCaps, prefs);
    }

    private boolean decoderCanMeetPerformancePointWithAv1AndNotHevc(MediaCodecInfo av1DecoderInfo, MediaCodecInfo hevcDecoderInfo, PreferenceConfiguration prefs) {
        MediaCodecInfo.VideoCapabilities av1Caps = av1DecoderInfo.getCapabilitiesForType("video/av01").getVideoCapabilities();
        MediaCodecInfo.VideoCapabilities hevcCaps = hevcDecoderInfo.getCapabilitiesForType("video/hevc").getVideoCapabilities();

        return !decoderCanMeetPerformancePoint(hevcCaps, prefs) && decoderCanMeetPerformancePoint(av1Caps, prefs);
    }

    private boolean decoderCanMeetPerformancePointWithAv1AndNotAvc(MediaCodecInfo av1DecoderInfo, MediaCodecInfo avcDecoderInfo, PreferenceConfiguration prefs) {
        MediaCodecInfo.VideoCapabilities avcCaps = avcDecoderInfo.getCapabilitiesForType("video/avc").getVideoCapabilities();
        MediaCodecInfo.VideoCapabilities av1Caps = av1DecoderInfo.getCapabilitiesForType("video/av01").getVideoCapabilities();

        return !decoderCanMeetPerformancePoint(avcCaps, prefs) && decoderCanMeetPerformancePoint(av1Caps, prefs);
    }

    private MediaCodecInfo findHevcDecoder(PreferenceConfiguration prefs, boolean meteredNetwork, boolean requestedHdr) {
        // Don't return anything if H.264 is forced
        if (prefs.videoFormat == PreferenceConfiguration.FormatOption.FORCE_H264) {
            return null;
        }

        // We don't try the first HEVC decoder. We'd rather fall back to hardware accelerated AVC instead
        //
        // We need HEVC Main profile, so we could pass that constant to findProbableSafeDecoder, however
        // some decoders (at least Qualcomm's Snapdragon 805) don't properly report support
        // for even required levels of HEVC.
        MediaCodecInfo hevcDecoderInfo = MediaCodecHelper.findProbableSafeDecoder("video/hevc", -1);
        if (hevcDecoderInfo != null) {
            if (!MediaCodecHelper.decoderIsWhitelistedForHevc(hevcDecoderInfo)) {
                LimeLog.info("Found HEVC decoder, but it's not whitelisted - "+hevcDecoderInfo.getName());

                // Force HEVC enabled if the user asked for it
                if (prefs.videoFormat == PreferenceConfiguration.FormatOption.FORCE_HEVC) {
                    LimeLog.info("Forcing HEVC enabled despite non-whitelisted decoder");
                }
                // HDR implies HEVC forced on, since HEVCMain10HDR10 is required for HDR.
                else if (requestedHdr) {
                    LimeLog.info("Forcing HEVC enabled for HDR streaming");
                }
                // > 4K streaming also requires HEVC, so force it on there too.
                else if (initialWidth > 4096 || initialHeight > 4096) {
                    LimeLog.info("Forcing HEVC enabled for over 4K streaming");
                }
                // Use HEVC if the H.264 decoder is unable to meet the performance point
                else if (avcDecoder != null && decoderCanMeetPerformancePointWithHevcAndNotAvc(hevcDecoderInfo, avcDecoder, prefs)) {
                    LimeLog.info("Using non-whitelisted HEVC decoder to meet performance point");
                }
                else {
                    return null;
                }
            }
        }

        return hevcDecoderInfo;
    }

    private MediaCodecInfo findAv1Decoder(PreferenceConfiguration prefs) {
        // For now, don't use AV1 unless explicitly requested
        if (prefs.videoFormat != PreferenceConfiguration.FormatOption.FORCE_AV1) {
            return null;
        }

        MediaCodecInfo decoderInfo = MediaCodecHelper.findProbableSafeDecoder("video/av01", -1);
        if (decoderInfo != null) {
            if (!MediaCodecHelper.isDecoderWhitelistedForAv1(decoderInfo)) {
                LimeLog.info("Found AV1 decoder, but it's not whitelisted - "+decoderInfo.getName());

                // Force HEVC enabled if the user asked for it
                if (prefs.videoFormat == PreferenceConfiguration.FormatOption.FORCE_AV1) {
                    LimeLog.info("Forcing AV1 enabled despite non-whitelisted decoder");
                }
                // Use AV1 if the HEVC decoder is unable to meet the performance point
                else if (hevcDecoder != null && decoderCanMeetPerformancePointWithAv1AndNotHevc(decoderInfo, hevcDecoder, prefs)) {
                    LimeLog.info("Using non-whitelisted AV1 decoder to meet performance point");
                }
                // Use AV1 if the H.264 decoder is unable to meet the performance point and we have no HEVC decoder
                else if (hevcDecoder == null && decoderCanMeetPerformancePointWithAv1AndNotAvc(decoderInfo, avcDecoder, prefs)) {
                    LimeLog.info("Using non-whitelisted AV1 decoder to meet performance point");
                }
                else {
                    return null;
                }
            }
        }

        return decoderInfo;
    }

    /** Where the stats take the round trip from: the stream's connection (a PlayStation stream has no moonlight-common-c session). */
    public void setRttInfoSupplier(java.util.function.LongSupplier rttInfo) {
        this.rttInfo = rttInfo;
    }

    /** The A/B's run line names the source: a PlayStation stream or a PC (GameStream) stream. */
    public void setAbSource(String source) {
        this.abSource = source;
    }

    public void setRenderTarget(Surface renderTarget) {
        // A Surface callback must never wait behind codec recovery or an EGL barrier.
        Surface previous = this.renderTarget;
        this.renderTarget = renderTarget;
        if (previous != null && previous != renderTarget) {
            cancelLaunchArrival("Stream surface changed during arrival");
        }
    }

    public MediaCodecDecoderRenderer(Activity activity, StreamSurfaceHost surfaceHost, PreferenceConfiguration prefs,
                                     CrashListener crashListener, int consecutiveCrashCount,
                                     boolean meteredData, boolean requestedHdr, boolean invertResolution,
                                     String glRenderer, PerfOverlayListener perfListener) {
        //dumpDecoders();

        this.context = activity;
        this.activity = activity;
        this.surfaceHost = surfaceHost;
        this.prefs = prefs;
        upscalerRequested = prefs.upscalerEnabled;
        outputHdrActive = prefs.enableHdr;
        this.crashListener = crashListener;
        this.consecutiveCrashCount = consecutiveCrashCount;
        this.glRenderer = glRenderer;
        this.perfListener = perfListener;
        this.invertResolution = invertResolution;
        this.legacyPacing = StreamAb.getLegacyPacing();

        this.activeWindowVideoStats = new VideoStats();
        this.lastWindowVideoStats = new VideoStats();
        this.globalVideoStats = new VideoStats();

        chooseDecoders(meteredData, requestedHdr);
    }

    /** The decoders this stream offers the host, for the codec and HDR its configuration asks for now; again when a start steps down. */
    public void chooseDecoders(boolean meteredData, boolean requestedHdr) {
        avcDecoder = findAvcDecoder();
        if (avcDecoder != null) {
            LimeLog.info("Selected AVC decoder: "+avcDecoder.getName());
        }
        else {
            LimeLog.warning("No AVC decoder found");
        }

        hevcDecoder = findHevcDecoder(prefs, meteredData, requestedHdr);
        if (hevcDecoder != null) {
            LimeLog.info("Selected HEVC decoder: "+hevcDecoder.getName());
        }
        else {
            LimeLog.info("No HEVC decoder found");
        }

        av1Decoder = findAv1Decoder(prefs);
        if (av1Decoder != null) {
            LimeLog.info("Selected AV1 decoder: "+av1Decoder.getName());
        }
        else {
            LimeLog.info("No AV1 decoder found");
        }

        // Set attributes that are queried in getCapabilities(). This must be done here
        // because getCapabilities() may be called before setup() in current versions of the common
        // library. The limitation of this is that we don't know whether we're using HEVC or AVC.
        int avcOptimalSlicesPerFrame = 0;
        int hevcOptimalSlicesPerFrame = 0;
        if (avcDecoder != null) {
            directSubmit = MediaCodecHelper.decoderCanDirectSubmit(avcDecoder.getName());
            refFrameInvalidationAvc = MediaCodecHelper.decoderSupportsRefFrameInvalidationAvc(avcDecoder.getName(), initialHeight);
            avcOptimalSlicesPerFrame = MediaCodecHelper.getDecoderOptimalSlicesPerFrame(avcDecoder.getName());

            if (directSubmit) {
                LimeLog.info("Decoder "+avcDecoder.getName()+" will use direct submit");
            }
            if (refFrameInvalidationAvc) {
                LimeLog.info("Decoder "+avcDecoder.getName()+" will use reference frame invalidation for AVC");
            }
            LimeLog.info("Decoder "+avcDecoder.getName()+" wants "+avcOptimalSlicesPerFrame+" slices per frame");
        }

        if (hevcDecoder != null) {
            refFrameInvalidationHevc = MediaCodecHelper.decoderSupportsRefFrameInvalidationHevc(hevcDecoder);
            hevcOptimalSlicesPerFrame = MediaCodecHelper.getDecoderOptimalSlicesPerFrame(hevcDecoder.getName());

            if (refFrameInvalidationHevc) {
                LimeLog.info("Decoder "+hevcDecoder.getName()+" will use reference frame invalidation for HEVC");
            }

            LimeLog.info("Decoder "+hevcDecoder.getName()+" wants "+hevcOptimalSlicesPerFrame+" slices per frame");
        }

        if (av1Decoder != null) {
            refFrameInvalidationAv1 = MediaCodecHelper.decoderSupportsRefFrameInvalidationAv1(av1Decoder);

            if (refFrameInvalidationAv1) {
                LimeLog.info("Decoder "+av1Decoder.getName()+" will use reference frame invalidation for AV1");
            }
        }

        // Use the larger of the two slices per frame preferences
        optimalSlicesPerFrame = (byte)Math.max(avcOptimalSlicesPerFrame, hevcOptimalSlicesPerFrame);
        LimeLog.info("Requesting "+optimalSlicesPerFrame+" slices per frame");

        if (consecutiveCrashCount % 2 == 1) {
            refFrameInvalidationAvc = refFrameInvalidationHevc = false;
            LimeLog.warning("Disabling RFI due to previous crash");
        }
    }

    public boolean isHevcSupported() {
        return hevcDecoder != null;
    }

    public boolean isAvcSupported() {
        return avcDecoder != null;
    }

    public boolean isHevcMain10Hdr10Supported() {
        if (hevcDecoder == null) {
            return false;
        }

        for (MediaCodecInfo.CodecProfileLevel profileLevel : hevcDecoder.getCapabilitiesForType("video/hevc").profileLevels) {
            if (profileLevel.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10) {
                LimeLog.info("HEVC decoder "+hevcDecoder.getName()+" supports HEVC Main10 HDR10");
                return true;
            }
        }

        return false;
    }

    public boolean isAv1Supported() {
        return av1Decoder != null;
    }

    public boolean isAv1Main10Supported() {
        if (av1Decoder == null) {
            return false;
        }

        for (MediaCodecInfo.CodecProfileLevel profileLevel : av1Decoder.getCapabilitiesForType("video/av01").profileLevels) {
            if (profileLevel.profile == MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10) {
                LimeLog.info("AV1 decoder "+av1Decoder.getName()+" supports AV1 Main 10 HDR10");
                return true;
            }
        }

        return false;
    }

    public int getPreferredColorSpace() {
        // Default to Rec 709 which is probably better supported on modern devices.
        //
        // We are sticking to Rec 601 on older devices unless the device has an HEVC decoder
        // to avoid possible regressions (and they are < 5% of installed devices). If we have
        // an HEVC decoder, we will use Rec 709 (even for H.264) since we can't choose a
        // colorspace by codec (and it's probably safe to say a SoC with HEVC decoding is
        // plenty modern enough to handle H.264 VUI colorspace info).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O || hevcDecoder != null || av1Decoder != null) {
            return MoonBridge.COLORSPACE_REC_709;
        }
        else {
            return MoonBridge.COLORSPACE_REC_601;
        }
    }

    public int getPreferredColorRange() {
        if (prefs.fullRange) {
            return MoonBridge.COLOR_RANGE_FULL;
        }
        else {
            return MoonBridge.COLOR_RANGE_LIMITED;
        }
    }

    public void notifyVideoForeground() {
        foreground = true;
    }

    public void notifyVideoBackground() {
        foreground = false;
    }

    public int getActiveVideoFormat() {
        return this.videoFormat;
    }

    /** A decoded buffer alone is insufficient: the launch aperture waits for presentation. */
    public boolean hasPresentedFrame() {
        if (stopping) return false;
        DelosOutput current = output;
        if (current != null) return current.hasPresentedFrame();
        PyroWaveRenderer pw = pyroWave;
        return pw != null ? pw.hasPresentedFrame() : firstFramePresented;
    }

    /** What the launch's loader waits for before it opens. Any thread, a few times in each frame of a start; nothing is locked. */
    public LaunchVideo getLaunchVideo() {
        LaunchSource source = askedSize != null ? LaunchSource.XBOX : followsArrivalRate ? LaunchSource.CONSOLE : LaunchSource.PC;
        int[] asked = askedSize;
        return new LaunchVideo(hasPresentedFrame(), getDecodedAndShown()[1], source, initialWidth, initialHeight,
                asked != null ? asked[0] : 0, asked != null ? asked[1] : 0, decoderStarts,
                codecRecoveryType.get() != CR_RECOVERY_TYPE_NONE,
                pyroWave == null && (videoFormat & MoonBridge.VIDEO_FORMAT_MASK_10BIT) != 0 && hdrModeUnsettled());
    }

    /** The host's HDR mode did not come yet, or only just: setHdrMode asks for the restart a moment after it notes the time. */
    private boolean hdrModeUnsettled() {
        long at = lastHdrModeChangeMs;
        return at == 0L || SystemClock.uptimeMillis() - at < 50L;
    }

    public int getStreamWidth() { return initialWidth; }
    public int getStreamHeight() { return initialHeight; }

    /** Warm only: neither network setup nor the direct codec waits for shader preparation. */
    public void prepareLaunchArrival(boolean reducedMotion) {
        synchronized (codecRecoveryMonitor) {
            if (stopping || launchArrivalRequested) return;
            launchArrivalRequested = true;
            launchArrivalReducedMotion = reducedMotion;
            if (reducedMotion) launchBackend.complete();
            prepareLaunchArrivalBackend();
        }
    }

    // Called under codecRecoveryMonitor, once the selected backend exists.
    private void prepareLaunchArrivalBackend() {
        if (!launchArrivalRequested || launchArrivalReducedMotion || stopping) return;
        // One that closed before the opening, as with a decoder that starts again, comes back with the decoder
        launchBackend.retry(decoderStarts, launchArrivalProgress > 0f);
        PyroWaveRenderer pw = pyroWave;
        DelosOutput current = output;
        // The output stage runs it whenever there is one, PyroWave's or the codec's; PyroWave on the window runs its own
        if (current != null) {
            if (!launchBackend.wants(current)) return;
            launchBackend.prepared(current, decoderStarts);
            current.prepareLaunchArrival();
            if (launchArrivalProgress >= 0f) current.setLaunchArrivalProgress(launchArrivalProgress);
        } else if (pw != null) {
            if (!launchBackend.wants(pw)) return;
            launchBackend.prepared(pw, decoderStarts);
            pw.prepareLaunchArrival();
            if (launchArrivalProgress >= 0f) pw.setLaunchArrivalProgress(launchArrivalProgress);
        } else if (directLaunchArrival == null && launchBackend.isEmpty() && launchBackend.wants(this) && decoderStarted
                && renderTarget != null && renderTarget.isValid()) {
            DirectLaunchArrival arrival = new DirectLaunchArrival(this, context, renderTarget,
                    initialWidth, initialHeight, (videoFormat & MoonBridge.VIDEO_FORMAT_MASK_10BIT) != 0,
                    outputHdrActive);
            directLaunchArrival = arrival;
            launchBackend.prepared(arrival, decoderStarts);
            arrival.prepare();
            if (launchArrivalProgress >= 0f) arrival.setProgress(launchArrivalProgress);
        }
    }

    /** PyroWave when the arrival runs on its own presentation (no output stage), else null. */
    private PyroWaveRenderer arrivalPyroWave() {
        PyroWaveRenderer pw = pyroWave;
        return pw != null && launchBackend.isPrepared(pw) ? pw : null;
    }

    public boolean isLaunchArrivalReady() {
        if (stopping || getLaunchArrivalError() != null) return false;
        if (launchArrivalReducedMotion) return hasPresentedFrame();
        DirectLaunchArrival arrival = directLaunchArrival;
        if (arrival != null) return arrival.isReady();
        PyroWaveRenderer pw = arrivalPyroWave();
        if (pw != null) return pw.isLaunchArrivalReady();
        DelosOutput current = output;
        return current != null && current.isLaunchArrivalReady();
    }

    public void setLaunchArrivalProgress(float progress) {
        if (stopping || !launchArrivalRequested || launchArrivalReducedMotion || launchBackend.isComplete()) return;
        if (!Float.isFinite(progress) || progress < 0f) {
            cancelLaunchArrival(null);
            return;
        }
        launchBackend.asked(System.nanoTime());
        if (launchBackend.isEmpty()) {
            synchronized (codecRecoveryMonitor) {
                prepareLaunchArrivalBackend();
            }
        }
        launchArrivalProgress = Math.min(progress, 1f);
        DirectLaunchArrival arrival = directLaunchArrival;
        if (arrival != null) { arrival.setProgress(launchArrivalProgress); return; }
        PyroWaveRenderer pw = arrivalPyroWave();
        if (pw != null) { pw.setLaunchArrivalProgress(launchArrivalProgress); return; }
        DelosOutput current = output;
        if (current != null) current.setLaunchArrivalProgress(launchArrivalProgress);
    }

    public boolean isLaunchArrivalComplete() {
        if (stopping || getLaunchArrivalError() != null) return false;
        if (launchBackend.isComplete()) return true;
        if (directLaunchArrival != null) return false;
        PyroWaveRenderer pw = arrivalPyroWave();
        if (pw != null) return pw.isLaunchArrivalComplete();
        DelosOutput current = output;
        return current != null && current.isLaunchArrivalComplete();
    }

    public String getLaunchArrivalError() {
        String error = launchBackend.error();
        if (error != null || launchBackend.isComplete()) return error;
        DirectLaunchArrival arrival = directLaunchArrival;
        if (arrival != null) return arrival.getError();
        PyroWaveRenderer pw = arrivalPyroWave();
        if (pw != null) return pw.getLaunchArrivalError();
        DelosOutput current = output;
        if (current == null && launchArrivalRequested && !launchArrivalReducedMotion) return launchBackend.missing(System.nanoTime());
        return current != null ? current.getLaunchArrivalError() : null;
    }

    private void cancelLaunchArrival(String error) {
        if (error != null && launchArrivalRequested && !launchBackend.isComplete()) launchBackend.fail(error);
        launchArrivalRequested = false;
        launchArrivalProgress = -1f;
        DirectLaunchArrival arrival = directLaunchArrival;
        if (arrival != null) arrival.cancel();
        DelosOutput current = output;
        if (current != null) current.setLaunchArrivalProgress(-1f);
        PyroWaveRenderer pw = pyroWave;
        if (pw != null) pw.setLaunchArrivalProgress(-1f);
    }

    // Only the temporary worker calls these methods. The same monitor excludes codec reset/release;
    // input/output callbacks keep running, as permitted by MediaCodec.setOutputSurface().
    boolean attachLaunchArrivalOutput(DirectLaunchArrival arrival, DelosOutput renderer) {
        synchronized (codecRecoveryMonitor) {
            awaitLaunchSurfaceChange();
            if (stopping || directLaunchArrival != arrival || !decoderStarted || videoDecoder == null) return false;
            if (renderTarget == null || !renderTarget.isValid()) {
                throw new IllegalStateException("Stream arrival output surface is unavailable");
            }
            launchSurfaceChangeInProgress = true;
        }
        try {
            synchronized (codecRecoveryMonitor) {
                // Disconnect the codec producer before EGL connects to the real SurfaceView.
                videoDecoder.setOutputSurface(renderer.getDecoderSurface());
                arrival.didRedirect();
                updateFrameRenderedListener();
                phaseLock.reset();
                refreshRelease.reset();
            }
            renderer.attachArrivalOutput();
            return true;
        } finally {
            finishLaunchSurfaceChange();
        }
    }

    void restoreLaunchArrivalOutput(DirectLaunchArrival arrival, DelosOutput renderer) {
        synchronized (codecRecoveryMonitor) {
            awaitLaunchSurfaceChange();
            if (directLaunchArrival != arrival || !decoderStarted || videoDecoder == null) return;
            launchSurfaceChangeInProgress = true;
        }
        try {
            // Keep the codec's OES producer alive, but detach EGL outside the codec monitor.
            renderer.detachArrivalOutput();
            synchronized (codecRecoveryMonitor) {
                Surface target = renderTarget;
                if (target == null || !target.isValid()) {
                    throw new IllegalStateException("Direct stream output surface is unavailable");
                }
                videoDecoder.setOutputSurface(target);
                arrival.didRestoreDirect(lastTimestampUs, System.nanoTime());
                updateFrameRenderedListener();
                phaseLock.reset();
                refreshRelease.reset();
            }
        } finally {
            finishLaunchSurfaceChange();
        }
    }

    // Recovery/cleanup wait with the codec monitor released while the worker changes EGL output.
    private void awaitLaunchSurfaceChange() {
        boolean interrupted = false;
        while (launchSurfaceChangeInProgress) {
            try { codecRecoveryMonitor.wait(); }
            catch (InterruptedException e) { interrupted = true; }
        }
        if (interrupted) Thread.currentThread().interrupt();
    }

    private void finishLaunchSurfaceChange() {
        synchronized (codecRecoveryMonitor) {
            launchSurfaceChangeInProgress = false;
            codecRecoveryMonitor.notifyAll();
        }
    }

    void recoverFailedLaunchArrivalOutput(DirectLaunchArrival arrival) {
        synchronized (codecRecoveryMonitor) {
            awaitLaunchSurfaceChange();
            if (stopping || directLaunchArrival != arrival || videoDecoder == null
                    || !arrival.isRedirected()) return;
            // Only exceptional failed handovers use the existing quiesced reset protocol.
            // Its final owner disconnects EGL outside this monitor before reconfiguration.
            launchBackend.giveUp();
            codecRecoveryReason = "stream arrival output failed";
            codecRecoveryType.set(CR_RECOVERY_TYPE_RESET);
        }
    }

    void onDirectLaunchArrivalClosed(DirectLaunchArrival arrival, String error, boolean complete) {
        synchronized (codecRecoveryMonitor) {
            if (directLaunchArrival != arrival) return;
            launchBackend.closed(arrival, error, complete);
            directLaunchArrival = null;
            if (decoderStarted && videoDecoder != null) updateFrameRenderedListener();
            if (pendingUpscalingAfterArrival != null && !stopping) {
                boolean enabled = pendingUpscalingAfterArrival;
                pendingUpscalingAfterArrival = null;
                setUpscalingEnabled(enabled);
                // Frame generation's pass-through stage may be wanted too
                requestOutputSwitch("stream arrival finished");
            } else {
                // The decoder may have started again before this one was gone
                prepareLaunchArrivalBackend();
            }
        }
    }

    private final MediaCodec.OnFrameRenderedListener frameRenderedListener = (codec, ptsUs, timeNs) -> {
        // Direct output: timeNs is the frame's presentation, the end of the pacing and A/B figures
        PacingStats stats = pacingStats;
        AbFrames ab = abFrames;
        if ((stats != null || ab != null) && output == null) {
            if (stats != null) stats.onPresented(ptsUs, timeNs);
            if (ab != null) ab.onPresented(ptsUs, timeNs);
            // Kept live only for the figures: the startup bookkeeping below is done, skip its monitor
            if (firstCodecFrameRendered && directLaunchArrival == null && !USE_FRAME_RENDER_TIME
                    && !outputSwitch.waitsForDirectFrame()) return;
        }
        synchronized (codecRecoveryMonitor) {
            if (codec != videoDecoder || stopping) return;
            DirectLaunchArrival arrival = directLaunchArrival;
            if (arrival != null) arrival.onFrameRendered(ptsUs, timeNs);
            firstCodecFrameRendered = true;
            // A codec callback into OES is not proof of output presentation.
            if (output == null && (arrival == null || !arrival.isRedirected())) firstFramePresented = true;
            long delta = timeNs / 1000000L - ptsUs / 1000;
            if (USE_FRAME_RENDER_TIME && delta >= 0 && delta < 1000) {
                activeWindowVideoStats.totalTimeMs += delta;
            }
            // The codec is back on the window and shows a frame decoded after the switch: the replaced stage can go
            outputSwitch.onDirectFrame(ptsUs);
            updateFrameRenderedListener();
        }
    };

    // The ordinary startup listener is one-shot. Only metrics or a handover window keep it live.
    private void updateFrameRenderedListener() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || videoDecoder == null || !decoderStarted) return;
        DirectLaunchArrival arrival = directLaunchArrival;
        boolean handover = arrival != null && (arrival.isRedirected() || arrival.isAwaitingDirectFrame());
        boolean enabled = USE_FRAME_RENDER_TIME || !firstCodecFrameRendered || handover
                || ((pacingStats != null || abFrames != null) && output == null)
                || outputSwitch.waitsForDirectFrame();
        if (frameRenderedListenerEnabled != null && frameRenderedListenerEnabled == enabled) return;
        videoDecoder.setOnFrameRenderedListener(enabled ? frameRenderedListener : null, null);
        frameRenderedListenerEnabled = enabled;
    }

    private MediaFormat createBaseMediaFormat(String mimeType) {
        return StreamMediaFormat.create(mimeType, initialWidth, initialHeight, refreshRate, adaptivePlayback, prefs.fullRange,
                (getActiveVideoFormat() & MoonBridge.VIDEO_FORMAT_MASK_10BIT) != 0, getPreferredColorSpace());
    }

    private void configureAndStartDecoder(MediaFormat format) {
        decoderStarted = false;
        // Set HDR metadata if present
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            if (currentHdrMetadata != null) {
                ByteBuffer hdrStaticInfo = ByteBuffer.allocate(25).order(ByteOrder.LITTLE_ENDIAN);
                ByteBuffer hdrMetadata = ByteBuffer.wrap(currentHdrMetadata).order(ByteOrder.LITTLE_ENDIAN);

                // Create a HDMI Dynamic Range and Mastering InfoFrame as defined by CTA-861.3
                hdrStaticInfo.put((byte) 0); // Metadata type
                hdrStaticInfo.putShort(hdrMetadata.getShort()); // RX
                hdrStaticInfo.putShort(hdrMetadata.getShort()); // RY
                hdrStaticInfo.putShort(hdrMetadata.getShort()); // GX
                hdrStaticInfo.putShort(hdrMetadata.getShort()); // GY
                hdrStaticInfo.putShort(hdrMetadata.getShort()); // BX
                hdrStaticInfo.putShort(hdrMetadata.getShort()); // BY
                hdrStaticInfo.putShort(hdrMetadata.getShort()); // White X
                hdrStaticInfo.putShort(hdrMetadata.getShort()); // White Y
                hdrStaticInfo.putShort(hdrMetadata.getShort()); // Max mastering luminance
                hdrStaticInfo.putShort(hdrMetadata.getShort()); // Min mastering luminance
                hdrStaticInfo.putShort(hdrMetadata.getShort()); // Max content luminance
                hdrStaticInfo.putShort(hdrMetadata.getShort()); // Max frame average luminance

                hdrStaticInfo.rewind();
                format.setByteBuffer(MediaFormat.KEY_HDR_STATIC_INFO, hdrStaticInfo);
            }
            else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                format.removeKey(MediaFormat.KEY_HDR_STATIC_INFO);
            }
        }

        LimeLog.info("Configuring with format: "+format);

        useAsyncCodec = prefs.asyncDecode;
        if (useAsyncCodec) {
            asyncCodec.setPreferLowerDelays(preferLowerDelays);
            asyncCodec.attachIfNeeded(videoDecoder, Process.THREAD_PRIORITY_DISPLAY, asyncCallbacks, asyncRelease);
            useAsyncCodec = asyncCodec.isActive();
            LimeLog.info("Delos async decode: " + useAsyncCodec);
        }
        // Delos: an explicit codec reset changes output locally; the network session stays connected.
        // A stage a live switch replaced must not stay over the rebuilt output.
        DelosOutput replaced = outputSwitch.takeRetiring();
        if (replaced != null) replaced.closeAsync();
        boolean stageWanted = upscalerRequested || frameGenStage();
        if ((!stageWanted || outputFailed || outputOutdated || outputMismatch()) && output != null) { output.close(); output = null; }
        outputOutdated = false;
        if (output == null && !outputFailed && stageWanted) {
            output = createOutputStage(false);
            if (output == null) { outputFailed = true; upscalerRequested = false; }
        }
        if (outputFailed && output != null) { output.close(); output = null; }
        // Stage timestamps cost a few stores per frame: only while the overlay shows them or in debug builds
        if ((BuildConfig.DEBUG || statsWanted() || latencyLogged()) && latency == null) latency = new LatencyStages();
        if ((BuildConfig.DEBUG || statsWanted()) && pacingStats == null && isPhaseOrFastVsync()) {
            pacingStats = new PacingStats();
        }
        if (output != null) configureOutputStage(output);
        DirectLaunchArrival arrival = directLaunchArrival;
        // Error publication may race recovery; keep OES until its EGL detach is confirmed.
        boolean continueArrival = arrival != null && arrival.isRedirected()
                && !arrival.isDetachedForCodecRecovery();
        Surface decoderOutput = output != null ? output.getDecoderSurface()
                : continueArrival ? arrival.getDecoderSurface() : renderTarget;
        videoDecoder.configure(format, decoderOutput, null, 0);
        LimeLog.info(output != null ? "Delos video output: DELOS output surface" : continueArrival
                ? "Delos video output: temporary stream arrival surface"
                : "Delos video output: direct MediaCodec surface; no Delos sharpening shader");

        // With frame generation the display has to refresh at the generated rate, not the stream's
        try { applySurfaceFrameRate(renderTarget, frameGenStage() ? targetFps * prefs.frameGenMultiplier : targetFps); }
        catch (Throwable t) { LimeLog.warning("applySurfaceFrameRate failed: " + t); }

        try {
            MediaCodecInfo __info = videoDecoder.getCodecInfo();
            String __name = (__info != null) ? __info.getName() : "<unknown>";
            LimeLog.info("Decoder name: " + __name);
        } catch (Throwable t) {
            LimeLog.info("Decoder name: <unavailable>");
        }


        configuredFormat = format;

        // After reconfiguration, we must resubmit CSD buffers
        submittedCsd = false;
        vpsBuffers.clear();
        spsBuffers.clear();
        ppsBuffers.clear();

        // This will contain the actual accepted input format attributes
        inputFormat = videoDecoder.getInputFormat();
        LimeLog.info("Input format: "+inputFormat);

        videoDecoder.setVideoScalingMode(MediaCodec.VIDEO_SCALING_MODE_SCALE_TO_FIT);

        // Start the decoder
        videoDecoder.start();
        synchronized (codecRecoveryMonitor) {
            decoderStarted = true;
            decoderStarts++;
            frameRenderedListenerEnabled = null; // stop/reset may preserve or remove registration.
            if (arrival != null && (arrival.isRedirected() || arrival.isAwaitingDirectFrame())
                    && !continueArrival && output == null) {
                arrival.didRestoreDirect(lastTimestampUs, System.nanoTime());
            }
            updateFrameRenderedListener();
            launchBackend.decoderStarted(System.nanoTime());
            prepareLaunchArrivalBackend();
        }

// Diagnostics: dump negotiated input/output formats and check vendor keys acceptance
        try {
            MediaFormat __inF = videoDecoder.getInputFormat();
            MediaFormat __outF = videoDecoder.getOutputFormat();
            LimeLog.info("Decoder input format: " + (__inF != null ? __inF.toString() : "<null>"));
            LimeLog.info("Decoder output format: " + (__outF != null ? __outF.toString() : "<null>"));
        } catch (Throwable t) {
            LimeLog.info("Decoder formats unavailable after start");
        }
    }

    /** The GL output stage for the current settings, null when it is unavailable; {@code attachLater} for a live switch. */
    private DelosOutput createOutputStage(boolean attachLater) {
        return DelosOutput.create(context, surfaceHost, renderTarget, initialWidth, initialHeight, pearlQuality,
                outputSharpness(), prefs.pearlNet,
                upscalerRequested ? prefs.upscalerMode.index() : UpscalerMode.SHARPEN_ONLY.index(),
                prefs.supersamplingLevel,
                (videoFormat & MoonBridge.VIDEO_FORMAT_MASK_10BIT) != 0, outputHdrActive, attachLater, () -> {
            DelosOutput failed = output;
            String arrivalFailure = failed != null ? failed.getLaunchArrivalError() : null;
            if (arrivalFailure != null) {
                // The steady DELOS output path still works: cancellation restores it without a codec reset.
                launchBackend.fail(arrivalFailure);
                return;
            }
            if (launchArrivalRequested && !launchArrivalReducedMotion) {
                launchBackend.fail("Stream arrival DELOS output failed");
            }
            if (isPyroWaveFormat()) {
                // PyroWave goes back to the window with a live switch, which closes the failed stage (it has no codec to reset)
                synchronized (codecRecoveryMonitor) {
                    outputFailed = true;
                    upscalerRequested = false;
                    requestOutputSwitch("DELOS output failed");
                }
                return;
            }
            outputFailed = true;
            upscalerRequested = false;
            if (codecRecoveryType.compareAndSet(CR_RECOVERY_TYPE_NONE, CR_RECOVERY_TYPE_RESET)) {
                codecRecoveryReason = "DELOS output failed";
            }
        });
    }

    private boolean isPyroWaveFormat() {
        return (videoFormat & MoonBridge.VIDEO_FORMAT_MASK_PYROWAVE) != 0;
    }

    private void configureOutputStage(DelosOutput stage) {
        stage.setLatencyStages(latency);
        stage.setBudgetListener(this::onBudgetWindow);
        // The client time of the total latency (#191) runs from a frame's complete time, which the stage finds by its timestamp
        stage.setFrameCompletion(isPyroWaveFormat() ? PyroWaveRenderer::frameCompleteNs : releasedFrames::completeNs);
        // The frame's render timestamp is its refresh with Phase lock and with Balanced's render-time release (#173). PyroWave's
        // frames carry the time they were queued: the stage shows them at once and paces only DELOS Tide's own frames
        stage.setPresentAtFrameTimestamp(!isPyroWaveFormat() && (prefs.framePacing == PreferenceConfiguration.FRAME_PACING_PHASE_LOCK ||
                (prefs.framePacing == PreferenceConfiguration.FRAME_PACING_BALANCED && releasesAtRefresh())));
        stage.setFrameGeneration(frameGenStage() ? prefs.frameGenMultiplier : 1, this::displayRefreshHz);
    }

    /** Queues a live switch to the output stage the settings want now. Under codecRecoveryMonitor. */
    private void requestOutputSwitch(String reason) {
        if (stopping || (videoDecoder == null && pyroWave == null)) return;
        if (outputSwitchExecutor == null) {
            outputSwitchExecutor = java.util.concurrent.Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "Video - output switch");
                thread.setDaemon(true);
                return thread;
            });
        }
        LimeLog.info("Delos video output: live switch requested, " + reason);
        outputSwitchExecutor.execute(outputSwitch::apply);
    }

    /** Whether the running decoder can move its output now; otherwise the next configure builds the wanted one. Under the monitor. */
    private boolean canSwitchOutputLive() {
        Surface target = renderTarget;
        if (stopping || target == null || !target.isValid()) return false;
        // PyroWave moves its own presentation (a launch arrival on it is cancelled first and ends on its own); the codec needs a
        // running decoder without a pending reset or the arrival's temporary output
        return pyroWave != null || decoderStarted && videoDecoder != null && directLaunchArrival == null
                && codecRecoveryType.get() == CR_RECOVERY_TYPE_NONE;
    }

    private OutputStageSwitch.Action plannedOutputSwitch() {
        return OutputStageSwitch.plan((upscalerRequested || frameGenStage()) && !outputFailed, output != null, !outputMismatch());
    }

    /**
     * The decoder's side of a live output switch (OutputStageSwitch): the codec keeps decoding and moves its output, so it keeps
     * its reference frames and needs no IDR, and the window keeps its picture meanwhile; PyroWave moves its Vulkan presentation.
     * Runs on the output switch thread.
     */
    private final class OutputSwitchHost implements OutputStageSwitch.Host<Surface, DelosOutput> {
        @Override public OutputStageSwitch.Plan<DelosOutput> plan() {
            synchronized (codecRecoveryMonitor) {
                awaitLaunchSurfaceChange();
                return canSwitchOutputLive() ? new OutputStageSwitch.Plan<>(plannedOutputSwitch(), output) : null;
            }
        }

        @Override public DelosOutput build() {
            DelosOutput stage = createOutputStage(true);
            if (stage != null) configureOutputStage(stage);
            return stage;
        }

        @Override public void buildFailed() {
            synchronized (codecRecoveryMonitor) {
                outputFailed = true;
                upscalerRequested = false;
                // A stage of the other size has to go now
                requestOutputSwitch("upscaler unavailable");
            }
        }

        @Override public boolean claim(OutputStageSwitch.Plan<DelosOutput> plan) {
            synchronized (codecRecoveryMonitor) {
                awaitLaunchSurfaceChange();
                if (!canSwitchOutputLive() || output != plan.running || plannedOutputSwitch() != plan.action) return false;
                launchSurfaceChangeInProgress = true;
            }
            LimeLog.info("Delos video output: live switch (" + plan.action + ")");
            return true;
        }

        @Override public long moveCodec(Surface surface, DelosOutput next) {
            synchronized (codecRecoveryMonitor) {
                PyroWaveRenderer pw = pyroWave;
                if (pw != null) {
                    if (stopping) throw new IllegalStateException("Stream stopped during the output switch");
                    if (!pw.setOutput(surface, next != null)) throw new IllegalStateException("PyroWave could not move its output");
                    output = next;
                    // Counted after the move, which no frame overlaps: the next count is a frame on the new output
                    return pw.presentedFrames();
                }
                if (stopping || videoDecoder == null || !decoderStarted) {
                    throw new IllegalStateException("Decoder stopped during the output switch");
                }
                videoDecoder.setOutputSurface(surface);
                output = next;
                updateFrameRenderedListener();
                phaseLock.reset();
                refreshRelease.reset();
                return lastTimestampUs;
            }
        }

        @Override public Surface window() { return renderTarget; }

        @Override public void discard(DelosOutput stage) { stage.closeAsync(); }

        @Override public void switched(DelosOutput next) {
            // With frame generation the display has to refresh at the generated rate, not the stream's
            try { applySurfaceFrameRate(renderTarget, next != null && frameGenStage() ? targetFps * prefs.frameGenMultiplier : targetFps); }
            catch (Throwable t) { LimeLog.warning("applySurfaceFrameRate failed: " + t); }
            // PyroWave back on the window: its first frame there retires the replaced stage, as the codec's frame callback does
            if (next == null && pyroWave != null) retireAfterPyroWaveFrame();
        }

        @Override public void failed(RuntimeException error, List<DelosOutput> stages) {
            PyroWaveRenderer pw = pyroWave;
            if (pw != null) {
                LimeLog.warning("Live output switch failed; PyroWave returns to the stream window: " + error);
                recoverPyroWaveOutput(pw, stages);
                return;
            }
            LimeLog.warning("Live output switch failed; resetting the decoder: " + error);
            DelosOutput current;
            synchronized (codecRecoveryMonitor) {
                current = output;
                output = null;
            }
            // No stage of this switch stays on the window: the reset builds the wanted output on it
            if (current != null && !stages.contains(current)) current.close();
            for (DelosOutput stage : stages) stage.close();
            synchronized (codecRecoveryMonitor) {
                if (!stopping) {
                    codecRecoveryAttempts = 0;
                    codecRecoveryReason = "live output switch failed";
                    codecRecoveryType.set(CR_RECOVERY_TYPE_RESET);
                }
            }
        }

        @Override public void release() { finishLaunchSurfaceChange(); }
    }

    /**
     * PyroWave moved back to the window ({@link OutputSwitchHost#switched}): the stage it replaced closes once a frame shows on
     * the window, or after a second without one (a still picture sends none). Polled on the output switch thread.
     */
    private void retireAfterPyroWaveFrame() {
        java.util.concurrent.ExecutorService executor = outputSwitchExecutor;
        if (executor == null) return;
        executor.execute(() -> {
            final long deadlineNs = System.nanoTime() + 1_000_000_000L;
            while (outputSwitch.waitsForDirectFrame() && System.nanoTime() < deadlineNs) {
                PyroWaveRenderer pw = pyroWave;
                if (pw == null) return;
                outputSwitch.onDirectFrame(pw.presentedFrames());
                try { Thread.sleep(2); }
                catch (InterruptedException e) { return; }
            }
            DelosOutput replaced = outputSwitch.takeRetiring();
            if (replaced != null) replaced.closeAsync();
        });
    }

    /**
     * A PyroWave output switch failed: PyroWave returns to the window and every stage of the switch closes; the upscaler and
     * frame generation then read as unavailable until they are turned on again. PyroWave leaves a stage before it closes.
     */
    private void recoverPyroWaveOutput(PyroWaveRenderer pw, List<DelosOutput> stages) {
        DelosOutput current;
        synchronized (codecRecoveryMonitor) {
            current = output;
            output = null;
            outputFailed = true;
            upscalerRequested = false;
        }
        Surface window = renderTarget;
        boolean restored = !stopping && window != null && pw.setOutput(window, false);
        if (current != null && !stages.contains(current)) current.close();
        for (DelosOutput stage : stages) stage.close();
        // A stage that still held the window has let it go now
        if (!restored && !stopping && window != null) restored = pw.setOutput(window, false);
        if (!restored && !stopping) LimeLog.severe("PyroWave could not return to the stream window");
    }

    private boolean tryConfigureDecoder(MediaCodecInfo selectedDecoderInfo, MediaFormat format, boolean throwOnCodecError) {
        boolean configured = false;
        try {
            videoDecoder = MediaCodec.createByCodecName(selectedDecoderInfo.getName());
            configureAndStartDecoder(format);
            LimeLog.info("Using codec " + selectedDecoderInfo.getName() + " for hardware decoding " + format.getString(MediaFormat.KEY_MIME));
            configured = true;
        } catch (IllegalArgumentException e) {
            e.printStackTrace();
            if (throwOnCodecError) {
                throw e;
            }
        } catch (IllegalStateException e) {
            e.printStackTrace();
            if (throwOnCodecError) {
                throw e;
            }
        } catch (IOException e) {
            e.printStackTrace();
            if (throwOnCodecError) {
                throw new RuntimeException(e);
            }
        } finally {
            if (!configured && videoDecoder != null) {
                decoderStarted = false;
                detachAsyncCodec();
                videoDecoder.release();
                videoDecoder = null;
            }
            // The DELOS output made for this attempt; the connection never calls cleanup() when setup() fails
            if (!configured && output != null) {
                output.close();
                output = null;
            }
        }
        return configured;
    }

    public int initializeDecoder(boolean throwOnCodecError) {
        String mimeType;
        MediaCodecInfo selectedDecoderInfo;

        if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_H264) != 0) {
            mimeType = "video/avc";
            selectedDecoderInfo = avcDecoder;

            if (avcDecoder == null) {
                LimeLog.severe("No available AVC decoder!");
                return -1;
            }

            if (initialWidth > 4096 || initialHeight > 4096) {
                LimeLog.severe("> 4K streaming only supported on HEVC");
                return -1;
            }

            // These fixups only apply to H264 decoders
            needsSpsBitstreamFixup = MediaCodecHelper.decoderNeedsSpsBitstreamRestrictions(selectedDecoderInfo.getName());
            needsBaselineSpsHack = MediaCodecHelper.decoderNeedsBaselineSpsHack(selectedDecoderInfo.getName());
            constrainedHighProfile = MediaCodecHelper.decoderNeedsConstrainedHighProfile(selectedDecoderInfo.getName());
            isExynos4 = MediaCodecHelper.isExynos4Device();
            if (needsSpsBitstreamFixup) {
                LimeLog.info("Decoder "+selectedDecoderInfo.getName()+" needs SPS bitstream restrictions fixup");
            }
            if (needsBaselineSpsHack) {
                LimeLog.info("Decoder "+selectedDecoderInfo.getName()+" needs baseline SPS hack");
            }
            if (constrainedHighProfile) {
                LimeLog.info("Decoder "+selectedDecoderInfo.getName()+" needs constrained high profile");
            }
            if (isExynos4) {
                LimeLog.info("Decoder "+selectedDecoderInfo.getName()+" is on Exynos 4");
            }

            refFrameInvalidationActive = refFrameInvalidationAvc;
        }
        else if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_H265) != 0) {
            mimeType = "video/hevc";
            selectedDecoderInfo = hevcDecoder;

            if (hevcDecoder == null) {
                LimeLog.severe("No available HEVC decoder!");
                return -2;
            }

            refFrameInvalidationActive = refFrameInvalidationHevc;
        }
        else if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_AV1) != 0) {
            mimeType = "video/av01";
            selectedDecoderInfo = av1Decoder;

            if (av1Decoder == null) {
                LimeLog.severe("No available AV1 decoder!");
                return -2;
            }

            refFrameInvalidationActive = refFrameInvalidationAv1;
        }
        else {
            // Unknown format
            LimeLog.severe("Unknown format");
            return -3;
        }
        adaptivePlayback = MediaCodecHelper.decoderSupportsAdaptivePlayback(selectedDecoderInfo, mimeType);
        fusedIdrFrame = MediaCodecHelper.decoderSupportsFusedIdrFrame(selectedDecoderInfo, mimeType);

        for (int tryNumber = 0;; tryNumber++) {
            LimeLog.info("Decoder configuration try: "+tryNumber);

            MediaFormat mediaFormat = createBaseMediaFormat(mimeType);
            // This will try low latency options until we find one that works (or we give up).
            boolean newFormat = MediaCodecHelper.setDecoderLowLatencyOptions(mediaFormat, selectedDecoderInfo, prefs.enableUltraLowLatency, tryNumber);
            // Throw the underlying codec exception on the last attempt if the caller requested it
            if (tryConfigureDecoder(selectedDecoderInfo, mediaFormat, !newFormat && throwOnCodecError)) {
                // Success!
                break;
            }

            if (!newFormat) {
                // We couldn't even configure a decoder without any low latency options
                return ERROR_DECODER_REFUSED;
            }
        }



        return 0;
    }

    @Override
    public int setup(int format, int width, int height, int redrawRate) {
        this.targetFps = (redrawRate > 0 ? redrawRate : 60);
        this.initialWidth = invertResolution ? height : width;
        this.initialHeight = invertResolution ? width : height;
        this.videoFormat = format;
        pearlQuality = new PearlQuality(width, height, prefs.bitrate, targetFps, StreamQpParser.codec(format));
        if (streamCapture != null) streamCapture.close();
        streamCapture = StreamCapture.start(context, format);
        this.refreshRate = redrawRate;
        arrivalRate = followsArrivalRate ? new ArrivalRate(redrawRate) : null;
        decoderRefused = false;
        DiagLog.i("Stream", StreamEvents.INSTANCE.negotiated(format, width, height, targetFps, prefs.bitrate));

        // Delos: DELOS output on SDR output draws into window-sized buffers; the surface was sized for the
        // requested HDR, so size it again if the host settled on 8-bit. Sharpen only draws at the stream's size.
        if (upscalerRequested && prefs.upscalerMode.scales() && prefs.enableHdr && (format & MoonBridge.VIDEO_FORMAT_MASK_10BIT) == 0 &&
                surfaceHost != null) {
            surfaceHost.useLayoutSizedStreamSurface();
        }

        if ((format & MoonBridge.VIDEO_FORMAT_MASK_PYROWAVE) != 0) return setupPyroWave(format, width, height);

        int result = initializeDecoder(false);
        decoderRefused = result == ERROR_DECODER_REFUSED;
        return result;
    }

    /** Whether the last {@link #setup} failed because the decoder started with none of the formats (DecoderFallback). */
    public boolean wasDecoderRefused() {
        return decoderRefused;
    }

    /**
     * Delos: the host changed the size of its picture (an XBOX decides it itself). Called on the thread that submits the decode units,
     * before the keyframe of the new size: when it returns, the decoder and its output stage are set up again for that size.
     */
    @Override
    public void changeSize(int width, int height) {
        int newWidth = invertResolution ? height : width, newHeight = invertResolution ? width : height;
        if (stopping || (newWidth == initialWidth && newHeight == initialHeight)) return;
        synchronized (codecRecoveryMonitor) {
            initialWidth = newWidth;
            initialHeight = newHeight;
            pearlQuality = new PearlQuality(width, height, prefs.bitrate, targetFps, StreamQpParser.codec(videoFormat));
            if (configuredFormat == null) return;
            configuredFormat.setInteger(MediaFormat.KEY_WIDTH, initialWidth);
            configuredFormat.setInteger(MediaFormat.KEY_HEIGHT, initialHeight);
            if (adaptivePlayback) {
                configuredFormat.setInteger(MediaFormat.KEY_MAX_WIDTH, initialWidth);
                configuredFormat.setInteger(MediaFormat.KEY_MAX_HEIGHT, initialHeight);
            }
            // The stage was built for the old size
            outputOutdated = output != null;
            // Not a failure: it must not use up the attempts of the recovery
            codecRecoveryAttempts = 0;
            codecRecoveryReason = "the picture size changed";
            codecRecoveryType.set(CR_RECOVERY_TYPE_RESET);
        }
        DiagLog.i("Stream", StreamEvents.INSTANCE.negotiated(videoFormat, width, height, targetFps, prefs.bitrate));
        doCodecRecoveryIfRequired(CR_FLAG_INPUT_THREAD);
    }

    /**
     * Delos: PyroWave frames go from moonlight-common-c straight to the native renderer, which presents them on the window or,
     * while DELOS Pearl, Sharpen only or DELOS Tide run, into the DELOS output stage exactly as MediaCodec's frames.
     */
    private int setupPyroWave(int format, int width, int height) {
        // The renderer decodes the stream's own size, which the output stage takes as well
        initialWidth = width;
        initialHeight = height;
        if ((upscalerRequested || frameGenStage()) && !outputFailed) {
            output = createOutputStage(false);
            if (output != null) configureOutputStage(output);
            else { outputFailed = true; upscalerRequested = false; }
        }
        pyroWave = createPyroWave(format, width, height, output);
        if (pyroWave == null && output != null) {
            LimeLog.warning("The PyroWave renderer cannot present into the DELOS output stage; it presents on the window");
            output.close();
            output = null;
            outputFailed = true;
            upscalerRequested = false;
            pyroWave = createPyroWave(format, width, height, null);
        }
        if (pyroWave == null) {
            LimeLog.severe("Unable to create the PyroWave renderer");
            return -1;
        }
        // With frame generation the display has to refresh at the generated rate, not the stream's
        try { applySurfaceFrameRate(renderTarget, output != null && frameGenStage() ? targetFps * prefs.frameGenMultiplier : targetFps); }
        catch (Throwable t) { LimeLog.warning("applySurfaceFrameRate failed: " + t); }
        synchronized (codecRecoveryMonitor) {
            // Native frame submission may begin as soon as setup returns. Establish the
            // temporary owning worker now, before any HDR EGL context is used directly.
            prepareLaunchArrivalBackend();
        }
        LimeLog.info(output != null ? "PyroWave renderer created on the DELOS output stage" : "PyroWave renderer created on the window");
        logPyroWaveStreamStart();
        return 0;
    }

    private PyroWaveRenderer createPyroWave(int format, int width, int height, DelosOutput stage) {
        return PyroWaveRenderer.create(stage != null ? stage.getDecoderSurface() : renderTarget, stage != null, width, height,
                targetFps, (format & MoonBridge.VIDEO_FORMAT_MASK_YUV444) != 0, prefs.fullRange, getPreferredColorSpace(),
                (format & MoonBridge.VIDEO_FORMAT_MASK_10BIT) != 0);
    }

    public boolean isPyroWave() {
        return pyroWave != null;
    }

    /** Delos: live post-processing controls; the output stage changes live (OutputStageSwitch), without a decoder reset. */
    public void setUpscalingEnabled(boolean enabled) {
        synchronized (codecRecoveryMonitor) {
            if (stopping) return;
            if (directLaunchArrival != null
                    && (enabled != upscalerRequested || outputMismatch() || pendingUpscalingAfterArrival != null)) {
                // The temporary output owns the window: apply this explicit menu change after the direct handover is finished.
                pendingUpscalingAfterArrival = enabled;
                cancelLaunchArrival("Video output pipeline changed during stream arrival");
                return;
            }
            if (enabled == upscalerRequested && !outputFailed && !outputMismatch()) return;
            if (launchArrivalRequested && !launchBackend.isComplete()) {
                cancelLaunchArrival("Video output pipeline changed during stream arrival");
            }
            upscalerRequested = enabled;
            outputFailed = false;
            prefs.upscalerEnabled = enabled;
            // With DELOS Tide on the running stage stays (its pass-through and Sharpen only share one geometry): only the
            // sharpening changes, so it must reach that stage now; a new stage takes it when it is built
            applySharpness();
            requestOutputSwitch(enabled ? "upscaler on" : "upscaler off");
        }
    }
    public boolean isUpscalingRequested() { return upscalerRequested; }

    /** Frame generation's multiplier for this stream (1 = off). */
    public int getFrameGenMultiplier() { return prefs.frameGenMultiplier; }

    /** Whether frame generation can run here: the GL output stage, for MediaCodec and PyroWave alike. */
    public boolean isFrameGenAvailable() { return DelosOutput.isSupported(context); }

    /**
     * The stream menu's frame generation (1 = off, 2 to 4). A running output stage takes it at once and the surface asks for the new
     * rate; with the upscaler off, turning it on adds the pass-through stage and turning it off removes it, both live.
     */
    public void setFrameGenMultiplier(int multiplier) {
        synchronized (codecRecoveryMonitor) {
            if (stopping) return;
            prefs.frameGenMultiplier = Math.max(1, Math.min(4, multiplier));
            DelosOutput current = output;
            if (current != null) {
                current.setFrameGeneration(prefs.frameGenMultiplier, this::displayRefreshHz);
                try { applySurfaceFrameRate(renderTarget, targetFps * prefs.frameGenMultiplier); }
                catch (Throwable t) { LimeLog.warning("applySurfaceFrameRate failed: " + t); }
            }
            // With the upscaler on the stage stays; a failed one is not retried from here
            if (upscalerRequested || outputFailed) return;
            if (directLaunchArrival != null) {
                if (pendingUpscalingAfterArrival == null) pendingUpscalingAfterArrival = false;
                cancelLaunchArrival("Video output pipeline changed during stream arrival");
                return;
            }
            if (launchArrivalRequested && !launchBackend.isComplete()) cancelLaunchArrival("Video output pipeline changed during stream arrival");
            requestOutputSwitch(frameGenStage() ? "frame generation on" : "frame generation off");
        }
    }
    public UpscalerStatus getUpscalingStatus() {
        if (outputFailed) return UpscalerStatus.UNAVAILABLE;
        if (upscalerRequested && output == null) return UpscalerStatus.STARTING;
        // A stage kept only for frame generation (sharpen only at 0) is no upscaler
        if (!upscalerRequested && output != null && !frameGenStage()) return UpscalerStatus.STOPPING;
        return output != null && upscalerRequested ? UpscalerStatus.ON : UpscalerStatus.OFF;
    }
    public void setUpscalingSharpness(int value) {
        prefs.upscalerSharpness = Math.max(0, Math.min(100, value));
        applySharpness();
    }

    /**
     * The sharpening the output stage draws, 0-100. The Sharpness setting is extra sharpening (owner, 2026-12-06): DELOS
     * Pearl always sharpens on its own and draws the setting as more of its detail step (NacreNet.SHARPNESS_DETAIL,
     * NacreNet.SHARPNESS_CLARITY on top of the net's maps); Sharpen only starts from 50 %, the setting adding up to the other half. Without the
     * upscaler (frame generation's pass-through) nothing is sharpened.
     */
    static int effectiveSharpness(boolean requested, UpscalerMode mode, int setting) {
        if (!requested) return 0;
        return mode == UpscalerMode.SHARPEN_ONLY ? 50 + setting / 2 : setting;
    }

    private int outputSharpness() {
        return effectiveSharpness(upscalerRequested, prefs.upscalerMode, prefs.upscalerSharpness);
    }

    /** The Neural model setting, live: DELOS Pearl starts again with the model at its next picture. */
    public void setPearlNet(PearlNet net) {
        prefs.pearlNet = net;
        DelosOutput current = output;
        if (current != null) current.setPearlNet(net);
    }

    private void applySharpness() {
        DelosOutput current = output;
        if (current != null) current.setSharpness(outputSharpness());
    }

    public void setUpscalingMode(int index) {
        UpscalerMode mode = UpscalerMode.fromIndex(index);
        prefs.switchUpscalerMode(mode);
        applySharpness();
        DelosOutput current = output;
        if (current == null) return;
        if (outputMismatch()) {
            // Sharpen only draws at the stream's size (a stream-sized surface and HDR layer), the other modes at
            // the display's: rebuild the output stage the way the Enabled switch does.
            setUpscalingEnabled(upscalerRequested);
        } else {
            current.setMode(mode.index());
        }
    }

    /** Whether the running DELOS output was built for a different output size than the selected mode needs. */
    private boolean outputMismatch() {
        DelosOutput current = output;
        // Frame generation alone keeps a stream-sized sharpen-only stage
        boolean sharpenGeometry = upscalerRequested ? prefs.upscalerMode == UpscalerMode.SHARPEN_ONLY : frameGenStage();
        return current != null && current.isSharpenGeometry() != sharpenGeometry;
    }

    /**
     * Frame generation needs the GL output stage (DelosOutput); with the upscaler off the stage runs as a pass-through (sharpen
     * only at strength 0). docs/VIDEO_FRAME_GENERATION_RESEARCH.md, phase 1.
     */
    private boolean frameGenStage() {
        return prefs.frameGenMultiplier > 1;
    }

    public void setSupersamplingLevel(int level) {
        prefs.supersamplingLevel = level >= 2 ? 2 : 1;
        DelosOutput current = output;
        if (current != null) current.setSupersamplingLevel(prefs.supersamplingLevel);
    }

    public int getSupersamplingLevel() {
        return prefs.supersamplingLevel;
    }

    public boolean isSupersamplingMode() {
        // Sharpen only never scales, so there is nothing to supersample whatever the stream's size
        return prefs.upscalerMode.scales() && canSupersample();
    }

    /**
     * Whether a mode that scales would supersample this stream (it is already doing so, or the stream is the display's size),
     * whatever the mode is now: the stream menu keeps DELOS Pearl's rows the same while the mode switches.
     */
    public boolean canSupersample() {
        DelosOutput current = output;
        if (current != null && current.isSupersampling()) return true;
        if (surfaceHost == null) return false;
        android.view.View view = surfaceHost.getStreamSurface();
        return view != null && view.getWidth() > 0 && view.getHeight() > 0 &&
                DelosOutputDimensions.isNativeInput(initialWidth, initialHeight, view.getWidth(), view.getHeight());
    }

    // Delos: data received and sent since the last call in KB, -1 when unknown or on the first call
    // Delos: the PyroWave link guidance reads the renderer's counters of the last ~5 s (see shell/link/LinkMonitor)
    private final com.limelight.shell.link.LinkMonitor linkMonitor = new com.limelight.shell.link.LinkMonitor();
    private long lastRxBytes;

    public com.limelight.shell.link.LinkMonitor getLinkMonitor() {
        return linkMonitor;
    }

    // Delos: what the app received since the last call in kbps, -1 when unknown or on the first call. This is the
    // whole app's traffic, not only video: audio, control and HTTP are in it (a few Mbps at most beside PyroWave).
    private float measureRxKbps(float seconds) {
        long rx = TrafficStatsHelper.getPackageRxBytes(Process.myUid());
        if (rx == TrafficStats.UNSUPPORTED) return -1;
        float kbps = lastRxBytes != 0 ? (rx - lastRxBytes) * 8f / 1000f / Math.max(seconds, 0.001f) : -1;
        lastRxBytes = rx;
        return kbps;
    }

    private float measureNetDataKb() {
        float realtimeNetData = -1;
        if(TrafficStatsHelper.getPackageRxBytes(Process.myUid()) != TrafficStats.UNSUPPORTED){
            long netData=TrafficStatsHelper.getPackageRxBytes(Process.myUid())+TrafficStatsHelper.getPackageTxBytes(Process.myUid());
            if(lastNetDataNum!=0){
                realtimeNetData=(netData-lastNetDataNum)/1024f;
            }
            lastNetDataNum=netData;
        }
        return realtimeNetData;
    }

    // Delos: PyroWave frames never reach submitDecodeUnit(), so the overlay's numbers come from the
    // native renderer's statistics, once a second. It runs without the overlay too: taking the statistics
    // also logs a stalled video thread.
    private void startPyroWaveStatsThread() {
        pyroWaveStatsThread = new Thread(() -> {
            long windowStart = SystemClock.uptimeMillis();
            while (!stopping) {
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException e) {
                    return;
                }
                long now = SystemClock.uptimeMillis();
                float seconds = Math.max(now - windowStart, 1) / 1000f;
                windowStart = now;
                PyroWaveRenderer pw = pyroWave;
                if (pw == null) return;
                long[] stats = pw.takeStats();
                if (stats[PyroWaveRenderer.STAT_RENDERED_FRAMES] > 0) firstFramePresented = true;
                linkMonitor.add(new com.limelight.shell.link.LinkSample(seconds, prefs.bitrate,
                        stats[PyroWaveRenderer.STAT_TOTAL_FRAMES], stats[PyroWaveRenderer.STAT_PARTIAL_FRAMES],
                        stats[PyroWaveRenderer.STAT_LOST_FRAMES], stats[PyroWaveRenderer.STAT_SKIPPED_FRAMES],
                        measureRxKbps(seconds)));
                // Also without the overlay: the diagnostic log gets one DelosPyroDiag line every 30 s (logPyroWaveDiag)
                reportPyroWaveStats(stats, seconds);
            }
        }, "PyroWave stats");
        pyroWaveStatsThread.start();
    }

    private void reportPyroWaveStats(long[] stats, float seconds) {
        long total = stats[PyroWaveRenderer.STAT_TOTAL_FRAMES];
        float totalFps = total / seconds;
        float receivedFps = stats[PyroWaveRenderer.STAT_RECEIVED_FRAMES] / seconds;
        float renderedFps = stats[PyroWaveRenderer.STAT_RENDERED_FRAMES] / seconds;
        float lossPercent = total > 0 ? (float) stats[PyroWaveRenderer.STAT_LOST_FRAMES] / total * 100 : 0f;
        long gpuFrames = stats[PyroWaveRenderer.STAT_GPU_DECODE_FRAMES];
        float decodeTimeMs = gpuFrames > 0 ? stats[PyroWaveRenderer.STAT_GPU_DECODE_TOTAL_US] / 1000f / gpuFrames : 0f;
        long drawFrames = stats[PyroWaveRenderer.STAT_GPU_DRAW_FRAMES];
        DelosOutput stage = output;
        // PyroWave's colour conversion and draw, plus the output stage's work (DELOS Pearl, Sharpen only, DELOS Tide) when it runs
        float processingTimeMs = (drawFrames > 0 ? stats[PyroWaveRenderer.STAT_GPU_DRAW_TOTAL_US] / 1000f / drawFrames : 0f)
                + (stage != null ? stage.getGpuTimeMs() : 0f);
        long hostFrames = stats[PyroWaveRenderer.STAT_HOST_LATENCY_FRAMES];
        long rttInfo = this.rttInfo.getAsLong();
        float realtimeNetData = measureNetDataKb();
        String decoder = "PyroWave (Vulkan)";
        PyroWaveBacklog backlog = new PyroWaveBacklog(stats, seconds);
        logPyroWaveDiag(stats, backlog, seconds, receivedFps, renderedFps, realtimeNetData);
        // The client part of the total latency (#191), per frame: the complete frame until its present returned, or with the output
        // stage (DELOS Pearl, Sharpen only, DELOS Tide) until the stage's present of its picture returned. Taken every window
        long clientFrames = stats[PyroWaveRenderer.STAT_CLIENT_FRAMES];
        float clientMs = stage != null ? stage.takeClientTimeMs()
                : clientFrames > 0 ? stats[PyroWaveRenderer.STAT_CLIENT_TOTAL_US] / 1000f / clientFrames : -1f;
        if (!statsWanted()) return;

        StringBuilder sb = new StringBuilder();
        sb.append(context.getString(R.string.perf_overlay_streamdetails, initialWidth + "x" + initialHeight, totalFps)).append('\n');
        sb.append(context.getString(R.string.perf_overlay_decoder, decoder)).append('\n');
        sb.append(context.getString(R.string.perf_overlay_incomingfps, receivedFps)).append('\n');
        sb.append(context.getString(R.string.perf_overlay_renderingfps, renderedFps)).append('\n');
        sb.append(context.getString(R.string.perf_overlay_netdrops, lossPercent)).append('\n');
        sb.append(context.getString(R.string.perf_overlay_netlatency, (int) (rttInfo >> 32), (int) rttInfo)).append('\n');
        sb.append(context.getString(R.string.perf_overlay_dectime, decodeTimeMs));
        perfListener.onPerfUpdate(sb.toString());

        // Frame generation: the game's own rate and the shown one ("60.0 / 120.0 FPS")
        float[] frameGenRates = stage != null ? stage.takeFrameGenRates() : null;
        com.limelight.shell.StreamStats snapshot = new com.limelight.shell.StreamStats(
                initialWidth, initialHeight, totalFps, receivedFps, renderedFps,
                "PyroWave", (videoFormat & MoonBridge.VIDEO_FORMAT_MASK_10BIT) != 0, decoder,
                stage != null ? stage.getScaleDescription() : null, lossPercent,
                (int) (rttInfo >> 32), (int) rttInfo, decodeTimeMs, processingTimeMs,
                hostFrames > 0 ? stats[PyroWaveRenderer.STAT_HOST_LATENCY_MIN] / 10f : -1f,
                hostFrames > 0 ? stats[PyroWaveRenderer.STAT_HOST_LATENCY_MAX] / 10f : -1f,
                hostFrames > 0 ? stats[PyroWaveRenderer.STAT_HOST_LATENCY_TOTAL] / 10f / hostFrames : -1f,
                realtimeNetData, stats[PyroWaveRenderer.STAT_ONE_PERCENT_LOW_FPS_X100] / 100f, backlog,
                stage != null ? stage.getSharpenCost() : null, linkMonitor.reading(),
                stage != null ? stage.getFrameQueueStats() : null, null, vrrActive,
                frameGenRates != null ? frameGenRates[0] : -1f, frameGenRates != null ? frameGenRates[1] : -1f);
        snapshot.setAudio(com.limelight.binding.audio.SurroundAuto.getReading());
        snapshot.setMeasurements(new com.limelight.shell.StreamMeasurements(
                gpuFrames > 0 ? gpuFrames / seconds : -1f, -1f, -1f, -1f, clientMs, -1f, -1f, -1f,
                streamDisplay().getRefreshRate(), null, null, null, null,
                stage != null ? stage.getGenerationGpuMs() : null, null, diagBitrateKbps, null));
        perfListener.onPerfStats(snapshot);
    }

    /**
     * Whether the picture is on the output stage's own P010 layer (DelosOutput.ownsPictureLayer): a screenshot then reads the stage's
     * frame ([readScreenshot]) instead of copying the stream window, which holds only a black frame under that layer.
     */
    public boolean screenshotFromStage() {
        DelosOutput stage = output;
        return stage != null && stage.ownsPictureLayer();
    }

    /** The output stage's newest frame for a screenshot (DelosOutput.capturePicture); null without a stage. */
    public void readScreenshot(java.util.function.Consumer<com.limelight.utils.StreamScreenshot.StagePicture> result) {
        DelosOutput stage = output;
        if (stage != null) stage.capturePicture(result);
        else result.accept(null);
    }

    /** The companion screen of a dual-screen device shows the frame rate and the latency, whether the overlay is on or not. */
    private volatile boolean companionStats;

    public void setCompanionStats(boolean shown) {
        if (companionStats == shown) return;
        companionStats = shown;
        updateLiveStats();
    }

    /** Whether somebody looks at the statistics now: the overlay or the companion screen. */
    private boolean statsWanted() {
        return prefs.enablePerfOverlay || companionStats;
    }

    /** After the overlay or the companion screen came or went. The diagnostics recorder keeps its independent lifetime. */
    public void updateLiveStats() {
        boolean enabled = statsWanted();
        synchronized (codecRecoveryMonitor) {
            // The stage timestamps (DELOS output present times, frame queue) start with the overlay too; they stay once running
            if (enabled && latency == null) {
                latency = new LatencyStages();
                DelosOutput stage = output;
                if (stage != null) stage.setLatencyStages(latency);
            }
            if (enabled && pacingStats == null && isPhaseOrFastVsync()) pacingStats = new PacingStats();
            if (abRecorder != null || pyroWave != null || stopping || enabled == (abFrames != null)) return;
            AbFrames frames = enabled ? withPresentEstimate(new AbFrames()) : null;
            if (frames != null) frames.drain(System.nanoTime());
            abFrames = frames;
            updateFrameRenderedListener();
        }
    }

    /** Whether the stream runs with variable refresh rate active; the statistics panel then marks it. */
    public void setVrrActive(boolean active) {
        vrrActive = active;
    }

    /** The rate the stream's plan asks of the display ({@link StreamDisplayPlanner#surfaceFrameRate}), before the decoder is set up. */
    public void setPlannedSurfaceRate(float rate) {
        plannedSurfaceRate = rate;
    }

    private volatile float plannedSurfaceRate;

    /** Delos diagnostics: what the stream was asked for, set by DelosStreamActivity before the connection starts. */
    public void setStreamDiagnostics(int bitrateKbps, boolean metered, boolean chroma444Requested) {
        diagBitrateKbps = bitrateKbps;
        diagMetered = metered;
        diagChroma444Requested = chroma444Requested;
    }

    private int diagBitrateKbps = -1;
    private boolean diagMetered;
    private volatile boolean vrrActive;
    private boolean diagChroma444Requested;
    private static final String DIAG_TAG = "DelosPyroDiag";

    private String diagChromaNegotiated() {
        return (videoFormat & MoonBridge.VIDEO_FORMAT_MASK_YUV444) != 0 ? "4:4:4" : "4:2:0";
    }

    private void logPyroWaveStreamStart() {
        // The UDP receive buffer is sized and read back inside moonlight-common-c (VideoStream.c logs "video
        // receive buffer is N KB of M KB requested" only when clamped) and is not exposed to the app.
        String line = String.format(java.util.Locale.US,
                "start: bitrate=%d kbps (metered=%b) chroma requested=%s negotiated=%s videoFormat=0x%X "
                        + "%dx%d@%d directSubmit=%b pyroWaveCapable=%b hdr10=%b rcvbuf=not exposed by common-c",
                diagBitrateKbps, diagMetered, diagChroma444Requested ? "4:4:4" : "4:2:0", diagChromaNegotiated(),
                videoFormat, initialWidth, initialHeight, targetFps, directSubmit, PyroWaveRenderer.isAvailable(),
                (videoFormat & MoonBridge.VIDEO_FORMAT_MASK_10BIT) != 0);
        if (BuildConfig.DEBUG) android.util.Log.i(DIAG_TAG, line);
        DiagLog.i(DIAG_TAG, line);
    }

    /** The diagnostic log (docs/DIAGNOSTICS.md) gets the periodic line this often; logcat of a debug build gets every one. */
    private static final long DIAG_LOG_INTERVAL_MS = 30_000;
    private long diagLogLastMs = -DIAG_LOG_INTERVAL_MS;

    private void logPyroWaveDiag(long[] stats, PyroWaveBacklog b, float seconds, float receivedFps,
                                 float renderedFps, float netKb) {
        long nowMs = SystemClock.elapsedRealtime();
        boolean toDiagLog = nowMs - diagLogLastMs >= DIAG_LOG_INTERVAL_MS;
        if (!BuildConfig.DEBUG && !toDiagLog) return;
        String line = String.format(java.util.Locale.US,
                "in=%.1f out=%.1f fps rx=%.0f KB/s bitrate=%d kbps chroma=%s | stall avg/max %.2f/%.2f ms | "
                        + "age@submit avg/max %.2f/%.2f ms | recv->present avg/max %.2f/%.2f ms | "
                        + "partial %.1f/s skipped %.1f/s lostFrames %d | waits prevFrame %.2f acquire %.2f "
                        + "submit+present %.2f ms | gpuDecode %.2f ms | output %s | %s",
                receivedFps, renderedFps, netKb, diagBitrateKbps, diagChromaNegotiated(),
                b.stallAvgMs, b.stallMaxMs, b.submitAgeAvgMs, b.submitAgeMaxMs, b.presentAgeAvgMs, b.presentAgeMaxMs,
                b.partialPerSecond, b.skippedPerSecond, stats[PyroWaveRenderer.STAT_LOST_FRAMES],
                b.fenceWaitAvgMs, b.acquireWaitAvgMs, b.submitPresentAvgMs,
                stats[PyroWaveRenderer.STAT_GPU_DECODE_FRAMES] > 0
                        ? stats[PyroWaveRenderer.STAT_GPU_DECODE_TOTAL_US] / 1000f
                                / stats[PyroWaveRenderer.STAT_GPU_DECODE_FRAMES] : 0f,
                output != null ? "DELOS stage" : "window", PyroWavePresentInfo.describe(stats));
        if (BuildConfig.DEBUG) android.util.Log.i(DIAG_TAG, line);
        if (toDiagLog) {
            diagLogLastMs = nowMs;
            DiagLog.i(DIAG_TAG, line);
        }
    }

    // All streaming input/output/buffer owners must call this function regularly.
    private boolean doCodecRecoveryIfRequired(int quiescenceFlag) {
        // NB: We cannot check 'stopping' here because we could end up bailing in a partially
        // quiesced state that will cause the quiesced threads to never wake up.
        if (codecRecoveryType.get() == CR_RECOVERY_TYPE_NONE) {
            // Common case
            return false;
        }

        // We need some sort of recovery, so quiesce all threads before starting that
        synchronized (codecRecoveryMonitor) {
            awaitLaunchSurfaceChange();
            if (choreographerHandlerThread == null) {
                // If we have no choreographer thread, we can just mark that as quiesced right now.
                codecRecoveryThreadQuiescedFlags |= CR_FLAG_CHOREOGRAPHER;
            }

            codecRecoveryThreadQuiescedFlags |= quiescenceFlag;

            // Reserve one recovery owner before dropping the monitor for exceptional EGL detach.
            if (codecRecoveryThreadQuiescedFlags == CR_FLAG_ALL && !codecRecoveryInProgress) {
                codecRecoveryInProgress = true;
                launchSurfaceChangeInProgress = true;
            } else {
                while (codecRecoveryType.get() != CR_RECOVERY_TYPE_NONE) {
                    try { codecRecoveryMonitor.wait(1000); }
                    catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
                }
                return true;
            }
        }

        try {
            DirectLaunchArrival arrival = directLaunchArrival;
            if (arrival != null && arrival.isRedirected() && arrival.getError() != null) {
                // The codec still owns OES here. Detach its EGL output before resetting to direct.
                arrival.detachForCodecRecovery();
            }
            synchronized (codecRecoveryMonitor) {
                nanoPacer.reset();
                // The held buffer dies with the flush/reset; the renderer thread is quiesced and holds no reference
                phaseLock.reset();
                phaseHeldIndex = -1;
                refreshRelease.reset();
                AbFrames ab = abFrames;
                if (ab != null) ab.forgetPending();
                if (useAsyncCodec) asyncCodec.quiesceAndRelease(videoDecoder, asyncRelease);
                // Input and output buffers are invalidated by stop() and reset().
                nextInputBuffer = null;
                nextInputBufferIndex = -1;
                outputBufferQueue.clear();

                // If we just need a flush, do so now with all threads quiesced.
                if (codecRecoveryType.get() == CR_RECOVERY_TYPE_FLUSH) {
                    LimeLog.warning("Flushing decoder");
                    try {
                        videoDecoder.flush();
                        if (useAsyncCodec) { asyncCodec.resumeAfterFlush(); videoDecoder.start(); }
                        codecRecoveryType.set(CR_RECOVERY_TYPE_NONE);
                    } catch (IllegalStateException e) {
                        LimeLog.warning(describeDecoderFailure("flush for codec recovery", e));
                        e.printStackTrace();

                        // Something went wrong during the restart, let's use a bigger hammer
                        // and try a reset instead.
                        codecRecoveryType.set(CR_RECOVERY_TYPE_RESTART);
                    }
                }

                // We don't count flushes as codec recovery attempts
                if (codecRecoveryType.get() != CR_RECOVERY_TYPE_NONE) {
                    codecRecoveryAttempts++;
                    LimeLog.info("Codec recovery attempt: "+codecRecoveryAttempts+" ("+codecRecoveryReason+")");
                }

                // For "recoverable" exceptions, and for a restart Delos asked for (see codecRecoveryReason),
                // we can just stop, reconfigure, and restart.
                if (codecRecoveryType.get() == CR_RECOVERY_TYPE_RESTART) {
                    LimeLog.warning("Trying to restart decoder: "+codecRecoveryReason);
                    try {
                        detachAsyncCodec();
                        decoderStarted = false;
                        videoDecoder.stop();
                        configureAndStartDecoder(configuredFormat);
                        codecRecoveryType.set(CR_RECOVERY_TYPE_NONE);
                    } catch (IllegalArgumentException e) {
                        e.printStackTrace();

                        // Our Surface is probably invalid, so just stop
                        stopping = true;
                        codecRecoveryType.set(CR_RECOVERY_TYPE_NONE);
                    } catch (IllegalStateException e) {
                        LimeLog.warning(describeDecoderFailure("restart for codec recovery", e));
                        e.printStackTrace();

                        // Something went wrong during the restart, let's use a bigger hammer
                        // and try a reset instead.
                        codecRecoveryType.set(CR_RECOVERY_TYPE_RESET);
                    }
                }

                // For "non-recoverable" exceptions on L+, we can call reset() to recover
                // without having to recreate the entire decoder again.
                if (codecRecoveryType.get() == CR_RECOVERY_TYPE_RESET) {
                    LimeLog.warning("Trying to reset decoder: "+codecRecoveryReason);
                    try {
                        detachAsyncCodec();
                        decoderStarted = false;
                        videoDecoder.reset();
                        configureAndStartDecoder(configuredFormat);
                        codecRecoveryType.set(CR_RECOVERY_TYPE_NONE);
                    } catch (IllegalArgumentException e) {
                        e.printStackTrace();

                        // Our Surface is probably invalid, so just stop
                        stopping = true;
                        codecRecoveryType.set(CR_RECOVERY_TYPE_NONE);
                    } catch (IllegalStateException e) {
                        LimeLog.warning(describeDecoderFailure("reset for codec recovery", e));
                        e.printStackTrace();

                        // Something went wrong during the reset, we'll have to resort to
                        // releasing and recreating the decoder now.
                    }
                }

                // If we _still_ haven't managed to recover, go for the nuclear option and just
                // throw away the old decoder and reinitialize a new one from scratch.
                if (codecRecoveryType.get() == CR_RECOVERY_TYPE_RESET) {
                    LimeLog.warning("Trying to recreate decoder: "+codecRecoveryReason);
                    detachAsyncCodec();
                    decoderStarted = false;
                    videoDecoder.release();

                    try {
                        int err = initializeDecoder(true);
                        if (err != 0) {
                            throw new IllegalStateException("Decoder reset failed: " + err);
                        }
                        codecRecoveryType.set(CR_RECOVERY_TYPE_NONE);
                    } catch (IllegalArgumentException e) {
                        e.printStackTrace();

                        // Our Surface is probably invalid, so just stop
                        stopping = true;
                        codecRecoveryType.set(CR_RECOVERY_TYPE_NONE);
                    } catch (IllegalStateException e) {
                        // If we failed to recover after all of these attempts, just crash
                        if (!reportedCrash) {
                            reportedCrash = true;
                            crashListener.notifyCrash(e);
                        }
                        throw new RendererException(this, e);
                    }
                }

                // Wake all quiesced threads and allow them to begin work again
                codecRecoveryThreadQuiescedFlags = 0;
                codecRecoveryMonitor.notifyAll();
            }
        } catch (RuntimeException e) {
            synchronized (codecRecoveryMonitor) {
                stopping = true;
                codecRecoveryType.set(CR_RECOVERY_TYPE_NONE);
                if (!reportedCrash) {
                    reportedCrash = true;
                    crashListener.notifyCrash(e);
                }
            }
            throw e;
        } finally {
            synchronized (codecRecoveryMonitor) {
                codecRecoveryInProgress = false;
                launchSurfaceChangeInProgress = false;
                codecRecoveryThreadQuiescedFlags = 0;
                codecRecoveryMonitor.notifyAll();
            }
        }

        return true;
    }

    private static String recoveryTypeName(int type) {
        switch (type) {
            case CR_RECOVERY_TYPE_NONE: return "none";
            case CR_RECOVERY_TYPE_FLUSH: return "flush";
            case CR_RECOVERY_TYPE_RESTART: return "restart";
            case CR_RECOVERY_TYPE_RESET: return "reset";
            default: return String.valueOf(type);
        }
    }

    /**
     * Delos: one log line with everything known about a decoder failure: the exception (for a CodecException its
     * diagnostic info, error code and whether it is transient or recoverable), the codec call it came from, and
     * what the decoder and its output were doing at that moment (issue #80).
     */
    private String describeDecoderFailure(String during, IllegalStateException e) {
        StringBuilder line = new StringBuilder(384);
        if (e instanceof CodecException) {
            CodecException codecExc = (CodecException) e;
            line.append("CodecException during ").append(during)
                    .append(": diagnosticInfo=").append(codecExc.getDiagnosticInfo())
                    .append(", errorCode=").append(codecExc.getErrorCode())
                    .append(", transient=").append(codecExc.isTransient())
                    .append(", recoverable=").append(codecExc.isRecoverable())
                    .append(", message=").append(codecExc.getMessage());
        }
        else {
            line.append(e.getClass().getSimpleName()).append(" during ").append(during)
                    .append(": ").append(e.getMessage());
        }

        String decoderName;
        try {
            MediaCodec decoder = videoDecoder;
            decoderName = decoder != null ? decoder.getName() : "<none>";
        } catch (RuntimeException nameUnavailable) {
            decoderName = "<unavailable>";
        }
        DirectLaunchArrival arrival = directLaunchArrival;
        long hdrModeChangeMs = lastHdrModeChangeMs;
        line.append(" | decoder=").append(decoderName)
                .append(", videoFormat=0x").append(Integer.toHexString(videoFormat))
                .append(", ").append(initialWidth).append('x').append(initialHeight).append('@').append(refreshRate)
                .append(", started=").append(decoderStarted)
                .append(", asyncCodec=").append(useAsyncCodec)
                .append(", output=").append(output != null ? "DELOS output" :
                        arrival != null && arrival.isRedirected() ? "stream arrival" : "direct")
                .append(", hdrMode=").append(outputHdrActive)
                .append(", hdrMetadata=").append(currentHdrMetadata != null)
                .append(", lastHdrModeChange=").append(hdrModeChangeMs != 0 ?
                        (SystemClock.uptimeMillis() - hdrModeChangeMs) + " ms ago" : "never")
                .append(", pendingRecovery=").append(recoveryTypeName(codecRecoveryType.get()))
                .append(" (").append(codecRecoveryReason).append(')')
                .append(", recoveryAttempts=").append(codecRecoveryAttempts)
                .append(", framesIn=").append(numFramesIn)
                .append(", framesOut=").append(numFramesOut)
                .append(", lastInputPtsUs=").append(lastTimestampUs);
        return line.toString();
    }

    // Returns true if the exception is transient. 'during' names the codec call that threw, for the log.
    private boolean handleDecoderException(String during, IllegalStateException e) {
        // Eat decoder exceptions if we're in the process of stopping
        if (stopping) {
            return false;
        }

        if (e instanceof CodecException) {
            CodecException codecExc = (CodecException) e;

            if (codecExc.isTransient()) {
                // We'll let transient exceptions go
                LimeLog.warning(describeDecoderFailure(during, e));
                return true;
            }

            LimeLog.severe(describeDecoderFailure(during, e));

            // We can attempt a recovery or reset at this stage to try to start decoding again
            if (codecRecoveryAttempts < CR_MAX_TRIES) {
                codecRecoveryReason = "CodecException during " + during;
                // If the exception is non-recoverable or we already require a reset, perform a reset.
                // If we have no prior unrecoverable failure, we will try a restart instead.
                if (codecExc.isRecoverable()) {
                    if (codecRecoveryType.compareAndSet(CR_RECOVERY_TYPE_NONE, CR_RECOVERY_TYPE_RESTART)) {
                        LimeLog.info("Decoder requires restart for recoverable CodecException");
                        e.printStackTrace();
                    }
                    else if (codecRecoveryType.compareAndSet(CR_RECOVERY_TYPE_FLUSH, CR_RECOVERY_TYPE_RESTART)) {
                        LimeLog.info("Decoder flush promoted to restart for recoverable CodecException");
                        e.printStackTrace();
                    }
                    else if (codecRecoveryType.get() != CR_RECOVERY_TYPE_RESET && codecRecoveryType.get() != CR_RECOVERY_TYPE_RESTART) {
                        throw new IllegalStateException("Unexpected codec recovery type: " + codecRecoveryType.get());
                    }
                }
                else if (!codecExc.isRecoverable()) {
                    if (codecRecoveryType.compareAndSet(CR_RECOVERY_TYPE_NONE, CR_RECOVERY_TYPE_RESET)) {
                        LimeLog.info("Decoder requires reset for non-recoverable CodecException");
                        e.printStackTrace();
                    }
                    else if (codecRecoveryType.compareAndSet(CR_RECOVERY_TYPE_FLUSH, CR_RECOVERY_TYPE_RESET)) {
                        LimeLog.info("Decoder flush promoted to reset for non-recoverable CodecException");
                        e.printStackTrace();
                    }
                    else if (codecRecoveryType.compareAndSet(CR_RECOVERY_TYPE_RESTART, CR_RECOVERY_TYPE_RESET)) {
                        LimeLog.info("Decoder restart promoted to reset for non-recoverable CodecException");
                        e.printStackTrace();
                    }
                    else if (codecRecoveryType.get() != CR_RECOVERY_TYPE_RESET) {
                        throw new IllegalStateException("Unexpected codec recovery type: " + codecRecoveryType.get());
                    }
                }

                // The recovery will take place when all threads reach doCodecRecoveryIfRequired().
                return false;
            }
        }
        else {
            // IllegalStateException was primarily used prior to the introduction of CodecException.
            // Recovery from this requires a full decoder reset.
            //
            // NB: CodecException is an IllegalStateException, so we must check for it first.
            LimeLog.severe(describeDecoderFailure(during, e));
            if (codecRecoveryAttempts < CR_MAX_TRIES) {
                codecRecoveryReason = "IllegalStateException during " + during;
                if (codecRecoveryType.compareAndSet(CR_RECOVERY_TYPE_NONE, CR_RECOVERY_TYPE_RESET)) {
                    LimeLog.info("Decoder requires reset for IllegalStateException");
                    e.printStackTrace();
                }
                else if (codecRecoveryType.compareAndSet(CR_RECOVERY_TYPE_FLUSH, CR_RECOVERY_TYPE_RESET)) {
                    LimeLog.info("Decoder flush promoted to reset for IllegalStateException");
                    e.printStackTrace();
                }
                else if (codecRecoveryType.compareAndSet(CR_RECOVERY_TYPE_RESTART, CR_RECOVERY_TYPE_RESET)) {
                    LimeLog.info("Decoder restart promoted to reset for IllegalStateException");
                    e.printStackTrace();
                }
                else if (codecRecoveryType.get() != CR_RECOVERY_TYPE_RESET) {
                    throw new IllegalStateException("Unexpected codec recovery type: " + codecRecoveryType.get());
                }

                return false;
            }
        }

        // Only throw if we're not in the middle of codec recovery
        if (codecRecoveryType.get() == CR_RECOVERY_TYPE_NONE) {
            //
            // There seems to be a race condition with decoder/surface teardown causing some
            // decoders to to throw IllegalStateExceptions even before 'stopping' is set.
            // To workaround this while allowing real exceptions to propagate, we will eat the
            // first exception. If we are still receiving exceptions 3 seconds later, we will
            // throw the original exception again.
            //
            if (initialException != null) {
                // This isn't the first time we've had an exception processing video
                if (SystemClock.uptimeMillis() - initialExceptionTimestamp >= EXCEPTION_REPORT_DELAY_MS) {
                    // It's been over 3 seconds and we're still getting exceptions. Throw the original now.
                    if (!reportedCrash) {
                        reportedCrash = true;
                        crashListener.notifyCrash(initialException);
                    }
                    throw initialException;
                }
            }
            else {
                // This is the first exception we've hit
                initialException = new RendererException(this, e);
                initialExceptionTimestamp = SystemClock.uptimeMillis();
            }
        }

        // Not transient
        return false;
    }

    @Override
    public void doFrame(long frameTimeNanos) {
        // Do nothing if we're stopping
        if (stopping) {
            return;
        }

        frameTimeNanos -= activity.getWindowManager().getDefaultDisplay().getAppVsyncOffsetNanos();

        // Don't render unless a new frame is due. This prevents microstutter when streaming
        // at a frame rate that doesn't match the display (such as 60 FPS on 120 Hz).
        long actualFrameTimeDeltaNs = frameTimeNanos - lastRenderedFrameTimeNanos;
        long expectedFrameTimeDeltaNs = 800000000 / refreshRate; // within 80% of the next frame
        if (actualFrameTimeDeltaNs >= expectedFrameTimeDeltaNs) {
            // Render up to one frame when in frame pacing mode.
            //
            // NB: Since the queue limit is 2, we won't starve the decoder of output buffers
            // by holding onto them for too long. This also ensures we will have that 1 extra
            // frame of buffer to smooth over network/rendering jitter.
            Integer nextOutputBuffer = outputBufferQueue.poll();
            if (nextOutputBuffer != null) {
                try {
                    final long releaseNs = System.nanoTime();
                    final long timestampNs;
                    if (preferLowerDelays) {
                        // LFR: present at the next vsync instead of the scheduled frame time
                        timestampNs = releaseNs;
                        releaseWithPolicy(nextOutputBuffer, releaseNs);
                    } else {
                        timestampNs = frameTimeNanos;
                        videoDecoder.releaseOutputBuffer(nextOutputBuffer, frameTimeNanos);
                    }
                    int meta = nextOutputBuffer & (QUEUED_META - 1);
                    released(queuedPtsUs[meta], queuedDequeueNs[meta], releaseNs, timestampNs);

                    lastRenderedFrameTimeNanos = frameTimeNanos;
                    activeWindowVideoStats.totalFramesRendered++;
                    frameTimes.add(System.nanoTime());
                } catch (IllegalStateException ignored) {
                    try {
                        // Try to avoid leaking the output buffer by releasing it without rendering
                        videoDecoder.releaseOutputBuffer(nextOutputBuffer, false);
                    } catch (IllegalStateException e) {
                        // This will leak nextOutputBuffer, but there's really nothing else we can do
                        e.printStackTrace();
                        handleDecoderException("releaseOutputBuffer (Choreographer frame)", e);
                    }
                }
            }
        }

        // Attempt codec recovery even if we have nothing to render right now. Recovery can still
        // be required even if the codec died before giving any output.
        doCodecRecoveryIfRequired(CR_FLAG_CHOREOGRAPHER);

        // Request another callback for next frame
        Choreographer.getInstance().postFrameCallback(this);
    }

    private void startChoreographerThread() {
        final boolean phaseLocked = prefs.framePacing == PreferenceConfiguration.FRAME_PACING_PHASE_LOCK;
        final boolean refreshGrid = releasesAtRefresh();
        if (prefs.framePacing != PreferenceConfiguration.FRAME_PACING_BALANCED && !phaseLocked && !refreshGrid) {
            // Not using Choreographer in this pacing mode
            return;
        }

        // We use a separate thread to avoid any main thread delays from delaying rendering
        choreographerHandlerThread = new HandlerThread("Video - Choreographer", Process.THREAD_PRIORITY_URGENT_DISPLAY);
        choreographerHandlerThread.start();

        // Start the frame callbacks
        choreographerHandler = new Handler(choreographerHandlerThread.getLooper());
        choreographerHandler.post(new Runnable() {
            @Override
            public void run() {
                if (refreshGrid) {
                    refreshFrameCallback = new RefreshFrameCallback();
                    Choreographer.getInstance().postFrameCallback(refreshFrameCallback);
                } else if (!phaseLocked) {
                    Choreographer.getInstance().postFrameCallback(MediaCodecDecoderRenderer.this);
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    PhaseLockVsyncCallback callback = new PhaseLockVsyncCallback();
                    phaseVsyncCallback = callback;
                    Choreographer.getInstance().postVsyncCallback(callback);
                } else {
                    phaseFrameCallback = new PhaseLockFrameCallback();
                    Choreographer.getInstance().postFrameCallback(phaseFrameCallback);
                }
            }
        });
    }

    /**
     * Balanced, Smoothest video and Balanced with FPS limit release each frame as it leaves the codec, with a render timestamp
     * for its refresh (#173); false for the other modes and for the presentation before #173 (the A/B's legacy run).
     */
    private boolean releasesAtRefresh() {
        if (legacyPacing) return false;
        int mode = prefs.framePacing;
        return mode == PreferenceConfiguration.FRAME_PACING_BALANCED || mode == PreferenceConfiguration.FRAME_PACING_MAX_SMOOTHNESS
                || mode == PreferenceConfiguration.FRAME_PACING_CAP_FPS;
    }

    /** The render-time release's refresh grid (#173): the callback's vsync plus a period, the display's latch deadline before it. */
    private final class RefreshFrameCallback implements Choreographer.FrameCallback {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (stopping) return;
            android.view.Display display = streamDisplay();
            long periodNs = displayPeriodNs(display);
            long presentNs = PhaseLockDriver.legacyPresentationNs(frameTimeNanos, display.getAppVsyncOffsetNanos(), periodNs);
            refreshRelease.publish(presentNs, PhaseLockDriver.legacyDeadlineNs(presentNs, display.getPresentationDeadlineNanos()), periodNs);
            doCodecRecoveryIfRequired(CR_FLAG_CHOREOGRAPHER);
            Choreographer.getInstance().postFrameCallback(this);
        }
    }

    private static final long PHASE_IDLE_WAIT_NS = 16_666_667L;
    private static final long PHASE_FRAME_WAIT_MAX_US = 50_000L;

    @SuppressWarnings("deprecation")
    private android.view.Display streamDisplay() {
        return activity.getWindowManager().getDefaultDisplay();
    }

    private static long displayPeriodNs(android.view.Display display) {
        float hz = display.getRefreshRate();
        return hz > 1f ? (long) (1_000_000_000.0 / hz) : PHASE_IDLE_WAIT_NS;
    }

    /** The DELOS output's frame-to-swap time, 0 for direct output. */
    private long outputWorkNs() {
        DelosOutput current = output;
        return current != null ? (long) (current.getFrameToSwapMs() * 1_000_000f) : 0L;
    }

    private boolean isPhaseOrFastVsync() {
        return prefs.framePacing == PreferenceConfiguration.FRAME_PACING_PHASE_LOCK ||
                prefs.framePacing == PreferenceConfiguration.FRAME_PACING_FAST_VSYNC;
    }

    /** Choreographer thread, after a refresh was published: wake a renderer thread waiting for it, take part in recovery. */
    private void afterPhaseLockRefresh() {
        Thread renderer = rendererThread;
        if (renderer != null) LockSupport.unpark(renderer);
        doCodecRecoveryIfRequired(CR_FLAG_CHOREOGRAPHER);
    }

    /** Phase lock refreshes without FrameData (before Android 13): the callback's vsync plus a period, the display's deadline. */
    private final class PhaseLockFrameCallback implements Choreographer.FrameCallback {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (stopping) return;
            android.view.Display display = streamDisplay();
            long periodNs = displayPeriodNs(display);
            long presentNs = PhaseLockDriver.legacyPresentationNs(frameTimeNanos, display.getAppVsyncOffsetNanos(), periodNs);
            phaseLock.publishRefresh(presentNs,
                    PhaseLockDriver.legacyDeadlineNs(presentNs, display.getPresentationDeadlineNanos()), periodNs);
            afterPhaseLockRefresh();
            Choreographer.getInstance().postFrameCallback(this);
        }
    }

    /** Phase lock refreshes from the platform's frame timelines: expected presentation and deadline per timeline. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private final class PhaseLockVsyncCallback implements Choreographer.VsyncCallback {
        private final long[] presentNs = new long[8];
        private final long[] deadlineNs = new long[8];

        @Override
        public void onVsync(@NonNull Choreographer.FrameData data) {
            if (stopping) return;
            Choreographer.FrameTimeline[] timelines = data.getFrameTimelines();
            long preferredVsyncId = data.getPreferredFrameTimeline().getVsyncId();
            int count = Math.min(timelines.length, presentNs.length);
            int preferred = 0;
            for (int i = 0; i < count; i++) {
                presentNs[i] = timelines[i].getExpectedPresentationTimeNanos();
                deadlineNs[i] = timelines[i].getDeadlineNanos();
                if (timelines[i].getVsyncId() == preferredVsyncId) preferred = i;
            }
            phaseLock.publishTimelines(presentNs, deadlineNs, count, preferred, displayPeriodNs(streamDisplay()), outputWorkNs());
            afterPhaseLockRefresh();
            Choreographer.getInstance().postVsyncCallback(this);
        }
    }

    /**
     * One Phase lock step on the renderer thread: take every decoded frame that is ready (the newest is held, older
     * ones are dropped), ask the model under its lock, then release or wait outside it. A parked refresh waits in the
     * codec for a frame until its latest drawing time; a held frame waits (parked thread, no spin) until the
     * Choreographer thread publishes the next refresh; with neither, the codec is waited on as in the other modes.
     */
    private void phaseLockStep(BufferInfo info) {
        final long stepNs = System.nanoTime();
        if (useAsyncCodec) asyncCodec.drainNoRenderReleaseQueue(videoDecoder, asyncRelease);
        int index;
        while ((index = dequeueOutput(info, 0)) >= 0 || index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
            holdPhaseLockOutput(info, index);
        }
        final PhaseLockDriver.Snapshot decision = phaseSnapshot;
        phaseLock.decide(phaseHeldIndex >= 0, outputWorkNs(), decision);
        switch (decision.action) {
            case DRAW:
                releasePhaseLocked(decision, stepNs);
                break;
            case WAIT_FRAME: {
                long remainingNs = decision.latestNs - System.nanoTime();
                if (remainingNs > 0) {
                    int timeoutUs = (int) Math.min((remainingNs + 999) / 1000, PHASE_FRAME_WAIT_MAX_US);
                    holdPhaseLockOutput(info, dequeueOutput(info, timeoutUs));
                }
                break;
            }
            default:
                if (phaseHeldIndex >= 0) {
                    LockSupport.parkNanos(this, decision.periodNs > 0 ? decision.periodNs : PHASE_IDLE_WAIT_NS);
                } else {
                    holdPhaseLockOutput(info, dequeueOutput(info, getOutputDequeueTimeoutUs()));
                }
        }
    }

    /** A dequeue result: a frame becomes the held one (the previous one is dropped), a format change is applied. */
    private void holdPhaseLockOutput(BufferInfo info, int index) {
        if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
            handleOutputFormatChanged();
            return;
        }
        if (index < 0) return;
        final long nowNs = System.nanoTime();
        numFramesOut++;
        int previous = phaseHeldIndex;
        phaseHeldIndex = index;
        phaseHeldPtsUs = info.presentationTimeUs;
        phaseHeldDequeueNs = nowNs;
        phaseLock.onFrameDequeued(nowNs);
        abDecoded(info.presentationTimeUs, nowNs);
        if (previous >= 0) {
            videoDecoder.releaseOutputBuffer(previous, false);
            PacingStats stats = pacingStats;
            if (stats != null) stats.onDrop();
            abSkipped();
        }
    }

    /** Releases the held frame for the decided refresh, outside the phase-lock state lock, and measures the work. */
    private void releasePhaseLocked(PhaseLockDriver.Snapshot decision, long stepNs) {
        final int index = phaseHeldIndex;
        final long ptsUs = phaseHeldPtsUs;
        final long dequeueNs = phaseHeldDequeueNs;
        phaseHeldIndex = -1;
        final long releaseNs = System.nanoTime();
        videoDecoder.releaseOutputBuffer(index, decision.releaseTimestampNs);
        final long doneNs = System.nanoTime();
        released(ptsUs, dequeueNs, releaseNs, decision.releaseTimestampNs);
        // From the frame (or the wake-up for its refresh) to the release's return: the budget a refresh must leave
        if (!decision.forced) phaseLock.onReleased(doneNs - Math.max(dequeueNs, stepNs));
        PacingStats stats = pacingStats;
        if (stats != null) stats.onRelease(ptsUs, dequeueNs, decision.forced ? doneNs : decision.targetNs, doneNs, decision.periodNs);
        recordPacing(dequeueNs);
        activeWindowVideoStats.totalFramesRendered++;
        frameTimes.add(doneNs);
        updateDecodeLatencyStats(ptsUs, dequeueNs);
    }

    private void startRendererThread()
    {
        rendererThread = new Thread() {
            @Override
            public void run() {
                // Boost thread priority to reduce decoding latency
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY);
                LatencyThreads.register(android.os.Process.myTid());

                BufferInfo info = new BufferInfo();
                int tryAgainStreak = 0;
                while (!stopping) {
                    try {
                        // Delos: Phase lock (#115) owns its own dequeue, wait and release
                        if (prefs.framePacing == PreferenceConfiguration.FRAME_PACING_PHASE_LOCK) {
                            phaseLockStep(info);
                            continue;
                        }

                        // Latency mode: show the newest decoded frame as soon as it is ready
                        if (prefs.framePacing == PreferenceConfiguration.FRAME_PACING_MIN_LATENCY &&
                                renderNewestFrameNow(info)) {
                            continue;
                        }

                        // Try to output a frame
                        if (useAsyncCodec) asyncCodec.drainNoRenderReleaseQueue(videoDecoder, asyncRelease);
                        int outIndex = dequeueOutput(info, getOutputDequeueTimeoutUs());
                        if (outIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                            // Short backoff before polling again
                            tryAgainStreak++;
                            outIndex = dequeueOutput(info, tryAgainStreak <= 2 ? 250 : 500);
                        } else {
                            tryAgainStreak = 0;
                        }

                        if (outIndex >= 0) {
                            long presentationTimeUs = info.presentationTimeUs;
                            int lastIndex = outIndex;
                            // When the newest frame left the codec: stamped before any pacer wait or
                            // release, so the decode statistics do not include time spent pacing.
                            long dequeueNs = System.nanoTime();
                            abDecoded(presentationTimeUs, dequeueNs);

                            numFramesOut++;

                            // Render the latest frame now unless legacy Balanced queues it for the Choreographer callback
                            final boolean atRefresh = releasesAtRefresh();
                            if (prefs.framePacing != PreferenceConfiguration.FRAME_PACING_BALANCED || atRefresh) {
                                // Get the last output buffer in the queue
                                while ((outIndex = dequeueOutput(info, 0)) >= 0) {
                                    videoDecoder.releaseOutputBuffer(lastIndex, false);
                                    PacingStats dropStats = pacingStats;
                                    if (dropStats != null) dropStats.onDrop();
                                    abSkipped();

                                    numFramesOut++;

                                    lastIndex = outIndex;
                                    presentationTimeUs = info.presentationTimeUs;
                                    dequeueNs = System.nanoTime();
                                    abDecoded(presentationTimeUs, dequeueNs);
                                }

                                if (prefs.framePacing == PreferenceConfiguration.FRAME_PACING_FAST_VSYNC) {
                                    nanoPacer.updatePacingMode(true, streamRate(refreshRate), activity.getWindowManager().getDefaultDisplay().getRefreshRate());
                                    // With the DELOS output the frame is on screen only after the GL thread has processed it: release earlier.
                                    // Balanced's render-time release is not adjusted: the DELOS output draws the frame at once and presents
                                    // it at its timestamp's refresh.
                                    DelosOutput pacingOutput = output;
                                    nanoPacer.setRenderWorkNs(pacingOutput != null ? (long) (pacingOutput.getFrameToSwapMs() * 1_000_000f) : 0L);
                                    nanoLatest.index = lastIndex;
                                    nanoLatest.ptsUs = presentationTimeUs;
                                    nanoLatest.dequeueNs = dequeueNs;
                                    int drained = nanoPacer.waitAndDrainLatest(info, nanoLatest, nanoCallbacks);
                                    numFramesOut += drained;
                                    lastIndex = nanoLatest.index;
                                    presentationTimeUs = nanoLatest.ptsUs;
                                    dequeueNs = nanoLatest.dequeueNs;
                                    // The pacer dropped the older ones while it waited; only the newest one's decode is known
                                    for (int i = 0; i < drained; i++) abSkipped();
                                    if (drained > 0) abDecoded(presentationTimeUs, dequeueNs);
                                    abDecodedUnmeasured(drained - 1);
                                    final long releaseNs = System.nanoTime();
                                    videoDecoder.releaseOutputBuffer(lastIndex, releaseNs);
                                    released(presentationTimeUs, dequeueNs, releaseNs, releaseNs);
                                    PacingStats stats = pacingStats;
                                    if (stats != null) {
                                        for (int i = 0; i < drained; i++) stats.onDrop();
                                        long targetNs = nanoPacer.lastTargetNs();
                                        stats.onRelease(presentationTimeUs, dequeueNs, targetNs != 0L ? targetNs : releaseNs,
                                                releaseNs, displayPeriodNs(streamDisplay()));
                                    }
                                }
                                else if (atRefresh) {
                                    releaseAtRefresh(lastIndex, presentationTimeUs, dequeueNs);
                                }
                                else if (prefs.framePacing == PreferenceConfiguration.FRAME_PACING_MAX_SMOOTHNESS ||
                                        prefs.framePacing == PreferenceConfiguration.FRAME_PACING_CAP_FPS) {
                                    // In max smoothness or cap FPS mode, we want to never drop frames
                                    // Use a PTS that will cause this frame to never be dropped
                                    final long releaseNs = System.nanoTime();
                                    videoDecoder.releaseOutputBuffer(lastIndex, 0);
                                    released(presentationTimeUs, dequeueNs, releaseNs, 0);
                                }
                                else {
                                    // Use a PTS that will cause this frame to be dropped if another comes in within
                                    // the same V-sync period
                                    final long releaseNs = System.nanoTime();
                                    videoDecoder.releaseOutputBuffer(lastIndex, releaseNs);
                                    released(presentationTimeUs, dequeueNs, releaseNs, releaseNs);
                                }

                                recordPacing(dequeueNs);
                                activeWindowVideoStats.totalFramesRendered++;

                                frameTimes.add(System.nanoTime());
                            }
                            else {
                                // For balanced frame pacing case, the Choreographer callback will handle rendering.
                                // We just put all frames into the output buffer queue and let it handle things.

                                // Discard the oldest buffer if we've exceeded our limit.
                                //
                                // NB: We have to do this on the producer side because the consumer may not
                                // run for a while (if there is a huge mismatch between stream FPS and display
                                // refresh rate).
                                if (outputBufferQueue.size() == OUTPUT_BUFFER_QUEUE_LIMIT) {
                                    try {
                                        videoDecoder.releaseOutputBuffer(outputBufferQueue.take(), false);
                                        abSkipped();
                                    } catch (InterruptedException e) {
                                        // We're shutting down, so we can just drop this buffer on the floor
                                        // and it will be reclaimed when the codec is released.
                                        return;
                                    }
                                }

                                // Add this buffer, with what the A/B figures need when the callback releases it
                                int meta = lastIndex & (QUEUED_META - 1);
                                queuedPtsUs[meta] = presentationTimeUs;
                                queuedDequeueNs[meta] = dequeueNs;
                                outputBufferQueue.add(lastIndex);
                            }

                            updateDecodeLatencyStats(presentationTimeUs, dequeueNs);
                        } else if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            handleOutputFormatChanged();
                        }
                    } catch (IllegalStateException e) {
                        handleDecoderException("the renderer thread's output loop", e);
                    } finally {
                        doCodecRecoveryIfRequired(CR_FLAG_RENDER_THREAD);
                    }
                }
            }
        };
        rendererThread.setName("Video - Renderer (MediaCodec)");
        rendererThread.setPriority(Thread.NORM_PRIORITY + 2);
        rendererThread.start();
    }

    /** A release build logs the stage times too when asked: {@code adb shell setprop log.tag.DelosLatency DEBUG}. */
    private static boolean latencyLogged() {
        return android.util.Log.isLoggable(LatencyStages.TAG, android.util.Log.DEBUG);
    }

    /** The once-a-second DelosPacing line (input thread): the shared figures, plus Phase lock's decision counters. */
    private void logPacingWindow(PacingStats pacing) {
        final boolean phaseLocked = prefs.framePacing == PreferenceConfiguration.FRAME_PACING_PHASE_LOCK;
        String extra = null;
        if (phaseLocked) {
            phaseLock.counters(phaseCounters);
            extra = "draws=" + (phaseCounters[PhaseLockDriver.C_DRAWS] - phaseCountersLogged[PhaseLockDriver.C_DRAWS]) +
                    " parks=" + (phaseCounters[PhaseLockDriver.C_PARKS] - phaseCountersLogged[PhaseLockDriver.C_PARKS]) +
                    " expires=" + (phaseCounters[PhaseLockDriver.C_EXPIRES] - phaseCountersLogged[PhaseLockDriver.C_EXPIRES]) +
                    " skipped=" + (phaseCounters[PhaseLockDriver.C_SKIPPED] - phaseCountersLogged[PhaseLockDriver.C_SKIPPED]) +
                    " forced=" + (phaseCounters[PhaseLockDriver.C_FORCED] - phaseCountersLogged[PhaseLockDriver.C_FORCED]) +
                    " work=" + (phaseCounters[PhaseLockDriver.C_WORK_NS] < 0 ? "unmeasured"
                            : PacingStats.ms(phaseCounters[PhaseLockDriver.C_WORK_NS])) +
                    " output->swap=" + PacingStats.ms(outputWorkNs());
            System.arraycopy(phaseCounters, 0, phaseCountersLogged, 0, PhaseLockDriver.C_COUNT);
        }
        android.util.Log.i(PacingStats.TAG, pacing.drainWindow(phaseLocked ? "phase-lock" : "fast-vsync", output == null,
                System.nanoTime(), displayPeriodNs(streamDisplay()), extra));
    }

    /** The pacing stage: from the frame leaving the codec ({@code dequeueNs}) to its release to the output. */
    private void recordPacing(long dequeueNs) {
        LatencyStages stages = latency;
        if (stages != null) stages.record(LatencyStages.PACING, System.nanoTime() - dequeueNs);
    }

    // This stream's frame budget per combination of settings, stored as the device's result when the stream ends (FrameBudget)
    private final FrameBudget.Tally frameBudget = new FrameBudget.Tally();

    /** A statistics window of the DELOS output, kept under the combination the stream runs now (the menu may change it live). */
    private void onBudgetWindow(float seconds, int expected, int missed, boolean supersampling) {
        frameBudget.add(FrameBudget.combination(prefs.fps, upscalerRequested, prefs.upscalerMode, prefs.supersamplingLevel,
                prefs.frameGenMultiplier), seconds, expected, missed, supersampling);
    }

    /** The stream ends: each combination measured long enough becomes the device's result, which the Settings notes read. */
    private void recordFrameBudget() {
        java.util.Map<String, FrameBudget.Verdict> verdicts = frameBudget.verdicts();
        if (verdicts.isEmpty()) return;
        LimeLog.info(frameBudget.describe());
        new com.limelight.shell.settings.FrameBudgetStore(context).record(verdicts);
    }

    /**
     * Latency mode fast path: drains all decoded frames without blocking and renders only
     * the newest one immediately, dropping older ones.
     *
     * @return false if no decoded frame was ready
     */
    private boolean renderNewestFrameNow(BufferInfo info) {
        int newestIndex = -1;
        long newestPtsUs = 0;
        int index;
        long newestDequeueNs = 0;
        while ((index = dequeueOutput(info, 0)) >= 0) {
            final long nowNs = System.nanoTime();
            if (newestIndex >= 0) {
                // A newer frame is ready, so drop the older one
                videoDecoder.releaseOutputBuffer(newestIndex, false);
                abSkipped();
            }
            newestIndex = index;
            newestPtsUs = info.presentationTimeUs;
            newestDequeueNs = nowNs;
            abDecoded(newestPtsUs, nowNs);
            numFramesOut++;
        }

        if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
            handleOutputFormatChanged();
        }

        if (newestIndex < 0) {
            return false;
        }

        final long releaseNs = System.nanoTime();
        videoDecoder.releaseOutputBuffer(newestIndex, releaseNs);
        released(newestPtsUs, newestDequeueNs, releaseNs, releaseNs);
        activeWindowVideoStats.totalFramesRendered++;
        frameTimes.add(System.nanoTime());
        recordPacing(newestDequeueNs);
        updateDecodeLatencyStats(newestPtsUs, newestDequeueNs);
        return true;
    }

    /**
     * Balanced, Smoothest video and Balanced with FPS limit (#173): the newest decoded frame is released as it leaves the codec,
     * due at once for the next refresh it can make, or for a later one when Balanced's cadence rule says so (RefreshRelease);
     * no frame waits in the app for a Choreographer callback.
     */
    private void releaseAtRefresh(int index, long ptsUs, long dequeueNs) {
        final boolean balanced = prefs.framePacing == PreferenceConfiguration.FRAME_PACING_BALANCED;
        // Balanced keeps the stream's cadence with one frame of slack (#324): one stream frame is its step
        final int streamFps = streamRate(refreshRate);
        final long frameIntervalNs = balanced && streamFps > 0 ? 1_000_000_000L / streamFps : 0L;
        final long releaseNs = System.nanoTime();
        refreshRelease.decide(releaseNs, balanced ? RefreshRelease.Policy.NEWEST : RefreshRelease.Policy.IN_ORDER,
                frameIntervalNs, refreshDecision);
        videoDecoder.releaseOutputBuffer(index, refreshDecision.timestampNs);
        released(ptsUs, dequeueNs, releaseNs, refreshDecision.timestampNs);
    }

    // The A/B figures (AbFrames); each is a no-op while the measurement is not armed

    /** A frame with this PTS left the codec at {@code dequeueNs}; its PTS is its decode unit's enqueue time (submitDecodeUnit). */
    private void abDecoded(long ptsUs, long dequeueNs) {
        AbFrames ab = abFrames;
        if (ab != null) ab.onDecoded(ptsUs * 1000L, dequeueNs);
    }

    /** {@code count} frames left the codec whose times are not known (Nano Pacer dropped them while it waited). */
    private void abDecodedUnmeasured(int count) {
        AbFrames ab = abFrames;
        if (ab == null) return;
        for (int i = 0; i < count; i++) ab.onDecoded(0, -1);
    }

    private void abSkipped() {
        AbFrames ab = abFrames;
        if (ab != null) ab.onSkipped();
    }

    /**
     * The frame of presentation time {@code ptsUs} was released from {@code releaseNs} until now with render timestamp
     * {@code timestampNs}: Pearl's StreamQp learns which picture that timestamp shows, the A/B measures it.
     */
    private void released(long ptsUs, long dequeueNs, long releaseNs, long timestampNs) {
        // The release call has returned: the frame is handed to the display (or to the output stage)
        final long handedNs = System.nanoTime();
        PearlQuality quality = pearlQuality;
        if (quality != null) quality.qp().released(ptsUs, timestampNs);
        if (output != null) releasedFrames.released(ptsUs, timestampNs);
        abReleased(ptsUs, dequeueNs, releaseNs, handedNs, timestampNs);
    }

    /** The frame was released from {@code releaseNs} until {@code handedNs} with render timestamp {@code timestampNs}. */
    private void abReleased(long ptsUs, long dequeueNs, long releaseNs, long handedNs, long timestampNs) {
        AbFrames ab = abFrames;
        if (ab != null) ab.onReleased(ptsUs, dequeueNs, releaseNs, handedNs, timestampNs);
    }

    private void handleOutputFormatChanged() {
        LimeLog.info("Output format changed");
        outputFormat = videoDecoder.getOutputFormat();
        LimeLog.info("New output format: " + outputFormat);
    }

    private boolean fetchNextInputBuffer() {
        long startTime;
        boolean codecRecovered;

        if (nextInputBuffer != null) {
            // We already have an input buffer
            return true;
        }

        startTime = SystemClock.uptimeMillis();

        try {
            // If we don't have an input buffer index yet, fetch one now
            while (nextInputBufferIndex < 0 && !stopping && (!useAsyncCodec || codecRecoveryType.get() == CR_RECOVERY_TYPE_NONE)) {
                nextInputBufferIndex = dequeueInput(10000);
            }

            // Get the backing ByteBuffer for the input buffer index
            if (nextInputBufferIndex >= 0) {
                // Using the new getInputBuffer() API on Lollipop allows
                // the framework to do some performance optimizations for us
                nextInputBuffer = videoDecoder.getInputBuffer(nextInputBufferIndex);
                if (nextInputBuffer == null) {
                    // According to the Android docs, getInputBuffer() can return null "if the
                    // index is not a dequeued input buffer". I don't think this ever should
                    // happen but if it does, let's try to get a new input buffer next time.
                    nextInputBufferIndex = -1;
                }
            }
        } catch (IllegalStateException e) {
            handleDecoderException("dequeueInputBuffer", e);
            return false;
        } finally {
            codecRecovered = doCodecRecoveryIfRequired(CR_FLAG_INPUT_THREAD);
        }

        // If codec recovery is required, always return false to ensure the caller will request
        // an IDR frame to complete the codec recovery.
        if (codecRecovered) {
            return false;
        }

        int deltaMs = (int)(SystemClock.uptimeMillis() - startTime);

        if (deltaMs >= 20) {
            LimeLog.warning("Dequeue input buffer ran long: " + deltaMs + " ms");
        }

        if (nextInputBuffer == null) {
            // We've been hung for 5 seconds and no other exception was reported,
            // so generate a decoder hung exception
            if (deltaMs >= 5000 && initialException == null) {
                DecoderHungException decoderHungException = new DecoderHungException(deltaMs);
                if (!reportedCrash) {
                    reportedCrash = true;
                    crashListener.notifyCrash(decoderHungException);
                }
                throw new RendererException(this, decoderHungException);
            }

            return false;
        }

        return true;
    }

    @Override
    public void start() {
        LatencyThreads.begin(context, targetFps);
        synchronized (codecRecoveryMonitor) {
            prepareLaunchArrivalBackend();
        }
        if (pyroWave != null) {
            if (StreamAb.getArmed()) abLog(AbMetrics.INSTANCE.line("run: not measured, PyroWave has its own renderer")); // l10n-ignore
            startPyroWaveStatsThread();
            return;
        }
        if (StreamAb.getArmed()) {
            startAb();
        } else if (statsWanted()) {
            abFrames = withPresentEstimate(new AbFrames());
            abFrames.drain(System.nanoTime());
            synchronized (codecRecoveryMonitor) {
                updateFrameRenderedListener();
            }
        }
        startRendererThread();
        startChoreographerThread();
    }

    /** Arms the A/B figures for this stream and logs what it measures (StreamAb, debug builds). */
    private void startAb() {
        AbFrames ab = withPresentEstimate(new AbFrames());
        ab.drain(System.nanoTime());
        abRecorder = new AbRecorder(targetFps, new ProcessCpu(new java.io.File("/proc/self/stat"), 100L), line -> {
            abLog(line);
            return kotlin.Unit.INSTANCE;
        });
        abFrames = ab;
        synchronized (codecRecoveryMonitor) {
            updateFrameRenderedListener();
        }
        String codec = (videoFormat & MoonBridge.VIDEO_FORMAT_MASK_AV1) != 0 ? "AV1"
                : (videoFormat & MoonBridge.VIDEO_FORMAT_MASK_H265) != 0 ? "HEVC" : "H.264";
        abLog(AbMetrics.INSTANCE.line(String.format(java.util.Locale.US, // l10n-ignore
                "run: source=%s framePacing=%s presentation=%s output=%s async=%s lfr=%s %s %dx%d@%d display=%.2fHz", // l10n-ignore
                abSource, StreamAb.framePacingName(prefs.framePacing), legacyPacing ? "legacy" : "new",
                output != null ? "delos" : "direct", useAsyncCodec, preferLowerDelays, codec, initialWidth, initialHeight, targetFps,
                streamDisplay().getRefreshRate())));
    }

    private static void abLog(String line) {
        DiagLog.i("Stream", line);
        android.util.Log.i(AbMetrics.TAG, line);
    }

    private static float statsAverage(StageSummary stage) {
        return stage != null ? stage.avgMs : -1f;
    }

    /** Estimate missed frame opportunities from validated presentation intervals, not display refresh repeats. */
    private static Float statsJudder(float[] intervals, int fps) {
        if (intervals == null || intervals.length < 2 || fps <= 0) return null;
        float duration = 0;
        int missed = 0;
        for (float interval : intervals) {
            duration += interval;
            missed += Math.max(0, Math.round(interval * fps / 1000f) - 1);
        }
        return missed * 1000f / duration;
    }
    /**
     * The input thread's stats flip, about once a second: the A/B window of the frame figures and this window's network figures.
     * Unknown values stay unknown (null), never 0.
     */
    // The compositor's expected presentation per vsync (Android 13+), for render callbacks that only echo the requested time
    private volatile Object presentTimeline;

    private AbFrames withPresentEstimate(AbFrames frames) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            synchronized (this) {
                if (presentTimeline == null) presentTimeline = new PresentTimeline();
            }
            PresentTimeline timeline = (PresentTimeline) presentTimeline;
            frames.presentEstimate = timeline::estimate;
        }
        return frames;
    }

    private void recordAbWindow(AbFrames ab, AbFrames.Window frames) {
        AbRecorder recorder = abRecorder;
        if (recorder == null || frames == null) return;
        recorder.streamRate(streamRate(targetFps));
        VideoStats window = activeWindowVideoStats;
        float seconds = (SystemClock.uptimeMillis() - window.measurementStartTimestamp) / 1000f;
        long rtt = rttInfo.getAsLong();
        AbRecorder.Network network = new AbRecorder.Network(
                seconds > 0 ? Double.valueOf(window.totalFramesReceived / seconds) : null,
                window.totalFrames > 0 ? Double.valueOf(100.0 * window.framesLost / window.totalFrames) : null,
                rtt < 0 ? 0 : (int) (rtt >> 32), rtt < 0 ? 0 : (int) rtt,
                window.framesWithHostProcessingLatency > 0
                        ? Double.valueOf(window.totalHostProcessingLatency / 10.0 / window.framesWithHostProcessingLatency) : null);
        // With direct output the 1 % low of what the display presented, else of the releases
        float presentedLow = ab.presentedOnePercentLowFps();
        recorder.window(frames, network, presentedLow >= 0f ? presentedLow : frameTimes.onePercentLowFps(), System.nanoTime());
    }

    @Override
    public void setFrameTimesAreNanoTime() {
        frameTimesAreNanoTime = true;
    }

    @Override
    public void followArrivalRate() {
        followsArrivalRate = true;
    }

    @Override
    public void askedSize(int width, int height) {
        askedSize = new int[] {width, height};
    }

    /** The rate the stream's frames come at: {@code asked}, or on a console's stream the one that really arrives. */
    private int streamRate(int asked) {
        ArrivalRate rate = arrivalRate;
        return rate != null ? rate.fps() : asked;
    }

    // !!! May be called even if setup()/start() fails !!!
    @Override
    public void prepareForStop() {
        // Let the decoding code know to ignore codec exceptions now
        stopping = true;
        LatencyThreads.end();
        cancelLaunchArrival(null);
        // The A/B summary, once per stream: drops are lost, skipped and unshown frames
        AbFrames ab = abFrames;
        AbRecorder recorder = abRecorder;
        if (ab != null && recorder != null) {
            recorder.summary(globalVideoStats.framesLost + activeWindowVideoStats.framesLost + ab.droppedTotal(), System.nanoTime());
        }

        // Halt the rendering thread
        if (rendererThread != null) {
            rendererThread.interrupt();
        }
        if (pyroWaveStatsThread != null) {
            pyroWaveStatsThread.interrupt();
        }

        // Stop any active codec recovery operations
        synchronized (codecRecoveryMonitor) {
            codecRecoveryType.set(CR_RECOVERY_TYPE_NONE);
            codecRecoveryMonitor.notifyAll();
        }

        Object timeline = presentTimeline;
        if (timeline != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ((PresentTimeline) timeline).stop();

        // Post a quit message to the Choreographer looper (if we have one)
        if (choreographerHandler != null) {
            choreographerHandler.post(new Runnable() {
                @Override
                public void run() {
                    // Don't allow any further messages to be queued
                    choreographerHandlerThread.quit();

                    // Deregister the frame callback (if registered)
                    Choreographer.getInstance().removeFrameCallback(MediaCodecDecoderRenderer.this);
                    if (phaseFrameCallback != null) Choreographer.getInstance().removeFrameCallback(phaseFrameCallback);
                    if (refreshFrameCallback != null) Choreographer.getInstance().removeFrameCallback(refreshFrameCallback);
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && phaseVsyncCallback != null) {
                        Choreographer.getInstance().removeVsyncCallback((Choreographer.VsyncCallback) phaseVsyncCallback);
                    }
                }
            });
        }
    }

    @Override
    public void stop() {
        // May be called already, but we'll call it now to be safe
        prepareForStop();

        if (pyroWave != null) {
            if (pyroWaveStatsThread != null) {
                try {
                    pyroWaveStatsThread.join();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return;
        }

        // Wait for the Choreographer looper to shut down (if we have one)
        if (choreographerHandlerThread != null) {
            try {
                choreographerHandlerThread.join();
            } catch (InterruptedException e) {
                e.printStackTrace();

                // InterruptedException clears the thread's interrupt status. Since we can't
                // handle that here, we will re-interrupt the thread to set the interrupt
                // status back to true.
                Thread.currentThread().interrupt();
            }
        }

        // Wait for the renderer thread to shut down
        try {
            if (rendererThread != null) rendererThread.join();
        } catch (InterruptedException e) {
            e.printStackTrace();

            // InterruptedException clears the thread's interrupt status. Since we can't
            // handle that here, we will re-interrupt the thread to set the interrupt
            // status back to true.
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void cleanup() {
        if (streamCapture != null) { streamCapture.close(); streamCapture = null; }
        PyroWaveRenderer pw;
        DirectLaunchArrival arrival;
        synchronized (codecRecoveryMonitor) {
            awaitLaunchSurfaceChange();
            pw = pyroWave;
            pyroWave = null;
            decoderStarted = false;
            detachAsyncCodec();
            if (videoDecoder != null) {
                videoDecoder.release();
                videoDecoder = null;
            }
            arrival = directLaunchArrival;
            directLaunchArrival = null;
            // A queued switch finds no decoder and ends; one building its stage closes it
            if (outputSwitchExecutor != null) { outputSwitchExecutor.shutdown(); outputSwitchExecutor = null; }
        }
        if (pw != null) pw.destroy();
        // No UI joins: the worker releases GL/SurfaceTexture/HDR and shuts itself down after
        // codec release, even if preparation was still in flight when the surface disappeared.
        if (arrival != null) arrival.onDecoderReleased();
        DelosOutput replaced = outputSwitch.takeRetiring();
        if (replaced != null) replaced.close();
        if (output != null) { output.close(); output = null; }
        recordFrameBudget();
    }

    @Override
    public void setHdrMode(boolean enabled, byte[] hdrMetadata) {
        lastHdrModeChangeMs = SystemClock.uptimeMillis();
        outputHdrActive = enabled;
        DirectLaunchArrival arrival = directLaunchArrival;
        if (arrival != null) arrival.setHdrMode(enabled);
        DelosOutput currentOutput = output;
        if (currentOutput != null) currentOutput.setHdrMode(enabled);
        PyroWaveRenderer pw = pyroWave;
        if (pw != null) {
            // The renderer reads the host's metadata itself
            pw.setHdrMode(enabled);
            return;
        }
        // HDR metadata is only supported in Android 7.0 and later, so don't bother
        // restarting the codec on anything earlier than that.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            if (currentHdrMetadata != null && (!enabled || hdrMetadata == null)) {
                currentHdrMetadata = null;
            }
            else if (enabled && hdrMetadata != null && !Arrays.equals(currentHdrMetadata, hdrMetadata)) {
                currentHdrMetadata = hdrMetadata;
            }
            else {
                // Nothing to do
                return;
            }

            // If we reach this point, we need to restart the MediaCodec instance to
            // pick up the HDR metadata change. This will happen on the next input
            // or output buffer.
            //
            // Delos: this is why a stream that enters HDR restarts its decoder once right after it started
            // (issue #80). The host's HDR mode and mastering metadata arrive on the control stream when the
            // stream is already running, after setup() configured the codec without them, and
            // KEY_HDR_STATIC_INFO is a configure()-time key. No decoder error is involved.

            // HACK: Reset codec recovery attempt counter, since this is an expected "recovery"
            codecRecoveryAttempts = 0;
            codecRecoveryReason = currentHdrMetadata != null ? "HDR metadata from the host changed" :
                    "HDR metadata from the host removed";

            // Promote None/Flush to Restart and leave Reset alone
            if (!codecRecoveryType.compareAndSet(CR_RECOVERY_TYPE_NONE, CR_RECOVERY_TYPE_RESTART)) {
                codecRecoveryType.compareAndSet(CR_RECOVERY_TYPE_FLUSH, CR_RECOVERY_TYPE_RESTART);
            }
        }
    }

    private boolean queueNextInputBuffer(long timestampUs, int codecFlags) {
        boolean codecRecovered;

        try {
            videoDecoder.queueInputBuffer(nextInputBufferIndex,
                    0, nextInputBuffer.position(),
                    timestampUs, codecFlags);

            // Track enqueue time for this PTS
            recordEnqueueTime(timestampUs, System.nanoTime());

            // We need a new buffer now
            nextInputBufferIndex = -1;
            nextInputBuffer = null;
        } catch (IllegalStateException e) {
            if (handleDecoderException("queueInputBuffer", e)) {
                // We encountered a transient error. In this case, just hold onto the buffer
                // (to avoid leaking it), clear it, and keep it for the next frame. We'll return
                // false to trigger an IDR frame to recover.
                nextInputBuffer.clear();
            }
            else {
                // We encountered a non-transient error. In this case, we will simply leak the
                // buffer because we cannot be sure we will ever succeed in queuing it.
                nextInputBufferIndex = -1;
                nextInputBuffer = null;
            }
            return false;
        } finally {
            codecRecovered = doCodecRecoveryIfRequired(CR_FLAG_INPUT_THREAD);
        }

        // If codec recovery is required, always return false to ensure the caller will request
        // an IDR frame to complete the codec recovery.
        if (codecRecovered) {
            return false;
        }

        // Fetch a new input buffer now while we have some time between frames
        // to have it ready immediately when the next frame arrives.
        //
        // We must propagate the return value here in order to properly handle
        // codec recovery happening in fetchNextInputBuffer(). If we don't, we'll
        // never get an IDR frame to complete the recovery process.
        // Async callbacks own the input indices. Do not retain their direct ByteBuffer between
        // frames: a concurrent flush/reset invalidates its native address and a later put() can
        // crash in libc before Java has a chance to throw. Fetch it for the next frame instead.
        return useAsyncCodec || fetchNextInputBuffer();
    }

    private void doProfileSpecificSpsPatching(SeqParameterSet sps) {
        // Some devices benefit from setting constraint flags 4 & 5 to make this Constrained
        // High Profile which allows the decoder to assume there will be no B-frames and
        // reduce delay and buffering accordingly. Some devices (Marvell, Exynos 4) don't
        // like it so we only set them on devices that are confirmed to benefit from it.
        if (sps.profileIdc == 100 && constrainedHighProfile) {
            LimeLog.info("Setting constraint set flags for constrained high profile");
            sps.constraintSet4Flag = true;
            sps.constraintSet5Flag = true;
        }
        else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            // Force the constraints unset otherwise (some may be set by default)
            sps.constraintSet4Flag = false;
            sps.constraintSet5Flag = false;
        }
    }

    @SuppressWarnings("deprecation")
    @Override
    public int submitDecodeUnit(byte[] decodeUnitData, int decodeUnitLength, int decodeUnitType,
                                int frameNumber, int frameType, char frameHostProcessingLatency,
                                long receiveTimeUs, long enqueueTimeUs) {
        if (stopping) {
            // Don't bother if we're stopping
            return MoonBridge.DR_OK;
        }
        StreamCapture capture = streamCapture;
        if (capture != null) capture.write(decodeUnitData, decodeUnitLength, frameNumber, frameType, receiveTimeUs);
        PearlQuality quality = pearlQuality;
        quality.add(frameNumber, decodeUnitLength);
        StreamQp streamQp = quality.qp();
        streamQp.add(decodeUnitData, decodeUnitLength);
        String qpSummary = streamQp.takeSummary(SystemClock.uptimeMillis());
        if (qpSummary != null) LimeLog.info(qpSummary);

        if (lastFrameNumber == 0) {
            activeWindowVideoStats.measurementStartTimestamp = SystemClock.uptimeMillis();
        } else if (frameNumber != lastFrameNumber && frameNumber != lastFrameNumber + 1) {
            // We can receive the same "frame" multiple times if it's an IDR frame.
            // In that case, each frame start NALU is submitted independently.
            activeWindowVideoStats.framesLost += frameNumber - lastFrameNumber - 1;
            activeWindowVideoStats.totalFrames += frameNumber - lastFrameNumber - 1;
            activeWindowVideoStats.frameLossEvents++;
        }

        // Once per frame: a keyframe's parameter sets come with its number and time
        ArrivalRate rate = arrivalRate;
        if (rate != null && lastFrameNumber != frameNumber) rate.arrived(enqueueTimeUs);

        // Reset CSD data for each IDR frame
        if (lastFrameNumber != frameNumber && frameType == MoonBridge.FRAME_TYPE_IDR) {
            vpsBuffers.clear();
            spsBuffers.clear();
            ppsBuffers.clear();
        }

        lastFrameNumber = frameNumber;

        // Flip stats windows roughly every second
        if (SystemClock.uptimeMillis() >= activeWindowVideoStats.measurementStartTimestamp + 1000) {
            // The stage timestamps of the window that just ended; the log line is for debug builds only
            LatencyStages stages = latency;
            LatencyStages.Summary latencySummary = stages != null ? stages.summarize() : null;
            if (latencySummary != null && (BuildConfig.DEBUG || latencyLogged())) android.util.Log.d(LatencyStages.TAG, latencySummary.describe());
            PacingStats pacing = pacingStats;
            if (pacing != null) logPacingWindow(pacing);
            AbFrames frameAb = abFrames;
            AbFrames.Window frameWindow = frameAb != null ? frameAb.drain(System.nanoTime()) : null;
            // The output stage's client time of this window (#191); taken every window so the next starts empty
            DelosOutput windowOutput = output;
            float stageClientMs = windowOutput != null ? windowOutput.takeClientTimeMs() : -1f;
            StreamReceiveWindow.Sample receive = statsReceive.drain(
                    SystemClock.uptimeMillis() - activeWindowVideoStats.measurementStartTimestamp);
            if (statsWanted()) {
                VideoStats lastTwo = new VideoStats();
                lastTwo.add(lastWindowVideoStats);
                lastTwo.add(activeWindowVideoStats);
                VideoStatsFps fps = lastTwo.getFps();
                String decoder;

                if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_H264) != 0) {
                    decoder = avcDecoder.getName();
                } else if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_H265) != 0) {
                    decoder = hevcDecoder.getName();
                } else if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_AV1) != 0) {
                    decoder = av1Decoder.getName();
                } else {
                    decoder = "(unknown)";
                }

                float decodeTimeMs = lastTwo.totalFramesReceived > 0 ?
                        (float)lastTwo.decoderTimeMs / lastTwo.totalFramesReceived : 0f;
                DelosOutput activeOutput = output;
                float processingTimeMs = activeOutput != null ? activeOutput.getGpuTimeMs() : 0f;
                long rttInfo = this.rttInfo.getAsLong();
                // Delos: measured once for both overlays, in KB per stats window (about a second); -1 if unknown
                float realtimeNetData = measureNetDataKb();
                StringBuilder sb = new StringBuilder();
                if(prefs.enablePerfOverlayLite){
                    if(realtimeNetData>=0){
                        sb.append(context.getString(R.string.perf_overlay_lite_bandwidth) + ": ");
                        if(realtimeNetData>=1000){
                            sb.append(String.format("%.2f", realtimeNetData/1024f) +"M/s\t ");
                        }else{
                            sb.append(String.format("%.2f", realtimeNetData) +"K/s\t ");
                        }
                    }
                    sb.append(context.getString(R.string.perf_overlay_lite_network_decoding_delay) + ": ");
                    sb.append(context.getString(R.string.perf_overlay_lite_net,(int)(rttInfo >> 32)));
                    sb.append(" / ");
                    sb.append(context.getString(R.string.perf_overlay_lite_dectime,decodeTimeMs));
                    sb.append("\t");
                    sb.append(context.getString(R.string.perf_overlay_lite_packet_loss) + ": ");
                    sb.append(context.getString(R.string.perf_overlay_lite_netdrops,(float)lastTwo.framesLost / lastTwo.totalFrames * 100));
                    sb.append("\t FPS: ");
                    sb.append(context.getString(R.string.perf_overlay_lite_fps, fps.totalFps));
                }else{
                    // If GPU renders the frames, the render FPS is the actual drawn and visible fps for the user
                    sb.append(context.getString(R.string.perf_overlay_streamdetails, initialWidth + "x" + initialHeight, fps.totalFps));
                    sb.append('\n');
                    sb.append(context.getString(R.string.perf_overlay_decoder, decoder)).append('\n');
                    sb.append(context.getString(R.string.perf_overlay_incomingfps, fps.receivedFps)).append('\n');
                    sb.append(context.getString(R.string.perf_overlay_renderingfps, fps.renderedFps)).append('\n');
                    sb.append(context.getString(R.string.perf_overlay_netdrops,
                            (float)lastTwo.framesLost / lastTwo.totalFrames * 100)).append('\n');
                    if(realtimeNetData>=0){
                        sb.append(context.getString(R.string.perf_overlay_lite_bandwidth) + ": ");
                        if(realtimeNetData>=1000){
                            sb.append(String.format("%.2f", realtimeNetData/1024f) +"M/s\n");
                        }else{
                            sb.append(String.format("%.2f", realtimeNetData) +"K/s\n");
                        }
                    }
                    sb.append(context.getString(R.string.perf_overlay_netlatency,
                            (int)(rttInfo >> 32), (int)rttInfo)).append('\n');
                    if (lastTwo.framesWithHostProcessingLatency > 0) {
                        sb.append(context.getString(R.string.perf_overlay_hostprocessinglatency,
                                (float)lastTwo.minHostProcessingLatency / 10,
                                (float)lastTwo.maxHostProcessingLatency / 10,
                                (float)lastTwo.totalHostProcessingLatency / 10 / lastTwo.framesWithHostProcessingLatency)).append('\n');
                    }
                    sb.append(context.getString(R.string.perf_overlay_dectime, decodeTimeMs));
                }
                perfListener.onPerfUpdate(sb.toString());
                // Delos: the same numbers for the Delos statistics panel
                boolean hostLatency = lastTwo.framesWithHostProcessingLatency > 0;
                // Frame generation: the game's own rate and the shown one ("60.0 / 120.0 FPS")
                float[] frameGenRates = output != null ? output.takeFrameGenRates() : null;
                com.limelight.shell.StreamStats snapshot = new com.limelight.shell.StreamStats(
                        initialWidth, initialHeight, fps.totalFps, fps.receivedFps, fps.renderedFps,
                        (videoFormat & MoonBridge.VIDEO_FORMAT_MASK_AV1) != 0 ? "AV1" : (videoFormat & MoonBridge.VIDEO_FORMAT_MASK_H265) != 0 ? "HEVC" : "H.264",
                        (videoFormat & MoonBridge.VIDEO_FORMAT_MASK_10BIT) != 0, decoder,
                        output != null ? output.getScaleDescription() : null,
                        lastTwo.totalFrames > 0 ? (float) lastTwo.framesLost / lastTwo.totalFrames * 100 : -1f,
                        (int) (rttInfo >> 32), (int) rttInfo, decodeTimeMs, processingTimeMs,
                        hostLatency ? (float) lastTwo.minHostProcessingLatency / 10 : -1f,
                        hostLatency ? (float) lastTwo.maxHostProcessingLatency / 10 : -1f,
                        hostLatency ? (float) lastTwo.totalHostProcessingLatency / 10 / lastTwo.framesWithHostProcessingLatency : -1f,
                        realtimeNetData, frameTimes.onePercentLowFps(), null,
                        output != null ? output.getSharpenCost() : null, null,
                        output != null ? output.getFrameQueueStats() : null,
                        latencySummary != null ? latencySummary.stage(LatencyStages.AVAILABLE_TO_PRESENT) : null,
                        vrrActive,
                        frameGenRates != null ? frameGenRates[0] : -1f, frameGenRates != null ? frameGenRates[1] : -1f);
                snapshot.setAudio(com.limelight.binding.audio.SurroundAuto.getReading());
                if (frameWindow != null && frameWindow.durationNs > 0) {
                    // DELOS output: the display's own present times (EGL timestamps) instead of the MediaCodec render callback
                    DisplayTimestampTracker.PresentWindow presents = activeOutput != null ? activeOutput.takePresentWindow() : null;
                    float[] intervals = presents != null ? presents.intervalsMs() : frameAb.presentIntervals();
                    StageSummary drawQueue = latencySummary != null ? latencySummary.stage(LatencyStages.AVAILABLE_TO_DRAW) : null;
                    snapshot.setMeasurements(new com.limelight.shell.StreamMeasurements(
                            frameWindow.decoded * 1e9f / frameWindow.durationNs,
                            statsAverage(frameWindow.decode), statsAverage(frameWindow.frameWait),
                            statsAverage(frameWindow.handOff),
                            // The client part of the total latency (#191): the complete frame until its release, or with the
                            // output stage until the stage's present of its picture, returned
                            windowOutput != null ? stageClientMs : statsAverage(frameWindow.completeToHandOff),
                            presents != null ? presents.lowFps() : frameAb.presentedOnePercentLowFps(),
                            receive.rateMbps(), receive.jitterMs(),
                            streamDisplay().getRefreshRate(), intervals,
                            // With DELOS Tide the measured presents are the game's pictures, at the game's own rate
                            statsJudder(intervals, frameGenRates != null && frameGenRates[0] > 0f ? Math.round(frameGenRates[0]) : streamRate(targetFps)),
                            // Boxed on both sides: a float on one would unbox the other side's null and crash
                            presents != null ? (drawQueue != null ? Float.valueOf(drawQueue.avgMs) : null) : Float.valueOf(statsAverage(frameWindow.queue)),
                            presents != null ? (presents.renderMs() >= 0f ? Float.valueOf(presents.renderMs()) : null)
                                    : Float.valueOf(statsAverage(frameWindow.renderSync)),
                            activeOutput != null ? activeOutput.getGenerationGpuMs() : null, null, diagBitrateKbps, null));
                }
                perfListener.onPerfStats(snapshot);
            }
            if (frameAb != null) recordAbWindow(frameAb, frameWindow);
            globalVideoStats.add(activeWindowVideoStats);
            lastWindowVideoStats.copy(activeWindowVideoStats);
            activeWindowVideoStats.clear();
            activeWindowVideoStats.measurementStartTimestamp = SystemClock.uptimeMillis();
        }

        boolean csdSubmittedForThisFrame = false;

        // IDR frames require special handling for CSD buffer submission
        if (frameType == MoonBridge.FRAME_TYPE_IDR) {
            // H264 SPS
            if (decodeUnitType == MoonBridge.BUFFER_TYPE_SPS && (videoFormat & MoonBridge.VIDEO_FORMAT_MASK_H264) != 0) {
                numSpsIn++;

                ByteBuffer spsBuf = ByteBuffer.wrap(decodeUnitData);
                int startSeqLen = decodeUnitData[2] == 0x01 ? 3 : 4;

                // Skip to the start of the NALU data
                spsBuf.position(startSeqLen + 1);

                // The H264Utils.readSPS function safely handles
                // Annex B NALUs (including NALUs with escape sequences)
                SeqParameterSet sps = H264Utils.readSPS(spsBuf);

                // Some decoders rely on H264 level to decide how many buffers are needed
                // Since we only need one frame buffered, we'll set the level as low as we can
                // for known resolution combinations. Reference frame invalidation may need
                // these, so leave them be for those decoders.
                if (!refFrameInvalidationActive && Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                    if (initialWidth <= 720 && initialHeight <= 480 && refreshRate <= 60) {
                        // Max 5 buffered frames at 720x480x60
                        LimeLog.info("Patching level_idc to 31");
                        sps.levelIdc = 31;
                    }
                    else if (initialWidth <= 1280 && initialHeight <= 720 && refreshRate <= 60) {
                        // Max 5 buffered frames at 1280x720x60
                        LimeLog.info("Patching level_idc to 32");
                        sps.levelIdc = 32;
                    }
                    else if (initialWidth <= 1920 && initialHeight <= 1080 && refreshRate <= 60) {
                        // Max 4 buffered frames at 1920x1080x64
                        LimeLog.info("Patching level_idc to 42");
                        sps.levelIdc = 42;
                    }
                    else {
                        // Leave the profile alone (currently 5.0)
                    }
                }

                // TI OMAP4 requires a reference frame count of 1 to decode successfully. Exynos 4
                // also requires this fixup.
                //
                // I'm doing this fixup for all devices because I haven't seen any devices that
                // this causes issues for. At worst, it seems to do nothing and at best it fixes
                // issues with video lag, hangs, and crashes.
                //
                // It does break reference frame invalidation, so we will not do that for decoders
                // where we've enabled reference frame invalidation.
                if (!refFrameInvalidationActive) {
                    LimeLog.info("Patching num_ref_frames in SPS");
                    sps.numRefFrames = 1;
                }

                // GFE 2.5.11 changed the SPS to add additional extensions. Some devices don't like these
                // so we remove them here on old devices unless these devices also support HEVC.
                // See getPreferredColorSpace() for further information.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O &&
                        sps.vuiParams != null &&
                        hevcDecoder == null &&
                        av1Decoder == null) {
                    sps.vuiParams.videoSignalTypePresentFlag = false;
                    sps.vuiParams.colourDescriptionPresentFlag = false;
                    sps.vuiParams.chromaLocInfoPresentFlag = false;
                }

                // Some older devices used to choke on a bitstream restrictions, so we won't provide them
                // unless explicitly whitelisted. For newer devices, leave the bitstream restrictions present.
                if (needsSpsBitstreamFixup || isExynos4 || Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    // The SPS that comes in the current H264 bytestream doesn't set bitstream_restriction_flag
                    // or max_dec_frame_buffering which increases decoding latency on Tegra.

                    // If the encoder didn't include VUI parameters in the SPS, add them now
                    if (sps.vuiParams == null) {
                        LimeLog.info("Adding VUI parameters");
                        sps.vuiParams = new VUIParameters();
                    }

                    // GFE 2.5.11 started sending bitstream restrictions
                    if (sps.vuiParams.bitstreamRestriction == null) {
                        LimeLog.info("Adding bitstream restrictions");
                        sps.vuiParams.bitstreamRestriction = new VUIParameters.BitstreamRestriction();
                        sps.vuiParams.bitstreamRestriction.motionVectorsOverPicBoundariesFlag = true;
                        sps.vuiParams.bitstreamRestriction.maxBytesPerPicDenom = 2;
                        sps.vuiParams.bitstreamRestriction.maxBitsPerMbDenom = 1;
                        sps.vuiParams.bitstreamRestriction.log2MaxMvLengthHorizontal = 16;
                        sps.vuiParams.bitstreamRestriction.log2MaxMvLengthVertical = 16;
                        sps.vuiParams.bitstreamRestriction.numReorderFrames = 0;
                    }
                    else {
                        LimeLog.info("Patching bitstream restrictions");
                    }

                    // Some devices throw errors if maxDecFrameBuffering < numRefFrames
                    sps.vuiParams.bitstreamRestriction.maxDecFrameBuffering = sps.numRefFrames;

                    // These values are the defaults for the fields, but they are more aggressive
                    // than what GFE sends in 2.5.11, but it doesn't seem to cause picture problems.
                    // We'll leave these alone for "modern" devices just in case they care.
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                        sps.vuiParams.bitstreamRestriction.maxBytesPerPicDenom = 2;
                        sps.vuiParams.bitstreamRestriction.maxBitsPerMbDenom = 1;
                    }

                    // log2_max_mv_length_horizontal and log2_max_mv_length_vertical are set to more
                    // conservative values by GFE 2.5.11. We'll let those values stand.
                }
                else if (sps.vuiParams != null) {
                    // Devices that didn't/couldn't get bitstream restrictions before GFE 2.5.11
                    // will continue to not receive them now
                    sps.vuiParams.bitstreamRestriction = null;
                }

                // If we need to hack this SPS to say we're baseline, do so now
                if (needsBaselineSpsHack) {
                    LimeLog.info("Hacking SPS to baseline");
                    sps.profileIdc = 66;
                    savedSps = sps;
                }

                // Patch the SPS constraint flags
                doProfileSpecificSpsPatching(sps);

                // The H264Utils.writeSPS function safely handles
                // Annex B NALUs (including NALUs with escape sequences)
                ByteBuffer escapedNalu = H264Utils.writeSPS(sps, decodeUnitLength);

                // Construct the patched SPS
                byte[] naluBuffer = new byte[startSeqLen + 1 + escapedNalu.limit()];
                System.arraycopy(decodeUnitData, 0, naluBuffer, 0, startSeqLen + 1);
                escapedNalu.get(naluBuffer, startSeqLen + 1, escapedNalu.limit());

                // Batch this to submit together with other CSD per AOSP docs
                spsBuffers.add(naluBuffer);
                return MoonBridge.DR_OK;
            }
            else if (decodeUnitType == MoonBridge.BUFFER_TYPE_VPS) {
                numVpsIn++;

                // Batch this to submit together with other CSD per AOSP docs
                byte[] naluBuffer = new byte[decodeUnitLength];
                System.arraycopy(decodeUnitData, 0, naluBuffer, 0, decodeUnitLength);
                vpsBuffers.add(naluBuffer);
                return MoonBridge.DR_OK;
            }
            // Only the HEVC SPS hits this path (H.264 is handled above)
            else if (decodeUnitType == MoonBridge.BUFFER_TYPE_SPS) {
                numSpsIn++;

                // Batch this to submit together with other CSD per AOSP docs
                byte[] naluBuffer = new byte[decodeUnitLength];
                System.arraycopy(decodeUnitData, 0, naluBuffer, 0, decodeUnitLength);
                spsBuffers.add(naluBuffer);
                return MoonBridge.DR_OK;
            }
            else if (decodeUnitType == MoonBridge.BUFFER_TYPE_PPS) {
                numPpsIn++;

                // Batch this to submit together with other CSD per AOSP docs
                byte[] naluBuffer = new byte[decodeUnitLength];
                System.arraycopy(decodeUnitData, 0, naluBuffer, 0, decodeUnitLength);
                ppsBuffers.add(naluBuffer);
                return MoonBridge.DR_OK;
            }
            else if ((videoFormat & (MoonBridge.VIDEO_FORMAT_MASK_H264 | MoonBridge.VIDEO_FORMAT_MASK_H265)) != 0) {
                // If this is the first CSD blob or we aren't supporting fused IDR frames, we will
                // submit the CSD blob in a separate input buffer for each IDR frame.
                if (!submittedCsd || !fusedIdrFrame) {
                    if (!fetchNextInputBuffer()) {
                        return MoonBridge.DR_NEED_IDR;
                    }

                    // Submit all CSD when we receive the first non-CSD blob in an IDR frame
                    for (byte[] vpsBuffer : vpsBuffers) {
                        nextInputBuffer.put(vpsBuffer);
                    }
                    for (byte[] spsBuffer : spsBuffers) {
                        nextInputBuffer.put(spsBuffer);
                    }
                    for (byte[] ppsBuffer : ppsBuffers) {
                        nextInputBuffer.put(ppsBuffer);
                    }

                    if (!queueNextInputBuffer(0, MediaCodec.BUFFER_FLAG_CODEC_CONFIG)) {
                        return MoonBridge.DR_NEED_IDR;
                    }

                    // Remember that we already submitted CSD for this frame, so we don't do it
                    // again in the fused IDR case below.
                    csdSubmittedForThisFrame = true;

                    // Remember that we submitted CSD globally for this MediaCodec instance
                    submittedCsd = true;

                    if (needsBaselineSpsHack) {
                        needsBaselineSpsHack = false;

                        if (!replaySps()) {
                            return MoonBridge.DR_NEED_IDR;
                        }

                        LimeLog.info("SPS replay complete");
                    }
                }
            }
        }

        if (frameHostProcessingLatency != 0) {
            if (activeWindowVideoStats.minHostProcessingLatency != 0) {
                activeWindowVideoStats.minHostProcessingLatency = (char) Math.min(activeWindowVideoStats.minHostProcessingLatency, frameHostProcessingLatency);
            } else {
                activeWindowVideoStats.minHostProcessingLatency = frameHostProcessingLatency;
            }
            activeWindowVideoStats.framesWithHostProcessingLatency += 1;
        }
        activeWindowVideoStats.maxHostProcessingLatency = (char) Math.max(activeWindowVideoStats.maxHostProcessingLatency, frameHostProcessingLatency);
        activeWindowVideoStats.totalHostProcessingLatency += frameHostProcessingLatency;

        activeWindowVideoStats.totalFramesReceived++;
        statsReceive.record(enqueueTimeUs, decodeUnitLength);
        activeWindowVideoStats.totalFrames++;

        if (!FRAME_RENDER_TIME_ONLY) {
            // Count time from first packet received to enqueue time as receive time
            // We will count DU queue time as part of decoding, because it is directly
            // caused by a slow decoder.
            activeWindowVideoStats.totalTimeMs += (enqueueTimeUs - receiveTimeUs) / 1000;
        }

        if (!fetchNextInputBuffer()) {
            return MoonBridge.DR_NEED_IDR;
        }

        int codecFlags = 0;

        if (frameType == MoonBridge.FRAME_TYPE_IDR) {
            codecFlags |= MediaCodec.BUFFER_FLAG_SYNC_FRAME;

            // If we are using fused IDR frames, submit the CSD with each IDR frame
            if (fusedIdrFrame && !csdSubmittedForThisFrame) {
                for (byte[] vpsBuffer : vpsBuffers) {
                    nextInputBuffer.put(vpsBuffer);
                }
                for (byte[] spsBuffer : spsBuffers) {
                    nextInputBuffer.put(spsBuffer);
                }
                for (byte[] ppsBuffer : ppsBuffers) {
                    nextInputBuffer.put(ppsBuffer);
                }
            }
        }

        // The frame timestamps use an undefined epoch, so normalize them to uptime microseconds (System.nanoTime's clock, so the
        // A/B's decode time is Moonlight's: this enqueue time until the frame leaves the codec)
        if (baseTimestampUs == 0 && !frameTimesAreNanoTime) {
            baseTimestampUs = (System.nanoTime() / 1000) - enqueueTimeUs;
        }

        long timestampUs = baseTimestampUs + enqueueTimeUs;
        if (timestampUs <= lastTimestampUs) {
            // We can't submit multiple buffers with the same timestamp
            // so bump it up by one before queuing
            timestampUs = lastTimestampUs + 1;
        }
        lastTimestampUs = timestampUs;

        numFramesIn++;

        if (decodeUnitLength > nextInputBuffer.limit() - nextInputBuffer.position()) {
            IllegalArgumentException exception = new IllegalArgumentException(
                    "Decode unit length "+decodeUnitLength+" too large for input buffer "+nextInputBuffer.limit());
            if (!reportedCrash) {
                reportedCrash = true;
                crashListener.notifyCrash(exception);
            }
            throw new RendererException(this, exception);
        }

        // Copy data from our buffer list into the input buffer
        nextInputBuffer.put(decodeUnitData, 0, decodeUnitLength);

        if (!queueNextInputBuffer(timestampUs, codecFlags)) {
            return MoonBridge.DR_NEED_IDR;
        }
        // Pearl finds the drawn picture's QP record by this presentation time (StreamQp.drawn)
        streamQp.queued(timestampUs);

        return MoonBridge.DR_OK;
    }

    private boolean replaySps() {
        if (!fetchNextInputBuffer()) {
            return false;
        }

        // Write the Annex B header
        nextInputBuffer.put(new byte[]{0x00, 0x00, 0x00, 0x01, 0x67});

        // Switch the H264 profile back to high
        savedSps.profileIdc = 100;

        // Patch the SPS constraint flags
        doProfileSpecificSpsPatching(savedSps);

        // The H264Utils.writeSPS function safely handles
        // Annex B NALUs (including NALUs with escape sequences)
        ByteBuffer escapedNalu = H264Utils.writeSPS(savedSps, 128);
        nextInputBuffer.put(escapedNalu);

        // No need for the SPS anymore
        savedSps = null;

        // Queue the new SPS
        return queueNextInputBuffer(0, MediaCodec.BUFFER_FLAG_CODEC_CONFIG);
    }

    @Override
    public int getCapabilities() {
        int capabilities = 0;

        // Request the optimal number of slices per frame for this decoder
        capabilities |= MoonBridge.CAPABILITY_SLICES_PER_FRAME(optimalSlicesPerFrame);

        // Enable reference frame invalidation on supported hardware
        if (refFrameInvalidationAvc) {
            capabilities |= MoonBridge.CAPABILITY_REFERENCE_FRAME_INVALIDATION_AVC;
        }
        if (refFrameInvalidationHevc) {
            capabilities |= MoonBridge.CAPABILITY_REFERENCE_FRAME_INVALIDATION_HEVC;
        }
        if (refFrameInvalidationAv1) {
            capabilities |= MoonBridge.CAPABILITY_REFERENCE_FRAME_INVALIDATION_AV1;
        }

        // Enable direct submit on supported hardware
        if (directSubmit) {
            capabilities |= MoonBridge.CAPABILITY_DIRECT_SUBMIT;
        }

        return capabilities;
    }

    public int getAverageEndToEndLatency() {
        if (globalVideoStats.totalFramesReceived == 0) {
            return 0;
        }
        return (int)(globalVideoStats.totalTimeMs / globalVideoStats.totalFramesReceived);
    }

    public int getAverageDecoderLatency() {
        if (globalVideoStats.totalFramesReceived == 0) {
            return 0;
        }
        return (int)(globalVideoStats.decoderTimeMs / globalVideoStats.totalFramesReceived);
    }

    /** Delos: pictures out of the decoder and pictures shown since the start, for the log: read without a lock, so a figure may be one behind. */
    public int[] getDecodedAndShown() {
        return new int[] {numFramesOut, globalVideoStats.totalFramesRendered + activeWindowVideoStats.totalFramesRendered};
    }

    static class DecoderHungException extends RuntimeException {
        private int hangTimeMs;

        DecoderHungException(int hangTimeMs) {
            this.hangTimeMs = hangTimeMs;
        }

        public String toString() {
            String str = "";

            str += "Hang time: "+hangTimeMs+" ms"+ RendererException.DELIMITER;
            str += super.toString();

            return str;
        }
    }

    static class RendererException extends RuntimeException {
        private static final long serialVersionUID = 8985937536997012406L;
        protected static final String DELIMITER = BuildConfig.DEBUG ? "\n" : " | ";

        private String text;

        RendererException(MediaCodecDecoderRenderer renderer, Exception e) {
            this.text = generateText(renderer, e);
        }

        public String toString() {
            return text;
        }

        private String generateText(MediaCodecDecoderRenderer renderer, Exception originalException) {
            String str;

            if (renderer.numVpsIn == 0 && renderer.numSpsIn == 0 && renderer.numPpsIn == 0) {
                str = "PreSPSError";
            }
            else if (renderer.numSpsIn > 0 && renderer.numPpsIn == 0) {
                str = "PrePPSError";
            }
            else if (renderer.numPpsIn > 0 && renderer.numFramesIn == 0) {
                str = "PreIFrameError";
            }
            else if (renderer.numFramesIn > 0 && renderer.outputFormat == null) {
                str = "PreOutputConfigError";
            }
            else if (renderer.outputFormat != null && renderer.numFramesOut == 0) {
                str = "PreOutputError";
            }
            else if (renderer.numFramesOut <= renderer.refreshRate * 30) {
                str = "EarlyOutputError";
            }
            else {
                str = "ErrorWhileStreaming";
            }

            str += "Format: "+String.format("%x", renderer.videoFormat)+DELIMITER;
            str += "AVC Decoder: "+((renderer.avcDecoder != null) ? renderer.avcDecoder.getName():"(none)")+DELIMITER;
            str += "HEVC Decoder: "+((renderer.hevcDecoder != null) ? renderer.hevcDecoder.getName():"(none)")+DELIMITER;
            str += "AV1 Decoder: "+((renderer.av1Decoder != null) ? renderer.av1Decoder.getName():"(none)")+DELIMITER;
            if (renderer.avcDecoder != null) {
                Range<Integer> avcWidthRange = renderer.avcDecoder.getCapabilitiesForType("video/avc").getVideoCapabilities().getSupportedWidths();
                str += "AVC supported width range: "+avcWidthRange+DELIMITER;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    try {
                        Range<Double> avcFpsRange = renderer.avcDecoder.getCapabilitiesForType("video/avc").getVideoCapabilities().getAchievableFrameRatesFor(renderer.initialWidth, renderer.initialHeight);
                        str += "AVC achievable FPS range: "+avcFpsRange+DELIMITER;
                    } catch (IllegalArgumentException e) {
                        str += "AVC achievable FPS range: UNSUPPORTED!"+DELIMITER;
                    }
                }
            }
            if (renderer.hevcDecoder != null) {
                Range<Integer> hevcWidthRange = renderer.hevcDecoder.getCapabilitiesForType("video/hevc").getVideoCapabilities().getSupportedWidths();
                str += "HEVC supported width range: "+hevcWidthRange+DELIMITER;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    try {
                        Range<Double> hevcFpsRange = renderer.hevcDecoder.getCapabilitiesForType("video/hevc").getVideoCapabilities().getAchievableFrameRatesFor(renderer.initialWidth, renderer.initialHeight);
                        str += "HEVC achievable FPS range: " + hevcFpsRange + DELIMITER;
                    } catch (IllegalArgumentException e) {
                        str += "HEVC achievable FPS range: UNSUPPORTED!"+DELIMITER;
                    }
                }
            }
            if (renderer.av1Decoder != null) {
                Range<Integer> av1WidthRange = renderer.av1Decoder.getCapabilitiesForType("video/av01").getVideoCapabilities().getSupportedWidths();
                str += "AV1 supported width range: "+av1WidthRange+DELIMITER;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    try {
                        Range<Double> av1FpsRange = renderer.av1Decoder.getCapabilitiesForType("video/av01").getVideoCapabilities().getAchievableFrameRatesFor(renderer.initialWidth, renderer.initialHeight);
                        str += "AV1 achievable FPS range: " + av1FpsRange + DELIMITER;
                    } catch (IllegalArgumentException e) {
                        str += "AV1 achievable FPS range: UNSUPPORTED!"+DELIMITER;
                    }
                }
            }
            str += "Configured format: "+renderer.configuredFormat+DELIMITER;
            str += "Input format: "+renderer.inputFormat+DELIMITER;
            str += "Output format: "+renderer.outputFormat+DELIMITER;
            str += "Adaptive playback: "+renderer.adaptivePlayback+DELIMITER;
            str += "GL Renderer: "+renderer.glRenderer+DELIMITER;
            //str += "Build fingerprint: "+Build.FINGERPRINT+DELIMITER;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                str += "SOC: "+Build.SOC_MANUFACTURER+" - "+Build.SOC_MODEL+DELIMITER;
                str += "Performance class: "+Build.VERSION.MEDIA_PERFORMANCE_CLASS+DELIMITER;
                /*str += "Vendor params: ";
                List<String> params = renderer.videoDecoder.getSupportedVendorParameters();
                if (params.isEmpty()) {
                    str += "NONE";
                }
                else {
                    for (String param : params) {
                        str += param + " ";
                    }
                }
                str += DELIMITER;*/
            }
            str += "Consecutive crashes: "+renderer.consecutiveCrashCount+DELIMITER;
            str += "RFI active: "+renderer.refFrameInvalidationActive+DELIMITER;
            str += "Using modern SPS patching: "+(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)+DELIMITER;
            str += "Fused IDR frames: "+renderer.fusedIdrFrame+DELIMITER;
            str += "Video dimensions: "+renderer.initialWidth+"x"+renderer.initialHeight+DELIMITER;
            str += "FPS target: "+renderer.refreshRate+DELIMITER;
            str += "Bitrate: "+renderer.prefs.bitrate+" Kbps"+DELIMITER;
            str += "CSD stats: "+renderer.numVpsIn+", "+renderer.numSpsIn+", "+renderer.numPpsIn+DELIMITER;
            str += "Frames in-out: "+renderer.numFramesIn+", "+renderer.numFramesOut+DELIMITER;
            str += "Total frames received: "+renderer.globalVideoStats.totalFramesReceived+DELIMITER;
            str += "Total frames rendered: "+renderer.globalVideoStats.totalFramesRendered+DELIMITER;
            str += "Frame losses: "+renderer.globalVideoStats.framesLost+" in "+renderer.globalVideoStats.frameLossEvents+" loss events"+DELIMITER;
            str += "Average end-to-end client latency: "+renderer.getAverageEndToEndLatency()+"ms"+DELIMITER;
            str += "Average hardware decoder latency: "+renderer.getAverageDecoderLatency()+"ms"+DELIMITER;
            str += "Frame pacing mode: "+renderer.prefs.framePacing+DELIMITER;

            if (originalException instanceof CodecException) {
                CodecException ce = (CodecException) originalException;

                str += "Diagnostic Info: " + ce.getDiagnosticInfo() + DELIMITER;
                str += "Recoverable: " + ce.isRecoverable() + DELIMITER;
                str += "Transient: " + ce.isTransient() + DELIMITER;

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    str += "Codec Error Code: " + ce.getErrorCode() + DELIMITER;
                }
            }

            str += originalException.toString();

            return str;
        }
    }


    /** The refresh rate of the display the stream is on (the generated frames fill its refreshes). */
    private float displayRefreshHz() {
        try {
            android.view.Display display = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ? activity.getDisplay() : null;
            if (display == null) display = activity.getWindowManager().getDefaultDisplay();
            return display.getRefreshRate();
        } catch (RuntimeException e) {
            return 60f;
        }
    }

    private void applySurfaceFrameRate(android.view.Surface surface, int targetFps) {
        if (surface == null) return;
        try {
            // API 30+ supports Surface.setFrameRate; for older, attempt View-based call elsewhere.
            float rate = StreamDisplayPlanner.decoderSurfaceRate(plannedSurfaceRate, targetFps);
            // The same request as StreamSurfaceController's, so the display does not change its mode a second time
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                surface.setFrameRate(rate, android.view.Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                        android.view.Surface.CHANGE_FRAME_RATE_ALWAYS);
            } else if (android.os.Build.VERSION.SDK_INT >= 30) {
                surface.setFrameRate(rate, android.view.Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);
            }
            LimeLog.info("Applied Surface frame rate: " + rate + " Hz for " + targetFps + " fps");
        } catch (Throwable t) {
            // best-effort
        }
    }



    private boolean isMTKDecoderName(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(Locale.ROOT);
        return n.startsWith("c2.mtk") || n.startsWith("omx.mtk");
    }

}
