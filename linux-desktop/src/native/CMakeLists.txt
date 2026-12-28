cmake_minimum_required(VERSION 3.20)
project(delos_sdl_controller LANGUAGES C CXX)

find_package(JNI REQUIRED)
find_package(PkgConfig REQUIRED)
# std::thread and std::condition_variable need libpthread before glibc 2.34 (Steam Runtime sniper, DELOS-STREAM/DELOS-linux#18)
find_package(Threads REQUIRED)
pkg_check_modules(SDL2 REQUIRED IMPORTED_TARGET sdl2)
pkg_check_modules(FFMPEG REQUIRED IMPORTED_TARGET libavcodec libavutil libswscale)
pkg_check_modules(FFMPEG_TRAILER REQUIRED IMPORTED_TARGET libavformat libavcodec libavutil libswscale libswresample)
pkg_check_modules(OPUS REQUIRED IMPORTED_TARGET opus)
pkg_check_modules(PULSE REQUIRED IMPORTED_TARGET libpulse)
pkg_check_modules(EGL REQUIRED IMPORTED_TARGET egl glesv2 libdrm libva libva-drm)
# The window's GL (Skiko draws with GLX on Linux): the video frames are imported into it
pkg_check_modules(GLX REQUIRED IMPORTED_TARGET gl x11)

get_filename_component(DELOS_REPO_ROOT "${CMAKE_CURRENT_LIST_DIR}/../../.." ABSOLUTE)
include("${CMAKE_CURRENT_LIST_DIR}/reproducible-paths.cmake")
find_library(MOONLIGHT_COMMON_C_LIBRARY
    NAMES moonlight-common-c
    PATHS "${DELOS_REPO_ROOT}/build-linux/core"
    NO_DEFAULT_PATH
    REQUIRED)

set(MOONBRIDGE_SOURCE "${DELOS_REPO_ROOT}/app/src/main/jni/moonlight-core")
# Android's NDK headers bring NULL in through jni.h; glibc's do not, and controller_list.h (minisdl.c) uses it.
set_source_files_properties("${MOONBRIDGE_SOURCE}/minisdl.c" PROPERTIES COMPILE_OPTIONS "-include;stddef.h")

# minisdl.c: SDL's controller list (GuessControllerType), the pad's type as Android's MoonBridge.guessControllerType finds it
add_library(delos-sdl-controller SHARED sdl_controller.cpp "${MOONBRIDGE_SOURCE}/minisdl.c")
target_compile_features(delos-sdl-controller PRIVATE c_std_11 cxx_std_17)
target_include_directories(delos-sdl-controller PRIVATE
    ${JNI_INCLUDE_DIRS}
    "${MOONBRIDGE_SOURCE}"
    "${MOONBRIDGE_SOURCE}/moonlight-common-c/src")
target_link_libraries(delos-sdl-controller PRIVATE PkgConfig::SDL2 "${MOONLIGHT_COMMON_C_LIBRARY}" Threads::Threads)
set_target_properties(delos-sdl-controller PROPERTIES
    C_VISIBILITY_PRESET hidden
    CXX_VISIBILITY_PRESET hidden
    BUILD_RPATH "$ORIGIN"
    INSTALL_RPATH "$ORIGIN"
    BUILD_WITH_INSTALL_RPATH TRUE)

