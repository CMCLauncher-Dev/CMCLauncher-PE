#include <jni.h>
#include <sys/types.h>
#include <stdbool.h>
#include <unistd.h>
#include <pthread.h>
#include <stdio.h>
#include <fcntl.h>
#include <signal.h>
#include <time.h>
#include <string.h>
#include <errno.h>
#include <stdlib.h>
#include <environ/environ.h>

#include "stdio_is.h"

/**
 * @file stdio_is.c
 * @brief Redirect the game JVM's stdout/stderr into a log file and the launcher's log listener
 *        将游戏 JVM 的 stdout/stderr 重定向到日志文件和 launcher 的日志监听器
 *
 * Also provides the "exit trap": a clean JVM exit path that runs Android's
 * shutdown hooks before the process actually terminates.
 * 同时提供 "exit trap"：在进程真正终止前运行 Android 关闭钩子的干净 JVM 退出路径。
 */

static volatile jobject exitTrap_ctx;
static volatile jclass exitTrap_exitClass;
static volatile jmethodID exitTrap_exitMethod;
static JavaVM *exitTrap_jvm;

// Pipe used to capture stdout/stderr, the logger thread, and the log listener
// 用于捕获 stdout/stderr 的管道、日志线程及日志监听器
static int pfd[2];
static pthread_t logger;
static int originalOut = -1;
static int originalErr = -1;
static bool pipeDrained;
static pthread_cond_t drainCondition = PTHREAD_COND_INITIALIZER;
static jmethodID logger_onEventLogged;
static jobject logListener = NULL;
static pthread_mutex_t listenerLock = PTHREAD_MUTEX_INITIALIZER;
static int latestlog_fd = -1;

static jobject acquireListener(JNIEnv *env) {
    pthread_mutex_lock(&listenerLock);
    jobject listener = logListener ? (*env)->NewLocalRef(env, logListener) : NULL;
    pthread_mutex_unlock(&listenerLock);
    return listener;
}

// Write a chunk of log data to the log file (skipping the "Session ID is" line)
// 将一段日志数据写入日志文件（跳过 "Session ID is" 行）
static pthread_mutex_t logFileLock = PTHREAD_MUTEX_INITIALIZER;
static time_t lastSyncSecond;

static void syncLogLocked(void) {
    if (latestlog_fd < 0) return;
    while (fdatasync(latestlog_fd) < 0 && errno == EINTR) {}
}

static bool recordBuffer(const char *buf, size_t len) {
    if (strstr(buf, "Session ID is")) return false;
    pthread_mutex_lock(&logFileLock);
    if (latestlog_fd >= 0) {
        while (len > 0) {
            ssize_t written = write(latestlog_fd, buf, len);
            if (written < 0 && errno == EINTR) continue;
            if (written <= 0) break;
            buf += written;
            len -= (size_t) written;
        }
        struct timespec now;
        if (clock_gettime(CLOCK_MONOTONIC, &now) == 0 && now.tv_sec != lastSyncSecond) {
            lastSyncSecond = now.tv_sec;
            syncLogLocked();
        }
    }
    pthread_mutex_unlock(&logFileLock);
    return true;
}

// Logger thread: reads from the pipe, records to the log file, and forwards
// each line to the Java log listener
// 日志线程：从管道读取，记录到日志文件，并将每一行转发给 Java 日志监听器
static void *logger_thread(void *unused) {
    (void) unused;
    JNIEnv *env;
    JavaVM *dvm = pojav_environ->dalvikJavaVMPtr;
    bool attached = (*dvm)->AttachCurrentThread(dvm, &env, NULL) == JNI_OK;

    char buf[2050];
    for (;;) {
        ssize_t size = read(pfd[0], buf, sizeof(buf) - 1);
        if (size < 0 && errno == EINTR) continue;
        if (size <= 0) break;
        buf[size] = 0;
        if (!recordBuffer(buf, (size_t) size) || !attached) continue;
        jobject listener = acquireListener(env);
        if (!listener) {
            if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
            continue;
        }
        if (buf[size - 1] == '\n') buf[size - 1] = 0;
        jstring message = (*env)->NewStringUTF(env, buf);
        if (message) {
            (*env)->CallVoidMethod(env, listener, logger_onEventLogged, message);
            (*env)->DeleteLocalRef(env, message);
        }
        (*env)->DeleteLocalRef(env, listener);
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
    }
    pthread_mutex_lock(&logFileLock);
    pipeDrained = true;
    pthread_cond_broadcast(&drainCondition);
    pthread_mutex_unlock(&logFileLock);
    if (attached) (*dvm)->DetachCurrentThread(dvm);
    close(pfd[0]);
    return NULL;
}

