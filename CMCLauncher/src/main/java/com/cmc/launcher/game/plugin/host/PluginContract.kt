package com.cmc.launcher.game.plugin.host

import android.content.Context
import android.view.View
import com.google.gson.annotations.SerializedName

/**
 * Plugin manifest, parsed from the plugin package's `manifest.json`.
 *
 * 插件清单，从插件包内的 `manifest.json` 解析而来。
 */
data class PluginManifest(
    /** Unique plugin identifier, used as the install directory name. 插件唯一标识，用作安装目录名。 */
    @SerializedName("id") val id: String,
    /** Display name. 显示名称。 */
    @SerializedName("name") val name: String,
    /** Human-readable version string. 人类可读的版本号。 */
    @SerializedName("version") val version: String = "1.0.0",
    /** Numeric version code for upgrade comparison. 用于升级比较的数字版本号。 */
    @SerializedName("versionCode") val versionCode: Int = 1,
    /** Author. 作者。 */
    @SerializedName("author") val author: String = "",
    /** Description. 描述。 */
    @SerializedName("description") val description: String = "",
    /** Fully-qualified entry class implementing [CmcPlugin]. 实现 [CmcPlugin] 的入口类全限定名。 */
    @SerializedName("entryClass") val entryClass: String,
    /** Minimum launcher version code required. 所需的最低启动器版本号。 */
    @SerializedName("minLauncherVersion") val minLauncherVersion: Int = 0,
    /** Optional icon path relative to the plugin directory. 相对插件目录的可选图标路径。 */
    @SerializedName("icon") val icon: String? = null
) {
    /**
     * Validates required fields and the id format.
     *
     * 校验必填字段与 id 格式。
     */
    fun isValid(): Boolean =
        id.isNotBlank() &&
            name.isNotBlank() &&
            entryClass.isNotBlank() &&
            id.matches(Regex("[a-z0-9][a-z0-9._-]{1,63}"))
}

/**
 * Contract that every CMC plugin entry class must implement.
 *
 * 每个 CMC 插件入口类都必须实现的契约。
 */
interface CmcPlugin {
    /**
     * Creates the plugin's UI view, or null if the plugin has no UI.
     *
     * 创建插件的 UI 视图；若插件没有 UI 则返回 null。
     */
    fun createView(context: Context): View?
}
