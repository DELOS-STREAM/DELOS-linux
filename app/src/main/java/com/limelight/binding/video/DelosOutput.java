package com.limelight.binding.video;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.SurfaceTexture;
import android.opengl.*;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Choreographer;
import com.limelight.diag.DiagLog;
import android.view.Surface;
import com.limelight.LimeLog;
import com.limelight.preferences.PearlNet;
import com.limelight.preferences.UpscalerMode;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.FutureTask;
import java.util.function.Supplier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * DELOS output stage. MediaCodec writes an external texture; one pass resolves its crop/
 * rotation into a 2D texture and the official Qualcomm spatial shader upscales it to the view size.
 * All EGL/GL ownership stays on one thread. The SurfaceView, overlays and input geometry stay intact.
 */
public final class DelosOutput implements AutoCloseable, OutputStageSwitch.Stage<Surface> {
    private static final String VERTEX = "#version 310 es\n" +
            "uniform mat4 transform; out highp vec2 uv;\n" +
            "void main(){ vec2 p=vec2(float(gl_VertexID&1),float(gl_VertexID>>1));" +
            "gl_Position=vec4(p*2.0-1.0,0,1); uv=(transform*vec4(p,0,1)).xy; }";
    private static final String COPY = "#version 310 es\n" +
            "#extension GL_OES_EGL_image_external_essl3 : require\n" +
            "precision highp float; in highp vec2 uv; uniform samplerExternalOES source; out vec4 color;" +
            "void main(){color=texture(source,uv);}";
    // The output passes may draw the picture turned for the HDR layer (HdrOutputOrientation); other targets use orient 0
    private static final String UPSCALE_VERTEX = "#version 310 es\n" +
            "layout(location=0) out highp vec4 in_TEXCOORD0; uniform int orient;" +
            "void main(){vec2 p=vec2(float(gl_VertexID&1),float(gl_VertexID>>1)); vec2 q=p*2.0-1.0;" +
            HdrOutputOrientation.GLSL + "gl_Position=vec4(o,0,1); in_TEXCOORD0=vec4(p,0,0);}";
    private final HandlerThread thread = new HandlerThread("Video - DELOS output", android.os.Process.THREAD_PRIORITY_DISPLAY);
    private final Handler handler;
    // Receives the decoder's frame-available callbacks apart from the GL thread so frames queued behind a long
    // draw are counted as they arrive
    private final HandlerThread frameThread = new HandlerThread("Video - DELOS output frames", android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY);
    private final Handler frameHandler;
    private final FrameQueue frameQueue = new FrameQueue();
    private final Runnable drawTask = this::draw;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final Runnable failure;
    // About a second of frames: a replaced surface recovers within it, a broken pipeline never does
    private static final int MAX_CONSECUTIVE_DRAW_FAILURES = 60;
    // Only touched on the DELOS output thread
    private int consecutiveDrawFailures;
    // Sharpen only: the mode number (UpscalerMode.index) of the pass that only sharpens, without scaling
    private static final int SHARPEN_ONLY = UpscalerMode.SHARPEN_ONLY.index();
    // DELOS Pearl, the upscaler (Pearl, #116): made on the GL thread with its first frame
    private Pearl pearl;
    // DELOS Pearl's bit-rate input, measured by the decoder (null for the stream arrival, which never runs Pearl)
    private final PearlQuality pearlQuality;
    // Pearl's steps' inputs of the picture drawn now, and the repeat test before it shows a near-empty frame's previous
    // picture again without frame generation (PearlSteps.PEARL_REUSE_NEAR_EMPTY)
    private final Pearl.Frame pearlFrame = new Pearl.Frame();
    private PictureChange pearlRepeat;
    private final int width, height;
    private volatile float sharpness;
    // The neural model DELOS Pearl runs (the Neural model setting, live)
    private volatile PearlNet pearlNet = PearlNet.DEFAULT;
    private volatile int mode;
    private volatile int supersamplingLevel;
    private volatile boolean supersampling;
    private volatile int activeInternalWidth, activeInternalHeight;
    private volatile int activePresentationWidth, activePresentationHeight;
    private Integer drawnQuality;
    private volatile float gpuTimeMs;
    private volatile float frameToSwapMs;
    // Stage timestamps for measurement (null while off): what the GL thread records and the display timestamps it waits for
    private volatile LatencyStages latencyStages;
    private final DisplayTimestampTracker displayTimestamps = new DisplayTimestampTracker();
    private final DisplayTimestampTracker.Source sdrTimestampSource = DelosOutput::nativeFrameTimestamps;
    private final DisplayTimestampTracker.Source hdrTimestampSource =
            (frameId, out) -> this.hdrOutput != 0 ? nativeHdrFrameTimestamps(this.hdrOutput,(int) frameId,out) : -1;
    private boolean timestampsChecked, sdrTimestamps, statsFrameArmed;
    private long statsFrameArrivalNs;
    // Interpolation (#191): the picture's own display time is measured when the picture itself is shown (the last step), not
    // the interpolated frame on its refresh; its arrival and draw start wait here meanwhile (0: none)
    private boolean deferTiming;
    private long deferredArrivalNs, deferredDrawStartNs;
    // The client time of the total latency (#191): a drawn frame's complete time by its SurfaceTexture timestamp (null: not
    // measured), the complete time of the newest drawn frame whose picture has not been handed to the display yet (GL thread;
    // 0: none) and the window's per-frame figures. Generated DELOS Tide frames are not samples: the picture's present ends it
    private volatile java.util.function.LongUnaryOperator frameCompletion;
    private long pendingCompleteNs;
    private final ClientTime clientTime = new ClientTime();
    // DELOS Tide's waiting anchor (TideAnchorPacer): how long a new picture's anchor waits; the draw start of the picture whose
    // anchor is being presented (0: none); the planned display of a waiting picture (the steps count from it); the fences that end
    // a prepared picture's work and its waiting anchor's (-1: none), with that picture and the anchor's submission; pictures
    // prepared without their anchor (prep= in the frame generation log)
    private final TideAnchorPacer anchorPacer = new TideAnchorPacer();
    private static final long TAG_ANCHOR_DRAWN = 1L;
    private long anchorTakenNs, waitingTargetNs;
    private int preparedFence = -1, shownFence = -1;
    private long preparedFencePicture, shownFencePicture, shownFenceStartNs, preparedPictures;
    private long statsDrawStartNs;
    // Phase lock: present each drawn frame at its buffer timestamp (the target refresh); GL thread only while drawing
    private volatile boolean presentAtFrameTimestamp;
    private long presentTimestampNs;
    // The GPU frames in flight and how they are read; the GPU time per frame they measure (the stat and pacer input)
    private final GpuInFlight gpuInFlight = new GpuInFlight();
    private final GpuInFlight.Fences sdrFences = new GpuInFlight.Fences() {
        @Override public long poll(long handle) { return nativeGpuFenceStatus((int) handle); }
        @Override public void release(long handle) { nativeGpuFenceClose((int) handle); }
    };
    private final GpuInFlight.Fences hdrFences = new GpuInFlight.Fences() {
        @Override public long poll(long handle) { return hdrOutput != 0 ? nativeHdrGpuDone(hdrOutput,(int) handle) : 0; }
        @Override public void release(long handle) { /* the native output closes its own descriptors */ }
    };
    private volatile float gpuWorkMs;
    private final GpuInFlight.WorkSink gpuWorkSink = new GpuInFlight.WorkSink() {
        @Override public void onGpuWork(long ns) {
            gpuWorkMs = DelosOutputPacing.smooth(gpuWorkMs,ns / 1_000_000f);
            frameQueue.recordGpuWork(ns);
        }

        // A picture's present that drew its anchor itself: its work ran from its draw to this fence (TideAnchorPacer)
        @Override public void onTaggedDone(long tag, long takenNs, long startNs, long doneNs) {
            if (tag == TAG_ANCHOR_DRAWN) anchorPacer.anchorDrawn(takenNs,doneNs);
        }
    };
    // The newest frame is held back while the GPU is busy; retried every millisecond until it can be drawn
    private boolean heldFrame, retryPosted;
    private final Runnable retryTask = () -> { retryPosted = false; draw(); };
    private volatile BudgetListener budgetListener;
    private volatile boolean firstFramePresented;
    private int supersamplePresentProgram;
    private int sharpenProgram;
    private SharpenMeter sharpenMeter;
    private final Supplier<String> sharpenDescription = this::describeSharpen;
    // Created for Sharpen only, whose output keeps the stream's size: the surface is not enlarged and the HDR
    // layer is stream-sized. A switch between this and the other modes needs a new renderer (see isSharpenGeometry).
    private final boolean sharpenGeometry;
    private volatile boolean sharpenActive;
    private Context diagnosticContext;
    private final boolean tenBit;
    private volatile boolean hdrActive;
    // How the P010 layer stores the picture: turned to the panel's orientation for a live switch's stage, which never runs the
    // stream arrival (its pass draws unturned)
    private HdrOutputOrientation outputOrientation = HdrOutputOrientation.LEGACY;
    private long hdrOutput;
    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext context = EGL14.EGL_NO_CONTEXT;
    private EGLSurface window = EGL14.EGL_NO_SURFACE;
    private SurfaceTexture texture;
    private Surface decoderSurface;
    private int externalTexture, colorTexture, framebuffer, copyProgram;
    private int supersampleTexture, supersampleFramebuffer, supersampleWidth, supersampleHeight;
    private int maxTextureSize;
    private final float[] transform = new float[16];
    private final int[] size = new int[1];
    private int outputWidth, outputHeight;
    private final boolean arrivalOnly;
    // A live output switch builds the stage without its window output: the codec leaves the window first (OutputStageSwitch)
    private final boolean attachLater;
    // The window the output attaches to later (the arrival's and a live switch's), null for one attached from the start
    private Surface outputSurface;
    // HDR attached by a live switch: the child layer's presents left before the window under it is cleared (0: none pending)
    private int parentClearAfter;
    // Run once on the GL thread when the first picture is presented (a live switch then closes the stage this one replaced)
    private volatile Runnable firstPresentListener;
    private int hdrTargetWidth, hdrTargetHeight;
    private EGLConfig eglConfig;
    private EGLSurface pbuffer = EGL14.EGL_NO_SURFACE;
    private boolean outputAttached;
    private volatile float arrivalProgress = -1f;
    private volatile boolean arrivalReady, arrivalComplete;
    private volatile String arrivalError;
    private final float[] arrivalPose = new float[LaunchArrival.POSE_FLOATS];
    private ArrivalGlPass arrival;
    private int arrivalPresentProgram, arrivalSharpenProgram;
    private Runnable arrivalCompletionListener;
    private Choreographer choreographer;
    private boolean arrivalFrameScheduled, arrivalReconstructionDirty, hdrFrameAcquired;
    private int hdrFramebuffer;
    private final Choreographer.FrameCallback arrivalTick = this::onArrivalTick;
    private final Runnable arrivalStateChange = this::updateArrivalState;
    private final AtomicBoolean arrivalStatePending = new AtomicBoolean();
    // Frame generation (Tide): the multiplier asked for (1 = off) and the display refresh it fills; GL thread state below
    private volatile int frameGenMultiplier = 1;
    private volatile long displayPeriodNs;
    // The display's current refresh rate (read for every new picture: the rate read when the stage was made can be a passing one)
    private volatile java.util.function.DoubleSupplier displayRefreshHz;
    // HDR: whether the newest picture went out with a planned display time (phase lock): then its steps do too
    private boolean pictureScheduled;
    private volatile Tide frameGen;
    private boolean frameGenUnavailable, frameGenScheduled;
    private long frameGenLogFrames;
    // When the last decoded frame is shown (its requested presentation time): generated steps follow it one refresh apart
    private long lastPresentTargetNs;
    // Display refreshes since the newest picture of the game was presented, the vsync of the first one; steps dropped as late or
    // for a busy GPU
    private int refreshesSinceReal;
    private long realVsyncNs;
    private long frameGenLate, frameGenBusy, frameGenShown, heldPictures, lateHolds;
    // DELOS Tide's counters at the previous statistics window (the frame budget's deltas)
    private long budgetLate, budgetBusy, budgetShown;
    // A new picture waiting for its slot on the game's grid (0: none), and the latest frame callback's vsync
    private long heldPictureSlotNs, lastCallbackVsyncNs;
    // HDR without phase lock: the display refresh the newest interpolated picture was planned for, the base of the game's grid
    // (planHdrPicture; 0: none)
    private long gridRefreshNs;
    // HDR: the newest picture's present sequence; how long a picture takes from its first callback to the display and a generated
    // image from its callback (smoothed); presented images waiting for their display time; refreshes between shown images (log)
    private int realSeq = -1, lastHdrSequence = -1;
    // Whether the newest picture was presented from the draw (its latency is measured; a held one presents from a callback)
    private boolean realFromDraw;
    private long pictureLatencyNs, generatedLatencyNs;
    private final int[] shownSeq = new int[16];
    private final long[] shownVsyncNs = new long[16];
    private int shownHead, shownCount;
    private final long[] shownTimes = new long[3];
    private long lastShownNs;
    private boolean lastShownGenerated;
    private final int[] gapsAfterPicture = new int[6], gapsAfterGenerated = new int[6];
    private final Choreographer.FrameCallback frameGenTick = this::onFrameGenTick;
    // These refer to the latest decoded/reconstructed frame. Display ticks never advance decoding
    // and never rebuild it unless that frame changes.
    private int cachedSource, cachedProgram, cachedWidth, cachedHeight;
    private int cachedSampledWidth, cachedSampledHeight, cachedQuality;
    private boolean cachedReconstruction;
    private int copyTransformLocation, copySourceLocation;
    private final android.util.SparseArray<ProgramUniforms> programUniforms = new android.util.SparseArray<>();
    private DelosOutputDimensions.Plan dimensionsPlan;
    private int plannedWidth, plannedHeight, plannedSupersamplingLevel;
    // What the cached picture was drawn with: a repeated frame reuses it only while these hold (renderedQuality -1: none yet)
    private int renderedQuality = -1;
    private float renderedSharpness;
    private boolean renderedHdr;
    // Frame generation with supersampling: the supersampled picture resampled to the display, which Tide works on
    private int generationTexture, generationFramebuffer, generationProgram, generationWidth, generationHeight;

