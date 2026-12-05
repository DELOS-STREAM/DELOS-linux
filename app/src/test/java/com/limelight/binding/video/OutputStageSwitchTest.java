package com.limelight.binding.video;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.limelight.binding.video.OutputStageSwitch.Action.ADD;
import static com.limelight.binding.video.OutputStageSwitch.Action.NONE;
import static com.limelight.binding.video.OutputStageSwitch.Action.REMOVE;
import static com.limelight.binding.video.OutputStageSwitch.Action.REPLACE;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class OutputStageSwitchTest {
    @Test public void planFollowsTheWantedOutput() {
        assertEquals(NONE, OutputStageSwitch.plan(false, false, true));
        assertEquals(REMOVE, OutputStageSwitch.plan(false, true, true));
        assertEquals(REMOVE, OutputStageSwitch.plan(false, true, false));
        assertEquals(ADD, OutputStageSwitch.plan(true, false, true));
        assertEquals(NONE, OutputStageSwitch.plan(true, true, true));
        // Sharpen only <-> a scaling mode: the stage is rebuilt for the other output size
        assertEquals(REPLACE, OutputStageSwitch.plan(true, true, false));
    }

    @Test public void addingAStageMovesTheCodecOffTheWindowBeforeTheStageConnects() {
        FakeHost host = new FakeHost();
        host.plan = ADD;
        FakeStage stage = host.nextBuild = new FakeStage(host.window, "stage");

        host.switcher.apply();

        assertSame(stage, host.window.producer);
        assertSame(stage, host.codec.output);
        assertSame(stage, host.running);
        assertEquals(Arrays.asList("claim", "switched", "release"), host.events);
        assertFalse(host.switcher.waitsForDirectFrame());
    }

    @Test public void removingAStageKeepsItUntilTheCodecShowsAFrameQueuedAfterTheSwitch() {
        FakeHost host = new FakeHost();
        FakeStage stage = host.runOn(new FakeStage(host.window, "stage"));
        host.plan = REMOVE;
        host.lastQueuedUs = 1_000;

        host.switcher.apply();

        assertSame(host.codec, host.window.producer);
        assertNull(host.running);
        // The HDR stage's layer still covers the window: frames queued before the switch may have gone to the stage
        assertTrue(host.switcher.waitsForDirectFrame());
        host.switcher.onDirectFrame(990);
        host.switcher.onDirectFrame(1_000);
        assertTrue(host.discarded.isEmpty());
        host.switcher.onDirectFrame(1_016);
        assertEquals(Arrays.asList(stage), host.discarded);
        host.switcher.onDirectFrame(1_033);
        assertEquals(1, host.discarded.size());
    }

    @Test public void replacingAStageNeverHasTwoProducersAndRetiresTheOldOneOnTheNewOnesFirstPicture() {
        FakeHost host = new FakeHost();
        FakeStage old = host.runOn(new FakeStage(host.window, "old"));
        host.plan = REPLACE;
        FakeStage next = host.nextBuild = new FakeStage(host.window, "next");

        host.switcher.apply();

        assertSame(next, host.window.producer);
        assertSame(next, host.codec.output);
        // A frame rendered by the codec says nothing about the new stage's own output
        host.switcher.onDirectFrame(Long.MAX_VALUE - 1);
        assertTrue(host.discarded.isEmpty());
        next.presentFirstPicture();
        assertEquals(Arrays.asList(old), host.discarded);
    }

    @Test public void aWaitingStageGoesWhenTheNextSwitchStarts() {
        FakeHost host = new FakeHost();
        FakeStage first = host.runOn(new FakeStage(host.window, "first"));
        host.plan = REMOVE;
        host.switcher.apply();
        assertTrue(host.switcher.waitsForDirectFrame());

        host.plan = ADD;
        FakeStage second = host.nextBuild = new FakeStage(host.window, "second");
        host.switcher.apply();

        assertEquals(Arrays.asList(first), host.discarded);
        assertSame(second, host.window.producer);
        assertFalse(host.switcher.waitsForDirectFrame());
    }

    @Test public void nothingMovesWhenNoSwitchIsWantedOrPossible() {
        FakeHost host = new FakeHost();
        host.plan = NONE;
        host.switcher.apply();
        host.plan = null;
        host.switcher.apply();
        assertTrue(host.events.isEmpty());
        assertNull(host.codec.output);
    }

    @Test public void aStageThatCannotBeBuiltLeavesTheOutputAlone() {
        FakeHost host = new FakeHost();
        host.plan = ADD;
        host.nextBuild = null;

        host.switcher.apply();

        assertEquals(Arrays.asList("buildFailed"), host.events);
        assertNull(host.codec.output);
    }

    @Test public void aStageBuiltForAPlanThatNoLongerHoldsIsClosedWithoutTouchingTheOutput() {
        FakeHost host = new FakeHost();
        host.plan = ADD;
        host.claimAllowed = false;
        FakeStage stage = host.nextBuild = new FakeStage(host.window, "stage");

        host.switcher.apply();

        assertEquals(Arrays.asList(stage), host.discarded);
        assertNull(host.codec.output);
        assertNull(host.window.producer);
        assertFalse(host.events.contains("release"));
    }

    @Test public void aFailedSwitchHandsEveryStageToTheResetAndEndsTheClaim() {
        FakeHost host = new FakeHost();
        FakeStage old = host.runOn(new FakeStage(host.window, "old"));
        host.plan = REPLACE;
        FakeStage next = host.nextBuild = new FakeStage(host.window, "next");
        next.attachFails = true;

        host.switcher.apply();

        assertEquals(Arrays.asList("claim", "failed", "release"), host.events);
        assertEquals(Arrays.asList(old, next), host.failedStages);
        assertFalse(host.switcher.waitsForDirectFrame());
        assertNull(host.switcher.takeRetiring());
    }

    /** A BufferQueue's producer side: one connection at a time, as on a real window. */
    private static final class Window {
        Object producer;

        void connect(Object who) {
            if (producer != null) throw new IllegalStateException(who + " connected while " + producer + " is connected");
            producer = who;
        }

        void disconnect(Object who) {
            if (producer != who) throw new IllegalStateException(who + " is not connected");
            producer = null;
        }

        @Override public String toString() { return "window"; }
    }

    private static final class Codec {
        private final Window window;
        Object output;

        Codec(Window window) { this.window = window; }

        void setOutputSurface(Object surface) {
            if (output == window) window.disconnect(this);
            if (surface == window) window.connect(this);
            output = surface;
        }

        @Override public String toString() { return "codec"; }
    }

    private static final class FakeStage implements OutputStageSwitch.Stage<Object> {
        private final Window window;
        private final String name;
        private Runnable firstPresent;
        boolean attachFails;

        FakeStage(Window window, String name) { this.window = window; this.name = name; }

        void presentFirstPicture() {
            Runnable listener = firstPresent;
            firstPresent = null;
            if (listener != null) listener.run();
        }

        @Override public Object getDecoderSurface() { return this; }
        @Override public void attachOutput() {
            if (attachFails) throw new IllegalStateException("EGL_BAD_ALLOC");
            window.connect(this);
        }
        @Override public void detachOutput() { window.disconnect(this); }
        @Override public void setFirstPresentListener(Runnable listener) { firstPresent = listener; }
        @Override public String toString() { return name; }
    }

    private static final class FakeHost implements OutputStageSwitch.Host<Object, FakeStage> {
        final Window window = new Window();
        final Codec codec = new Codec(window);
        final OutputStageSwitch<Object, FakeStage> switcher = new OutputStageSwitch<>(this);
        final List<String> events = new ArrayList<>();
        final List<FakeStage> discarded = new ArrayList<>();
        List<FakeStage> failedStages;
        OutputStageSwitch.Action plan;
        FakeStage running, nextBuild;
        boolean claimAllowed = true;
        long lastQueuedUs;

        /** The stream runs on {@code stage}: the codec decodes into it and it draws on the window. */
        FakeStage runOn(FakeStage stage) {
            codec.setOutputSurface(stage);
            stage.attachOutput();
            running = stage;
            return stage;
        }

        @Override public OutputStageSwitch.Plan<FakeStage> plan() {
            return plan != null ? new OutputStageSwitch.Plan<>(plan, running) : null;
        }

        @Override public FakeStage build() { return nextBuild; }
        @Override public void buildFailed() { events.add("buildFailed"); }

        @Override public boolean claim(OutputStageSwitch.Plan<FakeStage> planned) {
            if (!claimAllowed) return false;
            events.add("claim");
            return true;
        }

        @Override public long moveCodec(Object surface, FakeStage next) {
            codec.setOutputSurface(surface);
            running = next;
            return lastQueuedUs;
        }

        @Override public Object window() { return window; }
        @Override public void discard(FakeStage stage) { discarded.add(stage); }
        @Override public void switched(FakeStage next) { events.add("switched"); }

        @Override public void failed(RuntimeException error, List<FakeStage> stages) {
            events.add("failed");
            failedStages = stages;
        }

        @Override public void release() { events.add("release"); }
    }
}
