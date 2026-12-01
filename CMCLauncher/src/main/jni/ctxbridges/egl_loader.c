/**
 * @file egl_loader.c
 * @brief Dynamically load the EGL library and resolve its entry points
 *        动态加载 EGL 库并解析其入口点
 *
 * The EGL library name is chosen from environment variables (LIBGL_GLES,
 * POJAVEXEC_EGL) with a fallback to libEGL.so. When the SimpleFPEWrapper layer
 * is enabled, a few entry points are additionally resolved through it.
 * EGL 库名从环境变量（LIBGL_GLES、POJAVEXEC_EGL）中选择，
 * 回退到 libEGL.so。启用 SimpleFPEWrapper 层时，
 * 还会通过它额外解析若干入口点。
 */
#include <stddef.h>
#include <stdlib.h>
#include <dlfcn.h>
#include <string.h>
#include "br_loader.h"
#include "egl_loader.h"

// Function pointers for the EGL entry points (resolved in dlsym_EGL)
// EGL 入口点的函数指针（在 dlsym_EGL 中解析）
EGLBoolean (*eglMakeCurrent_p) (EGLDisplay dpy, EGLSurface draw, EGLSurface read, EGLContext ctx);
EGLBoolean (*eglDestroyContext_p) (EGLDisplay dpy, EGLContext ctx);
EGLBoolean (*eglDestroySurface_p) (EGLDisplay dpy, EGLSurface surface);
EGLBoolean (*eglTerminate_p) (EGLDisplay dpy);
EGLBoolean (*eglReleaseThread_p) (void);
EGLContext (*eglGetCurrentContext_p) (void);
EGLDisplay (*eglGetDisplay_p) (NativeDisplayType display);
EGLBoolean (*eglInitialize_p) (EGLDisplay dpy, EGLint *major, EGLint *minor);
EGLBoolean (*eglChooseConfig_p) (EGLDisplay dpy, const EGLint *attrib_list, EGLConfig *configs, EGLint config_size, EGLint *num_config);
EGLBoolean (*eglGetConfigAttrib_p) (EGLDisplay dpy, EGLConfig config, EGLint attribute, EGLint *value);
EGLBoolean (*eglBindAPI_p) (EGLenum api);
EGLSurface (*eglCreatePbufferSurface_p) (EGLDisplay dpy, EGLConfig config, const EGLint *attrib_list);
EGLSurface (*eglCreateWindowSurface_p) (EGLDisplay dpy, EGLConfig config, NativeWindowType window, const EGLint *attrib_list);
EGLBoolean (*eglSwapBuffers_p) (EGLDisplay dpy, EGLSurface draw);
EGLint (*eglGetError_p) (void);
EGLContext (*eglCreateContext_p) (EGLDisplay dpy, EGLConfig config, EGLContext share_list, const EGLint *attrib_list);
EGLBoolean (*eglSwapInterval_p) (EGLDisplay dpy, EGLint interval);
EGLSurface (*eglGetCurrentSurface_p) (EGLint readdraw);
EGLBoolean (*eglQuerySurface_p)(EGLDisplay display, EGLSurface surface, EGLint attribute, EGLint * value);
// Function pointers for the SimpleFPEWrapper-overridden EGL entry points
// 被 SimpleFPEWrapper 覆盖的 EGL 入口点函数指针
EGLContext (*sfpew_eglCreateContext_p) (EGLDisplay dpy, EGLConfig config, EGLContext share_list, const EGLint *attrib_list);
EGLBoolean (*sfpew_eglDestroyContext_p) (EGLDisplay dpy, EGLContext ctx);
EGLBoolean (*sfpew_eglMakeCurrent_p) (EGLDisplay dpy, EGLSurface draw, EGLSurface read, EGLContext ctx);
EGLBoolean (*sfpew_eglSwapBuffers_p) (EGLDisplay dpy, EGLSurface draw);

