/**
 * @file logger.c
 * @brief A minimal variadic logger that writes to stderr
 *        一个将日志写入 stderr 的极简可变参数日志器
 */
#include <stdarg.h>
#include <stdio.h>

// Format and print a log line to stderr as "[LEVEL] message"
// 将日志行格式化为 "[LEVEL] message" 并打印到 stderr
void zl_log(const char *level, const char *fmt, ...) {
    va_list args;
    char buffer[1024];
    va_start(args, fmt);
    vsnprintf(buffer, sizeof(buffer), fmt, args);
    va_end(args);

    fprintf(stderr, "[%s] %s\n", level, buffer);
}
