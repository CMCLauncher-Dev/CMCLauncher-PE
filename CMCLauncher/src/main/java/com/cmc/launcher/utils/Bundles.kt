package com.cmc.launcher.utils

import android.os.Bundle
import android.os.Parcelable
import androidx.core.os.BundleCompat
import java.io.Serializable

fun <T : Parcelable> Bundle.getParcelableSafely(key: String?, clazz: Class<T>): T? {
    return BundleCompat.getParcelable(this, key, clazz)
}

fun <T : Serializable> Bundle.getSerializableSafely(key: String?, clazz: Class<T>): T? {
    return BundleCompat.getSerializable(this, key, clazz)
}