static int startRedirect(void) {
    int savedOut = fcntl(STDOUT_FILENO, F_DUPFD_CLOEXEC, 3);
    if (savedOut < 0) return errno;
    int savedErr = fcntl(STDERR_FILENO, F_DUPFD_CLOEXEC, 3);
    if (savedErr < 0) {
        int error = errno;
        close(savedOut);
        return error;
    }

    int error = 0;
    if (pipe2(pfd, O_CLOEXEC) < 0) {
        error = errno;
    } else {
        if (dup2(pfd[1], STDOUT_FILENO) < 0 || dup2(pfd[1], STDERR_FILENO) < 0) {
            error = errno;
        } else {
            error = pthread_create(&logger, NULL, logger_thread, NULL);
        }
        if (error) {
            dup2(savedOut, STDOUT_FILENO);
            dup2(savedErr, STDERR_FILENO);
            close(pfd[0]);
        } else {
            pthread_detach(logger);
            setvbuf(stdout, NULL, _IOLBF, 0);
            setvbuf(stderr, NULL, _IONBF, 0);
        }
        close(pfd[1]);
    }
    if (error) {
        close(savedOut);
        close(savedErr);
    } else {
        originalOut = savedOut;
        originalErr = savedErr;
    }
    return error;
}

static void finishLogging(void) {
    fflush(stdout);
    fflush(stderr);
    pthread_mutex_lock(&logFileLock);
    if (originalOut >= 0 && originalErr >= 0) {
        dup2(originalOut, STDOUT_FILENO);
        dup2(originalErr, STDERR_FILENO);
        close(originalOut);
        close(originalErr);
        originalOut = -1;
        originalErr = -1;
        struct timespec deadline;
        if (!pipeDrained && !pthread_equal(pthread_self(), logger) &&
            clock_gettime(CLOCK_REALTIME, &deadline) == 0) {
            deadline.tv_sec++;
            while (!pipeDrained) {
                int result = pthread_cond_timedwait(&drainCondition, &logFileLock, &deadline);
                if (result != 0) break;
            }
        }
    }
    syncLogLocked();
    pthread_mutex_unlock(&logFileLock);
}

// Start logging: redirect stdout/stderr into a pipe, open the log file, and
// spawn the logger thread
// 开始日志记录：将 stdout/stderr 重定向到管道，打开日志文件并创建日志线程
JNIEXPORT void JNICALL
Java_com_cmc_launcher_bridge_LoggerBridge_start(JNIEnv *env, __attribute((unused)) jclass clazz, jstring logPath) {
    jclass ioeClass = (*env)->FindClass(env, "java/io/IOException");
    if (!ioeClass) return;
    const char *path = (*env)->GetStringUTFChars(env, logPath, NULL);
    if (!path) return;

    pthread_mutex_lock(&logFileLock);
    int next = open(path, O_WRONLY | O_TRUNC | O_CLOEXEC);
    int error = next < 0 ? errno : 0;
    if (!error && latestlog_fd < 0) error = startRedirect();
    if (!error) {
        if (latestlog_fd >= 0) {
            syncLogLocked();
            close(latestlog_fd);
        }
        latestlog_fd = next;
        lastSyncSecond = -1;
    } else if (next >= 0) {
        close(next);
    }
    pthread_mutex_unlock(&logFileLock);
    (*env)->ReleaseStringUTFChars(env, logPath, path);
    if (error) (*env)->ThrowNew(env, ioeClass, strerror(error));
}

