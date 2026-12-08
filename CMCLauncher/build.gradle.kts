import com.android.build.api.variant.FilterConfiguration.FilterType.ABI
import com.android.build.api.variant.impl.VariantOutputImpl
import com.android.build.gradle.tasks.MergeSourceSetFolders
import groovy.json.JsonOutput
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt)
    id("com.google.devtools.ksp")
    id("kotlinx-serialization")
    id("kotlin-parcelize")
    id("com.movtery.buildkeys")
}

val cmcNamespace = "com.cmc.launcher"
val cmcPackageName = "com.cmc.launcher.pe"
val launcherAPPName = project.findProperty("launcher_app_name") as? String ?: error("The \"launcher_app_name\" property is not set in gradle.properties.")
val launcherName = project.findProperty("launcher_name") as? String ?: error("The \"launcher_name\" property is not set in gradle.properties.")
val launcherShortName = project.findProperty("launcher_short_name") as? String ?: error("The \"launcher_short_name\" property is not set in gradle.properties.")
val launcherUrl = project.findProperty("url_home") as? String ?: error("The \"url_home\" property is not set in gradle.properties.")

val launcherVersionCode = (project.findProperty("launcher_version_code") as? String)?.toIntOrNull() ?: error("The \"launcher_version_code\" property is not set as an integer in gradle.properties.")
val launcherVersionName = project.findProperty("launcher_version_name") as? String ?: error("The \"launcher_version_name\" property is not set in gradle.properties.")

val defaultOAuthClientID = project.findProperty("oauth_client_id") as? String
val defaultCurseForgeApiKey = project.findProperty("curseforge_api_key") as? String
val defaultStorePassword = project.findProperty("default_store_password") as? String
val defaultKeyPassword = project.findProperty("default_key_password") as? String

val projectArch: String = System.getProperty("arch", "all")

fun getKeyFromLocal(envKey: String, fileName: String? = null, default: String? = null): String {
    val key = System.getenv(envKey)
    return key ?: fileName?.let {
        val file = File(rootDir, fileName)
        if (file.canRead() && file.isFile) file.readText() else null
    } ?: default ?: run {
        logger.warn("BUILD: $envKey not set; related features may throw exceptions.")
        ""
    }
}

