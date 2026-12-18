package com.cmc.launcher.game.control.fclconvert

import com.google.gson.JsonParser
import com.google.gson.JsonObject

object FclLayoutImporter {

    private const val DEFAULT_ASPECT = 16.0 / 9.0

    fun isFclLayout(data: JsonObject): Boolean =
        data.has("viewGroups") && data.has("controllerVersion")

    fun isZlLayout(data: JsonObject): Boolean =
        data.has("layers") && data.has("editorVersion")

    fun convertText(text: String, aspect: Double = DEFAULT_ASPECT): String? = runCatching {
        val parsed = JsonParser.parseString(text)
        if (!parsed.isJsonObject) return null
        val data = parsed.asJsonObject
        if (!isFclLayout(data)) return null
        val context = CcContext().apply { deterministic = true }
        val safeAspect = if (aspect.isFinite()) aspect.coerceIn(0.5, 3.0) else DEFAULT_ASPECT
        val converted = CcFclToZl.convertFclToZl(
            context,
            data,
            false,
            false,
            safeAspect,
            true,
            false
        )
        CcJson.encodePretty(converted)
    }.getOrNull()
}