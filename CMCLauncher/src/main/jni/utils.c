/**
 * @file utils.c
 * @brief General utility function implementations
 *        通用工具函数实现
 *
 * Implements the utility functions declared in utils.h, including:
 * - Mutual conversion between Java string arrays and C string arrays
 * - Object conversion across JVM environments (Dalvik/ART and OpenJDK)
 * - LD_LIBRARY_PATH setting
 * - dlopen wrapper
 * - Launcher notification
 * 实现 utils.h 中声明的工具函数，包括：
 * - Java 字符串数组与 C 字符串数组的相互转换
 * - 跨 JVM 环境（Dalvik/ART 与 OpenJDK）的对象转换
 * - LD_LIBRARY_PATH 设置
 * - dlopen 封装
 * - Launcher 通知
 */
#include <jni.h>
#include <dlfcn.h>
#include <stdio.h>
#include <stdlib.h>
#include <unistd.h>

#include "logger/logger.h"

#include "utils.h"

// Main function pointer type (for exec interception)
// 主函数指针类型（用于 exec 拦截）
typedef int (*Main_Function_t)(int, char**);
// android_update_LD_LIBRARY_PATH function pointer type
// android_update_LD_LIBRARY_PATH 函数指针类型
typedef void (*android_update_LD_LIBRARY_PATH_t)(char*);

// Shared AWT surface pointer (used by the AWT bridge)
// 共享 AWT surface 指针（供 AWT 桥使用）
long shared_awt_surface;

// Convert a Java String array to a C string array (the caller is responsible for freeing it)
// 将 Java String 数组转换为 C 字符串数组（调用方负责释放）
char** convert_to_char_array(JNIEnv *env, jobjectArray jstringArray) {
	int num_rows = (*env)->GetArrayLength(env, jstringArray);
	char **cArray = (char **) malloc(num_rows * sizeof(char*));
	jstring row;
	
	for (int i = 0; i < num_rows; i++) {
		row = (jstring) (*env)->GetObjectArrayElement(env, jstringArray, i);
		cArray[i] = (char*)(*env)->GetStringUTFChars(env, row, 0);
    }
	
    return cArray;
}

// Convert a C string array to a Java String array
// 将 C 字符串数组转换为 Java String 数组
jobjectArray convert_from_char_array(JNIEnv *env, char **charArray, int num_rows) {
	jobjectArray resultArr = (*env)->NewObjectArray(env, num_rows, (*env)->FindClass(env, "java/lang/String"), NULL);
	jstring row;
	
	for (int i = 0; i < num_rows; i++) {
		row = (jstring) (*env)->NewStringUTF(env, charArray[i]);
		(*env)->SetObjectArrayElement(env, resultArr, i, row);
    }

	return resultArr;
}

// Free the C string array created by convert_to_char_array
// 释放由 convert_to_char_array 创建的 C 字符串数组
void free_char_array(JNIEnv *env, jobjectArray jstringArray, const char **charArray) {
	int num_rows = (*env)->GetArrayLength(env, jstringArray);
	jstring row;
	
	for (int i = 0; i < num_rows; i++) {
		row = (jstring) (*env)->GetObjectArrayElement(env, jstringArray, i);
		(*env)->ReleaseStringUTFChars(env, row, charArray[i]);
	}
}

// Convert a jstring across JVM environments (Dalvik/ART <-> OpenJDK)
// 跨 JVM 环境转换 jstring（Dalvik/ART <-> OpenJDK）
jstring convertStringJVM(JNIEnv* srcEnv, JNIEnv* dstEnv, jstring srcStr) {
    if (srcStr == NULL) {
        return NULL;
    }
    
    const char* srcStrC = (*srcEnv)->GetStringUTFChars(srcEnv, srcStr, 0);
    jstring dstStr = (*dstEnv)->NewStringUTF(dstEnv, srcStrC);
	(*srcEnv)->ReleaseStringUTFChars(srcEnv, srcStr, srcStrC);
    return dstStr;
}

