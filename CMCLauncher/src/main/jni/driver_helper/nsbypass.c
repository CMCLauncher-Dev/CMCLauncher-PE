/**
 * @file nsbypass.c
 * @brief Bypass Android's linker namespaces to load libraries from custom paths
 *        绕过 Android 链接器命名空间，从自定义路径加载库
 *
 * This creates a private linker namespace that can see both the system
 * libraries and a custom search path, allowing drivers (e.g. Turnip Vulkan)
 * to be loaded even though they are not in the default namespace. It also
 * supports loading a copy of a library with a patched SONAME so that the
 * dynamic linker treats it as a distinct library.
 * 本文件创建一个私有链接器命名空间，使其既能看到系统库，又能看到自定义搜索路径，
 * 从而允许加载默认命名空间中不存在的驱动（如 Turnip Vulkan）。
 * 它还支持加载一个 SONAME 被修补过的库副本，使动态链接器将其视为不同的库。
 */
#include "nsbypass.h"
#include <dlfcn.h>
#include <android/dlext.h>
#include <android/log.h>
#include <sys/mman.h>
#include <string.h>
#include <stdio.h>
#include <linux/limits.h>
#include <unistd.h>
#include <fcntl.h>
#include <sys/stat.h>
#include <elf.h>

#define OP_MS 0b11111100000000000000000000000000
#define BL_OP 0b10010100000000000000000000000000
#define BL_IM 0b00000011111111111111111111111111
#define SEARCH_PATH "/system/lib64"
#define ELF_EHDR Elf64_Ehdr
#define ELF_SHDR Elf64_Shdr
#define ELF_HALF Elf64_Half
#define ELF_XWORD Elf64_Xword
#define ELF_DYN Elf64_Dyn

// Function-pointer types for the internal ld-android loader functions
// ld-android 加载器内部函数的函数指针类型
typedef void* (*loader_dlopen_t)(const char* filename, int flags, const void* caller_addr);
typedef struct android_namespace_t* (*ld_android_create_namespace_t)(
    const char* name, const char* ld_library_path, const char* default_library_path, uint64_t type,
    const char* permitted_when_isolated_path, struct android_namespace_t* parent, const void* caller_addr);
typedef void* (*ld_android_link_namespaces_t)(struct android_namespace_t* namespace_from,
                                              struct android_namespace_t* namespace_to,
                                              const char* shared_libs_sonames);

// The resolved android_create_namespace function and the created driver namespace
// 已解析的 android_create_namespace 函数以及创建的驱动命名空间
static ld_android_create_namespace_t android_create_namespace = NULL;
static struct android_namespace_t* driver_namespace = NULL;

bool patch_elf_soname(int patchfd, int realfd, uint16_t patchid);

// Wrapper around android_create_namespace that supplies the caller address
// android_create_namespace 的包装器，提供调用者地址
static struct android_namespace_t* create_namespace_local(
    const char* name, const char* ld_library_path, const char* default_library_path, uint64_t type,
    const char* permitted_when_isolated_path, struct android_namespace_t* parent) {
    void* caller = __builtin_return_address(0);
    return android_create_namespace(name, ld_library_path, default_library_path, type,
                                     permitted_when_isolated_path, parent, caller);
}

// Scan the machine code of a function to find the first BL (branch-with-link)
// instruction and return the address it branches to. Used to locate the real
// dlopen implementation inside the PLT stub.
// 扫描函数的机器码以找到第一条 BL（带链接的分支）指令，并返回其分支目标地址。
// 用于在 PLT 存根中定位真正的 dlopen 实现。
static void* find_branch_label(void* func_start) {
    void* func_page_start = (void*)(((uintptr_t)func_start) & ~(PAGE_SIZE - 1));
    mprotect(func_page_start, PAGE_SIZE, PROT_READ | PROT_EXEC);
    uint32_t* bl_addr = func_start;

    while ((*bl_addr & OP_MS) != BL_OP)
    {
        bl_addr++;
    }
    return ((char*)bl_addr) + (*bl_addr & BL_IM) * 4;
}

