package com.limelight.nvstream.input;

import androidx.annotation.StringRes;

import com.limelight.R;

/** A kind of input a paired device sends, with its bit in the host's {@code Permission} (Apollo's and Vibepollo's {@code crypto::PERM}). */
public enum HostInput {
    CONTROLLER(0x0100, R.string.conn_input_denied_controller),
    TOUCH(0x0200, R.string.conn_input_denied_touch),
    PEN(0x0400, R.string.conn_input_denied_pen),
    MOUSE(0x0800, R.string.conn_input_denied_mouse),
    KEYBOARD(0x1000, R.string.conn_input_denied_keyboard);

    /** Its bit in {@link com.limelight.nvstream.http.ComputerDetails#permission}. */
    public final int permission;
    /** What the player reads when the PC does not allow it. */
    @StringRes
    public final int denied;

    HostInput(int permission, @StringRes int denied) {
        this.permission = permission;
        this.denied = denied;
    }
}
