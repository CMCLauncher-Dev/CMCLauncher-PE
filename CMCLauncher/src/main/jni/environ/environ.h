/**
 * @file environ.h
 * @brief Global environment state shared between the native input/render
 *        bridges and the Java launcher
 *        原生输入/渲染桥接层与 Java 启动器之间共享的全局环境状态
 *
 * Defines the pojav_environ_s structure, a single global context that holds
 * the Android window, the render window bundle, a lock-free input event ring
 * buffer, cached JNI method IDs, and the GLFW callback trampolines used to
 * forward input events into the Minecraft (JRE) process.
 * 定义 pojav_environ_s 结构体——一个全局上下文，保存 Android 窗口、
 * 渲染窗口捆绑、无锁输入事件环形缓冲区、缓存的 JNI 方法 ID，
 * 以及用于将输入事件转发到 Minecraft（JRE）进程的 GLFW 回调跳板函数。
 */

#ifndef POJAVLAUNCHER_ENVIRON_H
#define POJAVLAUNCHER_ENVIRON_H

#include <ctxbridges/common.h>
#include <stdatomic.h>
#include <jni.h>

/* How many events can be handled at the same time
 * 事件环形缓冲区的大小（同一时刻可容纳的最大事件数） */
#define EVENT_WINDOW_SIZE 8000

/* A single input event queued for the JRE process.
 * type identifies the event kind; i1..i4 carry its payload
 * (key code, scancode, action, mods, button, coordinates, ...).
 * 单个排队等待送入 JRE 进程的输入事件。
 * type 标识事件类型；i1..i4 携带其载荷
 * （键码、扫描码、动作、修饰键、鼠标按钮、坐标等）。 */
typedef struct {
    int type;
    int i1;
    int i2;
    int i3;
    int i4;
} GLFWInputEvent;

/* Function pointer types mirroring the GLFW callback signatures.
 * The native side stores these so it can invoke the Java-side
 * (or game-side) handlers with the correct arguments.
 * 与 GLFW 回调签名一致的函数指针类型。
 * 原生层保存这些指针，以便用正确的参数调用 Java 侧（或游戏侧）处理器。 */
typedef void GLFW_invoke_Char_func(void* window, unsigned int codepoint);
typedef void GLFW_invoke_CharMods_func(void* window, unsigned int codepoint, int mods);
typedef void GLFW_invoke_CursorEnter_func(void* window, int entered);
typedef void GLFW_invoke_CursorPos_func(void* window, double xpos, double ypos);
typedef void GLFW_invoke_FramebufferSize_func(void* window, int width, int height);
typedef void GLFW_invoke_Key_func(void* window, int key, int scancode, int action, int mods);
typedef void GLFW_invoke_MouseButton_func(void* window, int button, int action, int mods);
typedef void GLFW_invoke_Scroll_func(void* window, double xoffset, double yoffset);
typedef void GLFW_invoke_WindowSize_func(void* window, int width, int height);

/* Snapshot of the gamepad state: 15 buttons and 6 analog axes.
 * 手柄状态快照：15 个按钮和 6 个模拟轴。 */
typedef struct {
    unsigned char buttons[15];
    float axes[6];
} GLFWgamepadstate;

/* Global environment context shared by all native bridges.
 * 所有原生桥接层共享的全局环境上下文。 */
