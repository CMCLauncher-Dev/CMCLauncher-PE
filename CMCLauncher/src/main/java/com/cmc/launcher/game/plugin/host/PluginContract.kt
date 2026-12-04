package com.cmc.launcher.game.plugin.host

import android.content.Context
import android.view.View
import com.google.gson.annotations.SerializedName

data class PluginManifest(
    @SerializedName("id") val id: String,
    @SerializedName("name") val name: String,
    @SerializedName("version") val version: String = "1.0.0",
    @SerializedName("versionCode") val versionCode: Int = 1,
    @SerializedName("author") val author: String = "",
    @SerializedName("description") val description: String = "",
    @SerializedName("entryClass") val entryClass: String,
    @SerializedName("minLauncherVersion") val minLauncherVersion: Int = 0,
    @SerializedName("icon") val icon: String? = null
) {
    fun isValid(): Boolean =
        id.isNotBlank() &&
            name.isNotBlank() &&
            entryClass.isNotBlank() &&
            id.matches(Regex("[a-z0-9][a-z0-9._-]{1,63}"))
}

interface CmcPlugin {
    fun createView(context: Context): View?
}