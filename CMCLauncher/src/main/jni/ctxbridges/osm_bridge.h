/**
 * @file osm_bridge.h
 * @brief OSMesa (software) rendering bridge: window/context lifecycle and swap
 *        OSMesa（软件）渲染桥接：窗口/上下文生命周期与交换
 */
#include <android/native_window.h>
#include <stdbool.h>
#ifndef POJAVLAUNCHER_OSM_BRIDGE_H
#define POJAVLAUNCHER_OSM_BRIDGE_H
#include "osmesa_loader.h"


// An OSMesa render window bundle: the native window, its pixel buffer and OSMesa context
// OSMesa 渲染窗口束：原生窗口、像素缓冲区及 OSMesa 上下文
typedef struct {
    char       state;
    struct ANativeWindow *nativeSurface;
    struct ANativeWindow *newNativeSurface;
    ANativeWindow_Buffer buffer;
    int32_t last_stride;
    bool disable_rendering;
    OSMesaContext context;
} osm_render_window_t;

// Initialize the OSMesa bridge
// 初始化 OSMesa 桥接
bool osm_init();
// Get the currently active render window
// 获取当前活动的渲染窗口
osm_render_window_t* osm_get_current();
// Create a new render window context, optionally sharing with another
// 创建新的渲染窗口上下文，可选择与另一个共享
osm_render_window_t* osm_init_context(osm_render_window_t* share);
// Make the given render window current
// 使给定的渲染窗口成为当前窗口
void osm_make_current(osm_render_window_t* bundle);
// Swap the front and back buffers
// 交换前后缓冲区
void osm_swap_buffers();
// Set up the window (surface)
// 设置窗口（表面）
void osm_setup_window();
// Set the swap interval (vsync)
// 设置交换间隔（垂直同步）
void osm_swap_interval(int swapInterval);
// Set the swap interval on a native window
// 在原生窗口上设置交换间隔
void setNativeWindowSwapInterval(struct ANativeWindow* nativeWindow, int swapInterval);

#endif //POJAVLAUNCHER_OSM_BRIDGE_H