# PyroWave (Vibepollo's GPU wavelet codec): the vendored codec and Granite, the same sources and defines as Android's
# app/src/main/jni/pyrowave/Android.mk. Granite loads Vulkan at run time (volk), so no library here links a Vulkan loader.
set(PYROWAVE_SOURCE "${DELOS_REPO_ROOT}/app/src/main/jni/pyrowave")
set(PYROWAVE_DIR "${PYROWAVE_SOURCE}/pyrowave")
add_library(delos-pyrowave STATIC
    "${PYROWAVE_SOURCE}/pyrowave/pyrowave_c.cpp" "${PYROWAVE_SOURCE}/pyrowave/pyrowave_common.cpp" "${PYROWAVE_SOURCE}/pyrowave/pyrowave_decoder.cpp" "${PYROWAVE_SOURCE}/pyrowave/pyrowave_encoder.cpp"
    "${PYROWAVE_SOURCE}/pyrowave/Granite/video/scaler.cpp" "${PYROWAVE_SOURCE}/volk_platform.c"
    "${PYROWAVE_SOURCE}/pyrowave/Granite/math/aabb.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/math/frustum.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/math/interpolation.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/math/math.cpp"
    "${PYROWAVE_SOURCE}/pyrowave/Granite/math/muglm/muglm.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/math/transforms.cpp"
    "${PYROWAVE_SOURCE}/pyrowave/Granite/util/aligned_alloc.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/util/arena_allocator.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/util/cli_parser.cpp"
    "${PYROWAVE_SOURCE}/pyrowave/Granite/util/dynamic_library.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/util/environment.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/util/logging.cpp"
    "${PYROWAVE_SOURCE}/pyrowave/Granite/util/message_queue.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/util/slab_allocator.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/util/string_helpers.cpp"
    "${PYROWAVE_SOURCE}/pyrowave/Granite/util/thread_id.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/util/thread_name.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/util/thread_priority.cpp"
    "${PYROWAVE_SOURCE}/pyrowave/Granite/util/timeline_trace_file.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/util/timer.cpp"
    "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/breadcrumbs.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/buffer.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/buffer_pool.cpp"
    "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/command_buffer.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/command_pool.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/context.cpp"
    "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/cookie.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/descriptor_set.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/device.cpp"
    "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/event_manager.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/fence.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/fence_manager.cpp"
    "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/image.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/indirect_layout.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/memory_allocator.cpp"
    "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/pipeline_cache.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/pipeline_event.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/query_pool.cpp"
    "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/render_pass.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/renderdoc_capture.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/rtas.cpp"
    "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/sampler.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/semaphore.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/semaphore_manager.cpp"
    "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/shader.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/texture/texture_format.cpp" "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/wsi.cpp"
    "${PYROWAVE_SOURCE}/pyrowave/Granite/vulkan/wsi_pacer.cpp")
target_compile_features(delos-pyrowave PRIVATE cxx_std_14)
target_include_directories(delos-pyrowave PUBLIC
    "${PYROWAVE_SOURCE}"
    "${PYROWAVE_DIR}"
    "${PYROWAVE_DIR}/Granite/third_party/khronos/vulkan-headers/include"
    PRIVATE
    "${PYROWAVE_DIR}/shaders"
    "${PYROWAVE_DIR}/Granite/video"
    "${PYROWAVE_DIR}/Granite/vulkan"
    "${PYROWAVE_DIR}/Granite/util"
    "${PYROWAVE_DIR}/Granite/math"
    "${PYROWAVE_DIR}/Granite/application/global"
    "${PYROWAVE_DIR}/Granite/third_party/volk"
    "${PYROWAVE_DIR}/Granite/third_party/renderdoc")
target_compile_definitions(delos-pyrowave PRIVATE GRANITE_SHIPPING GRANITE_RENDERDOC_CAPTURE PYROWAVE_PRECISION=1)
target_compile_options(delos-pyrowave PRIVATE -O2 -Wno-unused-parameter -Wno-unused-variable)
# Granite's math needs SSE3 on x86 (PyroWave's own CMakeLists.txt sets it too); every x86-64 CPU that runs Vulkan 1.3 has it
if(CMAKE_SYSTEM_PROCESSOR MATCHES "(x86)|(X86)|(amd64)|(AMD64)")
    target_compile_options(delos-pyrowave PRIVATE -msse3)
endif()
set_target_properties(delos-pyrowave PROPERTIES
    POSITION_INDEPENDENT_CODE ON
    C_VISIBILITY_PRESET hidden
    CXX_VISIBILITY_PRESET hidden
    VISIBILITY_INLINES_HIDDEN ON)
target_link_libraries(delos-pyrowave PUBLIC Threads::Threads ${CMAKE_DL_LIBS})
set(PYROWAVE_RENDERER_SOURCE "${DELOS_REPO_ROOT}/app/src/main/jni/pyrowave-renderer")

# ps_opus.c: the Opus decoder and microphone encoder of a PlayStation stream (com.limelight.ps.PsOpus, PsOpusEncoder), as on Android
add_library(delos-core-bridge SHARED moonlight_core_bridge.cpp ffmpeg_video_decoder.cpp linux_audio_renderer.cpp sdl_video_renderer.cpp egl_dma_buf_renderer.cpp
    video_gl_frames.cpp delos_gl.cpp va_surface_export.cpp hdr_presenter_bridge.cpp hdr_stage_gl.cpp pyrowave_video.cpp
    "${PYROWAVE_RENDERER_SOURCE}/pyrowaveframing.cpp"
    "${MOONBRIDGE_SOURCE}/callbacks.c" "${MOONBRIDGE_SOURCE}/simplejni.c" "${MOONBRIDGE_SOURCE}/minisdl.c" "${MOONBRIDGE_SOURCE}/ps_opus.c")