// JNI entry point: return the shared AWT surface pointer
// JNI 入口：返回共享 AWT surface 指针
JNIEXPORT jlong JNICALL Java_android_view_Surface_nativeGetBridgeSurfaceAWT(JNIEnv *env, jclass clazz) {
	return (jlong) shared_awt_surface;
}

// JNI entry point: look up a native registration function by symbol name and invoke it
// JNI 入口：按符号名查找 native 注册函数并调用
JNIEXPORT jint JNICALL Java_android_os_OpenJDKNativeRegister_nativeRegisterNatives(JNIEnv *env, jclass clazz, jstring registerSymbol) {
	const char *register_symbol_c = (*env)->GetStringUTFChars(env, registerSymbol, 0);
	void *symbol = dlsym(RTLD_DEFAULT, register_symbol_c);
	if (symbol == NULL) {
		printf("dlsym %s failed: %s\n", register_symbol_c, dlerror());
		return -1;
	}
	
	int (*registerNativesForClass)(JNIEnv*) = symbol;
	int result = registerNativesForClass(env);
	(*env)->ReleaseStringUTFChars(env, registerSymbol, register_symbol_c);
	
	return (jint) result;
}

// JNI entry point: set the LD_LIBRARY_PATH via the Android linker's internal function
// JNI 入口：通过 Android linker 的内部函数设置 LD_LIBRARY_PATH
JNIEXPORT void JNICALL Java_com_cmc_launcher_bridge_ZLBridge_setLdLibraryPath(JNIEnv *env, jclass clazz, jstring ldLibraryPath) {
	// jclass exception_cls = (*env)->FindClass(env, "java/lang/UnsatisfiedLinkError");
	
	android_update_LD_LIBRARY_PATH_t android_update_LD_LIBRARY_PATH;
	
	void *libdl_handle = dlopen("libdl.so", RTLD_LAZY);
	void *updateLdLibPath = dlsym(libdl_handle, "android_update_LD_LIBRARY_PATH");
	if (updateLdLibPath == NULL) {
		updateLdLibPath = dlsym(libdl_handle, "__loader_android_update_LD_LIBRARY_PATH");
		if (updateLdLibPath == NULL) {
			char *dl_error_c = dlerror();
			LOG_TO_E("Error getting symbol android_update_LD_LIBRARY_PATH: %s", dl_error_c);
			// (*env)->ThrowNew(env, exception_cls, dl_error_c);
		}
	}
	
	android_update_LD_LIBRARY_PATH = (android_update_LD_LIBRARY_PATH_t) updateLdLibPath;
	const char* ldLibPathUtf = (*env)->GetStringUTFChars(env, ldLibraryPath, 0);
	android_update_LD_LIBRARY_PATH(ldLibPathUtf);
	(*env)->ReleaseStringUTFChars(env, ldLibraryPath, ldLibPathUtf);
}

// JNI entry point: dlopen a shared library with RTLD_GLOBAL | RTLD_LAZY
// JNI 入口：以 RTLD_GLOBAL | RTLD_LAZY 方式 dlopen 一个共享库
JNIEXPORT jboolean JNICALL Java_com_cmc_launcher_bridge_ZLBridge_dlopen(JNIEnv *env, jclass clazz, jstring name) {
	const char *nameUtf = (*env)->GetStringUTFChars(env, name, 0);
	void* handle = dlopen(nameUtf, RTLD_GLOBAL | RTLD_LAZY);
	if (!handle) {
		LOG_TO_E("DLOPEN: %s , failed ( %s )", nameUtf, dlerror());
	} else {
		LOG_TO_D("DLOPEN: %s , success", nameUtf);
	}
	(*env)->ReleaseStringUTFChars(env, name, nameUtf);
	return handle != NULL;
}

