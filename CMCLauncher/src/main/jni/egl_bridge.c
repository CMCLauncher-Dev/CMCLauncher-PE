/**
 * @file egl_bridge.c
 * @brief EGL/GL rendering bridge: connects the game's OpenGL/Vulkan calls to Android's native window
 *        EGL/GL 渲染桥：将游戏的 OpenGL/Vulkan 调用连接到 Android 原生窗口
 *
 * Implements the "pojav" rendering API used by the game JVM (LWJGL/GLFW).
 * Supports multiple renderers selected via the POJAV_RENDERER env var:
 * - opengles (GL4ES): OpenGL ES via EGL
 * - vulkan_zink / custom_gallium / gallium_*: Vulkan via Zink/Gallium (OSMesa)
 * - gallium_virgl: VirGL (remote GL)
 * 实现游戏 JVM（LWJGL/GLFW）使用的 "pojav" 渲染 API。
 * 支持通过 POJAV_RENDERER 环境变量选择多种渲染器：
 * - opengles（GL4ES）：通过 EGL 的 OpenGL ES
 * - vulkan_zink / custom_gallium / gallium_*：通过 Zink/Gallium（OSMesa）的 Vulkan
 * - gallium_virgl：VirGL（远程 GL）
 */
#include <jni.h>
#include <assert.h>
#include <dlfcn.h>

#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/types.h>
#include <unistd.h>

#include <EGL/egl.h>
#include <GL/osmesa.h>
#include "ctxbridges/egl_loader.h"
#include "ctxbridges/osmesa_loader.h"
#include "ctxbridges/renderer_config.h"
#include "ctxbridges/virgl_bridge.h"
#include "driver_helper/nsbypass.h"

#ifdef GLES_TEST
#include <GLES2/gl2.h>
#endif

#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <android/rect.h>
#include <string.h>
#include <environ/environ.h>
#include <android/dlext.h>
#include <time.h>
#include "utils.h"
#include "ctxbridges/bridge_tbl.h"
#include "ctxbridges/osm_bridge.h"

// GLFW client API hint value
// GLFW 客户端 API hint 值
#define GLFW_CLIENT_API 0x22001
/* Consider GLFW_NO_API as Vulkan API */
// 将 GLFW_NO_API 视为 Vulkan API
#define GLFW_NO_API 0
// GLFW OpenGL API hint value
// GLFW OpenGL API hint 值
#define GLFW_OPENGL_API 0x30001

// This means that the function is an external API and that it will be used
// 表示该函数是外部 API，会被（外部）使用
#define EXTERNAL_API __attribute__((used))
// This means that you are forced to have this function/variable for ABI compatibility
// 表示该函数/变量是为 ABI 兼容性而必须存在的
#define ABI_COMPAT __attribute__((unused))

// EGL config and the "potato" bridge state (EGL display/surface/context)
// EGL 配置与 "potato" 桥状态（EGL display/surface/context）
EGLConfig config;
struct PotatoBridge potatoBridge;

// The last swap interval requested by MC; -1 means none requested yet
// MC 最近一次请求的交换间隔；-1 表示尚未请求
static int lastSwapInterval = -1;

// Load the Turnip (Adreno Vulkan) driver; returns the loader address or NULL
// 加载 Turnip（Adreno Vulkan）驱动；返回加载器地址或 NULL
void* loadTurnipVulkan(const char* driver_path, const char* native_dir, const char* cache_dir);
// Calculate the current FPS and notify the launcher of the first graphic output
// 计算当前 FPS，并通知 launcher 首次图形输出
void calculateFPS();

extern void updateMonitorSize(int width, int height);
extern jboolean ensureGlfwNativeBridgeInitialized(JNIEnv *env);