target_compile_features(delos-core-bridge PRIVATE c_std_11 cxx_std_17)
target_compile_definitions(delos-core-bridge PRIVATE DELOS_LINUX_NATIVE HAS_SOCKLEN_T)
target_include_directories(delos-core-bridge PRIVATE
    ${JNI_INCLUDE_DIRS}
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${PYROWAVE_RENDERER_SOURCE}"
    "${MOONBRIDGE_SOURCE}/moonlight-common-c/src"
    "${MOONBRIDGE_SOURCE}/moonlight-common-c/enet/include")
target_link_libraries(delos-core-bridge PRIVATE delos-pyrowave "${MOONLIGHT_COMMON_C_LIBRARY}" PkgConfig::FFMPEG PkgConfig::OPUS PkgConfig::PULSE PkgConfig::SDL2 PkgConfig::EGL PkgConfig::GLX
    ${CMAKE_DL_LIBS})
target_link_options(delos-core-bridge PRIVATE -Wl,--no-undefined)
set_target_properties(delos-core-bridge PROPERTIES
    CXX_VISIBILITY_PRESET hidden
    BUILD_RPATH "$ORIGIN"
    INSTALL_RPATH "$ORIGIN"
    BUILD_WITH_INSTALL_RPATH TRUE)

# Steam trailers in the game overview (shell-desktop's TrailerEngine): a library of its own, so a system without
# libavformat or libswresample loses the trailers and nothing else.
add_library(delos-trailer SHARED trailer_decoder.cpp trailer_jni.cpp)
target_compile_features(delos-trailer PRIVATE cxx_std_17)
target_include_directories(delos-trailer PRIVATE ${JNI_INCLUDE_DIRS})
target_link_libraries(delos-trailer PRIVATE PkgConfig::FFMPEG_TRAILER Threads::Threads)
target_link_options(delos-trailer PRIVATE -Wl,--no-undefined)
set_target_properties(delos-trailer PROPERTIES
    CXX_VISIBILITY_PRESET hidden
    BUILD_RPATH "$ORIGIN"
    INSTALL_RPATH "$ORIGIN"
    BUILD_WITH_INSTALL_RPATH TRUE)

# The system's output volume for the volume dial (SystemVolume.kt): a library of its own, so a system without libpulse loses the
# DELOS dial (the volume keys stay the desktop's) and nothing else.
add_library(delos-volume SHARED system_volume.cpp)
target_compile_features(delos-volume PRIVATE cxx_std_17)
target_include_directories(delos-volume PRIVATE ${JNI_INCLUDE_DIRS})
target_link_libraries(delos-volume PRIVATE PkgConfig::PULSE Threads::Threads)
target_link_options(delos-volume PRIVATE -Wl,--no-undefined)
set_target_properties(delos-volume PROPERTIES
    CXX_VISIBILITY_PRESET hidden
    BUILD_RPATH "$ORIGIN"
    INSTALL_RPATH "$ORIGIN"
    BUILD_WITH_INSTALL_RPATH TRUE)

# The secured transport of an XBOX stream (xs_transport.h), Android's libxbox-transport.so: only a debug build (-PdelosDebug) has it, from
# the libraries of tools/linux/build-xbox-transport-libs.sh in DELOS_XBOX_LIBS. OpenSSL is the system's, as the stream core's.
set(DELOS_XBOX_LIBS "" CACHE PATH "The XBOX transport's build directory; empty: this build has no XBOX transport")
if(DELOS_XBOX_LIBS)
    pkg_check_modules(OPENSSL_XBOX REQUIRED IMPORTED_TARGET libssl libcrypto)
    set(XBOX_TRANSPORT_SOURCE "${DELOS_REPO_ROOT}/app/src/main/jni/xbox-transport")
    add_library(delos-xbox-transport SHARED "${XBOX_TRANSPORT_SOURCE}/xs_rtp.c" "${XBOX_TRANSPORT_SOURCE}/xs_h264.c" "${XBOX_TRANSPORT_SOURCE}/xs_rate.c"
        "${XBOX_TRANSPORT_SOURCE}/xs_input.c" "${XBOX_TRANSPORT_SOURCE}/xs_transport_ldc.cpp" "${XBOX_TRANSPORT_SOURCE}/xs_jni.cpp")
    target_compile_features(delos-xbox-transport PRIVATE c_std_11 cxx_std_17)
    target_compile_definitions(delos-xbox-transport PRIVATE _GNU_SOURCE RTC_STATIC RTC_ENABLE_WEBSOCKET=0 RTC_ENABLE_MEDIA=1)
    target_compile_options(delos-xbox-transport PRIVATE -O2 -Wall -Wextra -ffunction-sections -fdata-sections)
    target_include_directories(delos-xbox-transport PRIVATE ${JNI_INCLUDE_DIRS} "${DELOS_XBOX_LIBS}/libdatachannel/include")
    target_link_libraries(delos-xbox-transport PRIVATE "${DELOS_XBOX_LIBS}/out/host/lib/libdatachannel.a" "${DELOS_XBOX_LIBS}/out/host/lib/libjuice.a"
        "${DELOS_XBOX_LIBS}/out/host/lib/libsrtp2.a" "${DELOS_XBOX_LIBS}/out/host/lib/libusrsctp.a" PkgConfig::OPENSSL_XBOX Threads::Threads)
    target_link_options(delos-xbox-transport PRIVATE -Wl,--no-undefined -Wl,--exclude-libs,ALL -Wl,--gc-sections)
    set_target_properties(delos-xbox-transport PROPERTIES
        C_VISIBILITY_PRESET hidden
        CXX_VISIBILITY_PRESET hidden
        BUILD_RPATH "$ORIGIN"
        INSTALL_RPATH "$ORIGIN"
        BUILD_WITH_INSTALL_RPATH TRUE)