struct pojav_environ_s {
    struct ANativeWindow* pojavWindow;          /* Android native window / Android 原生窗口 */
    basic_render_window_t* mainWindowBundle;    /* Render window bundle (EGL/OSMesa/VirGL) / 渲染窗口捆绑（EGL/OSMesa/VirGL） */
    int config_renderer;                       /* Selected renderer backend / 所选渲染后端 */
    atomic_size_t eventCounter;                /* Count the number of events to be pumped out / 待泵出事件计数 */
    GLFWInputEvent events[EVENT_WINDOW_SIZE];  /* Ring buffer of input events / 输入事件环形缓冲区 */
    size_t outEventIndex;                      /* Point to the current event that has yet to be pumped out to MC / 指向当前待泵出到 MC 的事件 */
    size_t outTargetIndex;                     /* Point to the newt index to stop by / 指向本次泵出应停止的下标 */
    size_t inEventIndex;                       /* Point to the next event that has to be filled / 指向下一个待写入事件的位置 */
    size_t inEventCount;                       /* Count registered right before pumping OUT events. Used as a cache. / 泵出事件前登记的数量，用作缓存 */
    double cursorX, cursorY, cLastX, cLastY;   /* Current and previous cursor positions / 当前与上一帧的光标位置 */
    jmethodID method_accessAndroidClipboard;   /* Cached JNI method IDs for the Java bridge / 缓存的 Java 桥接 JNI 方法 ID */
    jmethodID method_onGrabStateChanged;
    jmethodID method_onCursorShapeChanged;
    jmethodID method_onGraphicOutput;
    jmethodID method_onDirectInputEnable;
    jmethodID method_glftSetWindowAttrib;
    jmethodID method_internalWindowSizeChanged;
    jmethodID method_internalChangeMonitorSize;
    jmethodID method_notifyLauncher;
    jclass bridgeClazz;                        /* Java bridge class / Java 桥接类 */
    jclass vmGlfwClass;                        /* Java-side GLFW shim class / Java 侧 GLFW 模拟类 */
    jboolean isGrabbing;                       /* Whether the mouse is grabbed / 鼠标是否处于捕获状态 */
    GLFWgamepadstate gamepadState;             /* Latest gamepad state / 最新手柄状态 */
    jbyte* keyDownBuffer;                      /* Key-state bitmask buffer / 按键状态位图缓冲区 */
    jbyte* mouseDownBuffer;                    /* Mouse-button state bitmask buffer / 鼠标按键状态位图缓冲区 */
    JavaVM* runtimeJavaVMPtr;                  /* JRE (game) JavaVM / JRE（游戏）JavaVM */
    JNIEnv* runtimeJNIEnvPtr_JRE;              /* JRE thread JNIEnv / JRE 线程 JNIEnv */
    JavaVM* dalvikJavaVMPtr;                   /* Android (launcher) JavaVM / Android（启动器）JavaVM */
    JNIEnv* dalvikJNIEnvPtr_ANDROID;           /* Android thread JNIEnv / Android 线程 JNIEnv */
    JNIEnv* glfwThreadVmEnv;                   /* JNIEnv of the GLFW worker thread / GLFW 工作线程的 JNIEnv */
    long showingWindow;                        /* Handle of the window currently shown / 当前显示窗口的句柄 */
    bool isInputReady, isCursorEntered, isUseStackQueueCall, shouldUpdateMouse, hasGraphicOutput; /* Input/window state flags / 输入与窗口状态标志 */
    bool shouldUpdateMonitorSize;              /* Monitor size change pending / 有待处理的显示器尺寸变更 */
    bool monitorSizeConsumed;                  /* Monitor size change already consumed / 显示器尺寸变更已被消费 */
    int savedWidth, savedHeight;               /* Saved window size / 保存的窗口尺寸 */
#define ADD_CALLBACK_WWIN(NAME) \
    GLFW_invoke_##NAME##_func* GLFW_invoke_##NAME;
    ADD_CALLBACK_WWIN(Char);
    ADD_CALLBACK_WWIN(CharMods);
    ADD_CALLBACK_WWIN(CursorEnter);
    ADD_CALLBACK_WWIN(CursorPos);
    ADD_CALLBACK_WWIN(FramebufferSize);
    ADD_CALLBACK_WWIN(Key);
    ADD_CALLBACK_WWIN(MouseButton);
    ADD_CALLBACK_WWIN(Scroll);
    ADD_CALLBACK_WWIN(WindowSize);

#undef ADD_CALLBACK_WWIN
};
extern struct pojav_environ_s *pojav_environ;

#endif //POJAVLAUNCHER_ENVIRON_H