fun File.sha1Hex(): String {
    val digest = MessageDigest.getInstance("SHA-1")
    inputStream().use { stream ->
        val buffer = ByteArray(8192)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

fun writeAssetManifest(assetsDir: File, componentPath: String) {
    val componentDir = File(assetsDir, componentPath)
    require(componentDir.isDirectory) { "Missing component assets: $componentDir" }
    val files = componentDir.walkTopDown()
        .filter { it.isFile }
        .map { it.relativeTo(componentDir) }
        .filter { it.invariantSeparatorsPath != "version" && it.invariantSeparatorsPath != "manifest.json" }
        .sortedBy { it.invariantSeparatorsPath }
        .map { relativePath ->
            val path = relativePath.invariantSeparatorsPath
            val file = File(componentDir, path)
            linkedMapOf(
                "path" to path,
                "size" to file.length(),
                "sha1" to file.sha1Hex()
            )
        }
        .toList()
    require(files.isNotEmpty()) { "Component assets are empty: $componentDir" }

    val manifest = linkedMapOf(
        "formatVersion" to 1,
        "component" to componentPath,
        "algorithm" to "SHA-1",
        "files" to files
    )
    File(componentDir, "manifest.json").writeText(
        JsonOutput.prettyPrint(JsonOutput.toJson(manifest)) + "\n"
    )
}

fun writeJreRemoteManifest(assetsDir: File) {
    val manifestFile = File(rootDir, "gradle/vendored-deps.json")
    if (!manifestFile.isFile) return
    @Suppress("UNCHECKED_CAST")
    val entries = (groovy.json.JsonSlurper().parse(manifestFile) as Map<String, Any?>)["files"] as List<Map<String, Any?>>
    val grouped = linkedMapOf<String, MutableList<Map<String, Any?>>>()
    entries.forEach { entry ->
        val path = entry["path"] as String
        val marker = "assets/runtimes/"
        if (!path.contains(marker)) return@forEach
        val relative = path.substringAfter(marker)
        val jreName = relative.substringBefore('/')
        if (!jreName.startsWith("jre-")) return@forEach
        val fileName = relative.substringAfter('/')
        if (!fileName.endsWith(".tar.xz")) return@forEach
        grouped.getOrPut(jreName) { mutableListOf() }.add(
            linkedMapOf(
                "name" to fileName,
                "size" to (entry["size"] as Number).toLong(),
                "sha256" to entry["sha256"],
                "url" to entry["url"]
            )
        )
    }
    if (grouped.isEmpty()) return
    val payload = linkedMapOf<String, Any?>()
    grouped.forEach { (jreName, files) ->
        val versionFile = File(assetsDir, "runtimes/$jreName/version")
        payload[jreName] = linkedMapOf(
            "version" to if (versionFile.isFile) versionFile.readText().trim() else "0",
            "files" to files
        )
    }
    val target = File(assetsDir, "runtimes/jre-remote.json")
    target.parentFile.mkdirs()
    target.writeText(JsonOutput.prettyPrint(JsonOutput.toJson(payload)) + "\n")
}

fun writeComponentAssetManifests(assetsDir: File) {
    val componentPaths = mutableListOf(
        "components/auth_libs",
        "components/caciocavallo",
        "components/caciocavallo17",
        "components/launcher",
        "runtimes/jna"
    )
    val lwjglRoot = File(assetsDir, "app_runtime/lwjgl")
    require(lwjglRoot.isDirectory) { "Missing LWJGL assets: $lwjglRoot" }
    lwjglRoot.listFiles()
        ?.filter { it.isDirectory }
        ?.sortedBy { it.name }
        ?.forEach { componentPaths += "app_runtime/lwjgl/${it.name}" }
    componentPaths.forEach {
        writeAssetManifest(assetsDir, it)
    }
}

android {
    namespace = cmcNamespace
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    signingConfigs {
        val releaseStore = file("cmc_launcher.jks")
        if (releaseStore.exists() && defaultStorePassword != null && defaultKeyPassword != null) {
            create("releaseBuild") {
                storeFile = releaseStore
                storePassword = defaultStorePassword
                keyAlias = "cmc_debug"
                keyPassword = defaultKeyPassword
            }
        }
        val debugStore = file("cmc_launcher_debug.jks")
        if (debugStore.exists() && defaultStorePassword != null && defaultKeyPassword != null) {
            create("debugBuild") {
                storeFile = debugStore
                storePassword = defaultStorePassword
                keyAlias = "cmc_debug"
                keyPassword = defaultKeyPassword
            }
        }
    }

    defaultConfig {
        applicationId = cmcPackageName
        minSdk = 26
        targetSdk = 34
        versionCode = launcherVersionCode
        versionName = launcherVersionName
        manifestPlaceholders["launcher_name"] = launcherAPPName
        ndk {
            if (projectArch != "all") {
                abiFilters += when (projectArch) {
                    "arm" -> "armeabi-v7a"
                    "arm64" -> "arm64-v8a"
                    "x86" -> "x86"
                    "x86_64" -> "x86_64"
                    else -> error("Unknown project architecture: $projectArch")
                }
            }
        }
    }
    flavorDimensions += "bundle"
    productFlavors {
        create("full") {
            dimension = "bundle"
            buildConfigField("boolean", "BUNDLE_JRE", "true")
        }
        create("lite") {
            dimension = "bundle"
            buildConfigField("boolean", "BUNDLE_JRE", "false")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            (signingConfigs.findByName("debugBuild") ?: signingConfigs.findByName("releaseBuild"))?.let { signingConfig = it }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
            versionNameSuffix = "-debug"
            signingConfigs.findByName("debugBuild")?.let { signingConfig = it }
        }
    }

    lint {
        checkReleaseBuilds = false
    }

    splits {
        val arch = projectArch.takeIf { it != "all" } ?: return@splits
        abi {
            isEnable = true
            reset()
            when (arch) {
                "arm" -> include("armeabi-v7a")
                "arm64" -> include("arm64-v8a")
                "x86" -> include("x86")
                "x86_64" -> include("x86_64")
            }
        }
    }

    ndkVersion = "25.2.9519653"

    externalNativeBuild {
        ndkBuild {
            path = file("src/main/jni/Android.mk")
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            pickFirsts += listOf("**/libbytehook.so")
        }
    }

    compileOptions {

        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
        prefab = true
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true

            isReturnDefaultValues = true
        }
    }
}

androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            if (output is VariantOutputImpl) {
                val variantName = variant.name.replaceFirstChar { it.uppercaseChar() }
                afterEvaluate {
                    val task = tasks.named("merge${variantName}Assets").get() as MergeSourceSetFolders
                    task.inputs.property("lwjglArch", projectArch)
                    val liteBundle = variant.name.startsWith("lite")
                    task.doLast {
                        val assetsDir = task.outputDir.get().asFile
                        val tag = "JREAssetsCleanup"
                        logger.lifecycle("[$tag] arch: $projectArch lite: $liteBundle")
                        val jreList = listOf("jre-8", "jre-17", "jre-21", "jre-25")
                        writeJreRemoteManifest(assetsDir)
                        if (liteBundle) {
                            jreList.forEach { jreVersion ->
                                File(assetsDir, "runtimes/$jreVersion").listFiles()?.forEach { file ->
                                    if (file.name != "version") file.delete()
                                }
                            }
                            logger.lifecycle("[$tag] lite: removed bundled runtimes")
                        }
                        jreList.forEach { jreVersion ->
                            val runtimeDir = File("$assetsDir/runtimes/$jreVersion")
                            logger.lifecycle("[$tag] runtimeDir: ${runtimeDir.absolutePath}")
                            runtimeDir.listFiles()?.forEach {
                                if (projectArch != "all" && it.name != "version" && !it.name.contains("universal") && it.name != "bin-$projectArch.tar.xz") {
                                    logger.lifecycle("[$tag] delete: $it : ${it.delete()}")
                                }
                            }
                        }

                        if (projectArch != "all") {
                            val abi = when (projectArch) {
                                "arm" -> "armeabi-v7a"
                                "arm64" -> "arm64-v8a"
                                "x86" -> "x86"
                                "x86_64" -> "x86_64"
                                else -> error("Unknown project architecture: $projectArch")
                            }
                            val lwjglVersions = file("libs").listFiles { f ->
                                f.name.matches(Regex("lwjgl-\\d+\\.\\d+\\.\\d+-natives-release\\.aar"))
                            }?.map {
                                Regex("lwjgl-(\\d+\\.\\d+\\.\\d+)-natives-release\\.aar").find(it.name)!!.groupValues[1]
                            } ?: emptyList()

                            lwjglVersions.forEach { version ->
                                val nativesDir =
                                    File(assetsDir, "app_runtime/lwjgl/$version/natives")
                                if (nativesDir.isDirectory) {
                                    nativesDir.listFiles()?.forEach { dir ->
                                        if (dir.isDirectory && dir.name != abi) {
                                            logger.lifecycle("Removing non-target-arch natives: $dir")
                                            dir.deleteRecursively()
                                        }
                                    }
                                }
                            }

                            File(assetsDir, "runtimes/jna").listFiles()?.forEach { versionDir ->
                                val nativesDir = File(versionDir, "natives")
                                if (nativesDir.isDirectory) {
                                    nativesDir.listFiles()?.forEach { dir ->
                                        if (dir.isDirectory && dir.name != abi) {
                                            logger.lifecycle("Removing non-target-arch JNA natives: $dir")
                                            dir.deleteRecursively()
                                        }
                                    }
                                }
                            }
                        }
                        writeComponentAssetManifests(assetsDir)
                    }
                }

                val liteVariant = variant.name.startsWith("lite")
                (output.getFilter(ABI)?.identifier ?: "all").let { abi ->
                    val baseName = "$launcherName-${if (variant.buildType == "release") launcherVersionName else "Debug-$launcherVersionName"}"
                    val suffix = if (liteVariant) "-lite" else ""
                    output.outputFileName = if (abi == "all") "$baseName$suffix.apk" else "$baseName$suffix-$abi.apk"
                }
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
        )
    }
}