endif()

# MoonBridge's init alone, for a system where the stream core cannot load (NativeMoonlightCore.loadFallback, DELOS-linux#18): it
# needs nothing but libc, so the shell keeps working and the stream start reports the missing library.
add_library(delos-core-fallback SHARED core_fallback.c)
target_include_directories(delos-core-fallback PRIVATE ${JNI_INCLUDE_DIRS})
target_link_options(delos-core-fallback PRIVATE -Wl,--no-undefined)
set_target_properties(delos-core-fallback PROPERTIES C_VISIBILITY_PRESET hidden)

# Real-trailer smoke program: delos-trailer-smoke SECONDS URL [SOUND_URL] (network). Not part of the user package.
add_executable(delos-trailer-smoke trailer_smoke.cpp trailer_decoder.cpp)
target_compile_features(delos-trailer-smoke PRIVATE cxx_std_17)
target_link_libraries(delos-trailer-smoke PRIVATE PkgConfig::FFMPEG_TRAILER Threads::Threads)

# Surround check (DELOS-STREAM/DELOS-android#176): delos-surround-smoke [--sink NULL_SINK --sink-channels N]. Not part of the user package.
pkg_check_modules(PULSE_SIMPLE REQUIRED IMPORTED_TARGET libpulse-simple)
add_executable(delos-surround-smoke surround_smoke.cpp linux_audio_renderer.cpp)
target_compile_features(delos-surround-smoke PRIVATE cxx_std_17)
target_link_libraries(delos-surround-smoke PRIVATE PkgConfig::OPUS PkgConfig::PULSE PkgConfig::PULSE_SIMPLE Threads::Threads)

# The sound output's waits and recovery (DELOS-STREAM/DELOS-linux#57) against a sound server made up in the program: libpulse's headers
# only, the functions are the program's own. Not part of the user package.
add_executable(delos-audio-output-smoke audio_output_smoke.cpp linux_audio_renderer.cpp)
target_compile_features(delos-audio-output-smoke PRIVATE cxx_std_17)
target_include_directories(delos-audio-output-smoke PRIVATE ${PULSE_INCLUDE_DIRS})
target_link_libraries(delos-audio-output-smoke PRIVATE PkgConfig::OPUS Threads::Threads)

# Explicit SDL video renderer smoke program; run with SDL_VIDEODRIVER=dummy
# for a headless lifecycle/queue check. It is not part of the user package.
add_executable(delos-sdl-video-smoke sdl_video_renderer_smoke.cpp sdl_video_renderer.cpp)
target_compile_features(delos-sdl-video-smoke PRIVATE cxx_std_17)
target_link_libraries(delos-sdl-video-smoke PRIVATE PkgConfig::SDL2 Threads::Threads)

