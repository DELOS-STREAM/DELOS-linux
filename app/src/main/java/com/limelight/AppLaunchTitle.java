package com.limelight;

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

    static String quitSuccess(String title, String namedPrefix, String generic) {
        return known(title) == null ? generic : namedPrefix + " " + title;
    }
}
