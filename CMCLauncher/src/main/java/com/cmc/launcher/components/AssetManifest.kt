package com.cmc.launcher.components

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

const val ASSET_MANIFEST_FILE = "manifest.json"

const val LEGACY_VERSION_FILE = "version"

private const val ASSET_MANIFEST_FORMAT = 1
private const val SHA1_ALGORITHM = "SHA-1"
private val SHA1_PATTERN = Regex("[0-9a-f]{40}")
private val manifestJson = Json { ignoreUnknownKeys = false }

@Serializable
data class AssetManifest(
    val formatVersion: Int,
    val component: String,
    val algorithm: String,
    val files: List<AssetManifestFile>
)

@Serializable
data class AssetManifestFile(
    val path: String,
    val size: Long,
    val sha1: String
)

data class ComponentFile(
    val assetPath: String,
    val outputPath: String,
    val size: Long,
    val sha1: String
)

fun AssetManifestFile.toComponentFile(outputPath: String = path): ComponentFile {
    validateComponentPath(outputPath)
    return ComponentFile(
        assetPath = path,
        outputPath = outputPath,
        size = size,
        sha1 = sha1
    )
}

fun parseAssetManifest(json: String, expectedComponent: String): AssetManifest {
    val manifest = manifestJson.decodeFromString(AssetManifest.serializer(), json)
    require(manifest.formatVersion == ASSET_MANIFEST_FORMAT) {
        "Unsupported asset manifest format: ${manifest.formatVersion}"
    }
    require(manifest.component == expectedComponent) {
        "Asset manifest component mismatch: ${manifest.component}"
    }
    require(manifest.algorithm == SHA1_ALGORITHM) {
        "Unsupported asset manifest algorithm: ${manifest.algorithm}"
    }
    require(manifest.files.isNotEmpty()) { "Asset manifest contains no files" }

    val paths = HashSet<String>(manifest.files.size)
    manifest.files.forEach { file ->
        validateComponentPath(file.path)
        require(file.path != ASSET_MANIFEST_FILE && file.path != LEGACY_VERSION_FILE) {
            "Asset manifest metadata must not be listed as a payload: ${file.path}"
        }
        require(paths.add(file.path)) { "Duplicate asset manifest path: ${file.path}" }
        require(file.size >= 0L) { "Invalid file size: ${file.path}" }
        require(SHA1_PATTERN.matches(file.sha1)) { "Invalid SHA-1: ${file.path}" }
    }
    return manifest
}

fun validateComponentFiles(files: List<ComponentFile>) {
    require(files.isNotEmpty()) { "Component contains no installable files" }
    val paths = HashSet<String>(files.size)
    files.forEach { file ->
        validateComponentPath(file.outputPath)
        require(paths.add(file.outputPath)) { "Duplicate component output path: ${file.outputPath}" }
    }
}

fun validateComponentPath(path: String) {
    require(path.isNotEmpty() && !path.startsWith('/') && !path.contains('\\')) {
        "Invalid component path: $path"
    }
    require(path.split('/').none { it.isEmpty() || it == "." || it == ".." }) {
        "Unsafe component path: $path"
    }
}

suspend fun verifyComponentDirectory(
    directory: File,
    files: List<ComponentFile>,
    ignoredFiles: Set<String> = emptySet()
): Boolean = withContext(Dispatchers.IO) {
    if (!directory.isDirectory) return@withContext false
    val remaining = files.associateByTo(HashMap(files.size)) { it.outputPath }
    if (remaining.size != files.size) return@withContext false
    val digest = MessageDigest.getInstance(SHA1_ALGORITHM)
    val buffer = ByteArray(32 * 1024)
    val hex = "0123456789abcdef"

    for (file in directory.walkTopDown()) {
        ensureActive()
        if (!file.isFile) continue
        val relativePath = file.relativeTo(directory).invariantSeparatorsPath
        if (relativePath in ignoredFiles) continue
        val expected = remaining.remove(relativePath) ?: return@withContext false
        if (file.length() != expected.size) return@withContext false
        digest.reset()
        var bytesRead = 0L
        file.inputStream().use { input ->
            while (true) {
                ensureActive()
                val size = input.read(buffer)
                if (size == -1) break
                digest.update(buffer, 0, size)
                bytesRead += size
            }
        }
        if (bytesRead != expected.size) return@withContext false
        val bytes = digest.digest()
        if (expected.sha1.length != bytes.size * 2) return@withContext false
        for (i in bytes.indices) {
            val value = bytes[i].toInt() and 0xff
            if (expected.sha1[i * 2] != hex[value ushr 4] || expected.sha1[i * 2 + 1] != hex[value and 15]) {
                return@withContext false
            }
        }
    }
    remaining.isEmpty()
}
