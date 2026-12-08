package com.cmc.launcher.utils

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.os.Build
import android.os.Process
import android.util.Log
import android.view.KeyEvent
import android.widget.Toast
import com.google.gson.GsonBuilder
import com.cmc.launcher.BuildConfig
import com.cmc.launcher.BuildKeys
import com.cmc.launcher.R
import com.cmc.launcher.utils.device.Architecture
import com.cmc.launcher.utils.logging.Logger
import com.xhinliang.lunarcalendar.LunarCalendar
import java.io.File
import java.io.PrintStream
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.floor

private const val TAG = "LocalUtils"

/** 全局共用的 Gson 实例（开启美化输出） / Shared Gson instance (pretty printing enabled) */
val GSON = GsonBuilder().setPrettyPrinting().create()

/** 默认日期格式 / Default date pattern */
const val DEFAULT_DATE_PATTERN = "yyyy-MM-dd HH:mm:ss"

/**
 * 按指定格式将 [Date] 格式化为字符串。
 * 若格式串非法则回退到默认格式并记录警告。
 *
 * Format a [Date] into a string using the given pattern.
 * Falls back to the default pattern and logs a warning if the pattern is invalid.
 */
fun formatDate(
    date: Date,
    pattern: String = DEFAULT_DATE_PATTERN,
    locale: Locale = Locale.getDefault(),
    timeZone: TimeZone = TimeZone.getDefault()
): String {
    val formatter = try {
        SimpleDateFormat(pattern, locale)
    } catch (e: IllegalArgumentException) {
        Logger.warning(TAG, "Encountered an illegal format string while initializing time string formatting: $pattern", e)
        SimpleDateFormat(DEFAULT_DATE_PATTERN, locale)
    }
    formatter.timeZone = timeZone
    return formatter.format(date)
}

/**
 * 按指定格式将时间戳（毫秒）格式化为字符串。
 *
 * Format a timestamp (in milliseconds) into a string using the given pattern.
 */
fun formatDate(
    timestamp: Long,
    pattern: String = DEFAULT_DATE_PATTERN,
    locale: Locale = Locale.getDefault(),
    timeZone: TimeZone = TimeZone.getDefault()
): String {
    return formatDate(
        date = Date(timestamp),
        pattern = pattern,
        locale = locale,
        timeZone = timeZone
    )
}

/**
 * 将日期时间字符串按 [input] 解析后，用 [pattern] 重新格式化输出。
 * 若格式串非法则回退到默认格式并记录警告。
 *
 * Parse a date-time string from [input] and reformat it using [pattern].
 * Falls back to the default pattern and logs a warning if the pattern is invalid.
 */
fun formatDate(
    input: String,
    pattern: String = DEFAULT_DATE_PATTERN,
    locale: Locale = Locale.getDefault(),
    zoneId: ZoneId = ZoneId.systemDefault()
): String {
    val formatter = try {
        DateTimeFormatter.ofPattern(pattern)
    } catch (e: IllegalArgumentException) {
        Logger.warning(TAG, "Encountered an illegal format string while initializing time string formatting: $pattern", e)
        DateTimeFormatter.ofPattern(DEFAULT_DATE_PATTERN)
    }
    return formatter
        .withLocale(locale)
        .withZone(zoneId)
        .format(
        OffsetDateTime.parse(input).toZonedDateTime()
    )
}

/**
 * 将日期字符串解析为相对当前时间的"多久之前"描述。
 * 优先按 [inputFormat] 解析，失败则尝试 ISO 瞬时格式，均失败返回空串。
 *
 * Parse a date string into a "time ago" description relative to now.
 * Tries [inputFormat] first, then ISO instant format; returns an empty string if both fail.
 */
fun getTimeAgo(
    context: Context,
    dateString: String,
    inputFormat: String = "yyyy-MM-dd'T'HH:mm:ss[.SSS]'Z'"
): String {
    val formatter = DateTimeFormatter.ofPattern(inputFormat, Locale.getDefault())
        .withZone(ZoneOffset.UTC)

    val pastInstant = try {
        Instant.from(formatter.parse(dateString))
    } catch (_: DateTimeParseException) {
        try {
            Instant.parse(dateString)
        } catch (_: DateTimeParseException) {
            return ""
        }
    }

    return getTimeAgo(context, pastInstant)
}

/**
 * 将过去的瞬时时间转换为"多久之前"的本地化描述
 * （年/月/日/时/分，最近则显示"刚刚"）。
 *
 * Convert a past instant into a localized "time ago" description
 * (years/months/days/hours/minutes, or "just now" if recent).
 */
