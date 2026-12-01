/**
 * @file common.h
 * @brief Shared types for the rendering-context bridges
 *        渲染上下文桥接层共享的类型定义
 */
#ifndef POJAVLAUNCHER_COMMON_H
#define POJAVLAUNCHER_COMMON_H

// Renderer state: the window is alive and rendering
// 渲染器状态：窗口存活并正在渲染
#define STATE_RENDERER_ALIVE 0
// Renderer state: a new window/surface has been requested
// 渲染器状态：已请求新的窗口/表面
#define STATE_RENDERER_NEW_WINDOW 1

// Describes the current rendering window and any pending replacement surface
// 描述当前渲染窗口以及待替换的新表面
typedef struct {
    char       state;
    struct ANativeWindow *nativeSurface;
    struct ANativeWindow *newNativeSurface;
} basic_render_window_t;

#endif //POJAVLAUNCHER_COMMON_H