    private static final class ProgramUniforms {
        final int viewport, strength, enabled, source, hdr, orient;
        ProgramUniforms(int program) {
            viewport = GLES31.glGetUniformLocation(program,"ViewportInfo[0]");
            strength = GLES31.glGetUniformLocation(program,"sharpenStrength");
            enabled = GLES31.glGetUniformLocation(program,"upscalerEnabled");
            source = GLES31.glGetUniformLocation(program,"ps0");
            hdr = GLES31.glGetUniformLocation(program,"hdrMode");
            orient = GLES31.glGetUniformLocation(program,"orient");
        }
    }

    public boolean hasPresentedFrame() {
        return firstFramePresented && !closed.get();
    }

    public static boolean isSupported(Context context) {
        ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        return manager != null && manager.getDeviceConfigurationInfo().reqGlEsVersion >= 0x30001;
    }

    /**
     * {@code attachLater}: built without its window output, for a live switch (OutputStageSwitch): the codec has to leave the
     * window before {@link #attachOutput}; until then the decoded frames are consumed and not shown.
     */
    public static DelosOutput create(Context app, StreamSurfaceHost surfaceHost, Surface output, int width, int height,
                                      PearlQuality pearlQuality, int sharpness, PearlNet pearlNet, int mode,
                                      int supersamplingLevel, boolean tenBit, boolean hdrActive, boolean attachLater, Runnable failure) {
        if (!isSupported(app)) return null;
        DelosOutput renderer = new DelosOutput(width, height, pearlQuality, sharpness, mode, supersamplingLevel,
                tenBit, hdrActive, failure, false, attachLater);
        renderer.pearlNet = pearlNet;
        FutureTask<Void> initialize = new FutureTask<>(() -> {
            renderer.initialize(app, surfaceHost, output);
            return null;
        });
        renderer.handler.post(initialize);
        try {
            initialize.get(8, TimeUnit.SECONDS);
            return renderer;
        } catch (Exception e) {
            LimeLog.warning("DELOS output unavailable; retaining direct rendering: " + e);
            renderer.close();
            return null;
        }
    }

    /** Builds only a pbuffer/decoder producer. The codec must redirect before attaching the output. */
    public static DelosOutput createArrival(Context app, Surface output, int width, int height,
                                             boolean tenBit, boolean hdrActive, Runnable failure) {
        if (!isSupported(app)) throw new IllegalStateException("Stream arrival requires GLES 3.1");
        if (hdrActive && !tenBit) throw new IllegalStateException("HDR arrival requires ten-bit FP16/P010 output");
        DelosOutput renderer = new DelosOutput(width,height,null,0,0,1,tenBit,hdrActive,failure,true,false);
        FutureTask<Void> initialize = new FutureTask<>(() -> { renderer.initialize(app,null,output); return null; });
        renderer.handler.post(initialize);
        try {
            initialize.get(8,TimeUnit.SECONDS);
            return renderer;
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            renderer.close();
            throw new IllegalStateException("Stream arrival initialization failed: " + e,e);
        }
    }

    private DelosOutput(int width, int height, PearlQuality pearlQuality, int sharpness, int mode, int supersamplingLevel,
                         boolean tenBit, boolean hdrActive, Runnable failure, boolean arrivalOnly, boolean attachLater) {
        this.width = width;
        this.pearlQuality = pearlQuality;
        this.sharpenGeometry = !arrivalOnly && mode == SHARPEN_ONLY;
        this.arrivalOnly = arrivalOnly;
        this.attachLater = attachLater;
        this.height = height;
        this.sharpness = Math.max(0, Math.min(100, sharpness)) / 100f;
        this.tenBit = tenBit;
        this.mode = mode;
        this.supersamplingLevel = supersamplingLevel >= 2 ? 2 : 1;
        this.hdrActive = hdrActive;
        this.failure = failure;
        thread.start();
        handler = new Handler(thread.getLooper());
        LatencyThreads.register(thread.getThreadId());
        frameThread.start();
        frameHandler = new Handler(frameThread.getLooper());
    }

    @Override public Surface getDecoderSurface() { return decoderSurface; }
    /** Runs {@code listener} once on the GL thread when this stage presents its first picture (at once if it already has). */
    public void setFirstPresentListener(Runnable listener) {
        handler.post(() -> {
            if (closed.get()) return;
            if (firstFramePresented) listener.run();
            else firstPresentListener = listener;
        });
    }
    /** The last statistics window of the output's frame queue, null before the first or when it is stale. */
    public FrameQueueStats getFrameQueueStats() {
        FrameQueueStats stats = frameQueue.snapshot();
        return stats != null && stats.isFresh(System.nanoTime()) ? stats : null;
    }
    /**
     * Switches the stage timestamps on (a collector) or off (null): the draw path then records its stages and, once
     * the platform reports them, the GPU-done, latch and display-present times of each frame. Off by default; the
     * checks and native calls cost nothing while it is off.
     */
    public void setLatencyStages(LatencyStages stages) { latencyStages = stages; }
    /**
     * How a drawn frame's complete time is found from its SurfaceTexture timestamp (0 when unknown): each frame's client time
     * (#191) then runs from it until the present or swap call of its picture returned.
     */
    public void setFrameCompletion(java.util.function.LongUnaryOperator completion) { frameCompletion = completion; }
    /** The client time of the frames presented since the last call, average in milliseconds; -1 when none was measured. */
    public float takeClientTimeMs() { return clientTime.takeAverageMs(); }
    /** Phase lock: the codec releases each frame with its target refresh as the buffer timestamp; SDR swaps honour it. */
    public void setPresentAtFrameTimestamp(boolean enabled) { presentAtFrameTimestamp = enabled; }
    /**
     * Frame generation: up to [multiplier] frames shown per frame of the game (1 = off) on the display whose current refresh rate
     * [refreshHz] reads; without the driver's frame extrapolation it stays off. Applies from the next decoded frame.
     */
    public void setFrameGeneration(int multiplier, java.util.function.DoubleSupplier refreshHz) {
        frameGenMultiplier = Math.max(1, Math.min(4, multiplier));
        displayRefreshHz = refreshHz;
        updateDisplayPeriod();
    }

    private void updateDisplayPeriod() {
        final java.util.function.DoubleSupplier source = displayRefreshHz;
        final double hz = source != null ? source.getAsDouble() : 0;
        displayPeriodNs = hz > 1 ? (long) (1_000_000_000L / hz) : 0L;
    }
    // The previous reading of takeFrameGenRates
    private Tide rateGenerator;
    private long rateAtNs, ratePictures, rateGenerated;

    /**
     * The game's own frame rate (new pictures, without repeated frames) and the rate shown with the generated frames, per second
     * since the previous call; null while frame generation is not running or on its first reading. Called by the statistics.
     */
    public float[] takeFrameGenRates() {
        final Tide generator = frameGen;
        final long now = System.nanoTime();
        if (generator == null) { rateGenerator = null; return null; }
        final long pictures = generator.pictures(), generated = generator.generated();
        float[] rates = null;
        if (generator == rateGenerator && now > rateAtNs) {
            final float seconds = (now - rateAtNs) / 1e9f;
            final float game = (pictures - ratePictures) / seconds;
            rates = new float[] { game, game + (generated - rateGenerated) / seconds };
        }
        rateGenerator = generator;
        rateAtNs = now;
        ratePictures = pictures;
        rateGenerated = generated;
        return rates;
    }
    /** On the GL thread with the window current: turns on EGL frame timestamps for the SDR window surface. */
    private static boolean enableSdrTimestamps() {
        try {
            System.loadLibrary("moonlight-core");
            return nativeFrameTimestampsEnable();
        } catch (UnsatisfiedLinkError e) {
            return false;
        }
    }
    public void setSharpness(int value) { sharpness = Math.max(0, Math.min(100, value)) / 100f; }
    public void setPearlNet(PearlNet net) { pearlNet = net; }
    public void setMode(int mode) { this.mode = UpscalerMode.fromIndex(mode).index(); }
    public void setSupersamplingLevel(int level) { supersamplingLevel = level >= 2 ? 2 : 1; }
    public boolean isSupersampling() { return supersampling; }
    /** Whether this renderer was built for Sharpen only's stream-sized output, which the other modes cannot use. */
    public boolean isSharpenGeometry() { return sharpenGeometry; }
    /** What the Sharpen only pass cost in the last window, null while that mode is not running. */
    public SharpenCost getSharpenCost() {
        SharpenMeter meter = sharpenMeter;
        return meter != null ? meter.snapshot() : null;
    }
    public String getScaleDescription() {
        if (activeInternalWidth <= 0 || activePresentationWidth <= 0) return null;
        if (sharpenActive) return "Sharpen only: " + activePresentationWidth + " × " + activePresentationHeight;
        if (supersampling) return "Supersampled to: " + activeInternalWidth + " × " + activeInternalHeight;
        return "Upscaled to: " + activePresentationWidth + " × " + activePresentationHeight;
    }
    private String describeSharpen() {
        return "sharpen-only " + width + "x" + height + "->" + outputWidth + "x" + outputHeight
                + " sharpness=" + sharpness + " p010=" + tenBit + " hdr=" + hdrActive;
    }
    /** HDR (BT.2020 PQ) or SDR output; no static metadata goes with it (see delos_hdr_output.cpp). */
    public void setHdrMode(boolean enabled) {
        hdrActive = enabled;
    }

    public boolean isLaunchArrivalReady() { return arrivalReady && arrivalError == null && !closed.get(); }
    public boolean isLaunchArrivalComplete() { return arrivalComplete && arrivalError == null; }
    public String getLaunchArrivalError() { return arrivalError; }