fun getTimeAgo(
    context: Context,
    pastInstant: Instant
): String {
    val now = Instant.now()
    if (pastInstant.isAfter(now)) return context.getString(R.string.just_now)

    val pastZoned = pastInstant.atZone(ZoneId.systemDefault())
    val nowZoned = now.atZone(ZoneId.systemDefault())

    val years = ChronoUnit.YEARS.between(pastZoned, nowZoned)
    if (years > 0) return context.getString(R.string.years_ago, years)

    val months = ChronoUnit.MONTHS.between(pastZoned, nowZoned)
    if (months > 0) return context.getString(R.string.months_ago, months)

    val duration = Duration.between(pastInstant, now)
    val days = duration.toDays()
    if (days > 0) return context.getString(R.string.days_ago, days)

    val hours = duration.toHours()
    if (hours > 0) return context.getString(R.string.hours_ago, hours)

    val minutes = duration.toMinutes()
    if (minutes > 0) return context.getString(R.string.minutes_ago, minutes)

    return context.getString(R.string.just_now)
}

/**
 * 判断该公历日期是否为指定月与日。
 *
 * Check whether this Gregorian date matches the given month and day.
 */
fun LocalDate.checkDate(month: Int, day: Int): Boolean {
    return monthValue == month && dayOfMonth == day
}

/**
 * 判断该公历日期是否落在指定月份、且日在给定范围内。
 *
 * Check whether this Gregorian date is in the given month and its day falls within the given range.
 */
fun LocalDate.checkDateRange(month: Int, dayRange: IntRange): Boolean {
    return monthValue == month && dayOfMonth in dayRange
}

/**
 * 判断该农历日期是否为指定农历月与日。
 *
 * Check whether this lunar date matches the given lunar month and day.
 */
fun LunarCalendar.checkDate(month: Int, day: Int): Boolean {
    return lunar.month == month && lunar.day == day
}

/**
 * 判断该农历日期是否落在指定农历月、且日在给定范围内。
 *
 * Check whether this lunar date is in the given lunar month and its day falls within the given range.
 */
fun LunarCalendar.checkDateRange(month: Int, dayRange: IntRange): Boolean {
    return lunar.month == month && lunar.day in dayRange
}

/**
 * 将 Locale 转换为 "语言_国家" 形式的语言标签（国家转小写）。
 *
 * Convert a Locale into a "language_country" language tag (country lowercased).
 */
fun Locale.toLangTag(): String {
    return language + "_" + country.lowercase()
}

/**
 * 比较当前 Locale 与目标语言标签是否匹配。
 * 若目标标签含 "_" 则比较完整标签，否则仅比较语言。
 *
 * Compare the current Locale against a target language tag.
 * If the target tag contains "_" the full tag is compared; otherwise only the language is compared.
 */
fun Locale.compareLangTag(
    targetTag: String
): Boolean {
    return if (targetTag.contains("_")) {
        toLangTag() == targetTag
    } else {
        language == targetTag
    }
}

/**
 * 将文本复制到系统剪贴板，可选地弹出"已复制"提示。
 *
 * Copy text to the system clipboard, optionally showing a "copied" toast.
 */
fun copyText(label: String?, text: String?, context: Context, showToast: Boolean = true) {
    val clipboardManager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboardManager.setPrimaryClip(ClipData.newPlainText(label, text))
    if (showToast) {
        Toast.makeText(context, context.getString(R.string.generic_copied), Toast.LENGTH_SHORT).show()
    }
}

/**
 * 按缩放比例计算显示友好的分辨率边长（向下取偶数）。
 *
 * Compute a display-friendly resolution side length by scaling (rounded down to an even number).
 */
fun getDisplayFriendlyRes(displaySideRes: Int, scaling: Float): Int {
    var display = (displaySideRes * scaling).toInt()
    if (display % 2 != 0) display--
    return display
}

/**
 * 检测当前设备是否使用 Adreno GPU。
 * 通过创建临时 EGL 上下文查询 GL 供应商与渲染器字符串判断，
 * 查询完成后释放所有 EGL 资源。
 *
 * Detect whether the current device uses an Adreno GPU.
 * Creates a temporary EGL context to query the GL vendor and renderer strings,
 * then releases all EGL resources after the query.
 */
