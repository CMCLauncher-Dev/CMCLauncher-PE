package com.cmc.launcher.game.launch

import com.cmc.launcher.game.version.installed.Version
import com.cmc.launcher.game.version.installed.VersionInfoParser
import com.cmc.launcher.game.versioninfo.models.GameManifest
import com.google.gson.Gson
import com.google.gson.JsonParseException

internal class LaunchManifest(val manifest: GameManifest, val clientParent: String?) {
    fun encode(): String = codec.toJson(manifest)

    companion object {
        private val codec = Gson()

        fun prepare(version: Version, patch: GameManifest? = null): LaunchManifest {
            val parser = VersionInfoParser(version).setInheriting()
            val source = parser.readSource()
            return resolve(source, patch) { parser.setManifest(it).build() }
        }

        internal fun resolve(
            source: GameManifest,
            patch: GameManifest?,
            merge: (GameManifest) -> GameManifest
        ): LaunchManifest {
            val clientParent = source.inheritsFrom
            val first = patch ?: merge(source)
            val resolved = if (patch != null || first.inheritsFrom != null) merge(first) else first
            return LaunchManifest(resolved, clientParent)
        }

        fun restore(
            json: String?,
            clientParent: String?,
            fallback: () -> LaunchManifest
        ): LaunchManifest {
            if (json.isNullOrBlank()) return fallback()
            val decoded = try {
                codec.fromJson(json, GameManifest::class.java)
            } catch (_: JsonParseException) {
                null
            }
            if (decoded == null || decoded.mainClass.isNullOrBlank()) return fallback()
            return LaunchManifest(decoded, clientParent)
        }
    }
}