// Terminate the rendering bridge: release the EGL context/surface/display
// 终止渲染桥：释放 EGL 上下文/表面/显示
EXTERNAL_API void pojavTerminate() {
    printf("EGLBridge: Terminating\n");

    switch (pojav_environ->config_renderer) {
        case RENDERER_GL4ES: {
            EGLBoolean (*terminate_make_current)(EGLDisplay, EGLSurface, EGLSurface, EGLContext) =
                    sfpew_eglMakeCurrent_p != NULL ? sfpew_eglMakeCurrent_p : eglMakeCurrent_p;
            terminate_make_current(potatoBridge.eglDisplay, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
            eglDestroySurface_p(potatoBridge.eglDisplay, potatoBridge.eglSurface);
            EGLBoolean (*terminate_destroy_context)(EGLDisplay, EGLContext) =
                    sfpew_eglDestroyContext_p != NULL ? sfpew_eglDestroyContext_p : eglDestroyContext_p;
            terminate_destroy_context(potatoBridge.eglDisplay, potatoBridge.eglContext);
            eglTerminate_p(potatoBridge.eglDisplay);
            eglReleaseThread_p();

            potatoBridge.eglContext = EGL_NO_CONTEXT;
            potatoBridge.eglDisplay = EGL_NO_DISPLAY;
            potatoBridge.eglSurface = EGL_NO_SURFACE;
        } break;

            //case RENDERER_VIRGL:
        case RENDERER_VK_ZINK: {
            // Nothing to do here
        } break;
    }
}

// JNI entry point: set up the bridge window from an Android Surface
// JNI 入口：从 Android Surface 设置桥窗口
JNIEXPORT void JNICALL Java_com_cmc_launcher_bridge_ZLBridge_setupBridgeWindow(JNIEnv* env, ABI_COMPAT jclass clazz, jobject surface) {
    // The first window has its swap interval applied by pojavInit; here we handle
    // window recreation (rotation, split-screen, etc.): the producer state is reset
    // with the new window, so if we don't re-apply the interval, MC won't issue
    // another swap-interval call and the frame rate falls back to being locked to
    // the screen refresh rate
    // 首个窗口由 pojavInit 应用交换间隔；此处处理窗口重建（旋转、分屏等）：
    // 生产者状态会随新窗口重置，若不重新应用，MC 不会再次发起交换间隔调用，帧率会退回锁定在屏幕刷新率
    bool windowRecreated = pojav_environ->pojavWindow != NULL;
    pojav_environ->pojavWindow = ANativeWindow_fromSurface(env, surface);
    if (windowRecreated && pojav_environ->config_renderer != RENDERER_VULKAN) {
        if (lastSwapInterval >= 0) setNativeWindowSwapInterval(pojav_environ->pojavWindow, lastSwapInterval);
        else if (!getenv("POJAV_VSYNC_IN_ZINK")) setNativeWindowSwapInterval(pojav_environ->pojavWindow, 0);
    }
    if (br_setup_window) br_setup_window();
}

// JNI entry point: release the bridge window
// JNI 入口：释放桥窗口
JNIEXPORT void JNICALL
Java_com_cmc_launcher_bridge_ZLBridge_releaseBridgeWindow(ABI_COMPAT JNIEnv *env, ABI_COMPAT jclass clazz) {
    ANativeWindow_release(pojav_environ->pojavWindow);
}

// Get the current rendering context (renderer-specific)
// 获取当前渲染上下文（按渲染器区分）
EXTERNAL_API void* pojavGetCurrentContext() {
    if (pojav_environ->config_renderer == RENDERER_VIRGL)
        return virglGetCurrentContext();

    return br_get_current();
}

// Store the Vulkan loader pointer in the VULKAN_PTR env var (hex)
// 将 Vulkan 加载器指针以十六进制存入 VULKAN_PTR 环境变量
static void set_vulkan_ptr(void* ptr) {
    char envval[64];
    sprintf(envval, "%"PRIxPTR, (uintptr_t)ptr);
    setenv("VULKAN_PTR", envval, 1);
}

// Load the Vulkan loader: prefer the Turnip driver on Adreno (API 28+),
// otherwise fall back to the system libvulkan.so
// 加载 Vulkan 加载器：在 Adreno（API 28+）上优先使用 Turnip 驱动，
// 否则回退到系统的 libvulkan.so
void load_vulkan() {
    const char* zinkPreferSystemDriver = getenv("POJAV_ZINK_PREFER_SYSTEM_DRIVER");
    int deviceApiLevel = android_get_device_api_level();
    if (zinkPreferSystemDriver == NULL && deviceApiLevel >= 28) {
#ifdef ADRENO_POSSIBLE
        const char* native_dir = getenv("DRIVER_PATH");
        const char* cache_dir = getenv("TMPDIR");

        void* result = loadTurnipVulkan(NULL, native_dir, cache_dir);
        if (result != NULL)
        {
            printf("AdrenoSupp: Loaded Turnip, loader address: %p\n", result);
            set_vulkan_ptr(result);
            return;
        }
#endif
    }

    printf("OSMDroid: Loading Vulkan regularly...\n");
    void* vulkanPtr = dlopen("libvulkan.so", RTLD_LAZY | RTLD_LOCAL);
    printf("OSMDroid: Loaded Vulkan, ptr=%p\n", vulkanPtr);
    set_vulkan_ptr(vulkanPtr);
}

// Initialize the OpenGL renderer based on the POJAV_RENDERER env var
// 根据 POJAV_RENDERER 环境变量初始化 OpenGL 渲染器
int pojavInitOpenGL() {
    const char *renderer = getenv("POJAV_RENDERER");

    if (!strncmp("opengles", renderer, 8))
    {
        pojav_environ->config_renderer = RENDERER_GL4ES;
        if (!strcmp(renderer, "opengles3_desktopgl_zink_kopper")) {
            load_vulkan();
            setenv("GALLIUM_DRIVER", "zink", 1);
            setenv("MESA_ANDROID_NO_KMS_SWRAST", "1", 1);
        }
        set_gl_bridge_tbl();
    }

    if (!strcmp(renderer, "custom_gallium"))
    {
        pojav_environ->config_renderer = RENDERER_VK_ZINK;
        load_vulkan();
        set_osm_bridge_tbl();
    }

    if (!strcmp(renderer, "vulkan_zink"))
    {
        pojav_environ->config_renderer = RENDERER_VK_ZINK;
        load_vulkan();
        setenv("GALLIUM_DRIVER", "zink", 1);
        set_osm_bridge_tbl();
    }

    if (!strcmp(renderer, "gallium_freedreno"))
    {
        pojav_environ->config_renderer = RENDERER_VK_ZINK;
        load_vulkan();
        setenv("MESA_LOADER_DRIVER_OVERRIDE", "kgsl", 1);
        setenv("GALLIUM_DRIVER", "freedreno", 1);
        set_osm_bridge_tbl();
    }

    if (!strcmp(renderer, "gallium_panfrost"))
    {
        pojav_environ->config_renderer = RENDERER_VK_ZINK;
        setenv("GALLIUM_DRIVER", "panfrost", 1);
        setenv("MESA_DISK_CACHE_SINGLE_FILE", "1", 1);
        set_osm_bridge_tbl();
    }

    if (!strcmp(renderer, "gallium_virgl"))
    {
        pojav_environ->config_renderer = RENDERER_VIRGL;
        setenv("GALLIUM_DRIVER", "virpipe", 1);
        setenv("OSMESA_NO_FLUSH_FRONTBUFFER", "1", false);
        setenv("MESA_GL_VERSION_OVERRIDE", "4.3", 1);
        setenv("MESA_GLSL_VERSION_OVERRIDE", "430", 1);
        if (!strcmp(getenv("OSMESA_NO_FLUSH_FRONTBUFFER"), "1"))
            printf("VirGL: OSMesa buffer flush is DISABLED!\n");
        loadSymbolsVirGL();
        virglInit();
        return 0;
    }

    if (br_init()) br_setup_window();

    return 0;
}

// Get the JNIEnv of the current thread (attach if not attached; do not detach,
// to keep the render thread attached)
// 获取当前线程的 JNIEnv（未附着则先 Attach，不 Detach，保留渲染线程的附着状态）
static JNIEnv *get_attached_env_for_renderer(JavaVM *jvm) {
    JNIEnv *jvm_env = NULL;
    jint env_result = (*jvm)->GetEnv(jvm, (void **) &jvm_env, JNI_VERSION_1_4);
    if (env_result == JNI_EDETACHED) {
        env_result = (*jvm)->AttachCurrentThread(jvm, &jvm_env, NULL);
    }
    if (env_result != JNI_OK) {
        printf("get_attached_env failed: %i\n", env_result);
        return NULL;
    }
    return jvm_env;
}

// Initialize the rendering bridge: attach the GLFW thread, ensure the bridge is
// ready, acquire the native window, and set up the renderer
// 初始化渲染桥：附加 GLFW 线程、确保桥就绪、获取原生窗口并设置渲染器
EXTERNAL_API int pojavInit() {
    pojav_environ->glfwThreadVmEnv = get_attached_env_for_renderer(pojav_environ->runtimeJavaVMPtr);
    if (pojav_environ->glfwThreadVmEnv == NULL) {
        printf("Failed to attach Java-side JNIEnv to GLFW thread\n");
        return 0;
    }
    // Bridge initialization may have failed earlier on another thread; retry
    // here on the render thread as a fallback
    // 桥初始化可能在其它线程上先行失败，此处于渲染线程兜底重试
    if (!ensureGlfwNativeBridgeInitialized(pojav_environ->glfwThreadVmEnv)) {
        printf("pojavInit: GLFW bridge is not initialized\n");
        return 0;
    }
    ANativeWindow_acquire(pojav_environ->pojavWindow);
    pojav_environ->savedWidth = ANativeWindow_getWidth(pojav_environ->pojavWindow);
    pojav_environ->savedHeight = ANativeWindow_getHeight(pojav_environ->pojavWindow);
    ANativeWindow_setBuffersGeometry(pojav_environ->pojavWindow,pojav_environ->savedWidth,pojav_environ->savedHeight,AHARDWAREBUFFER_FORMAT_R8G8B8X8_UNORM);
    updateMonitorSize(pojav_environ->savedWidth, pojav_environ->savedHeight);
    pojavInitOpenGL();
    // When the vsync switch is off, proactively switch to async mode to unlock
    // the frame rate from the screen refresh rate; when on, leave it to MC's
    // swap-interval call
    // 垂直同步开关关闭时主动切入异步模式，解除帧率对屏幕刷新率的锁定；开启时交由 MC 的交换间隔调用决定
    if (pojav_environ->config_renderer != RENDERER_VULKAN && !getenv("POJAV_VSYNC_IN_ZINK")) {
        setNativeWindowSwapInterval(pojav_environ->pojavWindow, 0);
    }
    return 1;
}

// Set a GLFW window hint; used to select the renderer (Vulkan vs OpenGL)
// 设置 GLFW 窗口 hint；用于选择渲染器（Vulkan 或 OpenGL）
EXTERNAL_API void pojavSetWindowHint(int hint, int value) {
    if (hint != GLFW_CLIENT_API) return;
    switch (value) {
        case GLFW_NO_API:
            pojav_environ->config_renderer = RENDERER_VULKAN;
            /* Nothing to do: initialization is handled in Java-side */
            // pojavInitVulkan();
            break;
        case GLFW_OPENGL_API: {
            const char *renderer = getenv("POJAV_RENDERER");
            if (!strncmp("opengles", renderer, 8)) {
                pojav_environ->config_renderer = RENDERER_GL4ES;
            } else if (!strcmp(renderer, "vulkan_zink")) {
                pojav_environ->config_renderer = RENDERER_VK_ZINK;
            }
            /* Nothing to do: initialization is called in pojavCreateContext */
            // pojavInitOpenGL();
            break;
        }
        default:
            printf("GLFW: Unimplemented API 0x%x\n", value);
            abort();
    }
}

// Swap the front and back buffers (dispatched per renderer)
// 交换前后缓冲区（按渲染器分发）
EXTERNAL_API void pojavSwapBuffers() {
    calculateFPS();

    if (pojav_environ->config_renderer == RENDERER_VK_ZINK
     || pojav_environ->config_renderer == RENDERER_GL4ES)
    {
        br_swap_buffers();
    }

    if (pojav_environ->config_renderer == RENDERER_VIRGL)
    {
        virglSwapBuffers();
    }

}

// Make the given rendering context current (dispatched per renderer)
// 将指定渲染上下文设为当前（按渲染器分发）
EXTERNAL_API void pojavMakeCurrent(void* window) {
    if (pojav_environ->config_renderer == RENDERER_VK_ZINK
     || pojav_environ->config_renderer == RENDERER_GL4ES)
    {
        br_make_current((basic_render_window_t*)window);
    }

    if (pojav_environ->config_renderer == RENDERER_VIRGL)
    {
        virglMakeCurrent(window);
    }

}

// Create a rendering context (dispatched per renderer)
// 创建渲染上下文（按渲染器分发）
EXTERNAL_API void* pojavCreateContext(void* contextSrc) {
    if (pojav_environ->config_renderer == RENDERER_VULKAN)
        return (void *) pojav_environ->pojavWindow;

    if (pojav_environ->config_renderer == RENDERER_VIRGL)
        return virglCreateContext(contextSrc);

    return br_init_context((basic_render_window_t*)contextSrc);
}

// Load the Vulkan loader if not already loaded, and return its pointer
// 若尚未加载则加载 Vulkan 加载器，并返回其指针
void* maybe_load_vulkan() {
    // We use the env var because
    // 1. it's easier to do that
    // 2. it won't break if something will try to load vulkan and osmesa simultaneously
    // 使用环境变量是因为：
    // 1. 这样做更简单
    // 2. 即使有东西同时尝试加载 vulkan 和 osmesa 也不会出问题
    if(getenv("VULKAN_PTR") == NULL) load_vulkan();
    return (void*) strtoul(getenv("VULKAN_PTR"), NULL, 0x10);
}

// Frame counter, current FPS, and the last time the FPS was sampled
// 帧计数器、当前 FPS 及上次采样 FPS 的时间
static int frameCount = 0;
static int fps = 0;
static time_t lastTime = 0;

// Count frames per second and notify the launcher of the first graphic output
// 统计每秒帧数，并通知 launcher 首次图形输出
void calculateFPS() {
    frameCount++;
    time_t currentTime = time(NULL);

    if (currentTime != lastTime) {
        lastTime = currentTime;
        fps = frameCount;
        frameCount = 0;
    }

    if (!pojav_environ->hasGraphicOutput && pojav_environ->dalvikJavaVMPtr && pojav_environ->bridgeClazz && pojav_environ->method_onGraphicOutput) {
        pojav_environ->hasGraphicOutput = true;

        JNIEnv *dalvikEnv = NULL;
        jboolean detachedBefore = (*pojav_environ->dalvikJavaVMPtr)->GetEnv(pojav_environ->dalvikJavaVMPtr, (void **) &dalvikEnv, JNI_VERSION_1_4) == JNI_EDETACHED;
        if (detachedBefore) {
            (*pojav_environ->dalvikJavaVMPtr)->AttachCurrentThread(pojav_environ->dalvikJavaVMPtr, &dalvikEnv, NULL);
        }
        if (dalvikEnv != NULL) {
            (*dalvikEnv)->CallStaticVoidMethod(dalvikEnv, pojav_environ->bridgeClazz, pojav_environ->method_onGraphicOutput);
            if (detachedBefore) {
                (*pojav_environ->dalvikJavaVMPtr)->DetachCurrentThread(pojav_environ->dalvikJavaVMPtr);
            }
        }
    }
}

// JNI entry point (LWJGL Vulkan): update the FPS counter
// JNI 入口（LWJGL Vulkan）：更新 FPS 计数器
EXTERNAL_API JNIEXPORT void JNICALL
Java_org_lwjgl_vulkan_VK_updateFps(ABI_COMPAT JNIEnv *env, ABI_COMPAT jclass thiz) {
    calculateFPS();
}

// JNI entry point (LWJGL GLFW): return the current FPS
// JNI 入口（LWJGL GLFW）：返回当前 FPS
EXTERNAL_API JNIEXPORT jint JNICALL
Java_org_lwjgl_glfw_CallbackBridge_getCurrentFps(JNIEnv *env, jclass clazz) {
    return fps;
}

// JNI entry point (LWJGL Vulkan): return the Vulkan driver handle
// JNI 入口（LWJGL Vulkan）：返回 Vulkan 驱动句柄
EXTERNAL_API JNIEXPORT jlong JNICALL
Java_org_lwjgl_vulkan_VK_getVulkanDriverHandle(ABI_COMPAT JNIEnv *env, ABI_COMPAT jclass thiz) {
    printf("EGLBridge: LWJGL-side Vulkan loader requested the Vulkan handle\n");
    return (jlong) maybe_load_vulkan();
}

// Set the swap interval (vsync) for the current renderer
// 为当前渲染器设置交换间隔（垂直同步）
EXTERNAL_API void pojavSwapInterval(int interval) {
    lastSwapInterval = interval;

    if (pojav_environ->config_renderer == RENDERER_VK_ZINK
     || pojav_environ->config_renderer == RENDERER_GL4ES)
    {
        br_swap_interval(interval);
    }

    if (pojav_environ->config_renderer == RENDERER_VIRGL)
    {
        virglSwapInterval(interval);
    }

}