// Load the EGL library and resolve all entry points into the pointers above
// 加载 EGL 库并将所有入口点解析到上述指针
void dlsym_EGL() {
    void* dl_handle = NULL;
    char* eglName = NULL;
    char* gles = getenv("LIBGL_GLES");

    if (gles && !strncmp(gles, "libGLESv2_angle.so", 18))
    {
        eglName = "libEGL_angle.so";
    } else {
        char* execEgl = getenv("POJAVEXEC_EGL");
        eglName = gles ? gles : (execEgl ? execEgl : "libEGL.so");
    }

    if (eglName)
        dl_handle = dlopen(eglName, RTLD_LOCAL | RTLD_LAZY);

    if (dl_handle == NULL)
        dl_handle = dlopen("libEGL.so", RTLD_LOCAL | RTLD_LAZY);

    if (dl_handle == NULL) abort();

    eglBindAPI_p = GLGetProcAddress(dl_handle, "eglBindAPI");
    eglChooseConfig_p = GLGetProcAddress(dl_handle, "eglChooseConfig");
    eglCreateContext_p = GLGetProcAddress(dl_handle, "eglCreateContext");
    eglCreatePbufferSurface_p = GLGetProcAddress(dl_handle, "eglCreatePbufferSurface");
    eglCreateWindowSurface_p = GLGetProcAddress(dl_handle, "eglCreateWindowSurface");
    eglDestroyContext_p = GLGetProcAddress(dl_handle, "eglDestroyContext");
    eglDestroySurface_p = GLGetProcAddress(dl_handle, "eglDestroySurface");
    eglGetConfigAttrib_p = GLGetProcAddress(dl_handle, "eglGetConfigAttrib");
    eglGetCurrentContext_p = GLGetProcAddress(dl_handle, "eglGetCurrentContext");
    eglGetDisplay_p = GLGetProcAddress(dl_handle, "eglGetDisplay");
    eglGetError_p = GLGetProcAddress(dl_handle, "eglGetError");
    eglInitialize_p = GLGetProcAddress(dl_handle, "eglInitialize");
    eglMakeCurrent_p = GLGetProcAddress(dl_handle, "eglMakeCurrent");
    eglSwapBuffers_p = GLGetProcAddress(dl_handle, "eglSwapBuffers");
    eglReleaseThread_p = GLGetProcAddress(dl_handle, "eglReleaseThread");
    eglSwapInterval_p = GLGetProcAddress(dl_handle, "eglSwapInterval");
    eglTerminate_p = GLGetProcAddress(dl_handle, "eglTerminate");
    eglGetCurrentSurface_p = GLGetProcAddress(dl_handle,"eglGetCurrentSurface");
    eglQuerySurface_p = GLGetProcAddress(dl_handle, "eglQuerySurface");

    // If the SimpleFPEWrapper layer is enabled, resolve a few entry points
    // through it so they get wrapped
    // 若启用了 SimpleFPEWrapper 层，则通过它解析若干入口点以使其被包装
    if (getenv("SFPEW_LAYER") != NULL) {
        void* wrapper = dlopen("libSimpleFPEWrapper.so", RTLD_NOW | RTLD_LOCAL);
        void* (*sfpew_get_proc)(const char*) =
                wrapper != NULL ? (void* (*)(const char*)) dlsym(wrapper, "eglGetProcAddress") : NULL;
        if (sfpew_get_proc != NULL) {
            sfpew_eglCreateContext_p = (void*) sfpew_get_proc("eglCreateContext");
            sfpew_eglDestroyContext_p = (void*) sfpew_get_proc("eglDestroyContext");
            sfpew_eglMakeCurrent_p = (void*) sfpew_get_proc("eglMakeCurrent");
            sfpew_eglSwapBuffers_p = (void*) sfpew_get_proc("eglSwapBuffers");
        }
        if (sfpew_eglCreateContext_p == NULL || sfpew_eglDestroyContext_p == NULL ||
            sfpew_eglMakeCurrent_p == NULL || sfpew_eglSwapBuffers_p == NULL) {
            sfpew_eglCreateContext_p = NULL;
            sfpew_eglDestroyContext_p = NULL;
            sfpew_eglMakeCurrent_p = NULL;
            sfpew_eglSwapBuffers_p = NULL;
        }
    }
}
