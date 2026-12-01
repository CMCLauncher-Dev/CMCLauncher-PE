/**
 * @file br_loader.c
 * @brief Resolve GL/OSMesa entry points from dynamically loaded libraries
 *        从动态加载的库中解析 GL/OSMesa 入口点
 *
 * Some GL implementations (EGL, OSMesa) do not export every function as a plain
 * symbol; instead they expose a GetProcAddress-style resolver. These helpers try
 * that resolver first and fall back to a direct dlsym lookup.
 * 某些 GL 实现（EGL、OSMesa）并不把每个函数都导出为普通符号，
 * 而是提供一个 GetProcAddress 风格的解析器。这些辅助函数会优先使用该解析器，
 * 失败时回退到直接的 dlsym 查找。
 */
#include <string.h>
#include <stdio.h>
#include <dlfcn.h>
#include "br_loader.h"
#include "egl_loader.h"
#include "osmesa_loader.h"

// Pointers to the EGL / OSMesa GetProcAddress resolvers (set lazily)
// 指向 EGL / OSMesa GetProcAddress 解析器的指针（惰性设置）
__eglMustCastToProperFunctionPointerType (*eglGetProcAddress_p) (const char *procname);
void* (*OSMesaGetProcAddress_p)(const char* funcName);

// Look up a symbol directly via dlsym, logging an error on failure
// 通过 dlsym 直接查找符号，失败时记录错误
void* load_symbol(void* handle, const char* symbol_name) {
    void* symbol = dlsym(handle, symbol_name);
    if (!symbol)
        fprintf(stderr, "Error[Load Symbol]: Failed to load symbol '%s': %s\n", symbol_name, dlerror());

    return symbol;
}

// Resolve an OSMesa symbol: prefer OSMesaGetProcAddress, fall back to dlsym
// 解析 OSMesa 符号：优先使用 OSMesaGetProcAddress，失败时回退到 dlsym
void* OSMGetProcAddress(void* handle, const char* symbol_name) {
    OSMesaGetProcAddress_p = load_symbol(handle, "OSMesaGetProcAddress");
    if (OSMesaGetProcAddress_p)
    {
        void* symbol = OSMesaGetProcAddress_p(symbol_name);
        if (symbol)
        {
            return symbol;
        }
        fprintf(stderr, "Error[OSM Loader]: 'OSMesaGetProcAddress' could not find symbol '%s'.\n", symbol_name);
    }
    return load_symbol(handle, symbol_name);
}

// Resolve a GL symbol: prefer eglGetProcAddress, fall back to dlsym
// 解析 GL 符号：优先使用 eglGetProcAddress，失败时回退到 dlsym
void* GLGetProcAddress(void* handle, const char* symbol_name) {
    eglGetProcAddress_p = load_symbol(handle, "eglGetProcAddress");
    if(eglGetProcAddress_p)
    {
        void* symbol = (void*) eglGetProcAddress_p(symbol_name);
        if (symbol)
        {
            return symbol;
        }
        fprintf(stderr, "Error[GL Loader]: 'eglGetProcAddress' could not find symbol '%s'.\n", symbol_name);
    }
    return load_symbol(handle, symbol_name);
}
