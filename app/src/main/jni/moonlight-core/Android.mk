# Android.mk for moonlight-core and binding
MY_LOCAL_PATH := $(call my-dir)

include $(call all-subdir-makefiles)

LOCAL_PATH := $(MY_LOCAL_PATH)

include $(CLEAR_VARS)
LOCAL_MODULE    := moonlight-core

LOCAL_SRC_FILES := moonlight-common-c/src/AudioStream.c \
                   moonlight-common-c/src/ByteBuffer.c \
                   moonlight-common-c/src/Connection.c \
                   moonlight-common-c/src/ConnectionTester.c \
                   moonlight-common-c/src/ControlStream.c \
                   moonlight-common-c/src/FakeCallbacks.c \
                   moonlight-common-c/src/InputStream.c \
                   moonlight-common-c/src/LinkedBlockingQueue.c \
                   moonlight-common-c/src/Misc.c \
                   moonlight-common-c/src/Platform.c \
                   moonlight-common-c/src/PlatformCrypto.c \
                   moonlight-common-c/src/PlatformSockets.c \
                   moonlight-common-c/src/RtpAudioQueue.c \
                   moonlight-common-c/src/RtpVideoQueue.c \
                   moonlight-common-c/src/RtspConnection.c \
                   moonlight-common-c/src/RtspParser.c \
                   moonlight-common-c/src/SdpGenerator.c \
                   moonlight-common-c/src/SimpleStun.c \
                   moonlight-common-c/src/VideoDepacketizer.c \
                   moonlight-common-c/src/VideoStream.c \
                   moonlight-common-c/nanors/deps/obl/oblas_common.c \
                   moonlight-common-c/nanors/deps/obl/oblas_lite.c \
                   moonlight-common-c/nanors/rs.c \
                   moonlight-common-c/enet/callbacks.c \
                   moonlight-common-c/enet/compress.c \
                   moonlight-common-c/enet/host.c \
                   moonlight-common-c/enet/list.c \
                   moonlight-common-c/enet/packet.c \
                   moonlight-common-c/enet/peer.c \
                   moonlight-common-c/enet/protocol.c \
                   moonlight-common-c/enet/unix.c \
                   moonlight-common-c/enet/win32.c \
                   simplejni.c \
                   callbacks.c \
                   latency_threads.c \
                   minisdl.c \
                   ps_opus.c \
                   openssl_armcap.c \


LOCAL_C_INCLUDES := $(LOCAL_PATH)/moonlight-common-c/enet/include \
                    $(LOCAL_PATH)/moonlight-common-c/nanors/deps/obl \
                    $(LOCAL_PATH)/moonlight-common-c/nanors \
                    $(LOCAL_PATH)/moonlight-common-c/src \

LOCAL_CFLAGS := -DHAS_SOCKLEN_T=1 -DLC_ANDROID -DHAVE_CLOCK_GETTIME=1

# Debug builds run the core at release speed: with -O0 and the core's own checks (LC_DEBUG: assertions, and every frame waits for a
# parity packet and rebuilds a dropped one) a debug build says nothing about latency. The checks are an explicit choice:
# ./gradlew :app:assembleDebug -Pdelos.coreChecks (docs/BUILDING.md). -O2 comes after the NDK's -O0.
LOCAL_CFLAGS += -O2
ifeq ($(DELOS_CORE_CHECKS),1)
LOCAL_CFLAGS += -DLC_DEBUG
endif
ifeq ($(NDK_DEBUG),1)
# One log line a second about ENet's throttle while motion sensors are sent
LOCAL_CFLAGS += -DLC_INPUT_DIAGNOSTICS
endif
# For comparison only: -Pdelos.enetDefaultThrottle leaves ENet dropping unreliable packets as it does by default
ifeq ($(DELOS_ENET_DEFAULT_THROTTLE),1)
LOCAL_CFLAGS += -DLC_ENET_DEFAULT_THROTTLE
endif

LOCAL_LDLIBS := -llog -landroid -ldl -lEGL -lGLESv3 -laaudio
LOCAL_SRC_FILES += aaudio_renderer.c
LOCAL_SRC_FILES += ../delos-output/delos_hdr_output.cpp ../delos-output/delos_frame_timestamps.cpp ../delos-output/tide_frame_generation.cpp
LOCAL_CPPFLAGS += -std=c++17 -fexceptions -frtti

LOCAL_STATIC_LIBRARIES := libopus libcrypto cpufeatures

# Delos: the PyroWave renderer (Vulkan 1.3, 64-bit ABIs only), fed by callbacks.c; elsewhere a stub that
# reports PyroWave as unavailable
ifneq ($(filter arm64-v8a x86_64,$(TARGET_ARCH_ABI)),)
LOCAL_SRC_FILES += ../pyrowave-renderer/pyrowave_renderer.cpp                    ../pyrowave-renderer/pyrowaveframing.cpp \
                   ../pyrowave-renderer/pyrowave_yuv_gl.cpp
LOCAL_CFLAGS += -DDELOS_PYROWAVE
LOCAL_STATIC_LIBRARIES += pyrowave
LOCAL_LDLIBS += -landroid -ldl -lEGL -lGLESv3
else
LOCAL_SRC_FILES += ../pyrowave-renderer/pyrowave_stub.c
endif
LOCAL_LDFLAGS += -Wl,--exclude-libs,ALL

LOCAL_BRANCH_PROTECTION := standard

include $(BUILD_SHARED_LIBRARY)

$(call import-module,android/cpufeatures)
