package com.cmc.launcher.utils.device

import android.os.Build

/**
 * 设备 CPU 架构工具。
 * 提供架构常量、地址空间上限、设备位数判断、
 * 架构识别（ABI 字符串转整型/字符串）等能力。
 *
 * Device CPU architecture utilities.
 * Provides architecture constants, address space limits, device bitness checks,
 * and architecture identification (ABI string to int/string conversions).
 */
object Architecture {
    /** 不支持的架构 / Unsupported architecture */
    const val UNSUPPORTED_ARCH = -1
    /** 64 位 ARM 架构 / 64-bit ARM architecture */
    const val ARCH_ARM64 = 0x1
    /** 32 位 ARM 架构 / 32-bit ARM architecture */
    const val ARCH_ARM = 0x2
    /** 32 位 x86 架构 / 32-bit x86 architecture */
    const val ARCH_X86 = 0x4
    /** 64 位 x86 架构 / 64-bit x86 architecture */
    const val ARCH_X86_64 = 0x8

    /** 32 位设备的地址空间上限 / Address space limit for 32-bit devices */
    const val ADDRESS_SPACE_LIMIT_32_BIT: Long = 0xbfffffffL
    /** 64 位设备的地址空间上限 / Address space limit for 64-bit devices */
    const val ADDRESS_SPACE_LIMIT_64_BIT: Long = 0x7fffffffffL

    /**
     * 获取当前设备的地址空间上限（按位数选择）。
     *
     * Get the address space limit for the current device (chosen by bitness).
     */
    fun getAddressSpaceLimit() = if (is64BitsDevice) ADDRESS_SPACE_LIMIT_64_BIT else ADDRESS_SPACE_LIMIT_32_BIT

    /**
     * 是否为 64 位设备（存在 64 位 ABI）。
     *
     * Whether the device is 64-bit (has a 64-bit ABI).
     */
    val is64BitsDevice: Boolean
        get() = Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()

    /**
     * 是否为 32 位设备。
     *
     * Whether the device is 32-bit.
     */
    val is32BitsDevice: Boolean
        get() = !is64BitsDevice

    /**
     * 获取设备架构整型标识。
     * 先判断是否为 x86 设备，再结合位数返回对应架构常量。
     *
     * Get the device architecture as an integer identifier.
     * First checks whether it is an x86 device, then combines with bitness to return the corresponding architecture constant.
     */
    fun getDeviceArchitecture(): Int {
        return if (isx86Device()) {
            if (is64BitsDevice) ARCH_X86_64 else ARCH_X86
        } else {
            if (is64BitsDevice) ARCH_ARM64 else ARCH_ARM
        }
    }

    /**
     * 判断设备是否为 x86 架构。
     * 根据位数选择对应的 ABI 列表与目标架构进行比对。
     *
     * Check whether the device is an x86 architecture.
     * Selects the corresponding ABI list and target architecture based on bitness for comparison.
     */
    fun isx86Device(): Boolean {
        val ABIs = if (is64BitsDevice) Build.SUPPORTED_64_BIT_ABIS else Build.SUPPORTED_32_BIT_ABIS
        val comparedArch = if (is64BitsDevice) ARCH_X86_64 else ARCH_X86
        return ABIs.any { archAsInt(it) == comparedArch }
    }

    /**
     * 将 ABI 字符串转换为架构整型标识。
     * 先做小写、去空格等归一化处理，再按关键字匹配；无法识别时返回 [UNSUPPORTED_ARCH]。
     *
     * Convert an ABI string to an architecture integer identifier.
     * Normalizes (lowercase, trim spaces) first, then matches by keywords;
     * returns [UNSUPPORTED_ARCH] when unrecognized.
     */
    fun archAsInt(arch: String?): Int {
        val normalizedArch = arch?.lowercase()?.trim()?.replace(" ", "") ?: return UNSUPPORTED_ARCH
        return when {
            normalizedArch.contains("arm64") || normalizedArch == "aarch64" -> ARCH_ARM64
            normalizedArch.contains("arm") || normalizedArch == "aarch32" -> ARCH_ARM
            normalizedArch.contains("x86_64") || normalizedArch.contains("amd64") -> ARCH_X86_64
            normalizedArch.contains("x86") || (normalizedArch.startsWith("i") && normalizedArch.endsWith("86")) -> ARCH_X86
            else -> UNSUPPORTED_ARCH
        }
    }

    /**
     * 将架构整型标识转换为通用架构名称字符串。
     *
     * Convert an architecture integer identifier to a generic architecture name string.
     */
    fun archAsString(arch: Int): String = when (arch) {
        ARCH_ARM64 -> "arm64"
        ARCH_ARM -> "arm"
        ARCH_X86_64 -> "x86_64"
        ARCH_X86 -> "x86"
        else -> "UNSUPPORTED_ARCH"
    }

    /**
     * 将架构整型标识转换为 Android ABI 名称字符串。
     *
     * Convert an architecture integer identifier to an Android ABI name string.
     */
    fun archAsStringAndroid(arch: Int): String = when (arch) {
        ARCH_ARM64 -> "arm64-v8a"
        ARCH_ARM -> "armeabi-v7a"
        ARCH_X86_64 -> "x86_64"
        ARCH_X86 -> "x86"
        else -> "UNSUPPORTED_ARCH"
    }
}
