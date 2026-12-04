// SPDX-License-Identifier: GPL-3.0-or-later
// Lee's VA surface export (egl_dma_buf_renderer.cpp, 6e0dc6de5), which follows Moonlight Qt's public renderer architecture
// (GPL-3.0-or-later): export the VA surface as composed DRM PRIME layers and describe its planes for the importing API.
#include "va_surface_export.h"

extern "C" {
#include <va/va_drmcommon.h>
}

#include <cstdio>
#include <unistd.h>

bool exportVaSurface(VADisplay display, VASurfaceID surface, AVDRMFrameDescriptor& descriptor) {
    descriptor = AVDRMFrameDescriptor{};
    VADRMPRIMESurfaceDescriptor prime{};
    VAStatus result = vaExportSurfaceHandle(display, surface, VA_SURFACE_ATTRIB_MEM_TYPE_DRM_PRIME_2,
        VA_EXPORT_SURFACE_READ_ONLY | VA_EXPORT_SURFACE_COMPOSED_LAYERS, &prime);
    if (result != VA_STATUS_SUCCESS) {
        std::fprintf(stderr, "[DELOS VA export] VA surface export failed status=%d\n", result);
        return false;
    }
    result = vaSyncSurface(display, surface);
    if (result != VA_STATUS_SUCCESS) {
        for (uint32_t i = 0; i < prime.num_objects; ++i) close(prime.objects[i].fd);
        std::fprintf(stderr, "[DELOS VA export] VA surface sync failed status=%d\n", result);
        return false;
    }
    if (prime.num_objects > AV_DRM_MAX_PLANES || prime.num_layers != 1 || prime.layers[0].num_planes > AV_DRM_MAX_PLANES) {
        for (uint32_t i = 0; i < prime.num_objects; ++i) close(prime.objects[i].fd);
        return false;
    }
    descriptor.nb_objects = static_cast<int>(prime.num_objects);
    for (uint32_t i = 0; i < prime.num_objects; ++i) {
        descriptor.objects[i] = {prime.objects[i].fd, prime.objects[i].size, prime.objects[i].drm_format_modifier};
    }
    descriptor.nb_layers = 1;
    auto& layer = descriptor.layers[0];
    layer.format = prime.layers[0].drm_format;
    layer.nb_planes = static_cast<int>(prime.layers[0].num_planes);
    for (uint32_t i = 0; i < prime.layers[0].num_planes; ++i) {
        layer.planes[i] = {static_cast<int>(prime.layers[0].object_index[i]), prime.layers[0].offset[i], prime.layers[0].pitch[i]};
    }
    return true;
}

void closeVaExport(AVDRMFrameDescriptor& descriptor) {
    for (int i = 0; i < descriptor.nb_objects; ++i) {
        if (descriptor.objects[i].fd >= 0) close(descriptor.objects[i].fd);
        descriptor.objects[i].fd = -1;
    }
    descriptor.nb_objects = 0;
}
