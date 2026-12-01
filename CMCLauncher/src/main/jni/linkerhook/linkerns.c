/**
 * @file linkerns.c
 * @brief Exported symbols that override the system linker functions
 *        导出用于覆盖系统链接器函数的符号
 *
 * These functions are exported with default visibility so that, when this
 * library is loaded into the private driver namespace, they take precedence
 * over the system implementations of android_dlopen_ext and friends. They
 * simply forward to the implementations in linkerhook.cpp.
 * 这些函数以默认可见性导出，因此当本库被加载到私有驱动命名空间时，
 * 它们会优先于 android_dlopen_ext 等系统实现。
 * 它们只是简单地转发到 linkerhook.cpp 中的实现。
 */
#include <android/dlext.h>
#include <string.h>
#include <stdio.h>
#include "linkerhook.h"

// Entry point called by the host process to install the real function pointers
// 由宿主进程调用的入口点，用于安装真正的函数指针
__attribute__((visibility("default"), used))
void linker_hook_set_handles(void* handle, void* dlopen_ext, void* get_namespace) {
    return set_handles(handle, dlopen_ext, get_namespace);
}

// Override of android_dlopen_ext: intercepts library loading in this namespace
// android_dlopen_ext 的覆盖：拦截此命名空间中的库加载
__attribute__((visibility("default"), used))
void* android_dlopen_ext(const char* filename, int flags, const android_dlextinfo* extinfo) {
    return dlopen_ext(filename, flags, extinfo);
}

// Override of android_load_sphal_library
// android_load_sphal_library 的覆盖
__attribute__((visibility("default"), used))
void* android_load_sphal_library(const char* filename, int flags) {
    return load_sphal_library(filename, flags);
}

// Override of atrace_get_enabled_tags: report no tracing enabled
// atrace_get_enabled_tags 的覆盖：报告未启用任何跟踪
__attribute__((visibility("default"), used))
uint64_t atrace_get_enabled_tags() {
    return hook_atrace_get_enabled_tags();
}