    /** Warm only: the normal DELOS output image remains untouched until progress zero is requested. */
    public void prepareLaunchArrival() {
        if (closed.get()) return;
        handler.post(() -> {
            if (closed.get() || arrival != null || arrivalComplete || arrivalError != null) return;
            try {
                int w = width, h = height;
                if (outputAttached) {
                    if (tenBit) { w = nativeHdrWidth(hdrOutput); h = nativeHdrHeight(hdrOutput); }
                    else {
                        EGL14.eglQuerySurface(display,window,EGL14.EGL_WIDTH,size,0); w=size[0];
                        EGL14.eglQuerySurface(display,window,EGL14.EGL_HEIGHT,size,0); h=size[0];
                    }
                }
                ensureArrival(Math.max(1,w),Math.max(1,h));
                if (tenBit && !arrivalOnly) {
                    arrivalRgbProgram(0);
                    arrivalRgbProgram(2);
                }
                GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER,0);
            } catch (Exception e) { failArrival(e); }
        });
    }

    public void setLaunchArrivalProgress(float progress) {
        if (closed.get()) return;
        if (arrivalComplete && progress >= 0) return;
        if (arrivalError != null && progress >= 0) return;
        float previous = arrivalProgress;
        arrivalProgress = Float.isNaN(progress) ? -1f : Math.min(progress,1f);
        // Coalesce lifecycle changes; ordinary progress updates are just the scalar read by vsync.
        if ((previous < 0 || arrivalProgress < 0 || arrivalProgress >= 1f)
                && arrivalStatePending.compareAndSet(false,true)) handler.post(arrivalStateChange);
    }

    public void setLaunchArrivalCompletionListener(Runnable listener) {
        handler.post(() -> {
            if (closed.get()) return;
            arrivalCompletionListener = listener;
            if (arrivalComplete && listener != null) {
                arrivalCompletionListener = null;
                listener.run();
            }
        });
    }

    public void attachArrivalOutput() {
        runOutputChange(() -> {
            if (!arrivalOnly || outputAttached) return;
            if (tenBit) {
                if (hdrOutput == 0) createHdrOutput(outputSurface);
            }
            else {
                window = EGL14.eglCreateWindowSurface(display,eglConfig,outputSurface,
                        new int[]{EGL14.EGL_NONE},0);
                require(window != EGL14.EGL_NO_SURFACE &&
                        EGL14.eglMakeCurrent(display,window,window,context),"Arrival EGL output attachment");
                EGL14.eglSwapInterval(display,0);
            }
            outputAttached = true;
            updateArrivalState();
        });
    }

    public void detachArrivalOutput() {
        runOutputChange(() -> {
            if (!arrivalOnly || !outputAttached) return;
            stopArrivalTicks();
            outputAttached = false;
            // Keep consuming the decoder producer and retain the HDR child's last identity picture.
            if (!tenBit) {
                require(EGL14.eglMakeCurrent(display,pbuffer,pbuffer,context),"Arrival EGL output detachment");
                require(EGL14.eglDestroySurface(display,window),"Arrival EGL output release");
                window = pbuffer;
            }
        });
    }

    /**
     * Live switch: connects the stage's output to the window once the codec has left it ({@code attachLater}). An HDR stage's
     * layer covers the window from its first picture; the window's own last picture under it is cleared a little later.
     */
    public void attachOutput() {
        runOutputChange(() -> {
            if (arrivalOnly || outputAttached) return;
            if (tenBit) {
                if (hdrOutput == 0) createHdrOutput(outputSurface);
                parentClearAfter = 2;
            } else {
                EGLSurface attached = EGL14.eglCreateWindowSurface(display,eglConfig,outputSurface,new int[]{EGL14.EGL_NONE},0);
                require(attached != EGL14.EGL_NO_SURFACE,"DELOS output attachment");
                if (!EGL14.eglMakeCurrent(display,attached,attached,context)) {
                    EGL14.eglDestroySurface(display,attached);
                    throw new IllegalStateException("DELOS output attachment");
                }
                window = attached;
                EGL14.eglSwapInterval(display,0);
            }
            outputAttached = true;
        });
    }

    /**
     * Live switch: disconnects the stage's output from the window before the codec or another stage takes it; the window keeps
     * its last picture, and an HDR stage's layer stays over it until {@link #close}. Decoded frames that still arrive are consumed.
     */
    public void detachOutput() {
        runOutputChange(() -> {
            if (arrivalOnly || !outputAttached) return;
            outputAttached = false;
            firstPresentListener = null;
            handler.removeCallbacks(retryTask);
            retryPosted = false;
            heldFrame = false;
            if (frameGenScheduled && choreographer != null) choreographer.removeFrameCallback(frameGenTick);
            frameGenScheduled = false;
            heldPictureSlotNs = 0L;
            parentClearAfter = 0;
            if (!tenBit) {
                // Without a pbuffer (no config for both) the context stays current without a surface
                require(EGL14.eglMakeCurrent(display,pbuffer,pbuffer,context),"DELOS output detachment");
                require(EGL14.eglDestroySurface(display,window),"DELOS output release");
                window = pbuffer;
            }
        });
    }

    private void runOutputChange(Runnable action) {
        if (closed.get()) throw new IllegalStateException((arrivalOnly ? "Arrival" : "DELOS output") + " renderer is closed");
        if (Thread.currentThread() == thread) { action.run(); return; }
        FutureTask<Void> change = new FutureTask<>(() -> { action.run(); return null; });
        handler.post(change);
        try { change.get(500,TimeUnit.MILLISECONDS); }
        catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            String message = (arrivalOnly ? "Stream arrival" : "DELOS output") + " surface handover failed: " + e;
            if (arrivalOnly) {
                arrivalError = message;
                // Leave the surface operation queued (especially detach), but stop animation now.
                // An EGL driver call already in progress cannot be forcibly interrupted.
                setLaunchArrivalProgress(-1f);
            }
            throw new IllegalStateException(message,e);
        }
    }

    private void initialize(Context app, StreamSurfaceHost surfaceHost, Surface output) throws Exception {
        System.loadLibrary("moonlight-core");
        diagnosticContext = app.getApplicationContext();
        outputSurface = arrivalOnly || attachLater ? output : null;
        android.view.View streamView = surfaceHost != null ? surfaceHost.getStreamSurface() : null;
        hdrTargetWidth = streamView != null ? streamView.getWidth() : 0;
        hdrTargetHeight = streamView != null ? streamView.getHeight() : 0;
        if (sharpenGeometry) {
            // No enlargement: the HDR layer has the stream's size and SurfaceFlinger scales it to the view
            hdrTargetWidth = width;
            hdrTargetHeight = height;
        }
        if (tenBit && attachLater && streamView != null && streamView.getDisplay() != null) {
            outputOrientation = HdrOutputOrientation.forDisplayRotation(streamView.getDisplay().getRotation());
        }
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        require(EGL14.eglInitialize(display, new int[2], 0, new int[2], 0), "EGL initialize");
        // An SDR stage keeps a pbuffer current while its window is handed over in a live switch (detachOutput)
        int[] attrs = {EGL14.EGL_RED_SIZE,8, EGL14.EGL_GREEN_SIZE,8, EGL14.EGL_BLUE_SIZE,8,
                EGL14.EGL_ALPHA_SIZE,8, EGL14.EGL_SURFACE_TYPE,tenBit ? EGL14.EGL_PBUFFER_BIT :
                        EGL14.EGL_PBUFFER_BIT | EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_RENDERABLE_TYPE,0x40, EGL14.EGL_NONE}; // EGL_OPENGL_ES3_BIT_KHR
        EGLConfig[] configs = new EGLConfig[1];
        int[] count = new int[1];
        boolean pbufferConfig = EGL14.eglChooseConfig(display, attrs,0,configs,0,1,count,0) && count[0]>0;
        if (!pbufferConfig && !tenBit && !arrivalOnly && !attachLater) {
            // No config for both: the stage runs on its window and is detached without a surface (EGL_KHR_surfaceless_context)
            attrs[9] = EGL14.EGL_WINDOW_BIT;
            require(EGL14.eglChooseConfig(display, attrs,0,configs,0,1,count,0) && count[0]>0, "EGL config");
        } else require(pbufferConfig, "EGL config");
        eglConfig = configs[0];
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION,3,EGL14.EGL_NONE},0);
        require(context != EGL14.EGL_NO_CONTEXT, "EGL context");
        if (pbufferConfig) {
            pbuffer = EGL14.eglCreatePbufferSurface(display,configs[0],
                    new int[]{EGL14.EGL_WIDTH,1,EGL14.EGL_HEIGHT,1,EGL14.EGL_NONE},0);
        }
        window = tenBit || arrivalOnly || attachLater ? pbuffer
                : EGL14.eglCreateWindowSurface(display,configs[0],output,new int[]{EGL14.EGL_NONE},0);
        require(window != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(display,window,window,context), "EGL window");
        String extensions=GLES31.glGetString(GLES31.GL_EXTENSIONS);
        require(extensions.contains("GL_OES_EGL_image_external_essl3"), "External texture support");
        if (tenBit) require(extensions.contains("GL_EXT_YUV_target"), "P010 output support");
        if (!arrivalOnly) sharpenMeter = SharpenMeter.create(extensions);
        EGL14.eglSwapInterval(display,0);
        copyProgram = program(VERTEX,COPY);
        copyTransformLocation = GLES31.glGetUniformLocation(copyProgram,"transform");
        copySourceLocation = GLES31.glGetUniformLocation(copyProgram,"source");
        choreographer = Choreographer.getInstance();
        if (!arrivalOnly) {
            supersamplePresentProgram = createUpscaleProgram(app,"delos/supersample_present.frag");
        }
        GLES31.glGetIntegerv(GLES31.GL_MAX_TEXTURE_SIZE,size,0);
        maxTextureSize = size[0];
        externalTexture = texture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES);
        colorTexture = texture(GLES31.GL_TEXTURE_2D);
        GLES31.glTexImage2D(GLES31.GL_TEXTURE_2D,0,tenBit ? GLES31.GL_RGBA16F : GLES31.GL_RGBA8,
                width,height,0,GLES31.GL_RGBA,tenBit ? GLES31.GL_HALF_FLOAT : GLES31.GL_UNSIGNED_BYTE,null);
        int[] id = new int[1];
        GLES31.glGenFramebuffers(1,id,0); framebuffer = id[0];
        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER,framebuffer);
        GLES31.glFramebufferTexture2D(GLES31.GL_FRAMEBUFFER,GLES31.GL_COLOR_ATTACHMENT0,GLES31.GL_TEXTURE_2D,colorTexture,0);
        require(GLES31.glCheckFramebufferStatus(GLES31.GL_FRAMEBUFFER)==GLES31.GL_FRAMEBUFFER_COMPLETE,"DELOS output framebuffer");
        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER,0);
        if (tenBit && !arrivalOnly && !attachLater) {
            clearParent(output);
            createHdrOutput(output);
        }
        outputAttached = !arrivalOnly && !attachLater;
        if (arrivalOnly) ensureArrival(width,height);
        texture = new SurfaceTexture(externalTexture);
        texture.setDefaultBufferSize(width,height);
        decoderSurface = new Surface(texture);
        texture.setOnFrameAvailableListener(unused -> {
            // Counted on the callback's own thread: on the GL thread the callbacks of frames queued behind a
            // long draw would not be seen until that draw is over
            frameQueue.onFrameAvailable(System.nanoTime());
            handler.post(drawTask);
        },frameHandler);
        LimeLog.info("DELOS output initialized: " + width + "x" + height + ", sharpness=" + sharpness + ", P010=" + tenBit);
    }

    /**
     * Replaces the stream window's own last buffer with one black frame at the window's size before the P010 layer goes over it.
     * That buffer is otherwise the decoder's last picture from before this stage (stale, coded size): on a stream coded 1088 rows
     * high and cropped to 1080 (a PS5's) SurfaceFlinger scales the window's space by 1080 / 1088, so the layer covered only 1072
     * rows and the old picture showed in a strip at the bottom; a mode change could show it whole (owner, 2026-11-23).
     */
    private void clearParent(Surface output) {
        int[] attrs = {EGL14.EGL_RED_SIZE,8, EGL14.EGL_GREEN_SIZE,8, EGL14.EGL_BLUE_SIZE,8, EGL14.EGL_ALPHA_SIZE,8,
                EGL14.EGL_SURFACE_TYPE,EGL14.EGL_WINDOW_BIT, EGL14.EGL_RENDERABLE_TYPE,0x40, EGL14.EGL_NONE};
        EGLConfig[] configs = new EGLConfig[1];
        int[] count = new int[1];
        if (!EGL14.eglChooseConfig(display,attrs,0,configs,0,1,count,0) || count[0] == 0) return;
        android.opengl.EGLContext clearContext = EGL14.eglCreateContext(display,configs[0],EGL14.EGL_NO_CONTEXT,
                new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION,3,EGL14.EGL_NONE},0);
        android.opengl.EGLSurface surface = clearContext == EGL14.EGL_NO_CONTEXT ? EGL14.EGL_NO_SURFACE
                : EGL14.eglCreateWindowSurface(display,configs[0],output,new int[]{EGL14.EGL_NONE},0);
        try {
            if (surface != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(display,surface,surface,clearContext)) {
                GLES31.glClearColor(0f,0f,0f,1f);
                GLES31.glClear(GLES31.GL_COLOR_BUFFER_BIT);
                EGL14.eglSwapBuffers(display,surface);
            } else LimeLog.warning("DELOS output: the stream window could not be cleared");
        } finally {
            EGL14.eglMakeCurrent(display,window,window,context);
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display,surface);
            if (clearContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display,clearContext);
        }
    }

    private void createHdrOutput(Surface output) {
        System.loadLibrary("moonlight-core");
        hdrOutput = nativeCreateHdr(output,hdrTargetWidth,hdrTargetHeight,outputOrientation.swapped,outputOrientation.layerTransform);
        require(hdrOutput != 0,"Arrival/DELOS output requires P010 SurfaceControl output");
    }

    private int createUpscaleProgram(Context app, String asset) throws Exception {
        return createUpscaleProgram(app, asset, tenBit);
    }

    private int createUpscaleProgram(Context app, String asset, boolean yuvOutput) throws Exception {
        String shader;
        try (InputStream input = app.getAssets().open(asset); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int n;
            while ((n=input.read(buffer))>=0) bytes.write(buffer,0,n);
            shader = bytes.toString(StandardCharsets.UTF_8.name());
        }
        if (yuvOutput) {
            System.loadLibrary("moonlight-core");
            shader = shader.replace("#version 310 es", "#version 310 es\n#extension GL_EXT_YUV_target : require\nuniform int hdrMode;")
                    .replace("layout(location=0) out vec4 out_Target0;", "layout(yuv) out vec4 out_Target0;")
                    .replace("out_Target0.xyzw = color;",
                            "vec3 k = hdrMode != 0 ? vec3(0.2627,0.6780,0.0593) : vec3(0.2126,0.7152,0.0722);" +
                            "float y = dot(color.rgb,k); vec2 c = vec2((color.b-y)/(2.0*(1.0-k.b)),(color.r-y)/(2.0*(1.0-k.r)));" +
                            "out_Target0=vec4((64.0+876.0*y)/1023.0,(vec2(512.0)+896.0*c)/1023.0,1.0);");
        }
        int linked = program(UPSCALE_VERTEX,shader);
        programUniforms.put(linked,new ProgramUniforms(linked));
        return linked;
    }

    private void draw() {
        if (closed.get()) return;
        // The frame this draw was posted for may already have been consumed by an earlier draw that took
        // everything queued at that time: nothing new to show, unless a frame is held back for a busy GPU
        final int pending = frameQueue.pending();
        if (pending <= 0 && !heldFrame) return;
        final long processingStartNs=System.nanoTime();
        try {
            // Everything that queued up while the previous draw ran is consumed, only the newest is drawn: a
            // stale frame is never shown while a newer one is waiting. A skipped frame is simply not drawn, so
            // DELOS Tide's pair sees the newest frame's timestamp.
            for (int i=0;i<pending;i++) {
                texture.updateTexImage();
                frameQueue.consumeOne();
            }
            if (pending > 0 && heldFrame) {
                // The frame held back for the GPU is replaced by a newer one and will never be shown
                final FrameQueueStats window=frameQueue.recordBusySkip(processingStartNs);
                if (window != null) onQueueWindow(window);
            }
            // The GPU has as many frames in flight as it may: keep the newest frame (it stays in the texture) and
            // draw it as soon as the GPU is free, or replace it by a newer one. Latency stays bounded to a frame
            // or two however slow the GPU is; the arrival animation's producer is not throttled.
            if (!arrivalOnly && gpuBusy(processingStartNs)) {
                if (pending > 1) frameQueue.addCoalesced(pending - 1);
                heldFrame = true;
                scheduleRetry();
                return;
            }
            heldFrame = false;
            final long drawStartNs=System.nanoTime();
            final long arrivalNs=frameQueue.lastConsumedArrivalNs();
            final LatencyStages stages=latencyStages;
            if (stages != null && !timestampsChecked && outputAttached) {
                timestampsChecked = true;
                sdrTimestamps = enableSdrTimestamps();
            }
            // A frame drawn after being held counts as one waiting frame, with the age it reached while it waited
            final FrameQueueStats queueWindow=frameQueue.recordDraw(drawStartNs,Math.max(pending,1),drawStartNs-arrivalNs);
            if (queueWindow != null) onQueueWindow(queueWindow);
            texture.getTransformMatrix(transform);
            if (!outputAttached || (arrivalError != null && arrivalOnly)) return;
            GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER,framebuffer);
            GLES31.glViewport(0,0,width,height);
            final SharpenMeter meter = sharpenMeter;
            final boolean measureCopy = meter != null && !arrivalOnly && mode == SHARPEN_ONLY;
            if (measureCopy) meter.beginCopy();
            GLES31.glUseProgram(copyProgram);
            GLES31.glUniformMatrix4fv(copyTransformLocation,1,false,transform,0);
            GLES31.glActiveTexture(GLES31.GL_TEXTURE0);
            GLES31.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,externalTexture);
            GLES31.glUniform1i(copySourceLocation,0);
            GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP,0,4);
            if (measureCopy) meter.endCopy();
            int w,h;
            if (tenBit) {
                w=nativeHdrWidth(hdrOutput);h=nativeHdrHeight(hdrOutput);
            } else {
                EGL14.eglQuerySurface(display,window,EGL14.EGL_WIDTH,size,0); w=size[0];
                EGL14.eglQuerySurface(display,window,EGL14.EGL_HEIGHT,size,0); h=size[0];
            }
            if (w<=0 || h<=0) return;
            final float progress = arrivalProgress;
            final boolean arrivalActive = progress >= 0 && !arrivalComplete;
            if (arrivalOnly) {
                cacheFrame(colorTexture,0,w,h,width,height,0,false);
                if (arrivalActive) scheduleArrivalTick();
                return;
            }
            int quality = mode;
            if (drawnQuality == null || drawnQuality != quality) {
                drawnQuality = quality;
                LimeLog.info("DELOS output quality: " + UpscalerMode.fromIndex(quality).value());
            }
            final boolean sharpenOnly = quality == SHARPEN_ONLY;
            int internalWidth, internalHeight;
            if (sharpenOnly) {
                // No scaling at any supersampling level: the internal size is the stream's, only the pass runs
                internalWidth = width;
                internalHeight = height;
                supersampling = false;
            } else {
                int requestedSupersampling = supersamplingLevel;
                if (dimensionsPlan == null || plannedWidth != w || plannedHeight != h
                        || plannedSupersamplingLevel != requestedSupersampling) {
                    dimensionsPlan = DelosOutputDimensions.plan(width,height,w,h,maxTextureSize,requestedSupersampling);
                    plannedWidth = w;
                    plannedHeight = h;
                    plannedSupersamplingLevel = requestedSupersampling;
                }
                DelosOutputDimensions.Plan dimensions = dimensionsPlan;
                internalWidth = dimensions.internalWidth;
                internalHeight = dimensions.internalHeight;
                supersampling = dimensions.isSupersampling();
            }
            boolean dimensionsChanged = activeInternalWidth != internalWidth || activeInternalHeight != internalHeight ||
                    activePresentationWidth != w || activePresentationHeight != h;
            sharpenActive = sharpenOnly;
            activeInternalWidth = internalWidth;
            activeInternalHeight = internalHeight;
            activePresentationWidth = w;
            activePresentationHeight = h;
            // Frame generation tests the decoded frame before anything is drawn for it: a repeat of the game's newest picture (a
            // 30 fps game in a 60 fps stream sends every picture twice) needs no new output picture, so Pearl does not run for it
            // again, unless what Pearl draws changed since its last picture; its refresh goes to the next generated step
            Tide generator = arrivalActive ? null : frameGenerator();
            int kind = Tide.NEW_PICTURE;
            if (generator != null) {
                try { kind = generator.classify(colorTexture); }
                catch (RuntimeException e) { stopFrameGeneration(generator,e); generator = null; }
            }
            final boolean renderedSame = !dimensionsChanged && cachedSource != 0 && renderedQuality == quality
                    && renderedSharpness == sharpness && renderedHdr == hdrActive;
            if (kind == Tide.REPEAT && !renderedSame) kind = Tide.UPDATE;
            // DELOS Pearl: the drawn picture's quantiser record (by its timestamp) and, without frame generation, whether
            // it is a near-empty repeat of the picture Pearl last drew, which then shows again as frame generation shows
            // an identical repeat (the steps bench: VideoToolbox's repeats, 2026-12-12)
            final StreamQp streamQp = pearlQuality != null && !sharpenOnly ? pearlQuality.qp() : null;
            final long qpFrame = streamQp != null ? streamQp.drawn(texture.getTimestamp()) : 0L;
            boolean reuse = false;
            if (streamQp != null && generator == null && !arrivalActive && PearlSteps.PEARL_REUSE_NEAR_EMPTY) {
                if (pearlRepeat == null) pearlRepeat = new PictureChange();
                if (pearlRepeat.sample(colorTexture) && renderedSame && StreamQp.belowMean(qpFrame)) {
                    pearlRepeat.compareNewest();
                    reuse = pearlRepeat.difference.below(PearlSteps.REUSE_MAX_CHANGE);
                }
                // A reused frame keeps the reference it repeats
                if (!reuse) pearlRepeat.keepNewest();
            } else if (pearlRepeat != null) pearlRepeat.forget();
            if (kind != Tide.REPEAT && !reuse) {
                int source = colorTexture;
                int sampledWidth = width;
                int sampledHeight = height;
                int selectedProgram = supersamplePresentProgram;
                if (sharpenOnly) {
                    try {
                        if (sharpenProgram == 0) sharpenProgram = createUpscaleProgram(diagnosticContext,"delos/sharpen_only.frag");
                    } catch (Exception e) { throw new IllegalStateException("Sharpen only",e); }
                    selectedProgram = sharpenProgram;
                } else {
                    // DELOS Pearl reconstructs at the internal size (its detail step sharpens at the stream size; the Sharpness
                    // setting strengthens it); the presentation pass only resamples to the display
                    ensureSupersampleTarget(internalWidth,internalHeight);
                    try {
                        // The Neural model setting changes the net live: Pearl starts again with it
                        PearlNet model = pearlNet;
                        if (pearl != null && pearl.model != model) { pearl.release(); pearl = null; }
                        if (pearl == null) pearl = new Pearl(diagnosticContext,tenBit,model);
                    } catch (Exception e) { throw new IllegalStateException("DELOS Pearl",e); }
                    // The copy pass draws the picture upright: with the usual flipped transform its top row is the last row.
                    pearlFrame.clear();
                    if (streamQp != null) {
                        pearlFrame.meanQstep = streamQp.meanQstep();
                        pearlFrame.qstep = streamQp.qstep(qpFrame);
                    }
                    // With frame generation Pearl keeps its result's luma and carries detail along Tide's motion (a
                    // refinement of the same picture without motion)
                    if (generator != null) {
                        pearlFrame.tide = true;
                        pearlFrame.samePicture = kind == Tide.UPDATE;
                        if (kind == Tide.NEW_PICTURE) generator.pearlMotion(pearlFrame,width,height);
                    }
                    pearl.render(colorTexture,width,height,transform[5]<0f,supersampleFramebuffer,internalWidth,internalHeight,sharpness,
                            hdrActive,pearlQuality.qn(),pearlFrame);
                    source = supersampleTexture;
                    sampledWidth = internalWidth;
                    sampledHeight = internalHeight;
                    if (generator != null && supersampling) {
                        // Frame generation runs at the display's size: the supersampled picture is resampled to it once, and every
                        // frame made from it is shown as it is (at 1440p Tide's passes cost 1.8 times as much, owner's stutter
                        // report 2026-12-12)
                        source = downscaleForGeneration(source,internalWidth,internalHeight,w,h);
                        sampledWidth = w;
                        sampledHeight = h;
                    }
                }
                if (outputWidth!=w || outputHeight!=h || dimensionsChanged) {
                    outputWidth=w; outputHeight=h;
                    LimeLog.info("DELOS output: " + width + "x" + height + " -> " + internalWidth + "x" +
                            internalHeight + " -> " + w + "x" + h + (supersampling ? " (supersampling)" : ""));
                }
                cacheFrame(source,selectedProgram,w,h,sampledWidth,sampledHeight,quality,
                        sharpenOnly || (w>=width && h>=height));
                renderedQuality = quality;
                renderedSharpness = sharpness;
                renderedHdr = hdrActive;
            }
            if (arrivalActive) {
                scheduleArrivalTick();
                return;
            }
            // Frame generation keeps this frame (before the final pass, at the size that pass samples) as the newest of its pair.
            // HDR without phase lock: the planned present time of a new picture (planHdrPicture; 0: as soon as possible)
            long plannedPictureNs = 0L;
            if (generator != null) {
                try {
                    if (kind != Tide.REPEAT) {
                        updateDisplayPeriod();
                        // A waiting anchor's pair shows its steps before a new picture replaces it: no picture is skipped
                        final long flushedNs = kind == Tide.NEW_PICTURE && generator.anchorDelay() > 0 && generator.hasStep()
                                ? flushWaitingPair(generator) : 0L;
                        kind = generator.onRealFrame(kind,cachedSource,cachedSampledWidth,cachedSampledHeight,texture.getTimestamp(),displayPeriodNs);
                        if (kind == Tide.NEW_PICTURE) {
                            plannedPictureNs = planHdrPicture(generator);
                            planAnchor(generator,texture.getTimestamp(),plannedPictureNs,flushedNs);
                        }
                    }
                    // Interpolation: the frame shown on this picture's refresh is made now, before its slot is chosen; the
                    // picture's own arrival waits for its step, whose display time is the picture's
                    if (kind == Tide.NEW_PICTURE) {
                        generator.prepareAnchor();
                        deferredArrivalNs = generator.interpolates() && latencyStages != null ? arrivalNs : 0L;
                        deferredDrawStartNs = drawStartNs;
                    }
                    if (++frameGenLogFrames % 600 == 0) LimeLog.info("Frame generation: " + generator.generated() + " generated ("
                            + frameGenLate + " late, " + frameGenBusy + " GPU busy, prep=" + preparedPictures + "), " + heldPictures + " pictures held for the grid (" + lateHolds + " late ones to move it), "
                            + generator.repeats() + " repeated frames of "
                            + frameGenLogFrames + "; changed cells " + generator.recentChangedCells() + "; " + generator.generatedChanged()
                            + shownGaps());
                }
                catch (RuntimeException e) { stopFrameGeneration(generator,e); generator = null; kind = Tide.NEW_PICTURE; plannedPictureNs = 0L; }
            }
            statsFrameArrivalNs = arrivalNs;
            // The client time of this frame (#191), unless it repeats a picture DELOS Tide does not show again (a waiting picture's
            // time stays then): it ends when the picture is handed to the display
            if (kind != Tide.REPEAT || !generator.paired()) {
                final java.util.function.LongUnaryOperator completion = frameCompletion;
                pendingCompleteNs = completion != null ? completion.applyAsLong(texture.getTimestamp()) : 0L;
            }
            statsDrawStartNs = drawStartNs;
            statsFrameArmed = true;
            if (tenBit && generator != null) pollShown();
            if (kind != Tide.NEW_PICTURE && generator.paired()) {
                if (generator.hasStep()) scheduleFrameGen();
                // No step takes this refresh: a repeat with changed details is shown (the plan stays the picture's)
                else if (kind == Tide.UPDATE) presentCachedNormal();
            } else if (generator != null && kind == Tide.NEW_PICTURE && generator.anchorDelay() > 0) {
                // DELOS Tide's anchor waits (TideAnchorPacer): this draw only prepared the pair and shows nothing; the anchor is the
                // pair's step 0, every step counted from the picture's planned display as usual
                heldPictureSlotNs = 0L;
                lastPresentTargetNs = waitingTargetNs;
                pictureScheduled = true;
                refreshesSinceReal = 0;
                realFromDraw = true;
                preparedPictures++;
                anchorPacer.preparing(generator.pictures(),drawStartNs);
                watchPrepared(generator.pictures());
                scheduleFrameGen();
            } else {
                // HDR without a planned display time: a picture that would show a refresh before its slot on the game's grid
                // waits for it (pictureSlotNs); a planned one goes out now with its display time
                final long slot = generator != null && kind == Tide.NEW_PICTURE && plannedPictureNs == 0L ? pictureSlotNs(generator) : 0L;
                if (slot > 0) {
                    heldPictureSlotNs = slot;
                    heldPictures++;
                    scheduleFrameGen();
                } else {
                    heldPictureSlotNs = 0L;
                    presentTimestampNs = presentAtFrameTimestamp ? texture.getTimestamp() : plannedPictureNs;
                    // Generation that failed on the interpolated frame has stopped: the picture itself was shown
                    if (!presentPicture(generator,drawStartNs)) generator = null;
                    presentTimestampNs = 0L;
                    refreshesSinceReal = 0;
                    realSeq = lastHdrSequence;
                    realFromDraw = true;
                    if (generator != null && generator.hasStep()) scheduleFrameGen();
                }
            }
            statsFrameArmed = false;
            final long swapEndNs=System.nanoTime();
            if (stages != null) {
                stages.record(LatencyStages.AVAILABLE_TO_DRAW,drawStartNs-arrivalNs);
                stages.record(LatencyStages.DRAW,swapEndNs-drawStartNs);
                displayTimestamps.poll(tenBit ? hdrTimestampSource : sdrTimestampSource,stages);
            }
            // GPU time from the fences once there is one; the CPU submit time until then
            final float cpuMs=(swapEndNs-drawStartNs)/1_000_000f;
            frameToSwapMs=DelosOutputPacing.smooth(frameToSwapMs,cpuMs+gpuWorkMs);
            if (sharpenMeter != null) sharpenMeter.tick(swapEndNs,sharpenOnly,sharpenDescription);
            final float elapsedMs=gpuWorkMs>0f ? gpuWorkMs : (swapEndNs-processingStartNs)/1_000_000f;
            gpuTimeMs=gpuTimeMs==0f?elapsedMs:gpuTimeMs*.8f+elapsedMs*.2f;
            consecutiveDrawFailures=0;
        } catch (RuntimeException e) {
            if (arrivalProgress >= 0 || arrivalOnly) {
                failArrival(e);
                return;
            }
            // A surface being replaced or lost fails single frames (texture update, swap); only a streak of
            // them means the DELOS output itself is broken and the stream must fall back to direct output.
            if (++consecutiveDrawFailures < MAX_CONSECUTIVE_DRAW_FAILURES) {
                LimeLog.warning("DELOS output frame skipped (" + consecutiveDrawFailures + "): " + e);
                return;
            }
            LimeLog.warning("DELOS output stopped; recovering to direct output: " + e);
            if (closed.compareAndSet(false,true)) {
                release();
                thread.quitSafely();
                frameThread.quitSafely();
                failure.run();
            }
        }
    }

    private void cacheFrame(int source, int program, int w, int h, int sampledWidth,
                            int sampledHeight, int quality, boolean reconstruct) {
        cachedSource = source;
        cachedProgram = program;
        cachedWidth = w;
        cachedHeight = h;
        cachedSampledWidth = sampledWidth;
        cachedSampledHeight = sampledHeight;
        cachedQuality = quality;
        cachedReconstruction = reconstruct;
        arrivalReconstructionDirty = true;
    }

    private boolean arrivalIsActive() {
        return !closed.get() && outputAttached && arrivalProgress >= 0
                && !arrivalComplete && arrivalError == null;
    }

    private void updateArrivalState() {
        arrivalStatePending.set(false);
        if (closed.get()) return;
        if (arrivalProgress < 0) {
            releaseArrival();
            arrivalCompletionListener = null;
            if (!arrivalComplete) {
                arrivalReady = false;
                restoreCachedNormal();
            }
        } else scheduleArrivalTick();
    }

    private void scheduleArrivalTick() {
        if (!arrivalFrameScheduled && arrivalIsActive() && choreographer != null) {
            arrivalFrameScheduled = true;
            choreographer.postFrameCallback(arrivalTick);
        }
    }

    private void stopArrivalTicks() {
        if (arrivalFrameScheduled && choreographer != null)
            choreographer.removeFrameCallback(arrivalTick);
        arrivalFrameScheduled = false;
    }

    /** The frame generator while frame generation is on (created on first use, null when off or the driver lacks it). GL thread. */
    private Tide frameGenerator() {
        int multiplier = frameGenMultiplier;
        if (multiplier <= 1 || displayPeriodNs <= 0 || arrivalOnly) {
            if (frameGen != null) { frameGen.close(); frameGen = null; releaseGenerationTarget(); }
            return null;
        }
        if (frameGen == null && !frameGenUnavailable) {
            frameGen = Tide.create(multiplier);
            frameGenUnavailable = frameGen == null;
            String state = frameGen != null ? "Frame generation on: up to " + multiplier + " frames per game frame"
                    + (frameGen.ownMotion() ? ", own motion" : ", driver motion")
                    : "Frame generation unavailable: no driver motion estimation and the GPU cannot run the own motion's passes";
            LimeLog.info(state);
            DiagLog.i("FrameGen",state);
        }
        if (frameGen != null && frameGen.multiplier() != multiplier) frameGen.setMultiplier(multiplier);
        return frameGen;
    }

    private void scheduleFrameGen() {
        if (!frameGenScheduled && choreographer != null) {
            frameGenScheduled = true;
            choreographer.postFrameCallback(frameGenTick);
        }
    }

    /**
     * Every refresh between two pictures of the game: the step whose refresh this is (Tide.nextOffset), counted in display
     * refreshes since the picture was presented. Both present one refresh after their callback, so a step presented on callback k
     * shows k refreshes after the picture. A full GPU or a refresh already gone drops a step (the display keeps the last image).
     */
    private void onFrameGenTick(long frameTimeNanos) {
        frameGenScheduled = false;
        final Tide generator = frameGen;
        if (closed.get() || !outputAttached || arrivalIsActive()) return;
        final long period = displayPeriodNs;
        lastCallbackVsyncNs = frameTimeNanos;
        if (heldPictureSlotNs > 0) {
            // The held picture goes out on the callback that shows it on its slot (or on any once generation stopped)
            if (generator != null && frameTimeNanos + generatedLatencyNs < heldPictureSlotNs - period / 2) { scheduleFrameGen(); return; }
            heldPictureSlotNs = 0L;
            try { presentPicture(generator,0L); }
            catch (RuntimeException e) { LimeLog.warning("Frame generation: held picture not shown: " + e); return; }
            realSeq = lastHdrSequence;
            realFromDraw = false;
            // Counted as if it had been presented from the draw: it shows a generated image's latency after this callback
            realVsyncNs = frameTimeNanos + generatedLatencyNs - pictureLatencyNs;
            refreshesSinceReal = 1;
            if (generator != null && generator.hasStep()) scheduleFrameGen();
            return;
        }
        if (generator == null || !generator.hasStep()) return;
        final long now = System.nanoTime();
        // Refreshes since the picture: the first callback after it is the refresh it shows on; later ones are counted on the vsync
        // clock, so a callback the looper missed does not shift the steps
        if (refreshesSinceReal == 0) { realVsyncNs = frameTimeNanos; refreshesSinceReal = 1; }
        else refreshesSinceReal = 1 + Math.round((frameTimeNanos - realVsyncNs) / (float) period);
        final boolean scheduled = !tenBit || pictureScheduled;
        if (scheduled) {
            // The picture has a planned display time (SDR, or phase lock with HDR): each step goes out with its own time, picture
            // + offset refreshes, queued up to two and a half refreshes ahead (a generated image needs about two to the display)
            while (generator.hasStep() && lastPresentTargetNs + generator.nextOffset() * period < now) { generator.skipStep(); frameGenLate++; }
            if (!generator.hasStep()) return;
            if (lastPresentTargetNs + generator.nextOffset() * period - frameTimeNanos > period * 5 / 2) { scheduleFrameGen(); return; }
        } else {
            // As soon as possible (HDR without phase lock): the refresh a step presented now shows on, counted from the picture's,
            // corrected by how long each takes to the display (pollShown)
            int due = refreshesSinceReal;
            pollShown();
            if (generatedLatencyNs > 0 && pictureLatencyNs > 0) {
                due = Math.round((frameTimeNanos - realVsyncNs + generatedLatencyNs - pictureLatencyNs) / (float) period);
            }
            while (generator.hasStep() && generator.nextOffset() < due) { generator.skipStep(); frameGenLate++; }
            if (!generator.hasStep()) return;
            if (generator.nextOffset() > due) { scheduleFrameGen(); return; }
        }
        if (tenBit) pollShown();
        final long target = lastPresentTargetNs + generator.nextOffset() * period;
        if (heldFrame || gpuBusy(now)) {
            generator.skipStep();
            frameGenBusy++;
            if (generator.hasStep()) scheduleFrameGen();
            return;
        }
        try { showStep(generator,target,scheduled,frameTimeNanos); }
        catch (RuntimeException e) {
            stopFrameGeneration(generator,e);
            return;
        }
        if (generator.hasStep()) scheduleFrameGen();
    }

    /**
     * Generates the next step and presents it for [target] ([scheduled]: with that display time, else as soon as possible;
     * [vsyncNs] the callback it is presented from). A driver error is thrown: generation then stops.
     */
    private void showStep(Tide generator, long target, boolean scheduled, long vsyncNs) {
        final int image;
        SharpenMeter meter = sharpenMeter;
        if (meter != null) meter.beginGeneration();
        try {
            image = generator.generate();
        } finally {
            if (meter != null) meter.endGeneration();
        }
        if (!acquireOutput()) return;
        drawProgram(cachedProgram,image,cachedWidth,cachedHeight,cachedSampledWidth,cachedSampledHeight,true,cachedReconstruction);
        require(GLES31.glGetError()==GLES31.GL_NO_ERROR,"Frame generation draw");
        // A waiting anchor's GPU work ends its picture's measured work (TideAnchorPacer)
        if (generator.stepWasAnchor()) watchAnchorShown(generator.pictures());
        // Interpolation's last step is the picture itself: its display time is the picture's (#191)
        final boolean timed = generator.stepWasPicture() && deferredArrivalNs > 0L && latencyStages != null;
        if (tenBit) {
            // Phase lock: at its planned time; otherwise as soon as it can, which on this callback is the step's refresh
            int sequence = nativePresentHdr(hdrOutput,hdrActive,scheduled ? target : 0L);
            if (sequence > 0) {
                if (generator.stepWasPicture()) recordClientTime();
                trackShown(sequence,vsyncNs);
                generator.countPresented();
                frameGenShown++;
                if (timed) displayTimestamps.add(sequence, deferredArrivalNs, deferredDrawStartNs);
            }
            hdrFrameAcquired = false;
        } else {
            long frameId = timed && sdrTimestamps ? nativeFrameNextId() : -1;
            EGLExt.eglPresentationTimeANDROID(display,window,target);
            require(EGL14.eglSwapBuffers(display,window),"Frame generation swap");
            if (generator.stepWasPicture()) recordClientTime();
            generator.countPresented();
            frameGenShown++;
            if (frameId >= 0) displayTimestamps.add(frameId, deferredArrivalNs, deferredDrawStartNs);
        }
        if (timed) deferredArrivalNs = 0L;
    }

    /**
     * A new picture arrived while a waiting anchor's pair ([Tide#anchorDelay]) still has steps: they go out now, each for its own
     * display time, a step whose time has passed or that finds the GPU busy is dropped as usual, but the pair's own picture always
     * goes out, so no picture is skipped. Returns that picture's display time (0: none). A driver error is thrown.
     */
    private long flushWaitingPair(Tide generator) {
        final long period = displayPeriodNs;
        long pictureTargetNs = 0L;
        while (generator.hasStep()) {
            final boolean picture = generator.nextStepIsPicture();
            final long target = lastPresentTargetNs + generator.nextOffset() * period;
            final long now = System.nanoTime();
            if (!picture && target < now) { generator.skipStep(); frameGenLate++; continue; }
            if (!picture && gpuBusy(now)) { generator.skipStep(); frameGenBusy++; continue; }
            showStep(generator,target,true,now);
            if (picture) pictureTargetNs = target;
        }
        return pictureTargetNs;
    }

    /**
     * HDR without phase lock (a PlayStation stream always, a PC stream with another frame pacing): a new picture that DELOS Tide
     * interpolates gets a planned display as with phase lock, so the anchor, the steps and the picture itself go out with their
     * display times (the scheduled path of onFrameGenTick). Presented as soon as possible, each anchor showed one or two refreshes
     * after the callback the steps are counted from, depending on where in the refresh the network delivered the picture, and a
     * third of the gaps were 1 or 3 refreshes instead of 2 (PS5 at 30 fps, 2x on the Odin's 120 Hz, 2026-12-14). The planned
     * refresh is the first a picture presented now reaches (the next callback vsync plus a generated frame's measured latency),
     * held to its slot on the game's grid (TideDecisions.pictureRefreshNs). Returns the present timestamp, half a refresh before
     * that refresh, or 0 to present as soon as possible: SDR, phase lock, no interpolation, or nothing measured yet.
     */
    private long planHdrPicture(Tide generator) {
        final long period = displayPeriodNs;
        if (!tenBit || presentAtFrameTimestamp || period <= 0 || !generator.interpolates() || lastCallbackVsyncNs <= 0
                || generatedLatencyNs <= 0) {
            gridRefreshNs = 0L;
            return 0L;
        }
        final long earliest = TideDecisions.nextVsyncNs(System.nanoTime(),lastCallbackVsyncNs,period) + generatedLatencyNs;
        final long slot = gridRefreshNs > 0 ? gridRefreshNs + (long) generator.plannedRefreshes() * period : 0L;
        final long refresh = TideDecisions.pictureRefreshNs(earliest,slot,period);
        if (slot > 0 && refresh == slot && earliest < slot - period / 2) heldPictures++;
        else if (slot > 0 && refresh > slot && earliest < slot + period * 3 / 2) lateHolds++;
        gridRefreshNs = refresh;
        return PhaseLockDriver.releaseTimestampNs(refresh,period);
    }

    /**
     * DELOS Tide: how many refreshes a new picture's anchor waits ([TideAnchorPacer]), where the picture has a planned display time
     * (SDR, HDR with phase lock, or [plannedNs] from planHdrPicture); an HDR picture without one keeps its timing. The anchor must be
     * drawn before the pair's next step, one refresh after the picture's display; after [flushedNs], the display of a waiting
     * pair's own picture, it comes later still.
     */
    private void planAnchor(Tide generator, long frameTimestampNs, long plannedNs, long flushedNs) {
        final long period = displayPeriodNs;
        if (period <= 0 || tenBit && !presentAtFrameTimestamp && plannedNs <= 0) return;
        final long now = System.nanoTime();
        final long target = presentAtFrameTimestamp ? DelosOutputPacing.presentationTimeNs(frameTimestampNs,now)
                : tenBit ? DelosOutputPacing.presentationTimeNs(plannedNs,now) : now;
        int asked = anchorPacer.delay(target + period - now,period);
        if (flushedNs > 0 && target + asked * period <= flushedNs) asked = Math.max(asked,1);
        final int delay = generator.delayAnchor(asked);
        waitingTargetNs = delay > 0 ? Math.max(target,flushedNs + period - delay * period) : 0L;
    }

    /** The prepared picture's GPU work ends with the commands so far: watched by a fence (TideAnchorPacer). */
    private void watchPrepared(long picture) {
        closeAnchorFence(preparedFence);
        preparedFence = nativeGpuFenceCreate();
        preparedFencePicture = picture;
        if (preparedFence == -1) {
            GLES31.glFinish();
            anchorPacer.prepared(picture,System.nanoTime());
        }
    }

    /** The waiting anchor's GPU work ends with the commands so far: watched by a fence (TideAnchorPacer). */
    private void watchAnchorShown(long picture) {
        closeAnchorFence(shownFence);
        final long start = System.nanoTime();
        shownFence = nativeGpuFenceCreate();
        shownFencePicture = picture;
        shownFenceStartNs = start;
        if (shownFence == -1) {
            GLES31.glFinish();
            anchorPacer.anchorDrawn(picture,start,System.nanoTime());
        }
    }

    /** Reads the waiting anchor's fences that signalled (a signal time the kernel does not give is the moment of the poll). */
    private void pollAnchorFences(long nowNs) {
        if (preparedFence >= 0) {
            final long done = nativeGpuFenceStatus(preparedFence);
            if (done >= 0) {
                anchorPacer.prepared(preparedFencePicture,done > 0 ? done : nowNs);
                closeAnchorFence(preparedFence);
                preparedFence = -1;
            }
        }
        if (shownFence >= 0) {
            final long done = nativeGpuFenceStatus(shownFence);
            if (done >= 0) {
                anchorPacer.anchorDrawn(shownFencePicture,shownFenceStartNs,done > 0 ? done : nowNs);
                closeAnchorFence(shownFence);
                shownFence = -1;
            }
        }
    }

    private static void closeAnchorFence(int fence) {
        if (fence >= 0) nativeGpuFenceClose(fence);
    }

    /**
     * HDR, 2× and more, without a planned display time (planHdrPicture had nothing measured yet, or the picture is not
     * interpolated): where a new picture belongs on the game's refresh grid, the previous picture's display plus its planned
     * refreshes, when presenting it now would show it at least half a refresh before that (the console's frames arrive with network
     * jitter); 0 to present it now (TideDecisions.heldSlotNs).
     */
    private long pictureSlotNs(Tide generator) {
        final long period = displayPeriodNs;
        if (!tenBit || pictureScheduled || period <= 0 || !generator.paired() || refreshesSinceReal <= 0 || pictureLatencyNs <= 0 || generatedLatencyNs <= 0
                || lastCallbackVsyncNs <= 0) return 0L;
        final long slot = realVsyncNs + pictureLatencyNs + (long) generator.plannedRefreshes() * period;
        final long asap = TideDecisions.nextVsyncNs(System.nanoTime(),lastCallbackVsyncNs,period) + pictureLatencyNs;
        final long held = TideDecisions.heldSlotNs(asap,slot,period,generator.interpolates(),generator.plannedRefreshes(),
                generator.plannedSteps());
        if (held > slot) lateHolds++;
        return held;
    }

    /** Generation must never take the stream down: it stops for this stream, the decoded frames keep coming. */
    private void stopFrameGeneration(Tide generator, RuntimeException e) {
        LimeLog.warning("Frame generation stopped: " + e);
        DiagLog.w("FrameGen","Frame generation stopped: " + e);
        generator.close();
        frameGen = null;
        frameGenUnavailable = true;
    }

    /** HDR: remembers a presented image until its display time is known (pollShown); [vsyncNs] the callback of a generated one, else 0. */
    private void trackShown(int sequence, long vsyncNs) {
        if (shownCount == shownSeq.length) { shownHead = (shownHead + 1) % shownSeq.length; shownCount--; }
        int i = (shownHead + shownCount) % shownSeq.length;
        shownSeq[i] = sequence;
        shownVsyncNs[i] = vsyncNs;
        shownCount++;
    }

    /**
     * HDR: the display times that became known, in order. They give how long a generated image takes from its callback to the
     * display and how long the newest picture took from its first callback (smoothed), and, for the log, the refreshes between
     * consecutive images after a picture and after a generated step (an even 2 + 2 at 30 fps on 120 Hz with 2×).
     */
    private void pollShown() {
        while (shownCount > 0 && hdrOutput != 0) {
            final int i = shownHead;
            final int status = nativeHdrFrameTimestamps(hdrOutput,shownSeq[i],shownTimes);
            if (status == 1) return;
            shownHead = (shownHead + 1) % shownSeq.length;
            shownCount--;
            final long presentNs = shownTimes[2];
            if (status != 0 || presentNs <= 0) continue;
            final boolean generated = shownVsyncNs[i] != 0;
            if (generated) generatedLatencyNs = smoothLatency(generatedLatencyNs,presentNs - shownVsyncNs[i]);
            else if (shownSeq[i] == realSeq && realFromDraw && refreshesSinceReal > 0 && presentNs > realVsyncNs) {
                pictureLatencyNs = smoothLatency(pictureLatencyNs,presentNs - realVsyncNs);
            }
            if (lastShownNs > 0 && displayPeriodNs > 0) {
                int gap = Math.max(0, Math.min(5, Math.round((presentNs - lastShownNs) / (float) displayPeriodNs)));
                (lastShownGenerated ? gapsAfterGenerated : gapsAfterPicture)[gap]++;
            }
            lastShownNs = presentNs;
            lastShownGenerated = generated;
        }
    }

    private static long smoothLatency(long smoothed, long sample) {
        return sample <= 0 ? smoothed : smoothed == 0 ? sample : (smoothed * 7 + sample) / 8;
    }

    /** For the log (HDR): refreshes between shown images, after a picture and after a generated step. */
    private String shownGaps() {
        if (!tenBit) return "";
        StringBuilder out = new StringBuilder("; latency picture ").append(pictureLatencyNs / 100_000 / 10f).append(" ms, generated ")
                .append(generatedLatencyNs / 100_000 / 10f).append(" ms; shown gaps after picture");
        for (int g = 0; g < 6; g++) out.append(' ').append(g).append(':').append(gapsAfterPicture[g]);
        out.append(", after generated");
        for (int g = 0; g < 6; g++) out.append(' ').append(g).append(':').append(gapsAfterGenerated[g]);
        return out.toString();
    }

    private void onArrivalTick(long frameTimeNanos) {
        arrivalFrameScheduled = false;
        if (!arrivalIsActive()) return;
        try {
            if (cachedSource == 0) return;
            float progress = arrivalProgress;
            if (LaunchArrival.rests(arrivalReady,progress)) return;
            if (!arrivalOnly && progress >= 1f) {
                // The exact normal endpoint uses its last reconstruction, without drawing it again.
                if (!presentCachedNormal()) return;
            } else {
                if (arrivalReconstructionDirty) {
                    ensureArrival(cachedWidth,cachedHeight);
                    if (arrivalOnly) arrival.copySource(cachedSource);
                    else {
                        int rgbProgram = tenBit
                                ? arrivalRgbProgram(cachedQuality) : cachedProgram;
                        drawProgram(rgbProgram,cachedSource,cachedWidth,cachedHeight,
                                cachedSampledWidth,cachedSampledHeight,false,cachedReconstruction);
                    }
                    arrival.prefilter();
                    arrivalReconstructionDirty = false;
                }
                if (!acquireOutput()) return;
                LaunchArrival.writePose(progress,arrivalPose);
                arrival.present(arrivalPose,width,height,hdrActive);
                presentOutput();
            }
            arrivalFramePresented(progress);
        } catch (RuntimeException e) {
            failArrival(e);
        } finally {
            scheduleArrivalTick();
        }
    }

    private boolean acquireOutput() {
        if (!tenBit) {
            GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER,0);
            return true;
        }
        if (hdrFrameAcquired) GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER,hdrFramebuffer);
        else {
            if (nativeAcquireHdr(hdrOutput) < 0) return false;
            hdrFrameAcquired = true;
            GLES31.glGetIntegerv(GLES31.GL_FRAMEBUFFER_BINDING,size,0);
            hdrFramebuffer = size[0];
        }
        return true;
    }

    private boolean presentCachedNormal() {
        if (cachedSource == 0 || !outputAttached || !acquireOutput()) return false;
        final SharpenMeter meter = cachedQuality == SHARPEN_ONLY && !arrivalOnly ? sharpenMeter : null;
        if (meter != null) meter.beginPass();
        try {
            drawProgram(cachedProgram,cachedSource,cachedWidth,cachedHeight,
                    cachedSampledWidth,cachedSampledHeight,true,cachedReconstruction);
        } finally {
            if (meter != null) meter.endPass();
        }
        presentOutput();
        return true;
    }

    /**
     * A new picture on its refresh: itself, or with interpolation the first frame between it and the picture before (the picture
     * comes as the last step). False when generation failed and stopped (the picture itself was shown then).
     */
    private boolean presentPicture(Tide generator, long takenNs) {
        if (generator == null || !generator.interpolates()) { presentCachedNormal(); return true; }
        final int picture = cachedSource;
        try {
            cachedSource = generator.generateAnchor();
        } catch (RuntimeException e) {
            stopFrameGeneration(generator,e);
            presentCachedNormal();
            return false;
        }
        deferTiming = true;
        // The anchor's present ends the picture's measured work (TideAnchorPacer), from its draw at [takenNs] (0: not measured)
        anchorTakenNs = takenNs;
        try { if (presentCachedNormal()) generator.countAnchorPresented(); }
        finally { cachedSource = picture; deferTiming = false; anchorTakenNs = 0L; }
        return true;
    }

    private void restoreCachedNormal() {
        if (arrivalOnly || closed.get()) return;
        try { presentCachedNormal(); }
        catch (RuntimeException e) { LimeLog.warning("DELOS output arrival normal-output restore failed: " + e); }
    }

    private void ensureArrival(int w, int h) {
        if (arrival == null) {
            try { arrival = new ArrivalGlPass(diagnosticContext,tenBit); }
            catch (Exception e) { throw new IllegalStateException("Arrival shader initialization failed",e); }
        }
        arrival.beginReconstruction(w,h);
    }

    private int arrivalRgbProgram(int quality) {
        if (quality == SHARPEN_ONLY) {
            if (arrivalSharpenProgram == 0)
                arrivalSharpenProgram = createArrivalRgbProgram("delos/sharpen_only.frag");
            return arrivalSharpenProgram;
        }
        if (arrivalPresentProgram == 0)
            arrivalPresentProgram = createArrivalRgbProgram("delos/supersample_present.frag");
        return arrivalPresentProgram;
    }

    private int createArrivalRgbProgram(String asset) {
        try { return createUpscaleProgram(diagnosticContext,asset,false); }
        catch (Exception e) { throw new IllegalStateException("Arrival RGB reconstruction shader failed",e); }
    }

    private void presentOutput() {
        require(GLES31.glGetError()==GLES31.GL_NO_ERROR,"DELOS output/arrival draw");
        // Only the frames the draw path presents are timed, not the arrival animation's re-presents
        final LatencyStages stages = statsFrameArmed ? latencyStages : null;
        statsFrameArmed = false;
        if (tenBit) {
            final long submitNs = System.nanoTime();
            // Phase lock: the frame's target refresh, as the SDR path's eglPresentationTimeANDROID; otherwise as soon as possible
            final long desiredNs = presentTimestampNs != 0L ? DelosOutputPacing.presentationTimeNs(presentTimestampNs,submitNs) : 0L;
            int sequence = nativePresentHdr(hdrOutput,hdrActive,desiredNs);
            if (sequence > 0 && !deferTiming) recordClientTime();
            hdrFrameAcquired = false;
            pictureScheduled = desiredNs != 0L;
            lastPresentTargetNs = desiredNs != 0L ? desiredNs : submitNs;
            if (sequence > 0) {
                lastHdrSequence = sequence;
                if (!arrivalOnly) {
                    gpuInFlight.add(sequence,submitNs,hdrFences,anchorTakenNs > 0 ? TAG_ANCHOR_DRAWN : 0L,anchorTakenNs);
                    if (frameGen != null) trackShown(sequence,0L);
                }
                if (stages != null) timeShown(sequence);
                // A live switch's layer is shown by now: the window's stale picture under it can go (see clearParent)
                if (parentClearAfter > 0 && --parentClearAfter == 0) clearParent(outputSurface);
            }
        }
        else {
            // A native fence per frame bounds the GPU work in flight; it also flushes the commands. Without
            // native fences the GPU is waited for, which bounds the backlog at the price of idle time.
            if (!arrivalOnly) {
                final long submitNs = System.nanoTime();
                int fence = nativeGpuFenceCreate();
                if (fence >= 0) gpuInFlight.add(fence,submitNs,sdrFences,anchorTakenNs > 0 ? TAG_ANCHOR_DRAWN : 0L,anchorTakenNs);
                else if (fence == -1) {
                    GLES31.glFinish();
                    if (anchorTakenNs > 0) anchorPacer.anchorDrawn(anchorTakenNs,System.nanoTime());
                }
            }
            // Interpolation: the picture's present is timed when the picture itself is shown
            long frameId = stages != null && sdrTimestamps && !deferTiming ? nativeFrameNextId() : -1;
            // Phase lock: the frame's target refresh (the HDR SurfaceControl path presents as soon as it can)
            final long presentNowNs = System.nanoTime();
            final long presentAtNs = presentTimestampNs != 0L ? DelosOutputPacing.presentationTimeNs(presentTimestampNs,presentNowNs) : presentNowNs;
            EGLExt.eglPresentationTimeANDROID(display,window,presentAtNs);
            lastPresentTargetNs = presentAtNs;
            require(EGL14.eglSwapBuffers(display,window),"DELOS output swap");
            if (!deferTiming) recordClientTime();
            if (frameId >= 0) displayTimestamps.add(frameId, statsFrameArrivalNs, statsDrawStartNs);
        }
        firstFramePresented = true;
        final Runnable listener = firstPresentListener;
        if (listener != null) {
            firstPresentListener = null;
            listener.run();
        }
    }

    /** The pending picture was just handed to the display: its client time ends (#191). */
    private void recordClientTime() {
        clientTime.record(pendingCompleteNs,System.nanoTime());
        pendingCompleteNs = 0L;
    }

    /** A drawn picture's presentation into the display timestamps; with interpolation the picture's own step is timed instead. */
    private void timeShown(long frameId) {
        if (!deferTiming) displayTimestamps.add(frameId, statsFrameArrivalNs, statsDrawStartNs);
    }

    private void arrivalFramePresented(float progress) {
        arrivalReady = true;
        if (progress >= 1f) {
            releaseArrival();
            arrivalComplete = true;
            arrivalProgress = -1f;
            Runnable listener = arrivalCompletionListener;
            arrivalCompletionListener = null;
            if (listener != null && !closed.get()) listener.run();
        }
    }

    private void failArrival(Exception error) {
        if (arrivalError != null) return;
        arrivalError = "Stream arrival GPU path failed: " + error;
        LimeLog.warning(arrivalError);
        arrivalReady = false;
        arrivalProgress = -1f;
        arrivalCompletionListener = null;
        releaseArrival();
        if (arrivalOnly) failure.run();
        else restoreCachedNormal();
    }

    private void releaseArrival() {
        stopArrivalTicks();
        handler.removeCallbacks(arrivalStateChange);
        arrivalStatePending.set(false);
        arrivalReconstructionDirty = true;
        if (arrival != null) { arrival.close(); arrival = null; }
        programUniforms.remove(arrivalPresentProgram);
        programUniforms.remove(arrivalSharpenProgram);
        if (arrivalPresentProgram != 0) GLES31.glDeleteProgram(arrivalPresentProgram);
        if (arrivalSharpenProgram != 0) GLES31.glDeleteProgram(arrivalSharpenProgram);
        arrivalPresentProgram = arrivalSharpenProgram = 0;
    }

    /**
     * Smoothed GPU execution time per frame, in milliseconds, read from the frame fences (the time queueing behind the
     * previous frame is not counted), a few frames after the draw. Until the first fence has been read, or when the
     * driver gives no fences, the CPU time of submitting the frame.
     */
    public float getGpuTimeMs() { return gpuTimeMs; }

    public float getGenerationGpuMs() {
        SharpenMeter meter = sharpenMeter;
        return frameGen != null && meter != null ? meter.generationMs() : -1f;
    }

    DisplayTimestampTracker.PresentWindow takePresentWindow() { return displayTimestamps.takePresentWindow(); }

    /**
     * Whether the picture is on this stage's own P010 SurfaceControl layer (an HDR or ten-bit stream): the stream window under it holds
     * only the black frame of [clearParent], so a screenshot must come from [capturePicture], not from the window.
     */
    public boolean ownsPictureLayer() { return tenBit && !arrivalOnly && !closed.get(); }

    /**
     * For a screenshot: the newest frame as this stage received it (the stream's size, before upscaling or sharpening; PQ code values in
     * an HDR stream), read on the GL thread and handed to [result] on the main thread, the bottom row first; null when there is none.
     */
    public void capturePicture(java.util.function.Consumer<com.limelight.utils.StreamScreenshot.StagePicture> result) {
        final Handler main = new Handler(android.os.Looper.getMainLooper());
        boolean posted = handler.post(() -> {
            com.limelight.utils.StreamScreenshot.StagePicture picture = null;
            try {
                if (!closed.get() && outputAttached) {
                    java.nio.FloatBuffer pixels = java.nio.ByteBuffer.allocateDirect(width * height * 16)
                            .order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer();
                    GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER,framebuffer);
                    GLES31.glReadPixels(0,0,width,height,GLES31.GL_RGBA,GLES31.GL_FLOAT,pixels);
                    GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER,0);
                    require(GLES31.glGetError()==GLES31.GL_NO_ERROR,"Screenshot read");
                    picture = new com.limelight.utils.StreamScreenshot.StagePicture(pixels,width,height);
                }
            } catch (RuntimeException | OutOfMemoryError e) {
                // A 4K frame is 133 MB here, more than a small heap has left: no screenshot, and the stream goes on
                LimeLog.warning("DELOS output screenshot read failed: " + e);
            }
            final com.limelight.utils.StreamScreenshot.StagePicture read = picture;
            main.post(() -> result.accept(read));
        });
        if (!posted) main.post(() -> result.accept(null));
    }

    /**
     * Smoothed time a frame spends in the output stage after the pacer released it, in milliseconds: the CPU time of
     * the draw (draw start to the end of the swap call) plus the GPU execution time. Frames waiting for a busy GPU
     * are not part of it, the bound keeps that wait to about one frame. 0 before the first frame.
     */
    public float getFrameToSwapMs() { return frameToSwapMs; }

    /** Called on the GL thread with each statistics window (about a second) of the output: the frame budget's measurement ([FrameBudget]). */
    public interface BudgetListener {
        /**
         * [expected] frames were due in [seconds] (the stream's frames and DELOS Tide's generated refreshes), [missed] of them were not
         * shown in time (dropped for a busy GPU, or a generated refresh that came late or found the GPU busy).
         */
        void onWindow(float seconds, int expected, int missed, boolean supersampling);
    }

    public void setBudgetListener(BudgetListener listener) { budgetListener = listener; }

    /** A finished statistics window: log it and hand the frame budget its counts. */
    private void onQueueWindow(FrameQueueStats window) {
        if (arrivalOnly) return;
        android.util.Log.d(FrameQueue.TAG,window.describe());
        final long late = frameGenLate - budgetLate, busy = frameGenBusy - budgetBusy, shown = frameGenShown - budgetShown;
        budgetLate = frameGenLate;
        budgetBusy = frameGenBusy;
        budgetShown = frameGenShown;
        BudgetListener listener = budgetListener;
        if (listener != null) {
            listener.onWindow(window.windowSeconds, (int) (window.arrived + shown + late + busy),
                    (int) (window.busySkipped + late + busy), supersampling);
        }
    }

    /**
     * Whether the next draw has to wait because the GPU still has the maximum number of frames in flight. Also
     * collects the finished frames' GPU times.
     */
    private boolean gpuBusy(long nowNs) {
        pollAnchorFences(nowNs);
        return gpuInFlight.shouldSkip(tenBit ? hdrFences : sdrFences,nowNs,gpuWorkSink);
    }

    private void scheduleRetry() {
        if (!retryPosted) {
            retryPosted = true;
            handler.postDelayed(retryTask,1);
        }
    }

    /**
     * Frame generation with supersampling: the supersampled [source] ([sw] × [sh]) resampled to the display's [w] × [h] by the
     * presentation pass, which then shows it and the frames made from it unscaled. The same picture as the presentation of the
     * supersampled one, made once per picture instead of per shown frame.
     */
    private int downscaleForGeneration(int source, int sw, int sh, int w, int h) {
        if (generationProgram == 0) {
            try { generationProgram = createUpscaleProgram(diagnosticContext,"delos/supersample_present.frag",false); }
            catch (Exception e) { throw new IllegalStateException("Frame generation downscale",e); }
        }
        if (generationTexture == 0 || generationWidth != w || generationHeight != h) {
            if (generationTexture != 0) GLES31.glDeleteTextures(1,new int[]{generationTexture},0);
            generationTexture = texture(GLES31.GL_TEXTURE_2D);
            GLES31.glTexStorage2D(GLES31.GL_TEXTURE_2D,1,tenBit ? GLES31.GL_RGBA16F : GLES31.GL_RGBA8,w,h);
            if (generationFramebuffer == 0) {
                int[] id = new int[1];
                GLES31.glGenFramebuffers(1,id,0);
                generationFramebuffer = id[0];
            }
            GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER,generationFramebuffer);
            GLES31.glFramebufferTexture2D(GLES31.GL_FRAMEBUFFER,GLES31.GL_COLOR_ATTACHMENT0,GLES31.GL_TEXTURE_2D,generationTexture,0);
            require(GLES31.glCheckFramebufferStatus(GLES31.GL_FRAMEBUFFER)==GLES31.GL_FRAMEBUFFER_COMPLETE,"Frame generation framebuffer");
            generationWidth = w;
            generationHeight = h;
        }
        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER,generationFramebuffer);
        drawProgram(generationProgram,source,w,h,sw,sh,false,true);
        return generationTexture;
    }

    private void releaseGenerationTarget() {
        if (generationTexture != 0) GLES31.glDeleteTextures(1,new int[]{generationTexture},0);
        if (generationFramebuffer != 0) GLES31.glDeleteFramebuffers(1,new int[]{generationFramebuffer},0);
        if (generationProgram != 0) {
            programUniforms.remove(generationProgram);
            GLES31.glDeleteProgram(generationProgram);
        }
        generationTexture = generationFramebuffer = generationProgram = generationWidth = generationHeight = 0;
    }

    private void ensureSupersampleTarget(int width, int height) {
        if (supersampleTexture != 0 && supersampleWidth == width && supersampleHeight == height) return;
        if (supersampleTexture == 0) supersampleTexture = texture(GLES31.GL_TEXTURE_2D);
        if (supersampleFramebuffer == 0) {
            int[] id = new int[1];
            GLES31.glGenFramebuffers(1,id,0);
            supersampleFramebuffer = id[0];
        }
        supersampleWidth = width;
        supersampleHeight = height;
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D,supersampleTexture);
        GLES31.glTexImage2D(GLES31.GL_TEXTURE_2D,0,tenBit ? GLES31.GL_RGBA16F : GLES31.GL_RGBA8,
                width,height,0,GLES31.GL_RGBA,tenBit ? GLES31.GL_HALF_FLOAT : GLES31.GL_UNSIGNED_BYTE,null);
        GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER,supersampleFramebuffer);
        GLES31.glFramebufferTexture2D(GLES31.GL_FRAMEBUFFER,GLES31.GL_COLOR_ATTACHMENT0,
                GLES31.GL_TEXTURE_2D,supersampleTexture,0);
        require(GLES31.glCheckFramebufferStatus(GLES31.GL_FRAMEBUFFER)==GLES31.GL_FRAMEBUFFER_COMPLETE,
                "Supersampling framebuffer");
    }

    /** {@code toOutput}: into the acquired output, which the HDR layer may store turned (HdrOutputOrientation). */
    private void drawProgram(int program, int source, int viewportWidth, int viewportHeight,
                             int sampledWidth, int sampledHeight, boolean toOutput, boolean reconstructionEnabled) {
        final boolean turned = toOutput && tenBit;
        if (turned && outputOrientation.swapped) GLES31.glViewport(0,0,viewportHeight,viewportWidth);
        else GLES31.glViewport(0,0,viewportWidth,viewportHeight);
        GLES31.glUseProgram(program);
        ProgramUniforms uniforms = programUniforms.get(program);
        GLES31.glUniform4f(uniforms.viewport,1f/sampledWidth,1f/sampledHeight,width,height);
        GLES31.glUniform1f(uniforms.strength,sharpness);
        GLES31.glUniform1i(uniforms.enabled,reconstructionEnabled ? 1 : 0);
        GLES31.glActiveTexture(GLES31.GL_TEXTURE0);
        GLES31.glBindTexture(GLES31.GL_TEXTURE_2D,source);
        GLES31.glUniform1i(uniforms.source,0);
        if (tenBit) GLES31.glUniform1i(uniforms.hdr,hdrActive ? 1 : 0);
        GLES31.glUniform1i(uniforms.orient,turned ? outputOrientation.vertexMapping : 0);
        GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP,0,4);
    }

    private static int texture(int target) {
        int[] id = new int[1]; GLES31.glGenTextures(1,id,0);
        GLES31.glBindTexture(target,id[0]);
        GLES31.glTexParameteri(target,GLES31.GL_TEXTURE_MIN_FILTER,GLES31.GL_LINEAR);
        GLES31.glTexParameteri(target,GLES31.GL_TEXTURE_MAG_FILTER,GLES31.GL_LINEAR);
        GLES31.glTexParameteri(target,GLES31.GL_TEXTURE_WRAP_S,GLES31.GL_CLAMP_TO_EDGE);
        GLES31.glTexParameteri(target,GLES31.GL_TEXTURE_WRAP_T,GLES31.GL_CLAMP_TO_EDGE);
        return id[0];
    }
    static int shader(int kind,String source) {
        int id=GLES31.glCreateShader(kind);
        GLES31.glShaderSource(id,source); GLES31.glCompileShader(id);
        int[] ok=new int[1]; GLES31.glGetShaderiv(id,GLES31.GL_COMPILE_STATUS,ok,0);
        if (ok[0]==0) { String log=GLES31.glGetShaderInfoLog(id); GLES31.glDeleteShader(id); throw new IllegalStateException(log); }
        return id;
    }
    static int program(String vertex,String fragment) {
        int vs=shader(GLES31.GL_VERTEX_SHADER,vertex), fs=0, p=0;
        try {
            fs=shader(GLES31.GL_FRAGMENT_SHADER,fragment); p=GLES31.glCreateProgram();
            GLES31.glAttachShader(p,vs); GLES31.glAttachShader(p,fs); GLES31.glLinkProgram(p);
            int[] ok=new int[1]; GLES31.glGetProgramiv(p,GLES31.GL_LINK_STATUS,ok,0);
            require(ok[0]!=0,"DELOS output link: "+GLES31.glGetProgramInfoLog(p));
            return p;
        } catch (RuntimeException e) { if(p!=0) GLES31.glDeleteProgram(p); throw e; }
        finally { GLES31.glDeleteShader(vs); if(fs!=0) GLES31.glDeleteShader(fs); }
    }
    private static void require(boolean condition,String message) { if(!condition) throw new IllegalStateException(message); }

    /** Queue GL-owned cleanup without extending the direct-output handover deadline. */
    void closeAsync() {
        if (!closed.compareAndSet(false,true)) return;
        handler.post(() -> { try { release(); } finally { thread.quitSafely(); frameThread.quitSafely(); } });
    }

    @Override public void close() {
        closeAsync();
        if (Thread.currentThread()!=thread) {
            try { thread.join(2000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
    }
    private void release() {
        // Every fence descriptor is closed exactly once: the ones still in flight are released here
        gpuInFlight.clear(tenBit ? hdrFences : sdrFences);
        closeAnchorFence(preparedFence);
        closeAnchorFence(shownFence);
        preparedFence = shownFence = -1;
        handler.removeCallbacks(retryTask);
        heldFrame = false;
        stopArrivalTicks();
        if (frameGenScheduled && choreographer != null) choreographer.removeFrameCallback(frameGenTick);
        frameGenScheduled = false;
        if (frameGen != null) { frameGen.close(); frameGen = null; }
        handler.removeCallbacks(arrivalStateChange);
        arrivalStatePending.set(false);
        arrivalCompletionListener = null;
        arrivalReady = false;
        cachedSource = 0;
        hdrFrameAcquired = false;
        if (hdrOutput!=0) { nativeDestroyHdr(hdrOutput); hdrOutput=0; }
        if (texture!=null) { texture.setOnFrameAvailableListener(null); texture.release(); texture=null; }
        if (decoderSurface!=null) { decoderSurface.release(); decoderSurface=null; }
        if (display!=EGL14.EGL_NO_DISPLAY) {
            if (context!=EGL14.EGL_NO_CONTEXT && window!=EGL14.EGL_NO_SURFACE) {
                EGL14.eglMakeCurrent(display,window,window,context);
                releaseArrival();
                if(copyProgram!=0) GLES31.glDeleteProgram(copyProgram);
                if (pearl != null) { pearl.release(); pearl = null; }
                if (pearlRepeat != null) { pearlRepeat.close(); pearlRepeat = null; }
                if(supersamplePresentProgram!=0) GLES31.glDeleteProgram(supersamplePresentProgram);
                if(sharpenProgram!=0) GLES31.glDeleteProgram(sharpenProgram);
                if(sharpenMeter!=null) { sharpenMeter.close(); sharpenMeter=null; }
                GLES31.glDeleteTextures(2,new int[]{externalTexture,colorTexture},0);
                if(supersampleTexture!=0) GLES31.glDeleteTextures(1,new int[]{supersampleTexture},0);
                GLES31.glDeleteFramebuffers(1,new int[]{framebuffer},0);
                if(supersampleFramebuffer!=0) GLES31.glDeleteFramebuffers(1,new int[]{supersampleFramebuffer},0);
                releaseGenerationTarget();
            }
            EGL14.eglMakeCurrent(display,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT);
            if(window!=EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display,window);
            if(pbuffer!=EGL14.EGL_NO_SURFACE && pbuffer!=window) EGL14.eglDestroySurface(display,pbuffer);
            if(context!=EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display,context);
            EGL14.eglTerminate(display);
            EGL14.eglReleaseThread();
        }
    }
    private static native long nativeCreateHdr(Surface output,int width,int height,boolean swapped,int transform);
    private static native int nativeAcquireHdr(long handle);
    private static native int nativeHdrWidth(long handle);
    private static native int nativeHdrHeight(long handle);
    private static native int nativePresentHdr(long handle,boolean hdr,long desiredPresentNs);
    private static native long nativeHdrGpuDone(long handle,int sequence);
    private static native int nativeGpuFenceCreate();
    private static native long nativeGpuFenceStatus(int fd);
    private static native void nativeGpuFenceClose(int fd);
    private static native int nativeHdrFrameTimestamps(long handle,int sequence,long[] out);
    private static native void nativeDestroyHdr(long handle);
    private static native boolean nativeFrameTimestampsEnable();
    private static native long nativeFrameNextId();
    private static native int nativeFrameTimestamps(long frameId,long[] out);
}
