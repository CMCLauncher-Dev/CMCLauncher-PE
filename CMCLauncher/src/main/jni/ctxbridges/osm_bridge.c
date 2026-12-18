/**
 * @file osm_bridge.c
 * @brief OSMesa (software) rendering bridge implementation
 *        OSMesa（软件）渲染桥接实现
 *
 * Renders into a CPU-side pixel buffer via OSMesa and blits it to the Android
 * native window. When no native surface is available it falls back to a tiny
 * 1x1 dummy framebuffer so rendering never fully stops.
 * 通过 OSMesa 渲染到 CPU 侧像素缓冲区，再将其绘制到 Android 原生窗口。
 * 当没有可用原生表面时，回退到一个 1x1 的虚拟帧缓冲区，
 * 以确保渲染不会完全中断。
 */
#include <malloc.h>
#include <string.h>
#include <environ/environ.h>
#include <android/log.h>
#include "osm_bridge.h"

static const char* g_LogTag = "GLBridge";
// The currently active render window, per thread
// 当前活动的渲染窗口（每线程）
static __thread osm_render_window_t* currentBundle;
static __thread OSMesaContext currentMesaContext = NULL;
static __thread void* currentMesaBuffer = NULL;
static __thread GLsizei currentMesaWidth = 0;
static __thread GLsizei currentMesaHeight = 0;
// a tiny buffer for rendering when there's nowhere t render
// 当无处可渲染时使用的小缓冲区
static char no_render_buffer[4];
static bool hasSetNoRendererBuffer = false;

// Initialize the OSMesa bridge (just loads the symbols)
// 初始化 OSMesa 桥接（仅加载符号）
bool osm_init() {
    dlsym_OSMesa();
    return true; // no more specific initialization required
}

// Return the currently active render window
// 返回当前活动的渲染窗口
osm_render_window_t* osm_get_current() {
    return currentBundle;
}

// Create a new render window bundle with its own OSMesa context
// 创建带有独立 OSMesa 上下文的新渲染窗口束
osm_render_window_t* osm_init_context(osm_render_window_t* share) {
    osm_render_window_t* render_window = malloc(sizeof(osm_render_window_t));
    if(render_window == NULL) return NULL;
    memset(render_window, 0, sizeof(osm_render_window_t));
    OSMesaContext osmesa_share = NULL;
    if(share != NULL) osmesa_share = share->context;
    OSMesaContext context = OSMesaCreateContext_p(GL_RGBA, osmesa_share);
    if(context == NULL) {
        free(render_window);
        return NULL;
    }
    render_window->context = context;
    return render_window;
}

// Point the buffer at the tiny dummy framebuffer (1x1)
// 将缓冲区指向 1x1 的虚拟帧缓冲区
void osm_set_no_render_buffer(ANativeWindow_Buffer* buffer) {
    buffer->bits = &no_render_buffer;
    buffer->width = 1;
    buffer->height = 1;
    buffer->stride = 0;
}

// (Re)bind the bundle to a new native surface, or fall back to the dummy
// framebuffer when none is available
// 将束（重新）绑定到新的原生表面，否则在没有可用表面时回退到虚拟帧缓冲区
void osm_swap_surfaces(osm_render_window_t* bundle) {
    if(bundle->nativeSurface != NULL && bundle->newNativeSurface != bundle->nativeSurface) {
        if(!bundle->disable_rendering) {
            __android_log_print(ANDROID_LOG_INFO, g_LogTag, "Unlocking for cleanup...");
            ANativeWindow_unlockAndPost(bundle->nativeSurface);
        }
        ANativeWindow_release(bundle->nativeSurface);
    }
    if(bundle->newNativeSurface != NULL) {
        __android_log_print(ANDROID_LOG_ERROR, g_LogTag, "Switching to new native surface");
        bundle->nativeSurface = bundle->newNativeSurface;
        bundle->newNativeSurface = NULL;
        ANativeWindow_acquire(bundle->nativeSurface);
        ANativeWindow_setBuffersGeometry(bundle->nativeSurface, 0, 0, WINDOW_FORMAT_RGBX_8888);
        bundle->disable_rendering = false;
        return;
    }else {
        __android_log_print(ANDROID_LOG_ERROR, g_LogTag,
                            "No new native surface, switching to dummy framebuffer");
        bundle->nativeSurface = NULL;
        osm_set_no_render_buffer(&bundle->buffer);
        bundle->disable_rendering = true;
    }

}

// Release the current window (used when locking/posting the surface fails)
// 释放当前窗口（在锁定/提交表面失败时使用）
void osm_release_window() {
    currentBundle->newNativeSurface = NULL;
    osm_swap_surfaces(currentBundle);
    // 清理过期状态，避免下次 swap 重复进入 osm_swap_surfaces 导致回退到空 framebuffer
    if (currentBundle->nativeSurface != NULL && currentBundle->state == STATE_RENDERER_NEW_WINDOW) {
        currentBundle->state = STATE_RENDERER_ALIVE;
    }
}

