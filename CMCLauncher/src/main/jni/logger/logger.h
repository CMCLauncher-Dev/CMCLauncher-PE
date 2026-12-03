/**
 * @file logger.h
 * @brief Lightweight logging utility for the native (JNI) layer
 *        原生（JNI）层的轻量级日志工具
 *
 * Defines log level tags and convenience macros that forward to zl_log(),
 * which formats the message and forwards it to the Java-side logger.
 * 定义日志级别标签和便捷宏，它们将消息转发给 zl_log()，
 * 由 zl_log() 格式化消息并转发到 Java 侧的日志系统。
 */

#ifndef ZALITHLAUNCHER_LOGGER_H
#define ZALITHLAUNCHER_LOGGER_H

/* Log level tags / 日志级别标签 */
#define LOG_E "ERROR"
#define LOG_W "WARN"
#define LOG_I "INFO"
#define LOG_D "DEBUG"

/* Convenience macros for each log level / 各日志级别的便捷宏 */
#define LOG_TO_E(...) zl_log(LOG_E, __VA_ARGS__)
#define LOG_TO_W(...) zl_log(LOG_W, __VA_ARGS__)
#define LOG_TO_I(...) zl_log(LOG_I, __VA_ARGS__)
#define LOG_TO_D(...) zl_log(LOG_D, __VA_ARGS__)

/**
 * Log a formatted message at the given level.
 * 以指定级别记录一条格式化消息。
 *
 * @param level Log level tag (LOG_E / LOG_W / LOG_I / LOG_D).
 *              日志级别标签（LOG_E / LOG_W / LOG_I / LOG_D）。
 * @param fmt   printf-style format string.
 *              printf 风格的格式字符串。
 */
void zl_log(const char *level, const char *fmt, ...);

#endif // ZALITHLAUNCHER_LOGGER_H
