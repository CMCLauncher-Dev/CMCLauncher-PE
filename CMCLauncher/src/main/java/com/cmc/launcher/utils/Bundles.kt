package com.cmc.launcher.utils

import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import java.io.Serializable

/**
 * 安全地从 Bundle 中取出 Parcelable 对象。
 * 在 Android 13（TIRAMISU）及以上使用带类型参数的新 API，
 * 低版本回退到已废弃的无类型 API，以避免运行时崩溃。
 *
 * Safely retrieve a Parcelable object from a Bundle.
 * On Android 13 (TIRAMISU) and above the typed API is used;
 * on lower versions it falls back to the deprecated untyped API to avoid runtime crashes.
 */
@Suppress("DEPRECATION")
fun <T : Parcelable> Bundle.getParcelableSafely(key: String?, clazz: Class<T>): T? {
    return when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> getParcelable(key, clazz)
        else -> getParcelable(key)
    }
}

/**
 * 安全地从 Bundle 中取出 Serializable 对象。
 * 在 Android 13（TIRAMISU）及以上使用带类型参数的新 API，
 * 低版本回退到已废弃的无类型 API 并做安全类型转换。
 *
 * Safely retrieve a Serializable object from a Bundle.
 * On Android 13 (TIRAMISU) and above the typed API is used;
 * on lower versions it falls back to the deprecated untyped API with a safe cast.
 */
@Suppress("DEPRECATION")
fun <T: Serializable> Bundle.getSerializableSafely(key: String?, clazz: Class<T>): T? {
    return when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> getSerializable(key, clazz)
        else -> getSerializable(key) as? T
    }
}