fun isAdrenoGPU(): Boolean {
    val eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    if (eglDisplay == EGL14.EGL_NO_DISPLAY) {
        Logger.error(TAG, "Failed to get EGL display")
        return false
    }

    if (!EGL14.eglInitialize(eglDisplay, null, 0, null, 0)) {
        Logger.error(TAG, "Failed to initialize EGL")
        return false
    }

    val eglAttributes = intArrayOf(
        EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
        EGL14.EGL_NONE
    )

    val configs = arrayOfNulls<EGLConfig>(1)
    val numConfigs = IntArray(1)
    if (!EGL14.eglChooseConfig(
            eglDisplay,
            eglAttributes,
            0,
            configs,
            0,
            1,
            numConfigs,
            0
        ) || numConfigs[0] == 0
    ) {
        EGL14.eglTerminate(eglDisplay)
        Logger.error(TAG, "Failed to choose an EGL config")
        return false
    }

    val contextAttributes = intArrayOf(
        EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
        EGL14.EGL_NONE
    )

    val context = EGL14.eglCreateContext(
        eglDisplay,
        configs[0]!!,
        EGL14.EGL_NO_CONTEXT,
        contextAttributes,
        0
    )
    if (context == EGL14.EGL_NO_CONTEXT) {
        EGL14.eglTerminate(eglDisplay)
        Logger.error(TAG, "Failed to create EGL context")
        return false
    }

    if (!EGL14.eglMakeCurrent(
            eglDisplay,
            EGL14.EGL_NO_SURFACE,
            EGL14.EGL_NO_SURFACE,
            context
        )
    ) {
        EGL14.eglDestroyContext(eglDisplay, context)
        EGL14.eglTerminate(eglDisplay)
        Logger.error(TAG, "Failed to make EGL context current")
        return false
    }

    val vendor = GLES20.glGetString(GLES20.GL_VENDOR)
    val renderer = GLES20.glGetString(GLES20.GL_RENDERER)
    val isAdreno = vendor != null && renderer != null &&
            vendor.equals("Qualcomm", ignoreCase = true) &&
            renderer.contains("adreno", ignoreCase = true)

    EGL14.eglMakeCurrent(
        eglDisplay,
        EGL14.EGL_NO_SURFACE,
        EGL14.EGL_NO_SURFACE,
        EGL14.EGL_NO_CONTEXT
    )
    EGL14.eglDestroyContext(eglDisplay, context)
    EGL14.eglTerminate(eglDisplay)

    Logger.debug(TAG, "Running on Adreno GPU: $isAdreno")
    return isAdreno
}

/**
 * 强制终止当前进程。
 *
 * Force-kill the current process.
 */
fun killProgress() {
    runCatching {
        Process.killProcess(Process.myPid())
    }.onFailure {
        Logger.error(TAG, "Could not enable System.exit() method!", it)
    }
}

/**
 * 按设备语言环境格式化数字：
 * 中文环境使用"万/亿"单位，其他环境使用 K/M/B 单位。
 *
 * Format a number according to the device locale:
 * Chinese locales use "万/亿" units, others use K/M/B units.
 */
fun formatNumberByLocale(context: Context, number: Long): String {
    val locale = context.resources.configuration.locales.get(0)

    return when {
        isSimplifiedChinese(locale) || isTraditionalChinese(locale) -> formatChineseNumber(number)
        else -> formatNonChineseNumber(number)
    }
}

/**
 * 判断是否为简体中文环境。
 *
 * Check whether the locale is Simplified Chinese.
 */
private fun isSimplifiedChinese(locale: Locale): Boolean {
    return locale.language == "zh" && (locale.country == "CN" || locale.script == "Hans")
}

/**
 * 判断是否为繁体中文环境。
 *
 * Check whether the locale is Traditional Chinese.
 */
private fun isTraditionalChinese(locale: Locale): Boolean {
    return locale.language == "zh" && (
            locale.country == "TW" || locale.country == "HK" || locale.script == "Hant"
            )
}

/**
 * 以中文单位（万/亿）格式化数字。
 *
 * Format a number using Chinese units (万/亿).
 */
private fun formatChineseNumber(number: Long): String {
    return when {
        number < 10_000 -> number.toString()
        number < 100_000_000 -> {
            val value = number / 10_000.0
            formatWithUnit(value, "万")
        }
        else -> {
            val value = number / 100_000_000.0
            formatWithUnit(value, "亿")
        }
    }
}

/**
 * 以英文单位（K/M/B）格式化数字。
 *
 * Format a number using English units (K/M/B).
 */
