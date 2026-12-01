/**
 * @file linkerhook.cpp
 * @brief Hook for android_dlopen_ext to redirect Vulkan library loading
 *        android_dlopen_ext 的钩子，用于重定向 Vulkan 库的加载
 *
 * This library is loaded into the private driver namespace (see nsbypass.c).
 * It intercepts dlopen_ext calls so that any request for a "vulkan." library
 * is redirected to the pre-loaded Turnip Vulkan driver handle, while other
 * libraries are loaded normally. It also provides a helper to load libraries
 * from the system HAL namespaces.
 * 本库被加载到私有驱动命名空间中（见 nsbypass.c）。
 * 它拦截 dlopen_ext 调用，使得任何对 "vulkan." 库的请求都被重定向到
 * 预加载的 Turnip Vulkan 驱动句柄，而其他库则正常加载。
 * 它还提供了从系统 HAL 命名空间加载库的辅助函数。
 */
#include <android/dlext.h>
#include <string.h>
#include <stdio.h>
#include <atomic>
#include "linkerhook.h"

// Pointers to the real dlopen_ext and android_get_exported_namespace functions
// 指向真正的 dlopen_ext 和 android_get_exported_namespace 函数的指针
static void* (*dlopen_ext_impl)(const char* filename, int flags, const android_dlextinfo* extinfo, const void* caller_addr);
static struct android_namespace_t* (*get_exported_namespace_impl)(const char* name);

// The pre-loaded Vulkan driver handle (set via set_handles)
// 预加载的 Vulkan 驱动句柄（通过 set_handles 设置）
static void* ready_handle;
static std::atomic<void*> global_ready_handle{nullptr};

// The system HAL namespaces to search when loading libraries
// 加载库时要搜索的系统 HAL 命名空间
static const char* supported_namespaces[] = {"sphal", "vendor", "default"};

// Store the real function pointers and the pre-loaded driver handle.
// Called from the host process via linker_hook_set_handles.
// 存储真正的函数指针和预加载的驱动句柄。
// 由宿主进程通过 linker_hook_set_handles 调用。
void set_handles(void* handle, void* dlopen_ext, void* get_namespace) {
    ready_handle = handle;
    global_ready_handle.store(handle);
    dlopen_ext_impl = (decltype(dlopen_ext_impl))dlopen_ext;
    get_exported_namespace_impl = (decltype(get_exported_namespace_impl))get_namespace;
}

// Return the pre-loaded driver handle, preferring the atomic global copy
// 返回预加载的驱动句柄，优先使用原子的全局副本
static void* checkIfGlobalReadyHandle() {
    void* handle = global_ready_handle.load();
    if (handle == nullptr)
    {
        fprintf(stderr, "Global ready handle is null, falling back to ready_handle.\n");
        return ready_handle;
    }
    return handle;
}

// Hooked dlopen_ext: redirect "vulkan." library requests to the pre-loaded
// driver handle, otherwise pass through to the real implementation
// 被钩子的 dlopen_ext：将 "vulkan." 库请求重定向到预加载的驱动句柄，
// 否则透传给真正的实现
void* dlopen_ext(const char* filename, int flags, const android_dlextinfo* extinfo) {
    if (strstr(filename, "vulkan."))
        return checkIfGlobalReadyHandle();

    return dlopen_ext_impl(filename, flags, extinfo, reinterpret_cast<const void*>(&dlopen_ext));
}

// Load a library from one of the system HAL namespaces (sphal/vendor/default)
// 从系统 HAL 命名空间（sphal/vendor/default）之一加载库
void* load_sphal_library(const char* filename, int flags) {
    if (strstr(filename, "vulkan."))
        return checkIfGlobalReadyHandle();

    struct android_namespace_t* androidNamespace = nullptr;
    for (const char* namespace_name : supported_namespaces)
    {
        androidNamespace = get_exported_namespace_impl(namespace_name);
        if (androidNamespace != NULL) break;
    }

    android_dlextinfo extinfo = {
        .flags = ANDROID_DLEXT_USE_NAMESPACE,
        .library_namespace = androidNamespace
    };

    return dlopen_ext_impl(filename, flags, &extinfo, reinterpret_cast<const void*>(&dlopen_ext));
}

// Stub for atrace_get_enabled_tags: report no tracing enabled
// atrace_get_enabled_tags 的桩函数：报告未启用任何跟踪
uint64_t hook_atrace_get_enabled_tags() {
    return 0;
}
