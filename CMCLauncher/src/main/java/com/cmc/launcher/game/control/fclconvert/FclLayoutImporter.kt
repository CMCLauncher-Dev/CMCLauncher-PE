package com.cmc.launcher.game.control.fclconvert

import com.google.gson.JsonParser
import com.google.gson.JsonObject

object FclLayoutImporter {

    private const val DEFAULT_ASPECT = 16.0 / 9.0

    fun isFclLayout(data: JsonObject): Boolean =
        data.has("viewGroups") && data.has("controllerVersion")

    fun isZlLayout(data: JsonObject): Boolean =
        data.has("layers") && data.has("editorVersion")

    fun convertText(text: String): String? = runCatching {
        val parsed = JsonParser.parseString(text)
        if (!parsed.isJsonObject) return null
        val data = parsed.asJsonObject
        if (!isFclLayout(data)) return null
        val context = CcContext().apply { deterministic = true }
        val converted = CcFclToZl.convertFclToZl(
            context,
            data,
            false,
            false,
            DEFAULT_ASPECT,
            true,
            false
        )
        CcJson.encodePretty(converted)
    }.getOrNull()
}