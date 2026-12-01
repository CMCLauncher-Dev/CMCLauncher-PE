/**
 * @file linkerhook.h
 * @brief Public interface of the dlopen_ext hook library
 *        dlopen_ext 钩子库的公共接口
 *
 * See linkerhook.cpp for the implementation.
 * 实现见 linkerhook.cpp。
 */
#ifndef LINKER_HOOK_H
#define LINKER_HOOK_H

#include <android/dlext.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

// Store the real function pointers and the pre-loaded driver handle
// 存储真正的函数指针和预加载的驱动句柄
void set_handles(void* handle, void* dlopen_ext, void* get_namespace);
// Hooked dlopen_ext that redirects "vulkan." requests to the driver handle
// 被钩子的 dlopen_ext，将 "vulkan." 请求重定向到驱动句柄
void* dlopen_ext(const char* filename, int flags, const android_dlextinfo* extinfo);
// Load a library from one of the system HAL namespaces
// 从系统 HAL 命名空间之一加载库
void* load_sphal_library(const char* filename, int flags);
// Stub for atrace_get_enabled_tags
// atrace_get_enabled_tags 的桩函数
uint64_t hook_atrace_get_enabled_tags();

#ifdef __cplusplus
}
#endif

#endif // LINKER_HOOK_H
