package com.cmc.launcher.game.account

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.util.Locale
import java.util.TimeZone

/**
 * 区域检测工具（单例）。
 *
 * 通过加权评分机制判断设备是否位于中国大陆，
 * 用于决定是否需要强制使用微软账号登录
 * （中国大陆地区无法使用离线/第三方账号）。
 *
 * 评分维度包括：时区、语言、中文字体、
 * 厂商字体、国内浏览器、设备品牌、国家代码。
 *
 * Region detection utility (singleton).
 *
 * Uses a weighted scoring mechanism to determine whether the device is
 * located in mainland China, which decides whether Microsoft account
 * login is required (offline/third-party accounts are unavailable in
 * mainland China).
 *
 * Scoring dimensions include: timezone, language, CJK fonts,
 * vendor fonts, domestic browsers, device brand, and country code.
 */
object RegionGate {

    // 时区权重
    // Timezone weight
    private const val W_TIMEZONE = 30
    // 语言权重
    // Language weight
    private const val W_LANGUAGE = 22
    // 中文字体权重
    // CJK font weight
    private const val W_CJK_FONT = 14
    // 厂商字体权重
    // Vendor font weight
    private const val W_VENDOR_FONT = 12
    // 国内浏览器权重
    // Domestic browser weight
    private const val W_BROWSER = 10
    // 设备品牌权重
    // Device brand weight
    private const val W_BRAND = 6
    // 国家代码权重
    // Country code weight
    private const val W_INTL = 6

    // 判定为中国大陆的最低分数阈值
    // Minimum score threshold to be considered mainland China
    private const val THRESHOLD = 50

    /**
     * 区域判定结果。
     *
     * Region evaluation result.
     *
     * @property score 加权总分
     * @property mainland 是否判定为中国大陆
     */
    data class Verdict(
        val score: Int,
        val mainland: Boolean
    )

    // 中国大陆时区列表
    // Mainland China timezone list
    private val mainlandTimeZones = setOf(
        "Asia/Shanghai",
        "Asia/Chongqing",
        "Asia/Harbin",
        "Asia/Urumqi",
        "Asia/Kashgar",
        "PRC",
        "Asia/Beijing"
    )

    // 国内厂商字体特征关键词（如思源黑体、MI Sans 等）
    // Vendor font feature keywords (e.g. Source Han Sans, MI Sans, etc.)
    private val vendorFontTokens = listOf(
        "sourcehansans", "sourcehanserif", "misans", "miaowu", "opposans",
        "vivofonts", "honorsans", "harmonysans", "alipuhui", "droidsansfallback",
        "hihonor", "colorossans", "flyme", "hwxw", "hmos"
    )

    // 中文字体特征关键词
    // Chinese font feature keywords
    private val chineseFontTokens = listOf(
        "cjk", "droidsansfallback", "notosanssc", "notosanstc", "chinese", "han"
    )

    // 国内浏览器包名列表
    // Domestic browser package name list
    private val domesticBrowsers = listOf(
        "com.tencent.mtt",
        "com.UCMobile",
        "com.ucmobile",
        "com.quark.browser",
        "com.heytap.browser",
        "com.vivo.browser",
        "com.huawei.browser",
        "com.miui.browser",
        "com.baidu.browser",
        "com.qihoo.browser",
        "com.oupeng.browser",
        "com.tencent.qb"
    )

    // 国内设备品牌列表
    // Domestic device brand list
    private val domesticBrands = setOf(
        "huawei", "honor", "xiaomi", "redmi", "poco", "oppo", "vivo", "oneplus",
        "realme", "meizu", "lenovo", "zuk", "zte", "nubia", "iqoo", "coolpad",
        "gionee", "smartisan", "blackshark", "tecno", "infinix", "transsion",
        "hisense", "tcl", "doogee", "ulefone", "umidigi", "blackview", "oukitel"
    )

