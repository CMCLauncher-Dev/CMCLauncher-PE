/**
 * @file stdio_is.h
 * @brief Standard I/O interception and process exit handling
 *        标准 I/O 拦截与进程退出处理
 *
 * Provides a _Noreturn exit function that handles both normal exit codes
 * and signal-based termination, used by the JRE launcher to cleanly
 * shut down the game process.
 * 提供一个 _Noreturn 退出函数，处理正常退出码和基于信号的终止，
 * 用于 JRE 启动器以干净的方式关闭游戏进程。
 */

#ifndef POJAVLAUNCHER_STDIO_IS_H
#define POJAVLAUNCHER_STDIO_IS_H

#include <stdbool.h>

/**
 * Perform a nominal (expected) process exit.
 * 执行一次正常的（预期的）进程退出。
 *
 * @param code      Exit code to return to the parent process.
 *                  返回给父进程的退出码。
 * @param is_signal True if the exit was triggered by a signal rather
 *                  than a normal return.
 *                  如果退出是由信号触发（而非正常返回），则为 true。
 */
_Noreturn void nominal_exit(int code, bool is_signal);

#endif //POJAVLAUNCHER_STDIO_IS_H