private fun formatNonChineseNumber(number: Long): String {
    return when {
        number < 1_000 -> number.toString()
        number < 1_000_000 -> {
            val value = number / 1_000.0
            formatWithUnit(value, "K")
        }
        number < 1_000_000_000 -> {
            val value = number / 1_000_000.0
            formatWithUnit(value, "M")
        }
        else -> {
            val value = number / 1_000_000_000.0
            formatWithUnit(value, "B")
        }
    }
}

/**
 * 将数值与单位拼接为显示字符串：
 * 小于 10 保留一位小数，否则取整。
 *
 * Concatenate a value with its unit into a display string:
 * keep one decimal if less than 10, otherwise round to an integer.
 */
private fun formatWithUnit(value: Double, unit: String): String {
    val displayValue = if (value < 10) {
        String.format(Locale.US, "%.1f", value)
    } else {
        floor(value).toInt().toString()
    }
    return "$displayValue$unit"
}

/**
 * 判断设备是否位于中国大陆（基于时区）。
 *
 * Check whether the device is in mainland China (based on time zone).
 */
fun isChinaMainland(): Boolean {
    val timeZone = TimeZone.getDefault()

    if (
        timeZone.id in listOf(
            "Asia/Shanghai",
            "Asia/Chongqing",
            "Asia/Urumqi"
        )
    ) return true

    val offsetMillis = timeZone.getOffset(System.currentTimeMillis())
    val isUtcPlus8 = offsetMillis == 8 * 60 * 60 * 1000

    if (!isUtcPlus8) return false

    return false
}

/**
 * 判断当前环境是否为中文（默认 Locale 或系统资源 Locale）。
 *
 * Check whether the current environment is Chinese (default Locale or system resource Locale).
 */
fun isChinese(context: Context? = null): Boolean {

    val defaultLocale = Locale.getDefault()
    if (isChineseLocale(defaultLocale)) {
        return true
    }

    val resources = context?.resources
    return resources != null && isChineseLocale(resources.configuration.locales[0])
}

/**
 * 判断给定 Locale 是否为中文（含中国大陆、港澳台、新加坡、马来西亚）。
 *
 * Check whether the given Locale is Chinese (including mainland China, HK/MO/TW, Singapore, Malaysia).
 */
fun isChineseLocale(locale: Locale): Boolean {
    val language = locale.language.lowercase(Locale.ROOT)
    if (language != "zh") return false

    val country = locale.country.uppercase(Locale.ROOT)
    return country in setOf(
        "CN",
        "TW",
        "HK",
        "MO",
        "SG",
        "MY"
    )
}

/**
 * 判断是否处于大中华区（中国时区且语言为中文）。
 *
 * Check whether in Greater China (China time zone and Chinese language).
 */
fun isInGreaterChina(): Boolean {
    return isChinaTimeZone() && Locale.getDefault().language == "zh"
}

/**
 * 判断默认时区是否为中国相关时区。
 *
 * Check whether the default time zone is a China-related time zone.
 */
private fun isChinaTimeZone(): Boolean {
    return when (TimeZone.getDefault().id) {
        "Asia/Shanghai",
        "Asia/Chongqing",
        "Asia/Hong_Kong",
        "Asia/Macao",
        "Asia/Taipei",
        "Asia/Urumqi" -> true
        else -> false
    }
}

/**
 * 通过给定的打印函数输出启动器基本信息
 * （设备、架构、Android 版本、启动器版本）。
 *
 * Print basic launcher information (device, architecture, Android version, launcher version)
 * via the given print function.
 */
fun printLauncherInfo(
    println: (String) -> Unit
) {
    println("▷ Device: ${Build.PRODUCT} ${Build.MODEL}")
    println("▷ Arch: ${Architecture.archAsString(Architecture.getDeviceArchitecture())}")
    println("▷ Android Version: ${Build.VERSION.RELEASE}")
    println("▷ Launcher Version: ${BuildConfig.VERSION_NAME}, build: ${BuildKeys.BUILD_ARCH}")
}

/**
 * 将崩溃信息写入文件，包含启动器标识、时间、设备信息与堆栈。
 * 写入失败时调用 [onFailure]。
 *
 * Write crash information to a file, including the launcher identifier, time, device info, and stack trace.
 * Invokes [onFailure] if writing fails.
 */
fun writeCrashFile(
    file: File,
    throwable: Throwable,
    onFailure: (Throwable) -> Unit
) {
    runCatching {
        PrintStream(file).use { stream ->
            stream.println("================ ${BuildKeys.LAUNCHER_IDENTIFIER} Crash Report ================")
            stream.println("▷ Time: ${DateFormat.getDateTimeInstance().format(Date())}")
            printLauncherInfo { stream.println(it) }
            stream.println("===================== Crash Stack Trace =====================")
            stream.println(Log.getStackTraceString(throwable))
        }
    }.onFailure(onFailure)
}

