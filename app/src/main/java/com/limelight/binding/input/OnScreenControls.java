package com.limelight.binding.input;

/** On-screen gamepad controls over the stream: the free layout ({@code VirtualController}) or DELOS Geranos. */
public interface OnScreenControls {
    /** Whether the user wants them visible, unaffected by a temporary hide. */
    boolean isShown();

    void show();

    /** Hides them; a {@code temporary} hide (Picture-in-Picture) keeps {@link #isShown}. */
    void hide(boolean temporary);

    /** Shows or hides them; returns whether they show now. */
    boolean toggle();

    void setOpacity(int percent);

    /** Lays them out on the frame they are drawn in, and again whenever its size changes. */
    void refreshLayout();

    /** Takes them off the stream for good. */
    void remove();

    /** Adds the room each control takes to {@code out}, in px of the frame they are drawn in; nothing while they are hidden. */
    void addBounds(java.util.List<android.graphics.RectF> out);

    /** The user is moving or resizing them: touches must not reach the stream. */
    boolean isEditing();
}
