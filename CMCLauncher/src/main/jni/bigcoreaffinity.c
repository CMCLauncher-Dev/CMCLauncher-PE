/**
 * @file bigcoreaffinity.c
 * @brief Pin the current thread to the fastest (big) CPU core
 *        将当前线程绑定到最快（大核）的 CPU 核心
 *
 * On big.LITTLE SoCs the big cores run at a higher frequency. This file scans
 * /sys to find the core with the highest max frequency and pins the current
 * thread to it via sched_setaffinity, improving game performance.
 * 在大小核（big.LITTLE）SoC 上，大核运行频率更高。本文件扫描 /sys 找到
 * 最大频率最高的核心，并通过 sched_setaffinity 将当前线程绑定到该核心，
 * 以提升游戏性能。
 */
#define _GNU_SOURCE // we are GNU GPLv3
// 我们是 GNU GPLv3

#include <linux/limits.h>
#include <unistd.h>
#include <stdio.h>
#include <fcntl.h>
#include <stdlib.h>
#include <sched.h>
#include <string.h>

// Max size of the frequency buffer
// 频率缓冲区最大大小
#define FREQ_MAX 256
// Format the sysfs path of a core's max-frequency file into buffer
// 将某核心的最大频率 sysfs 路径格式化到 buffer 中
void bigcore_format_cpu_path(char* buffer, unsigned int cpu_core) {
    snprintf(buffer, PATH_MAX, "/sys/devices/system/cpu/cpu%i/cpufreq/cpuinfo_max_freq", cpu_core);
}

// Find the big core (highest max frequency) and pin the current thread to it
// 找到大核（最大频率最高）并将当前线程绑定到它
void bigcore_set_affinity() {
    char path_buffer[PATH_MAX];
    char freq_buffer[FREQ_MAX];
    char* discard;
    unsigned long core_freq;
    unsigned long max_freq = 0;
    unsigned int corecnt = 0;
    unsigned int big_core_id = 0;
    while(1) {
        bigcore_format_cpu_path(path_buffer, corecnt);
        int corefreqfd = open(path_buffer, O_RDONLY);
        if(corefreqfd != -1) {
            ssize_t read_count = read(corefreqfd, freq_buffer, FREQ_MAX);
            close(corefreqfd);
            freq_buffer[read_count] = 0;
            core_freq = strtoul(freq_buffer, &discard, 10);
            if(core_freq >= max_freq) {
                max_freq = core_freq;
                big_core_id = corecnt;
            }
        }else{
            break;
        }
        corecnt++;
    }
    printf("bigcore: big CPU number is %u, frequency %lu Hz\n", big_core_id, max_freq);
    cpu_set_t bigcore_affinity_set;
    CPU_ZERO(&bigcore_affinity_set);
    CPU_SET_S(big_core_id, CPU_SETSIZE, &bigcore_affinity_set);
    int result = sched_setaffinity(0, CPU_SETSIZE, &bigcore_affinity_set);
    if(result != 0) {
        printf("bigcore: setting affinity failed: %s\n", strerror(result));
    }else{
        printf("bigcore: forced current thread onto big core\n");
    }
}