    /**
     * 评估设备区域，返回加权评分与是否中国大陆的判定结果。
     *
     * 依次检测时区、语言、中文字体、厂商字体、
     * 国内浏览器、设备品牌、国家代码，累加各项权重得分。
     * 仅当命中中国大陆时区且总分达到阈值时才判定为中国大陆。
     *
     * Evaluates the device region, returning a weighted score and a
     * mainland China verdict.
     *
     * Checks timezone, language, CJK fonts, vendor fonts, domestic
     * browsers, device brand and country code in turn, accumulating the
     * weight of each hit. The device is only considered mainland China
     * when the timezone matches AND the total score reaches the threshold.
     */
    fun evaluate(context: Context): Verdict {

        // 时区是否命中中国大陆时区
        // Whether the timezone matches a mainland China timezone
        val tzHit = TimeZone.getDefault().id in mainlandTimeZones

        val locale = Locale.getDefault()
        val lang = locale.language.lowercase()
        val country = locale.country.uppercase()
        val tag = locale.toString()
        // 语言是否命中中文（简体）
        // Whether the language matches Chinese (Simplified)
        val langHit = lang == "zh" && (country == "CN" ||
            tag.startsWith("zh_Hans") || tag.startsWith("zh-hans"))

        // 是否安装了中文字体
        // Whether Chinese fonts are installed
        val cjkHit = hasChineseFonts()

        // 是否安装了国内厂商字体
        // Whether domestic vendor fonts are installed
        val vendorHit = hasVendorFonts()

        // 是否安装了国内浏览器
        // Whether a domestic browser is installed
        val browserHit = hasDomesticBrowser(context)

        val brand = Build.MANUFACTURER.lowercase()
        val brand2 = Build.BRAND.lowercase()
        // 设备品牌是否为国内品牌
        // Whether the device brand is a domestic brand
        val brandHit = brand in domesticBrands || brand2 in domesticBrands

        // 国家代码是否为 CN
        // Whether the country code is CN
        val intlHit = country == "CN"

        // 累加各项权重得分
        // Accumulate the weight of each hit
        val total = (if (tzHit) W_TIMEZONE else 0) +
            (if (langHit) W_LANGUAGE else 0) +
            (if (cjkHit) W_CJK_FONT else 0) +
            (if (vendorHit) W_VENDOR_FONT else 0) +
            (if (browserHit) W_BROWSER else 0) +
            (if (brandHit) W_BRAND else 0) +
            (if (intlHit) W_INTL else 0)
        return Verdict(total, tzHit && total >= THRESHOLD)
    }

    // 是否已添加微软账号
    // Whether a Microsoft account has been added
    fun hasMicrosoftAccount(): Boolean =
        AccountsManager.accountsFlow.value.any { it.accountType == AccountType.MICROSOFT.tag }

    /**
     * 判断是否需要优先使用微软账号。
     *
     * 中国大陆地区直接返回 false（无需强制），
     * 其他地区在未添加微软账号时返回 true。
     *
     * Determines whether Microsoft account should be required first.
     *
     * Returns false directly for mainland China (no enforcement);
     * for other regions returns true when no Microsoft account is added.
     */
    fun requiresMicrosoftFirst(context: Context): Boolean {
        val inMainland = evaluate(context).mainland
        if (inMainland) return false
        return !hasMicrosoftAccount()
    }

    // 判断是否可以使用离线账号
    // Determines whether offline accounts can be used
    fun canUseOffline(context: Context): Boolean = !requiresMicrosoftFirst(context)

    // 获取系统字体目录下的字体文件名列表
    // Gets the list of font file names in the system font directory
    private fun fontNames(): Array<String> = try {
        File("/system/fonts").list() ?: emptyArray()
    } catch (_: Throwable) {
        emptyArray()
    }

    // 检测是否安装了中文字体
    // Detects whether Chinese fonts are installed
    private fun hasChineseFonts(): Boolean {
        val names = fontNames()
        if (names.isEmpty()) return false
        return names.any { name ->
            val n = name.lowercase()
            chineseFontTokens.any { n.contains(it) }
        }
    }

    // 检测是否安装了国内厂商字体
    // Detects whether domestic vendor fonts are installed
    private fun hasVendorFonts(): Boolean {
        val names = fontNames()
        if (names.isEmpty()) return false
        return names.any { name ->
            val n = name.lowercase()
            vendorFontTokens.any { n.contains(it) }
        }
    }

    // 检测是否安装了国内浏览器
    // Detects whether a domestic browser is installed
    private fun hasDomesticBrowser(context: Context): Boolean {
        val pm = context.packageManager
        return domesticBrowsers.any { pkg ->
            try {
                pm.getPackageInfo(pkg, 0)
                true
            } catch (_: PackageManager.NameNotFoundException) {
                false
            } catch (_: Throwable) {
                false
            }
        }
    }
}
