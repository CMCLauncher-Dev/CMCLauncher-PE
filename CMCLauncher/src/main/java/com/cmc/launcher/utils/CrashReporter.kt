package com.cmc.launcher.utils

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import com.cmc.launcher.path.PathManager
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 崩溃报告收集器。
 * 负责记录崩溃堆栈、收集设备摘要信息，并将诊断数据打包为 zip 以便分享。
 * 打包时会过滤敏感信息（如 token、密码等），并限制单条日志大小与保留数量。
 *
 * Crash report collector.
 * Responsible for recording crash stacks, collecting device summary information,
 * and packaging diagnostic data into a zip for sharing.
 * When packaging, it filters sensitive information (tokens, passwords, etc.)
 * and limits the size of individual logs and the number of reports retained.
 */
object CrashReporter {

    /** 最多保留的崩溃报告数量 / Maximum number of crash reports to retain */
    private const val MAX_REPORTS = 5

    /** 单个 zip 条目的最大字节数（2MB） / Maximum bytes per zip entry (2MB) */
    private const val MAX_ENTRY_BYTES = 2 * 1024 * 1024

    /** 匹配敏感信息（token、密码、密钥等）的正则，用于打包时过滤 / Regex matching sensitive info (tokens, passwords, secrets) for filtering when packaging */
    private val sensitiveLine = Regex(
        "(?i)(access[_-]?token|refresh[_-]?token|authorization|password|secret|session)\\s*[=:]"
    )

    /** 崩溃报告文件名所用的时间格式 / Time format used for crash report file names */
    private val timeFormat = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT)

    /**
     * 获取（并创建）崩溃报告存储目录。
     *
     * Get (and create) the crash report storage directory.
     */
    fun directory(context: Context): File {
        val dir = File(PathManager.DIR_LAUNCHER_LOGS, "crash_reports")
        dir.mkdirs()
        return dir
    }

    /**
     * 记录一次崩溃，生成带时间戳的日志文件并裁剪历史报告。
     * 失败时返回 null。
     *
     * Record a crash, generating a timestamped log file and trimming old reports.
     * Returns null on failure.
     */
    fun record(context: Context, throwable: Throwable): File? {
        return runCatching {
            val dir = directory(context)
            val file = File(dir, "crash-${timeFormat.format(Date())}.log")
            val trace = StringWriter()
            throwable.printStackTrace(PrintWriter(trace))
            file.writeText(deviceSummary(context) + "\n\n" + trace.toString())
            trim(dir)
            file
        }.getOrNull()
    }

    /**
     * 创建诊断打包文件（zip），包含设备摘要、最近的崩溃报告、
     * 启动器崩溃日志以及最近的若干日志文件（均经过敏感信息过滤）。
     * 失败时返回 null。
     *
     * Create a diagnostics bundle (zip) containing the device summary, recent crash reports,
     * the launcher crash log, and several recent log files (all sanitized).
     * Returns null on failure.
     */
    fun createBundle(context: Context): File? {
        return runCatching {
            val output = File(PathManager.DIR_LAUNCHER_LOGS, "diagnostics-${timeFormat.format(Date())}.zip")
            ZipOutputStream(output.outputStream().buffered()).use { zip ->
                zip.putNextEntry(ZipEntry("device.txt"))
                zip.write(deviceSummary(context).toByteArray())
                zip.closeEntry()

                val reports = directory(context).listFiles()?.sortedByDescending { it.lastModified() }.orEmpty()
                reports.take(MAX_REPORTS).forEach { report ->
                    writeSanitized(zip, "crash_reports/${report.name}", report)
                }

                if (PathManager.FILE_CRASH_REPORT.isFile) {
                    writeSanitized(zip, "launcher_crash.log", PathManager.FILE_CRASH_REPORT)
                }

                PathManager.DIR_LAUNCHER_LOGS.listFiles()
                    ?.filter { it.isFile && it.extension == "log" && it != PathManager.FILE_CRASH_REPORT }
                    ?.sortedByDescending { it.lastModified() }
                    ?.take(3)
                    ?.forEach { log ->
                        writeSanitized(zip, "logs/${log.name}", log)
                    }
            }
            output
        }.getOrNull()
    }

    /**
     * 生成设备摘要信息字符串，包含时间、包名、版本、设备型号、
     * Android 版本、ABI、内存与存储等。
     *
     * Generate a device summary string containing time, package name, version,
     * device model, Android version, ABI, memory, and storage.
     */
    fun deviceSummary(context: Context): String {
        val packageInfo = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
        val versionCode = when {
            packageInfo == null -> "unknown"
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> packageInfo.longVersionCode.toString()
            else -> packageInfo.versionCode.toString()
        }
        val memory = ActivityManager.MemoryInfo()
        runCatching {
            (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
        }
        val storage = runCatching {
            StatFs(Environment.getDataDirectory().absolutePath)
        }.getOrNull()
        return buildString {
            appendLine("time=" + SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date()))
            appendLine("package=" + context.packageName)
            appendLine("version=" + (packageInfo?.versionName ?: "unknown") + " (" + versionCode + ")")
            appendLine("manufacturer=" + Build.MANUFACTURER)
            appendLine("model=" + Build.MODEL)
            appendLine("device=" + Build.DEVICE)
            appendLine("android=" + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")")
            appendLine("abis=" + Build.SUPPORTED_ABIS.joinToString(","))
            appendLine("availableMemoryMb=" + memory.availMem / 1024 / 1024)
            appendLine("totalMemoryMb=" + memory.totalMem / 1024 / 1024)
            appendLine("lowMemory=" + memory.lowMemory)
            if (storage != null) {
                appendLine("freeStorageMb=" + storage.availableBytes / 1024 / 1024)
                appendLine("totalStorageMb=" + storage.totalBytes / 1024 / 1024)
            }
        }
    }

    /**
     * 将文件内容写入 zip 条目，逐行过滤敏感信息，
     * 并在超过单条目大小上限时停止写入。
     *
     * Write a file's content into a zip entry, filtering sensitive lines one by one,
     * and stop writing once the per-entry size limit is exceeded.
     */
    private fun writeSanitized(zip: ZipOutputStream, entry: String, file: File) {
        zip.putNextEntry(ZipEntry(entry))
        var written = 0
        file.bufferedReader().useLines { lines ->
            for (line in lines) {
                if (sensitiveLine.containsMatchIn(line)) continue
                val bytes = (line + "\n").toByteArray()
                if (written + bytes.size > MAX_ENTRY_BYTES) break
                zip.write(bytes)
                written += bytes.size
            }
        }
        zip.closeEntry()
    }

    /**
     * 裁剪目录中的崩溃报告，仅保留最近 MAX_REPORTS 个，删除更旧的。
     *
     * Trim crash reports in the directory, keeping only the most recent MAX_REPORTS and deleting older ones.
     */
    private fun trim(dir: File) {
        dir.listFiles()
            ?.sortedByDescending { it.lastModified() }
            ?.drop(MAX_REPORTS)
            ?.forEach { it.delete() }
    }
}
