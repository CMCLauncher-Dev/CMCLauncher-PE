package com.cmc.launcher.utils

/**
 * 将 Boolean 转换为 Int（true -> 1，false -> 0），
 * 用于 Parcel 序列化等需要整型表示布尔值的场景。
 *
 * Convert a Boolean to an Int (true -> 1, false -> 0),
 * used in scenarios such as Parcel serialization where a boolean must be represented as an integer.
 */
fun Boolean.getInt(): Int = if (this) 1 else 0

/**
 * 将 Int 转换为 Boolean（非 0 视为 true）。
 *
 * Convert an Int to a Boolean (non-zero is treated as true).
 */
fun Int.toBoolean(): Boolean = this != 0