buildKeys {
    string("OAUTH_CLIENT_ID", getKeyFromLocal("OAUTH_CLIENT_ID", ".oauth_client_id.txt", defaultOAuthClientID), true)
    string("LAUNCHER_NAME", launcherAPPName, true)
    string("LAUNCHER_IDENTIFIER", launcherName, true)
    string("LAUNCHER_SHORT_NAME", launcherShortName, true)
    string("URL_HOME", launcherUrl, true)
    string("CURSEFORGE_API", getKeyFromLocal("CURSEFORGE_API_KEY", ".curseforge_api.txt", defaultCurseForgeApiKey), true)
    string("BUILD_ARCH", projectArch)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.nav3)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    debugImplementation(libs.androidx.ui.tooling)
    implementation(libs.androidx.material3)
    implementation(libs.miuix.ui)
    implementation(libs.miuix.preference)
    implementation(libs.androidx.constraintlayout.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.webkit)
    implementation(libs.documentfile)
    implementation(libs.coil.compose)
    implementation(libs.coil.gif)
    implementation(libs.coil.svg)
    implementation(libs.coil.network.ktor3)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.material)
    implementation(libs.material.color.utilities)
    implementation(libs.materialKolor)
    implementation(libs.reorderable)
    implementation(libs.richtext.commonmark)
    implementation(libs.richtext.ui)
    implementation(libs.richtext.ui.material3)
    implementation(platform(libs.editor.bom))
    implementation(libs.editor)
    implementation(libs.editor.language.textmate)
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    implementation(project(":LayerController"))
    implementation(project(":ColorPicker"))
    implementation(project(":CardGrid"))
    implementation(project(":Terracotta"))
    implementation(project(":InputMap"))
    implementation(project(":Guide"))
    implementation(project(":PetLib"))

    implementation(libs.bytehook)
    implementation(libs.gson)
    implementation(libs.jetbrains.annotations)
    implementation(libs.commons.io)
    implementation(libs.commons.codec)
    implementation(libs.commons.compress)
    implementation(libs.xz)
    implementation(libs.zip4j)
    implementation(libs.okio)
    implementation(libs.okhttp)
    implementation(libs.ktor.http)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.minidns.hla)
    implementation(libs.toml4j)
    implementation(libs.maven.artifact)
    implementation(libs.mmkv)
    implementation(libs.fishnet)
    implementation(libs.process.phoenix)
    implementation(libs.lunarcalendar)
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.jar", "*.aar"))))

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.sqlcipher.android)
    ksp(libs.androidx.room.compiler)

    implementation(libs.proxy.client.android)

    implementation(libs.dagger.hilt.android)
    ksp(libs.dagger.hilt.android.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    testImplementation(libs.junit)
    testImplementation(libs.mockwebserver3)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
}
