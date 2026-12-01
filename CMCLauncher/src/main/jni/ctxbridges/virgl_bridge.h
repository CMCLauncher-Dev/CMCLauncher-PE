/**
 * @file virgl_bridge.h
 * @brief VirGL (Vulkan-based) rendering bridge: context lifecycle and swap
 *        VirGL（基于 Vulkan）渲染桥接：上下文生命周期与交换
 */

#ifndef VIRGL_BRIDGE_H
#define VIRGL_BRIDGE_H

// Load the VirGL symbols from the shared library
// 从共享库加载 VirGL 符号
bool loadSymbolsVirGL();
// Initialize the VirGL bridge
// 初始化 VirGL 桥接
int virglInit();
// Create a new VirGL context, optionally sharing with another
// 创建新的 VirGL 上下文，可选择与另一个共享
void* virglCreateContext(void* contextSrc);
// Get the currently active VirGL context
// 获取当前活动的 VirGL 上下文
void* virglGetCurrentContext();
// Make the given window current
// 使给定的窗口成为当前窗口
void virglMakeCurrent(void* window);
// Swap the front and back buffers
// 交换前后缓冲区
void virglSwapBuffers();
// Set the swap interval (vsync)
// 设置交换间隔（垂直同步）
void virglSwapInterval(int interval);

#endif //VIRGL_BRIDGE_H
