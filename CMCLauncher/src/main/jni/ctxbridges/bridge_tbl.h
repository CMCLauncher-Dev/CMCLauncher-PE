/**
 * @file bridge_tbl.h
 * @brief A function-pointer table that abstracts over the GL and OSMesa bridges
 *        一个函数指针表，用于在 GL 与 OSMesa 桥接之间进行抽象
 *
 * The active bridge (GL or OSMesa) is selected at runtime by calling either
 * set_gl_bridge_tbl() or set_osm_bridge_tbl(), which fills in the global
 * function pointers below. Callers then use the br_* pointers uniformly.
 * 活动桥接（GL 或 OSMesa）在运行时通过调用 set_gl_bridge_tbl() 或
 * set_osm_bridge_tbl() 来选择，它们会填充下面的全局函数指针。
 * 调用方随后统一使用 br_* 指针。
 */
#ifndef POJAVLAUNCHER_BRIDGE_TBL_H
#define POJAVLAUNCHER_BRIDGE_TBL_H

#include <ctxbridges/common.h>
#include <ctxbridges/gl_bridge.h>
#include <ctxbridges/osm_bridge.h>

// Function-pointer types for the bridge operations
// 桥接操作的函数指针类型
typedef basic_render_window_t* (*br_init_context_t)(basic_render_window_t* share);
typedef void (*br_make_current_t)(basic_render_window_t* bundle);
typedef basic_render_window_t* (*br_get_current_t)();

// The active bridge function pointers (set by set_*_bridge_tbl)
// 活动桥接的函数指针（由 set_*_bridge_tbl 设置）
bool (*br_init)() = NULL;
br_init_context_t br_init_context = NULL;
br_make_current_t br_make_current = NULL;
br_get_current_t br_get_current = NULL;
void (*br_swap_buffers)() = NULL;
void (*br_setup_window)() = NULL;
void (*br_swap_interval)(int swapInterval) = NULL;


// Point the bridge table at the OSMesa (software) bridge
// 将桥接表指向 OSMesa（软件）桥接
void set_osm_bridge_tbl() {
    br_init = osm_init;
    br_init_context = (br_init_context_t) osm_init_context;
    br_make_current = (br_make_current_t) osm_make_current;
    br_get_current = (br_get_current_t) osm_get_current;
    br_swap_buffers = osm_swap_buffers;
    br_setup_window = osm_setup_window;
    br_swap_interval = osm_swap_interval;
}

// Point the bridge table at the GL (EGL) bridge
// 将桥接表指向 GL（EGL）桥接
void set_gl_bridge_tbl() {
    br_init = gl_init;
    br_init_context = (br_init_context_t) gl_init_context;
    br_make_current = (br_make_current_t) gl_make_current;
    br_get_current = (br_get_current_t) gl_get_current;
    br_swap_buffers = gl_swap_buffers;
    br_setup_window = gl_setup_window;
    br_swap_interval = gl_swap_interval;
}

#endif //POJAVLAUNCHER_BRIDGE_TBL_H