/**
 * 将按键码格式化为可读的按键名称字符串。
 * 对特殊按键（数字小键盘、修饰键、媒体键等）做专门映射，
 * 其余按键按下划线拆分为单词并首字母大写。
 *
 * Format a key code into a readable key name string.
 * Special keys (numpad, modifiers, media keys, etc.) are mapped explicitly;
 * other keys are split by underscores into words with capitalized first letters.
 */
fun formatKeyCode(code: Int): String {
    val rawString = KeyEvent.keyCodeToString(code)

    /**
     * 将下划线分隔的原始字符串转换为可读文本（首字母大写，保留特定缩写）。
     *
     * Convert an underscore-separated raw string into readable text
     * (capitalized first letters, preserving specific abbreviations).
     */
    fun formatAsReadableText(input: String): String {
        return input.split("_")
            .joinToString(" ") { word ->
                when (word) {

                    "UI", "TV", "API", "NFC", "GPS" -> word
                    else -> word.lowercase()
                        .replaceFirstChar {
                            if (it.isLowerCase()) it.titlecase() else it.toString()
                        }
                }
            }
    }

    return when {
        rawString.startsWith("KEYCODE_") -> {
            val s1 = rawString.removePrefix("KEYCODE_")
            when (s1) {
                "DEL" -> "Backspace"
                "FORWARD_DEL" -> "Delete"
                "GRAVE" -> "`"
                "MINUS" -> "-"
                "EQUALS" -> "="
                "LEFT_BRACKET" -> "["
                "RIGHT_BRACKET" -> "]"
                "BACKSLASH" -> "\\"
                "SEMICOLON" -> ";"
                "APOSTROPHE" -> "'"
                "COMMA" -> ","
                "PERIOD" -> "."
                "SLASH" -> "/"
                "NUMPAD_0" -> "Numpad 0"
                "NUMPAD_1" -> "Numpad 1"
                "NUMPAD_2" -> "Numpad 2"
                "NUMPAD_3" -> "Numpad 3"
                "NUMPAD_4" -> "Numpad 4"
                "NUMPAD_5" -> "Numpad 5"
                "NUMPAD_6" -> "Numpad 6"
                "NUMPAD_7" -> "Numpad 7"
                "NUMPAD_8" -> "Numpad 8"
                "NUMPAD_9" -> "Numpad 9"
                "NUMPAD_DIVIDE" -> "Numpad /"
                "NUMPAD_MULTIPLY" -> "Numpad *"
                "NUMPAD_SUBTRACT" -> "Numpad -"
                "NUMPAD_ADD" -> "Numpad +"
                "NUMPAD_DOT" -> "Numpad ."
                "NUMPAD_COMMA" -> "Numpad ,"
                "NUMPAD_ENTER" -> "Numpad Enter"
                "NUMPAD_EQUALS" -> "Numpad ="
                "NUMPAD_LEFT_PAREN" -> "Numpad ("
                "NUMPAD_RIGHT_PAREN" -> "Numpad )"
                "CTRL_LEFT" -> "Left Ctrl"
                "CTRL_RIGHT" -> "Right Ctrl"
                "SHIFT_LEFT" -> "Left Shift"
                "SHIFT_RIGHT" -> "Right Shift"
                "ALT_LEFT" -> "Left Alt"
                "ALT_RIGHT" -> "Right Alt"
                "META_LEFT" -> "Left Meta"
                "META_RIGHT" -> "Right Meta"
                "CAPS_LOCK" -> "Caps Lock"
                "SCROLL_LOCK" -> "Scroll Lock"
                "NUM_LOCK" -> "Num Lock"
                "PAGE_UP" -> "Page Up"
                "PAGE_DOWN" -> "Page Down"
                "MEDIA_PLAY_PAUSE" -> "Play/Pause"
                "MEDIA_STOP" -> "Stop"
                else -> null
            } ?: formatAsReadableText(s1)
        }

        rawString.startsWith("0x") -> "Key ${rawString.uppercase()}"

        else -> {
            val prefix = when {
                rawString.startsWith("FLAG_") -> "FLAG_"
                rawString.startsWith("ACTION_") -> "ACTION_"
                rawString.startsWith("META_") -> "META_"
                else -> null
            }

            prefix?.let {
                formatAsReadableText(rawString.removePrefix(it))
            } ?: formatAsReadableText(rawString)
        }
    }
}
