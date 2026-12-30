package com.limelight.nvstream;

import com.limelight.nvstream.input.HostInput;

import java.util.function.Consumer;

/**
 * Tells once per stream and kind of input that the PC drops what the player sends: the host lets this device stream but not control it with
 * that input. {@link #used} is called for every input of the player, from any thread.
 */
final class InputPermissionWatch {
    private final Consumer<HostInput> denied;
    /** The bits of the inputs the PC drops and the player was not told about yet; none before the stream runs. */
    private volatile int untold;

    InputPermissionWatch(Consumer<HostInput> denied) {
        this.denied = denied;
    }

    /** The stream runs; {@code permission} is what this stream's serverinfo said, -1 for a host without permissions. */
    void streamStarted(int permission) {
        int bits = 0;
        if (permission >= 0) {
            for (HostInput input : HostInput.values()) bits |= input.permission & ~permission;
        }
        untold = bits;
    }

    void used(HostInput input) {
        if ((untold & input.permission) != 0) tell(input);
    }

    private void tell(HostInput input) {
        synchronized (this) {
            if ((untold & input.permission) == 0) return;
            untold &= ~input.permission;
        }
        denied.accept(input);
    }
}
