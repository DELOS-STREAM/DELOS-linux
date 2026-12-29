# Gradle asks ndk-build for its libraries anew only when this file changes, not when one of a subdirectory does: a library or an ABI that
# is added there has to be named here, or an older build directory goes on without it.
# xbox-transport: arm64-v8a, armeabi-v7a (debug builds)
include $(call all-subdir-makefiles)
