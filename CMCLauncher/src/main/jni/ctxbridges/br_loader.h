/**
 * @file br_loader.h
 * @brief Symbol-resolution helpers for the GL/OSMesa bridges
 *        GL/OSMesa 桥接层的符号解析辅助函数
 */
#ifndef BR_LOADER_H
#define BR_LOADER_H

// Look up a symbol directly via dlsym
// 通过 dlsym 直接查找符号
void* load_symbol(void* handle, const char* symbol_name);
// Resolve an OSMesa symbol (prefers OSMesaGetProcAddress)
// 解析 OSMesa 符号（优先使用 OSMesaGetProcAddress）
void* OSMGetProcAddress(void* handle, const char* symbol_name);
// Resolve a GL symbol (prefers eglGetProcAddress)
// 解析 GL 符号（优先使用 eglGetProcAddress）
void* GLGetProcAddress(void* handle, const char* symbol_name);

#endif //BR_LOADER_H
