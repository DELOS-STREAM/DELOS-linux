package com.limelight.nvstream.http;

import java.net.SocketTimeoutException;

/** The PC took the request to quit the running app and did not answer it in time: asking again would only wait as long again. */
public final class QuitTimeoutException extends SocketTimeoutException {
    public QuitTimeoutException(SocketTimeoutException cause) {
        super(cause.getMessage());
        initCause(cause);
    }
}
