# libxbox-transport.so: the secured transport of an Xbox stream (xs_transport.h), a library of its own beside moonlight-core. Built only
# with DELOS_XBOX_TRANSPORT=1, which app/build.gradle sets for the debug build type, and only for the ABIs with prebuilt static
# libraries (tools/xbox/build-transport-libs.sh, docs/THIRD_PARTY.md).
ifeq ($(DELOS_XBOX_TRANSPORT),1)
XS_PATH := $(call my-dir)
ifneq ($(wildcard $(XS_PATH)/prebuilt/$(TARGET_ARCH_ABI)/libdatachannel.a),)

LOCAL_PATH := $(XS_PATH)

define xs_prebuilt
include $$(CLEAR_VARS)
LOCAL_MODULE := xs_$(1)
LOCAL_SRC_FILES := prebuilt/$$(TARGET_ARCH_ABI)/lib$(1).a
include $$(PREBUILT_STATIC_LIBRARY)
endef
$(foreach lib,datachannel juice srtp2 usrsctp ssl,$(eval $(call xs_prebuilt,$(lib))))

include $(CLEAR_VARS)
LOCAL_MODULE := xbox-transport
# openssl_armcap.c: this library carries its own copy of the shipped libcrypto, so it needs the same guard
LOCAL_SRC_FILES := xs_rtp.c xs_h264.c xs_rate.c xs_input.c xs_transport_ldc.cpp xs_jni.cpp ../moonlight-core/openssl_armcap.c
LOCAL_C_INCLUDES := $(LOCAL_PATH)/prebuilt/include
LOCAL_CFLAGS := -O2 -Wall -Wextra -fvisibility=hidden -ffunction-sections -fdata-sections -DRTC_STATIC -DRTC_ENABLE_WEBSOCKET=0 -DRTC_ENABLE_MEDIA=1
LOCAL_CPPFLAGS := -std=c++17 -fexceptions -frtti
LOCAL_STATIC_LIBRARIES := xs_datachannel xs_juice xs_srtp2 xs_usrsctp xs_ssl libcrypto
LOCAL_LDFLAGS := -Wl,--exclude-libs,ALL -Wl,--gc-sections
LOCAL_BRANCH_PROTECTION := standard
include $(BUILD_SHARED_LIBRARY)

endif
endif
