/**
 * @file environ.c
 * @brief Initialize the shared "pojav_environ" structure across the process
 *        在进程内初始化共享的 "pojav_environ" 结构
 *
 * The structure's address is stored in the POJAV_ENVIRON environment variable so
 * that every loaded library (and re-exec'd child) can recover the same instance.
 * 该结构体的地址保存在 POJAV_ENVIRON 环境变量中，
 * 以便每个加载的库（以及重新 exec 的子进程）都能恢复同一实例。
 */
#include <stdlib.h>
#include <android/log.h>
#include <assert.h>
#include <string.h>
#include "environ.h"
// The shared environ structure, visible to all translation units
// 共享的 environ 结构体，对所有编译单元可见
struct pojav_environ_s *pojav_environ;

// Runs automatically at load time: either create a fresh environ or recover the
// existing one from the POJAV_ENVIRON environment variable
// 加载时自动运行：创建新的 environ，或从 POJAV_ENVIRON 环境变量恢复已有实例
__attribute__((constructor)) void env_init() {
    char* strptr_env = getenv("POJAV_ENVIRON");
    if(strptr_env == NULL) {
        __android_log_print(ANDROID_LOG_INFO, "Environ", "No environ found, creating...");
        pojav_environ = malloc(sizeof(struct pojav_environ_s));
        assert(pojav_environ);
        memset(pojav_environ, 0 , sizeof(struct pojav_environ_s));
        if(asprintf(&strptr_env, "%p", pojav_environ) == -1) abort();
        setenv("POJAV_ENVIRON", strptr_env, 1);
        free(strptr_env);
    }else{
        __android_log_print(ANDROID_LOG_INFO, "Environ", "Found existing environ: %s", strptr_env);
        pojav_environ = (void*) strtoul(strptr_env, NULL, 0x10);
    }
    __android_log_print(ANDROID_LOG_INFO, "Environ", "%p", pojav_environ);
}
