/**
 * @file renderer_config.h
 * @brief Renderer-specific definitions and the shared EGL bridge state
 *        渲染器相关定义与共享的 EGL 桥接状态
 */

// Renderer identifiers
// 渲染器标识
#define RENDERER_GL4ES 1
#define RENDERER_VK_ZINK 2
#define RENDERER_VIRGL 3
#define RENDERER_VULKAN 4


#ifndef POTATOBRIDGE_H
#define POTATOBRIDGE_H
#include <EGL/egl.h>

// Shared EGL bridge state, kept as void* to avoid type dependencies
// 共享的 EGL 桥接状态，使用 void* 以避免类型依赖
struct PotatoBridge {
    void* eglContext;    // EGLContext
    void* eglDisplay;    // EGLDisplay
    void* eglSurface;    // EGLSurface
    // void* eglSurfaceRead;
    // void* eglSurfaceDraw;
};

extern struct PotatoBridge potatoBridge;
extern EGLConfig config;

#endif // POTATOBRIDGE_H
