/**
 * @file java_exec_hooks.c
 * @brief Hook java.lang.UNIXProcess.forkAndExec() to intercept process launches
 *        钩子 java.lang.UNIXProcess.forkAndExec() 以拦截进程启动
 *
 * The game JVM may launch external processes (e.g. "xdg-open" to open a URL,
 * or "ffmpeg" for audio). This file hooks forkAndExec to:
 * - xdg-open: forward the URL to Android (via the clipboard bridge)
 * - ffmpeg: replace the program path with the bundled ffmpeg and set
 *   LD_LIBRARY_PATH/PATH so its dependencies resolve correctly
 * 游戏 JVM 可能启动外部进程（例如用 "xdg-open" 打开 URL，或用 "ffmpeg" 处理音频）。
 * 本文件钩子 forkAndExec 以：
 * - xdg-open：将 URL 转发到 Android（通过剪贴板桥）
 * - ffmpeg：将程序路径替换为内置的 ffmpeg，并设置 LD_LIBRARY_PATH/PATH
 *   使其依赖能正确解析
 */
#include <jni.h>
#include <libgen.h>
#include <string.h>
#include <stdlib.h>
#include <dlfcn.h>

#include <environ/environ.h>
#include <android/log.h>
#include <utils.h>

// Pointer to the original forkAndExec implementation
// 原始 forkAndExec 实现的指针
static jint (*orig_ProcessImpl_forkAndExec)(JNIEnv *env, jobject process, jint mode, jbyteArray helperpath, jbyteArray prog, jbyteArray argBlock, jint argc, jbyteArray envBlock, jint envc, jbyteArray dir, jintArray std_fds, jboolean redirectErrorStream);

// Turn a C-style string into a Java byte array
// 将 C 风格字符串转换为 Java 字节数组
static jbyteArray stringToBytes(JNIEnv *env, const char* string) {
    const jsize string_data_len = (jsize)(strlen(string) + 1);
    jbyteArray result = (*env)->NewByteArray(env, (jsize)string_data_len);
    (*env)->SetByteArrayRegion(env, result, 0, (jsize)string_data_len, (const jbyte*) string);
    return result;
}

// Replace the env block with the one that has the desired LD_LIBRARY_PATH/PATH.
// (Due to my laziness this ignores the current contents of the block)
// 用带有期望的 LD_LIBRARY_PATH/PATH 的环境块替换原环境块。
// （由于作者偷懒，这里忽略了块中的当前内容）
static void replaceLibPathInEnvBlock(JNIEnv *env, jbyteArray* envBlock, jint* envc, const char* directory) {
    static bool env_block_replacement_warning = false;
    if(*envBlock != NULL && !env_block_replacement_warning) {
        printf("exec_hooks WARN: replaceLibPathInEnvBlock does not preserve original env. Please notify PojavLauncherTeam if you need that feature\n");
        env_block_replacement_warning = true;
    }
    char envStr[1024];
    jsize new_envl = snprintf(envStr, sizeof(envStr) / sizeof(char), "LD_LIBRARY_PATH=%s%cPATH=%s", directory, 0 ,directory) + 1;
    jbyteArray newBlock = (*env)->NewByteArray(env, new_envl);
    (*env)->SetByteArrayRegion(env, newBlock, 0, new_envl, (jbyte*) envStr);
    *envBlock = newBlock;
    *envc = 2;
}

/**
 * Hooked version of java.lang.UNIXProcess.forkAndExec()
 * which is used to handle the "open" command and "ffmpeg" invocations
 *
 * java.lang.UNIXProcess.forkAndExec() 的钩子版本，
 * 用于处理 "open" 命令和 "ffmpeg" 调用
 */
static jint hooked_ProcessImpl_forkAndExec(JNIEnv *env, jobject process, jint mode, jbyteArray helperpath, jbyteArray prog, jbyteArray argBlock, jint argc, jbyteArray envBlock, jint envc, jbyteArray dir, jintArray std_fds, jboolean redirectErrorStream) {
    const char *pProg = (char *)((*env)->GetByteArrayElements(env, prog, NULL));
    const char* pProgBaseName = basename(pProg);
    const size_t basename_len = strlen(pProgBaseName);
    char prog_basename[basename_len];
    memcpy(&prog_basename, pProgBaseName, basename_len + 1);
    (*env)->ReleaseByteArrayElements(env, prog, (jbyte *)pProg, 0);

    if(strcmp(prog_basename, "xdg-open") == 0) {
        // When invoking xdg-open, send the open URL into Android
        // 调用 xdg-open 时，将待打开的 URL 发送到 Android
        Java_org_lwjgl_glfw_CallbackBridge_nativeClipboard(env, NULL, CLIPBOARD_OPEN, argBlock);
        return 0;
    }else if(strcmp(prog_basename, "ffmpeg") == 0) {
        // When invoking ffmpeg, always replace the program path with the path to ffmpeg from the plugin.
        // This allows us to replace the executable name, which is needed because android doesn't allow
        // us to put files that don't start with "lib" and end with ".so" into folders that we can execute
        // from

        // Also add LD_LIBRARY_PATH and PATH for the lib in order to override the ones from the launcher, since
        // they may interfere with ffmpeg dependencies.
        const char* ffmpeg_path = getenv("POJAV_FFMPEG_PATH");
        if(ffmpeg_path != NULL) {
            replaceLibPathInEnvBlock(env, &envBlock, &envc, dirname(ffmpeg_path));
            prog = stringToBytes(env, ffmpeg_path);
        }
    }
    return orig_ProcessImpl_forkAndExec(env, process, mode, helperpath, prog, argBlock, argc, envBlock, envc, dir, std_fds, redirectErrorStream);
}

// Hook the forkAndExec method in the Java runtime for custom executable overriding.
// 钩子 Java 运行时中的 forkAndExec 方法，以实现自定义可执行文件替换。
void hookExec() {
    jclass cls;
    orig_ProcessImpl_forkAndExec = dlsym(RTLD_DEFAULT, "Java_java_lang_UNIXProcess_forkAndExec");
    if (!orig_ProcessImpl_forkAndExec) {
        orig_ProcessImpl_forkAndExec = dlsym(RTLD_DEFAULT, "Java_java_lang_ProcessImpl_forkAndExec");
        cls = (*pojav_environ->runtimeJNIEnvPtr_JRE)->FindClass(pojav_environ->runtimeJNIEnvPtr_JRE, "java/lang/ProcessImpl");
    } else {
        cls = (*pojav_environ->runtimeJNIEnvPtr_JRE)->FindClass(pojav_environ->runtimeJNIEnvPtr_JRE, "java/lang/UNIXProcess");
    }
    JNINativeMethod methods[] = {
            {"forkAndExec", "(I[B[B[BI[BI[B[IZ)I", (void *)&hooked_ProcessImpl_forkAndExec}
    };
    (*pojav_environ->runtimeJNIEnvPtr_JRE)->RegisterNatives(pojav_environ->runtimeJNIEnvPtr_JRE, cls, methods, 1);
    printf("Registered forkAndExec\n");
}
