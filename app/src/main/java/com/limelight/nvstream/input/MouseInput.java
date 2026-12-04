package com.limelight.nvstream.input;

/**
 * The mouse of a stream: what the touch contexts ({@code com.limelight.binding.input.touch}) send. A {@link
 * com.limelight.nvstream.StreamConnection} is one; DELOS for Linux hands the contexts its own.
 */
public interface MouseInput {
    void sendMouseMove(short deltaX, short deltaY);

    void sendMousePosition(short x, short y, short referenceWidth, short referenceHeight);

    void sendMouseMoveAsMousePosition(short deltaX, short deltaY, short referenceWidth, short referenceHeight);

    void sendMouseButtonDown(byte mouseButton);

    void sendMouseButtonUp(byte mouseButton);

    void sendMouseHighResScroll(short scrollAmount);

    void sendMouseHighResHScroll(short scrollAmount);
}
