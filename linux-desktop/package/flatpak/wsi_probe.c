// SPDX-License-Identifier: GPL-3.0-or-later
// Test the independent Valve layer's loader ABI without opening a display or starting gamescope.
#include <dlfcn.h>
#include <stdio.h>
#include <vulkan/vk_layer.h>

int main(int argc, char** argv) {
    if (argc != 2) return 2;
    void* library = dlopen(argv[1], RTLD_NOW | RTLD_LOCAL);
    if (library == NULL) {
        fprintf(stderr, "FAIL: WSI dependency load: %s\n", dlerror());
        return 1;
    }
    PFN_vkNegotiateLoaderLayerInterfaceVersion negotiate =
        (PFN_vkNegotiateLoaderLayerInterfaceVersion)dlsym(library, "vkNegotiateLoaderLayerInterfaceVersion");
    VkNegotiateLayerInterface iface = {
        .sType = LAYER_NEGOTIATE_INTERFACE_STRUCT,
        .loaderLayerInterfaceVersion = CURRENT_LOADER_LAYER_INTERFACE_VERSION,
    };
    int failed = negotiate == NULL || negotiate(&iface) != VK_SUCCESS ||
        iface.pfnGetInstanceProcAddr == NULL || iface.pfnGetDeviceProcAddr == NULL;
    dlclose(library);
    if (failed) {
        fputs("FAIL: WSI Vulkan loader interface negotiation\n", stderr);
        return 1;
    }
    puts("PASS: independent gamescope WSI library and Vulkan loader ABI in the Flatpak runtime (no compositor/window test)");
    return 0;
}
