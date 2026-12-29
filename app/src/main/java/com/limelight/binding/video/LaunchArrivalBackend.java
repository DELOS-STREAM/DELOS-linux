package com.limelight.binding.video;

/**
 * Which output runs the arrival's effect, and what became of it. A backend that closes before the opening is prepared again when the
 * decoder has started again, once for each of its starts. Pure; all calls that change it come under the decoder's monitor or from it.
 */
final class LaunchArrivalBackend {
    static final String MISSING = "Stream arrival has no usable decoder output backend";
    static final long MISSING_WAIT_NS = 1_500_000_000L;

    private Object prepared;
    /** The decoder's start (counted from 1) the backend was prepared at. */
    private int preparedAt;
    private boolean lost, givenUp, complete;
    private String error;
    /** Since when the loader has asked for the effect; 0: not yet. */
    private long askedNs;

    /** Whether {@code backend} is still to be prepared. */
    synchronized boolean wants(Object backend) {
        return !complete && error == null && prepared != backend;
    }

    synchronized boolean isPrepared(Object backend) { return prepared == backend; }
    synchronized boolean isEmpty() { return prepared == null; }

    synchronized void prepared(Object backend, int decoderStart) {
        prepared = backend;
        preparedAt = decoderStart;
    }

    synchronized void asked(long nowNs) {
        if (askedNs == 0L) askedNs = nowNs;
    }

    /** The decoder runs (again): a backend has its whole time from here on. */
    synchronized void decoderStarted(long nowNs) {
        if (askedNs != 0L) askedNs = nowNs;
    }

    synchronized void closed(Object backend, String reason, boolean done) {
        if (prepared != backend) return;
        if (reason != null) error = reason;
        complete = done;
        lost = !done;
    }

    /** Whether a closed backend may be prepared again now; clears what it left. Never inside the opening ({@code opening}: it runs). */
    synchronized boolean retry(int decoderStart, boolean opening) {
        if (!lost || givenUp || opening || decoderStart <= preparedAt) return false;
        lost = false;
        prepared = null;
        error = null;
        return true;
    }

    /** The effect itself broke the decoder's output: it is not tried again. */
    synchronized void giveUp() { givenUp = true; }

    synchronized void fail(String reason) { error = reason; }
    synchronized void complete() { complete = true; }
    synchronized boolean isComplete() { return complete; }

    /** Why the effect is not there; an effect that is done has no error, however long ago it was asked for. */
    synchronized String error() { return complete ? null : error; }

    /** As {@link #error()}, where no backend exists: none came within {@link #MISSING_WAIT_NS} of the asking. */
    synchronized String missing(long nowNs) {
        if (!complete && error == null && askedNs != 0L && nowNs - askedNs >= MISSING_WAIT_NS) error = MISSING;
        return error();
    }
}