# The HDR presenter (DELOS-STREAM/DELOS-linux#7): a Vulkan stream window drawn by libplacebo, after Moonlight Qt's plvk.cpp. A library
# of its own that the stream bridge opens at run time: a computer without libplacebo or a Vulkan loader loses HDR and nothing else.
option(DELOS_HDR "Build the HDR presenter (libdelos-hdr: Vulkan and libplacebo)" ON)
if(DELOS_HDR)
    pkg_check_modules(PLACEBO REQUIRED IMPORTED_TARGET libplacebo vulkan)
    pkg_check_modules(FFMPEG_HDR REQUIRED IMPORTED_TARGET libavformat libavcodec libavutil libdrm)
    # KDE Plasma's shell surface keeps the stream window out of the task bar (hdr_session.cpp): its client code from the protocol
    pkg_check_modules(WAYLAND_CLIENT REQUIRED IMPORTED_TARGET wayland-client)
    find_program(WAYLAND_SCANNER wayland-scanner REQUIRED)
    set(PLASMA_SHELL_XML "${CMAKE_CURRENT_SOURCE_DIR}/protocols/plasma-shell.xml")
    set(PLASMA_SHELL_HEADER "${CMAKE_CURRENT_BINARY_DIR}/plasma-shell-client-protocol.h")
    set(PLASMA_SHELL_CODE "${CMAKE_CURRENT_BINARY_DIR}/plasma-shell-protocol.c")
    add_custom_command(OUTPUT "${PLASMA_SHELL_HEADER}"
        COMMAND "${WAYLAND_SCANNER}" client-header "${PLASMA_SHELL_XML}" "${PLASMA_SHELL_HEADER}" DEPENDS "${PLASMA_SHELL_XML}")
    add_custom_command(OUTPUT "${PLASMA_SHELL_CODE}"
        COMMAND "${WAYLAND_SCANNER}" private-code "${PLASMA_SHELL_XML}" "${PLASMA_SHELL_CODE}" DEPENDS "${PLASMA_SHELL_XML}")
    # The compositor's preferred image description for the stream window (its SDR reference and peak: hdr_session.cpp)
    set(COLOR_MANAGEMENT_XML "${CMAKE_CURRENT_SOURCE_DIR}/protocols/color-management-v1.xml")
    set(COLOR_MANAGEMENT_HEADER "${CMAKE_CURRENT_BINARY_DIR}/color-management-v1-client-protocol.h")
    set(COLOR_MANAGEMENT_CODE "${CMAKE_CURRENT_BINARY_DIR}/color-management-v1-protocol.c")
    add_custom_command(OUTPUT "${COLOR_MANAGEMENT_HEADER}"
        COMMAND "${WAYLAND_SCANNER}" client-header "${COLOR_MANAGEMENT_XML}" "${COLOR_MANAGEMENT_HEADER}" DEPENDS "${COLOR_MANAGEMENT_XML}")
    add_custom_command(OUTPUT "${COLOR_MANAGEMENT_CODE}"
        COMMAND "${WAYLAND_SCANNER}" private-code "${COLOR_MANAGEMENT_XML}" "${COLOR_MANAGEMENT_CODE}" DEPENDS "${COLOR_MANAGEMENT_XML}")
    add_library(delos-hdr SHARED hdr_presenter.cpp hdr_presenter_libav.c hdr_session.cpp "${PLASMA_SHELL_CODE}" "${PLASMA_SHELL_HEADER}"
        "${COLOR_MANAGEMENT_CODE}" "${COLOR_MANAGEMENT_HEADER}")
    target_include_directories(delos-hdr PRIVATE "${CMAKE_CURRENT_BINARY_DIR}")
    target_compile_features(delos-hdr PRIVATE c_std_11 cxx_std_17)
    target_link_libraries(delos-hdr PRIVATE PkgConfig::PLACEBO PkgConfig::FFMPEG_HDR PkgConfig::SDL2 PkgConfig::WAYLAND_CLIENT Threads::Threads ${CMAKE_DL_LIBS})
    target_link_options(delos-hdr PRIVATE -Wl,--no-undefined)
    set_target_properties(delos-hdr PROPERTIES
        C_VISIBILITY_PRESET hidden
        CXX_VISIBILITY_PRESET hidden
        BUILD_RPATH "$ORIGIN"
        INSTALL_RPATH "$ORIGIN"
        BUILD_WITH_INSTALL_RPATH TRUE)

    # The presenter's smoke program: delos-hdr-smoke [--window]. Not part of the user package.
    add_executable(delos-hdr-smoke hdr_presenter_smoke.cpp)
    target_compile_features(delos-hdr-smoke PRIVATE cxx_std_17)
    target_link_libraries(delos-hdr-smoke PRIVATE delos-hdr PkgConfig::FFMPEG_HDR Threads::Threads)
    set_target_properties(delos-hdr-smoke PROPERTIES BUILD_RPATH "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}")
endif()


# Pure placement regression: no display, driver or HDR-capable monitor is needed.
add_executable(delos-video-placement-smoke video_placement_smoke.cpp)
target_compile_features(delos-video-placement-smoke PRIVATE cxx_std_17)

# The stream request's limits (stream_limits.h): Warp above 240 FPS, ultrawide and fast screens.
add_executable(delos-stream-limits-smoke stream_limits_smoke.cpp)
target_compile_features(delos-stream-limits-smoke PRIVATE cxx_std_17)
