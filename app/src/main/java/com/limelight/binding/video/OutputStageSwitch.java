package com.limelight.binding.video;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Delos: a live change of the decoder's GL output stage (the upscaler and frame generation on, off, or rebuilt for another output
 * size) without a decoder reset. A reset drops the decoder's reference frames: the picture stops until the host sends a new IDR
 * frame, and the new stage's window starts empty. Here the codec keeps decoding and only moves its output with
 * MediaCodec.setOutputSurface, as the iPad's renderer only changes its pass. The window has one producer at a time (the codec or
 * the stage's EGL output) and keeps its last picture through the move, so the old picture stays until the new output draws the
 * next frame. The replaced stage is closed only once the new output has shown a picture: an HDR stage's own layer covers the window
 * until then. {@code S} is the surface type, {@code T} the stage (SgsrRenderer).
 */
final class OutputStageSwitch<S, T extends OutputStageSwitch.Stage<S>> {
    enum Action {
        /** The running output is the wanted one. */
        NONE,
        /** Direct output to a new stage. */
        ADD,
        /** The stage to direct output. */
        REMOVE,
        /** The stage to a new one built for another output size (Sharpen only's stream size or the display's). */
        REPLACE
    }

    static Action plan(boolean stageWanted, boolean stageRunning, boolean geometryMatches) {
        if (!stageWanted) return stageRunning ? Action.REMOVE : Action.NONE;
        if (!stageRunning) return Action.ADD;
        return geometryMatches ? Action.NONE : Action.REPLACE;
    }

    /** An output stage: the codec's surface into it and its own output onto the window. */
    interface Stage<S> {
        S getDecoderSurface();

        /** Connects the stage's output to the window; the codec must have left the window. */
        void attachOutput();

        /** Disconnects the stage's output from the window, which keeps the last picture. */
        void detachOutput();

        /** Runs {@code listener} once when the stage has presented its first picture. */
        void setFirstPresentListener(Runnable listener);
    }

    /** What a switch does and the stage running when it was planned (null: direct output). */
    static final class Plan<T> {
        final Action action;
        final T running;

        Plan(Action action, T running) {
            this.action = action;
            this.running = running;
        }
    }

    /** The decoder's side of a switch. */
    interface Host<S, T> {
        /** The switch the settings want now; null while the codec cannot move its output (stopping, a reset pending). */
        Plan<T> plan();

        /** A new stage for the current settings, built without its window output; null when no stage can run. */
        T build();

        /** No stage could be built: the upscaler is unavailable. */
        void buildFailed();

        /** Reserves the output for this switch if {@code plan} still holds (no reset or other change since); false otherwise. */
        boolean claim(Plan<T> plan);

        /** Moves the codec's output to {@code surface} and makes {@code next} the running stage; returns the last frame queued. */
        long moveCodec(S surface, T next);

        /** The window the codec draws on without a stage. */
        S window();

        /** Closes a stage that is off the window. */
        void discard(T stage);

        /** The switch is done: {@code next} runs (null: direct output). */
        void switched(T next);

        /** The switch failed after the claim: the host closes {@code stages} and rebuilds its output with a decoder reset. */
        void failed(RuntimeException error, List<T> stages);

        /** Ends the claim. */
        void release();
    }

    private final Host<S, T> host;
    // The stage a switch replaced, kept until the new output has shown a picture
    private final AtomicReference<T> retiring = new AtomicReference<>();
    // A frame the codec renders on the window after this one was queued after the switch (before it: the old stage's, maybe)
    private volatile long lastQueuedAtSwitchUs = Long.MAX_VALUE;
    // The last switch went to direct output: the codec's own frames on the window retire the replaced stage
    private volatile boolean direct;

    OutputStageSwitch(Host<S, T> host) {
        this.host = host;
    }

    /** Brings the output to the stage the settings want, if it is not that already. Not on the codec's threads. */
    void apply() {
        Plan<T> plan = host.plan();
        if (plan == null || plan.action == Action.NONE) return;
        T next = null;
        if (plan.action != Action.REMOVE) {
            // Built before the claim (the shaders take a while to compile): the stream runs on the old output meanwhile
            next = host.build();
            if (next == null) {
                host.buildFailed();
                return;
            }
        }
        if (!host.claim(plan)) {
            // A reset rebuilt the output or the settings changed again meanwhile: their own switch follows
            if (next != null) host.discard(next);
            return;
        }
        final T from = plan.running;
        final T to = next;
        try {
            retireNow();
            // No frame proves the switch until the codec has moved
            lastQueuedAtSwitchUs = Long.MAX_VALUE;
            direct = to == null;
            if (from != null) retiring.set(from);
            run(surface -> lastQueuedAtSwitchUs = host.moveCodec(surface, to), host.window(), from, to);
            if (from != null && to != null) to.setFirstPresentListener(this::retireNow);
            host.switched(to);
        } catch (RuntimeException e) {
            List<T> stages = new ArrayList<>(3);
            T waiting = retiring.getAndSet(null);
            for (T stage : java.util.Arrays.asList(from, to, waiting)) {
                if (stage != null && !stages.contains(stage)) stages.add(stage);
            }
            host.failed(e, stages);
        } finally {
            host.release();
        }
    }

    /** Whether a replaced stage waits for the codec's first frame on the window (the frame-rendered callbacks are wanted). */
    boolean waitsForDirectFrame() {
        return direct && retiring.get() != null;
    }

    /** The codec rendered the frame {@code ptsUs} on the window: once it was queued after the switch, the replaced stage goes. */
    void onDirectFrame(long ptsUs) {
        if (direct && ptsUs > lastQueuedAtSwitchUs) retireNow();
    }

    /** The replaced stage, taken to be closed at once (the output is rebuilt or the decoder released); null when none waits. */
    T takeRetiring() {
        return retiring.getAndSet(null);
    }

    private void retireNow() {
        T replaced = retiring.getAndSet(null);
        if (replaced != null) host.discard(replaced);
    }

    interface Codec<S> {
        void setOutputSurface(S surface);
    }

    /**
     * Moves the codec's output from {@code from} to {@code to} (null: the window directly), with one producer on the window at
     * every step: the old output leaves it first and the new one connects last.
     */
    static <S> void run(Codec<S> codec, S window, Stage<S> from, Stage<S> to) {
        if (from != null) from.detachOutput();
        codec.setOutputSurface(to != null ? to.getDecoderSurface() : window);
        if (to != null) to.attachOutput();
    }
}