// Perform a clean JVM exit: notify the launcher, then call System.exit() so
// Android's shutdown hooks run before the process terminates
// 执行干净的 JVM 退出：通知 launcher，然后调用 System.exit()，
// 使 Android 的关闭钩子在进程终止前运行
_Noreturn void nominal_exit(int code, bool is_signal) {
    if (!is_signal) finishLogging();
    JNIEnv *env;
    jint errorCode = (*exitTrap_jvm)->GetEnv(exitTrap_jvm, (void**)&env, JNI_VERSION_1_6);

    if (errorCode == JNI_EDETACHED)
        errorCode = (*exitTrap_jvm)->AttachCurrentThread(exitTrap_jvm, &env, NULL);

    if (errorCode != JNI_OK)
        killpg(getpgrp(), SIGTERM);

    (*env)->CallStaticVoidMethod(env, exitTrap_exitClass, exitTrap_exitMethod, code, is_signal);

    // Delete the reference, not gonna need 'em later anyway
    (*env)->DeleteGlobalRef(env, exitTrap_ctx);
    (*env)->DeleteGlobalRef(env, exitTrap_exitClass);

    // A hat trick, if you will
    // Call the Android System.exit() to perform Android's shutdown hooks and do a
    // fully clean exit.
    // After doing this, either of these will happen:
    // 1. Runtime calls exit() for real and it will be handled by ByteHook's recurse handler
    // and redirected back to the OS
    // 2. Zygote sends SIGTERM (no handling necessary, the process perishes)
    // 3. A different thread calls exit() and the hook will go through the exit_tripped path
    jclass systemClass = (*env)->FindClass(env,"java/lang/System");
    jmethodID exitMethod = (*env)->GetStaticMethodID(env, systemClass, "exit", "(I)V");
    (*env)->CallStaticVoidMethod(env, systemClass, exitMethod, 0);
    // System.exit() should not ever return, but the compiler doesn't know about that
    // so put a while loop here
    while(1) {}
}

// Append a line of text to the log (recorded to file and forwarded to the listener)
// 向日志追加一行文本（记录到文件并转发给监听器）
JNIEXPORT void JNICALL Java_com_cmc_launcher_bridge_LoggerBridge_append(JNIEnv *env, __attribute((unused)) jclass clazz, jstring text) {
    jsize appendStringLength = (*env)->GetStringUTFLength(env, text);
    char newChars[appendStringLength+2];
    (*env)->GetStringUTFRegion(env, text, 0, (*env)->GetStringLength(env, text), newChars);
    newChars[appendStringLength] = '\n';
    newChars[appendStringLength+1] = 0;
    if (!recordBuffer(newChars, appendStringLength + 1)) return;
    jobject listener = acquireListener(env);
    if (listener) {
        (*env)->CallVoidMethod(env, listener, logger_onEventLogged, text);
        (*env)->DeleteLocalRef(env, listener);
    }
}

// Set (or clear) the Java log listener
// 设置（或清除）Java 日志监听器
JNIEXPORT void JNICALL
Java_com_cmc_launcher_bridge_LoggerBridge_setListener(JNIEnv *env, __attribute((unused)) jclass clazz, jobject log_listener) {
    jmethodID callback = NULL;
    if (log_listener) {
        jclass type = (*env)->FindClass(env, "com/cmc/launcher/bridge/LoggerBridge$EventLogListener");
        if (!type) return;
        callback = (*env)->GetMethodID(env, type, "onEventLogged", "(Ljava/lang/String;)V");
        (*env)->DeleteLocalRef(env, type);
        if (!callback) return;
    }
    jobject next = log_listener ? (*env)->NewGlobalRef(env, log_listener) : NULL;
    if (log_listener && !next) return;
    pthread_mutex_lock(&listenerLock);
    if (!logger_onEventLogged) logger_onEventLogged = callback;
    jobject previous = logListener;
    logListener = next;
    pthread_mutex_unlock(&listenerLock);
    if (previous) (*env)->DeleteGlobalRef(env, previous);
}

// Set up the exit trap: cache the context, JVM, and the jvmExit method
// 设置 exit trap：缓存上下文、JVM 及 jvmExit 方法
JNIEXPORT void JNICALL
Java_com_cmc_launcher_bridge_ZLBridge_setupExitMethod(JNIEnv *env, jclass clazz,
                                                        jobject context) {
    exitTrap_ctx = (*env)->NewGlobalRef(env,context);
    (*env)->GetJavaVM(env,&exitTrap_jvm);
    exitTrap_exitClass = (*env)->NewGlobalRef(env,(*env)->FindClass(env,"com/cmc/launcher/bridge/ZLNativeInvoker"));
    exitTrap_exitMethod = (*env)->GetStaticMethodID(env, exitTrap_exitClass, "jvmExit", "(IZ)V");
}
