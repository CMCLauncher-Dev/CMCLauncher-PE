/**
 * @file gl_bridge.h
 * @brief GL (EGL) rendering bridge: window/context lifecycle and swap
 *        GL（EGL）渲染桥接：窗口/上下文生命周期与交换
 */
#include <EGL/egl.h>
#include <stdbool.h>
#ifndef POJAVLAUNCHER_GL_BRIDGE_H
#define POJAVLAUNCHER_GL_BRIDGE_H

// A GL render window bundle: the native window plus its EGL state
// GL 渲染窗口束：原生窗口及其 EGL 状态
typedef struct {
    char       state;
    struct ANativeWindow *nativeSurface;
    struct ANativeWindow *newNativeSurface;
    EGLConfig  config;
    EGLint     format;
    EGLContext context;
    EGLSurface surface;
} gl_render_window_t;

// Initialize the GL bridge
// 初始化 GL 桥接
bool gl_init();
// Get the currently active render window
// 获取当前活动的渲染窗口
gl_render_window_t* gl_get_current();
// Create a new render window context, optionally sharing with another
// 创建新的渲染窗口上下文，可选择与另一个共享
gl_render_window_t* gl_init_context(gl_render_window_t* share);
// Make the given render window current
// 使给定的渲染窗口成为当前窗口
void gl_make_current(gl_render_window_t* bundle);
// Swap the front and back buffers
// 交换前后缓冲区
void gl_swap_buffers();
// Set up the window (surface)
// 设置窗口（表面）
void gl_setup_window();
// Set the swap interval (vsync)
// 设置交换间隔（垂直同步）
void gl_swap_interval(int swapInterval);


#endif //POJAVLAUNCHER_GL_BRIDGE_H