// JNI entry point: return the Dalvik/ART JavaVM pointer (0 if not available)
// JNI 入口：返回 Dalvik/ART 的 JavaVM 指针（不可用时返回 0）
JNIEXPORT jlong JNICALL Java_com_cmc_launcher_bridge_ZLBridge_getJavaVMPointer(JNIEnv *env, jclass clazz) {
	if (pojav_environ->dalvikJavaVMPtr == NULL) return 0;
	return (jlong) (intptr_t) pojav_environ->dalvikJavaVMPtr;
}

// JNI entry point: convert a jobject to its global-ref address as a hex string
// JNI 入口：将 jobject 转换为其全局引用地址的十六进制字符串
JNIEXPORT jstring JNICALL Java_com_cmc_launcher_bridge_ZLBridge_jObjectToString(JNIEnv *env, jclass clazz, jobject object) {
	if (object == NULL) return NULL;
	jobject global_ref = (*env)->NewGlobalRef(env, object);
	if (global_ref == NULL) return NULL;

	char buf[32];
	snprintf(buf, sizeof(buf), "%llx", (unsigned long long) (uintptr_t) global_ref);
	return (*env)->NewStringUTF(env, buf);
}

// JNI entry point: change the current working directory
// JNI 入口：切换当前工作目录
JNIEXPORT jint JNICALL Java_com_cmc_launcher_bridge_ZLBridge_chdir(JNIEnv *env, jclass clazz, jstring nameStr) {
	const char *name = (*env)->GetStringUTFChars(env, nameStr, NULL);
	int retval = chdir(name);
	(*env)->ReleaseStringUTFChars(env, nameStr, name);
	return retval;
}


// Get the JNIEnv of the current thread; if the thread is not attached, attach it first
// 获取当前线程的 JNIEnv；若线程未附加则先附加
JNIEnv* get_attached_env(JavaVM* jvm) {
    if (jvm == NULL) return NULL;
    JNIEnv *env = NULL;
    jint status = (*jvm)->GetEnv(jvm, (void**)&env, JNI_VERSION_1_4);
    if (status == JNI_OK) return env;
    if (status == JNI_EDETACHED) {
        if ((*jvm)->AttachCurrentThread(jvm, (void**)&env, NULL) == JNI_OK) {
            return env;
        }
    }
    return NULL;
}

// Notify the launcher (Dalvik side) of a game event with the given type and action codes
// 向 launcher（Dalvik 侧）通知游戏事件，附带事件类型与动作码
bool notifyLauncher(JNIEnv *dvm_env, int type, int actions[], int len) {
    jintArray actionArray = (*dvm_env)->NewIntArray(dvm_env, len);
    (*dvm_env)->SetIntArrayRegion(dvm_env, actionArray, 0, len, actions);
    return (*dvm_env)->CallStaticBooleanMethod(dvm_env, pojav_environ->bridgeClazz,
            pojav_environ->method_notifyLauncher, type, actionArray);
}

// Convert a jint array across JVM environments (Dalvik/ART <-> OpenJDK)
// 跨 JVM 环境转换 jint 数组（Dalvik/ART <-> OpenJDK）
jintArray convertIntArrayJVM(JNIEnv* srcEnv, JNIEnv* dstEnv, jintArray srcIntArray) {
	if (srcIntArray == NULL) {
		return NULL;
	}

	jsize len = (*srcEnv)->GetArrayLength(srcEnv, srcIntArray);
	jint* srcPtr = (*srcEnv)->GetIntArrayElements(srcEnv, srcIntArray, NULL);

	jintArray dstIntArray = (*dstEnv)->NewIntArray(dstEnv, len);
	(*dstEnv)->SetIntArrayRegion(dstEnv, dstIntArray, 0, len, srcPtr);

	(*srcEnv)->ReleaseIntArrayElements(srcEnv, srcIntArray, srcPtr, JNI_ABORT);

	return dstIntArray;
}
