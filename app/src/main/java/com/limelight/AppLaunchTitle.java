package com.limelight;

import java.net.SocketTimeoutException;

final class AppLaunchTitle {
    private AppLaunchTitle() {}

    static String known(String title) {
        return title == null || title.trim().isEmpty() ? null : title;
    }

    static boolean matches(String requestedUuid, int requestedId, String candidateUuid, int candidateId) {
        if (requestedUuid != null && !requestedUuid.isEmpty()) {
            return requestedUuid.equalsIgnoreCase(candidateUuid);
        }
        return requestedId > 0 && requestedId == candidateId;
    }

    /**
     * What the PC said when it refused to quit the game, or what went wrong on the way to it, shown as it is; null when the app's
     * own text says it, as for a PC that does not answer.
     */
    static String quitRefusal(Exception e) {
        String message = e instanceof SocketTimeoutException ? null : e.getMessage();
        return message == null || message.isEmpty() ? null : message;
    }

    static String quitSuccess(String title, String namedPrefix, String generic) {
        return known(title) == null ? generic : namedPrefix + " " + title;
    }
}