// Set up the private driver namespace so that libraries can be loaded from
// the given search path in addition to the system libraries
// 设置私有的驱动命名空间，使得除了系统库之外，还可以从给定搜索路径加载库
bool linker_ns_load(const char* lib_search_path) {
#ifdef ADRENO_POSSIBLE
    loader_dlopen_t loader_dlopen = find_branch_label(&dlopen);
    mprotect(loader_dlopen, PAGE_SIZE, PROT_READ | PROT_WRITE | PROT_EXEC);

    void* ld_android_handle = loader_dlopen("ld-android.so", RTLD_LAZY, &dlopen);
    if (!ld_android_handle)
        return false;

    android_create_namespace = dlsym(ld_android_handle, "__loader_android_create_namespace");
    ld_android_link_namespaces_t android_link_namespaces = dlsym(ld_android_handle, "__loader_android_link_namespaces");
    if (!android_create_namespace || !android_link_namespaces)
    {
        dlclose(ld_android_handle);
        return false;
    }

    char full_path[strlen(SEARCH_PATH) + strlen(lib_search_path) + 2];
    snprintf(full_path, sizeof(full_path), "%s:%s", SEARCH_PATH, lib_search_path);

    driver_namespace = create_namespace_local("driver_namespace", full_path, full_path, 3, 
                                              "/system/:/data/:/vendor/:/apex/:/system_ext", NULL);

    android_link_namespaces(driver_namespace, NULL, "ld-android.so");
    android_link_namespaces(driver_namespace, NULL, "libnativeloader.so");
    android_link_namespaces(driver_namespace, NULL, "libnativeloader_lazy.so");

    dlclose(ld_android_handle);
    return true;
#else
    return false;
#endif
}

// dlopen a library within the private driver namespace
// 在私有驱动命名空间内 dlopen 一个库
void* linker_ns_dlopen(const char* name, int flag) {
#ifdef ADRENO_POSSIBLE
    android_dlextinfo dlextinfo = {
        .flags = ANDROID_DLEXT_USE_NAMESPACE,
        .library_namespace = driver_namespace
    };
    return android_dlopen_ext(name, flag, &dlextinfo);
#else
    return NULL;
#endif
}

// Load a copy of a system library with a patched (unique) SONAME so the
// dynamic linker treats it as a separate library instance
// 加载一个系统库的副本，其 SONAME 被修补为唯一值，使动态链接器将其视为独立的库实例
void* linker_ns_dlopen_unique(const char* tmpdir, const char* name, int flags) {
#ifdef ADRENO_POSSIBLE
    char pathbuf[PATH_MAX];
    static uint16_t patch_id;
    int patch_fd, real_fd;
    snprintf(pathbuf, PATH_MAX, "%s/%d_p.so", tmpdir, patch_id);
    patch_fd = open(pathbuf, O_CREAT | O_RDWR, S_IRUSR | S_IWUSR);
    if (patch_fd == -1) return NULL;
    snprintf(pathbuf, PATH_MAX, "%s/%s", SEARCH_PATH, name);
    real_fd = open(pathbuf, O_RDONLY);
    if (real_fd == -1)
    {
        close(patch_fd);
        return NULL;
    }

    if (!patch_elf_soname(patch_fd, real_fd, patch_id)) {
        close(patch_fd);
        close(real_fd);
        return NULL;
    }

    android_dlextinfo extinfo = {
        .flags = ANDROID_DLEXT_USE_NAMESPACE | ANDROID_DLEXT_USE_LIBRARY_FD,
        .library_fd = patch_fd,
        .library_namespace = driver_namespace
    };
    snprintf(pathbuf, PATH_MAX, "/proc/self/fd/%d", patch_fd);
    return android_dlopen_ext(pathbuf, flags, &extinfo);
#else
    return NULL;
#endif
}

// Copy a library to a new file and patch its DT_SONAME entry so it has a
// unique name, allowing it to be loaded alongside the original
// 将库复制到新文件并修补其 DT_SONAME 条目，使其具有唯一名称，
// 从而允许它与原始库一起加载
bool patch_elf_soname(int patchfd, int realfd, uint16_t patchid) {
    struct stat realstat;
    if (fstat(realfd, &realstat))
        return false;

    if (ftruncate64(patchfd, realstat.st_size) == -1)
        return false;

    char* target = mmap(NULL, realstat.st_size, PROT_READ | PROT_WRITE, MAP_SHARED, patchfd, 0);
    if (!target)
        return false;

    if (read(realfd, target, realstat.st_size) != realstat.st_size)
    {
        munmap(target, realstat.st_size);
        return false;
    }
    close(realfd);

    ELF_EHDR *ehdr = (ELF_EHDR*)target;
    ELF_SHDR *shdr = (ELF_SHDR*)(target + ehdr->e_shoff);
    for (ELF_HALF i = 0; i < ehdr->e_shnum; i++)
    {
        ELF_SHDR *hdr = &shdr[i];
        if (hdr->sh_type == SHT_DYNAMIC) {
            char* strtab = target + shdr[hdr->sh_link].sh_offset;
            ELF_DYN *dynEntries = (ELF_DYN*)(target + hdr->sh_offset);
            for (ELF_XWORD k = 0; k < (hdr->sh_size / hdr->sh_entsize);k++)
            {
                ELF_DYN* dynEntry = &dynEntries[k];
                if (dynEntry->d_tag == DT_SONAME)
                {
                    char* soname = strtab + dynEntry->d_un.d_val;
                    char sprb[4];
                    snprintf(sprb, 4, "%03x", patchid);
                    memcpy(soname, sprb, 3);
                    munmap(target, realstat.st_size);
                    return true;
                }
            }
        }
    }
    return false;
}