// Make the OSMesa context current against the bundle's pixel buffer
// 使 OSMesa 上下文针对束的像素缓冲区成为当前上下文
void osm_apply_current_ll() {
    ANativeWindow_Buffer* buffer = &currentBundle->buffer;
    OSMesaContext context = currentBundle->context;
    if (context != currentMesaContext ||
        buffer->bits != currentMesaBuffer ||
        buffer->width != currentMesaWidth ||
        buffer->height != currentMesaHeight) {
        if (OSMesaMakeCurrent_p(context, buffer->bits, GL_UNSIGNED_BYTE, buffer->width, buffer->height)) {
            currentMesaContext = context;
            currentMesaBuffer = buffer->bits;
            currentMesaWidth = buffer->width;
            currentMesaHeight = buffer->height;
        }
    }
    if(buffer->stride != currentBundle->last_stride)
        OSMesaPixelStore_p(OSMESA_ROW_LENGTH, buffer->stride);
    currentBundle->last_stride = buffer->stride;
}

// Make the given render window current, tracking the main window bundle
// 使给定的渲染窗口成为当前窗口，并跟踪主窗口束
void osm_make_current(osm_render_window_t* bundle) {
    if(bundle == NULL) {
        //technically this does nothing as its not possible to unbind a context in OSMesa
        OSMesaMakeCurrent_p(NULL, NULL, 0, 0, 0);
        currentMesaContext = NULL;
        currentMesaBuffer = NULL;
        currentMesaWidth = 0;
        currentMesaHeight = 0;
        currentBundle = NULL;
        return;
    }
    bool hasSetMainWindow = false;
    currentBundle = bundle;
    if(pojav_environ->mainWindowBundle == NULL) {
        pojav_environ->mainWindowBundle = (basic_render_window_t*) bundle;
        __android_log_print(ANDROID_LOG_INFO, g_LogTag, "Main window bundle is now %p", pojav_environ->mainWindowBundle);
        pojav_environ->mainWindowBundle->newNativeSurface = pojav_environ->pojavWindow;
        hasSetMainWindow = true;
    }
    if(bundle->nativeSurface == NULL) {
        //prepare the buffer for our first render!
        osm_swap_surfaces(bundle);
        if(hasSetMainWindow) pojav_environ->mainWindowBundle->state = STATE_RENDERER_ALIVE;
    }
    if (!hasSetNoRendererBuffer)
    {
        osm_set_no_render_buffer(&bundle->buffer);
        hasSetNoRendererBuffer = true;
    }
    osm_apply_current_ll();
    OSMesaPixelStore_p(OSMESA_Y_UP,0);
}

// Swap the front and back buffers, blitting the OSMesa buffer to the window
// 交换前后缓冲区，将 OSMesa 缓冲区绘制到窗口
void osm_swap_buffers() {
    if(currentBundle->state == STATE_RENDERER_NEW_WINDOW) {
        osm_swap_surfaces(currentBundle);
        currentBundle->state = STATE_RENDERER_ALIVE;
    }

    if(currentBundle->nativeSurface != NULL && !currentBundle->disable_rendering)
        if(ANativeWindow_lock(currentBundle->nativeSurface, &currentBundle->buffer, NULL) != 0)
            osm_release_window();

    osm_apply_current_ll();
    if(currentBundle->nativeSurface != NULL && !currentBundle->disable_rendering)
        glFinish_p(); // this will force osmesa to write the last rendered image into the buffer
    if(currentBundle->nativeSurface != NULL && !currentBundle->disable_rendering)
        if(ANativeWindow_unlockAndPost(currentBundle->nativeSurface) != 0)
            osm_release_window();
}

// Mark the main window bundle as needing a new window (surface)
// 将主窗口束标记为需要新窗口（表面）
void osm_setup_window() {
    if(pojav_environ->mainWindowBundle != NULL) {
        __android_log_print(ANDROID_LOG_INFO, g_LogTag, "Main window bundle is not NULL, changing state");
        pojav_environ->mainWindowBundle->state = STATE_RENDERER_NEW_WINDOW;
        pojav_environ->mainWindowBundle->newNativeSurface = pojav_environ->pojavWindow;
    }
}

// Set the swap interval (vsync) on the main window's native surface
// 在主窗口的原生表面上设置交换间隔（垂直同步）
void osm_swap_interval(int swapInterval) {
    if(pojav_environ->mainWindowBundle != NULL && pojav_environ->mainWindowBundle->nativeSurface != NULL) {
        setNativeWindowSwapInterval(pojav_environ->mainWindowBundle->nativeSurface, swapInterval);
    }
}
