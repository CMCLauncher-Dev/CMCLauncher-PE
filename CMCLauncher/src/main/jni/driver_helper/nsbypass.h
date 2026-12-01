/**
 * @file nsbypass.h
 * @brief Interface for loading libraries via a private linker namespace
 *        通过私有链接器命名空间加载库的接口
 *
 * See nsbypass.c for the implementation.
 * 实现见 nsbypass.c。
 */
#ifndef LINKER_NSBYPASS_H
#define LINKER_NSBYPASS_H

#include <stdbool.h>

// Set up the private driver namespace with the given extra search path
// 使用给定的额外搜索路径设置私有驱动命名空间
bool linker_ns_load(const char* lib_search_path);
// dlopen a library within the private driver namespace
// 在私有驱动命名空间内 dlopen 一个库
void* linker_ns_dlopen(const char* name, int flag);
// Load a copy of a system library with a patched (unique) SONAME
// 加载一个系统库的副本，其 SONAME 被修补为唯一值
void* linker_ns_dlopen_unique(const char* tmpdir, const char* name, int flag);

#endif //LINKER_NSBYPASS_H
