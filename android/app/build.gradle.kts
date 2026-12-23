import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("dev.flutter.flutter-gradle-plugin")
}

val ndkRevision = flutter.ndkVersion
val rustOutput = layout.buildDirectory.dir("generated/opods/jni")
val repo = rootProject.projectDir.parentFile
// Generate only the public names and IDs. Never build a web URL from a Bluetooth alias.
val artworkAssets = layout.buildDirectory.dir("generated/opods/artwork")
val prepareArtworkModels by tasks.registering {
    val fallback = repo.resolve("native/engine/src/legacy_fallback.json")
    val snapshot = repo.resolve("native/engine/src/heymelody_snapshot.json")
    val overrides = repo.resolve("native/engine/src/whitelist_overrides.json")
    val models = artworkAssets.map { it.file("artwork-models.txt") }
    inputs.files(fallback, snapshot, overrides)
    outputs.file(models)
    doLast {
        val output = models.get().asFile
        output.parentFile.mkdirs()
        val parser = groovy.json.JsonSlurper()
        val merged = linkedMapOf<String, String>()
        @Suppress("UNCHECKED_CAST")
        val fbModels = (parser.parse(fallback) as Map<String, Any?>)["models"] as? Map<String, Map<String, Any?>> ?: emptyMap()
        for ((id, info) in fbModels) {
            (info["name"] as? String)?.let { merged[id.uppercase()] = it }
        }
        @Suppress("UNCHECKED_CAST")
        val snapRoot = parser.parse(snapshot) as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val snapList = (snapRoot["whiteList"] as? List<Map<String, Any?>>)?.takeIf { it.isNotEmpty() }
            ?: (snapRoot["compatWhiteList"] as? List<Map<String, Any?>>) ?: emptyList()
        for (item in snapList) {
            val id = (item["id"] as? String)?.trim()?.uppercase() ?: continue
            val name = (item["name"] as? String)?.trim() ?: continue
            if (id.isNotEmpty() && name.isNotEmpty()) merged[id] = name
        }
        @Suppress("UNCHECKED_CAST")
        val ovMap = (parser.parse(overrides) as Map<String, Any?>)["overrides"] as? Map<String, Map<String, Any?>> ?: emptyMap()
        for ((id, info) in ovMap) {
            val name = (info["name"] as? String)?.trim()
            if (!name.isNullOrEmpty() && merged.containsKey(id.uppercase())) {
                merged[id.uppercase()] = name
            }
        }
        output.writeText(merged.entries.mapNotNull { (id, name) ->
            if (name.startsWith("OPPO ") || name.startsWith("OnePlus ")) "$id|$name" else null
        }.joinToString("\n"))
    }
}
val sdkPath = System.getenv("ANDROID_HOME") ?: Properties().run {
    rootProject.file("local.properties").inputStream().use { load(it) }
    getProperty("sdk.dir")
}
val buildRust by tasks.registering(Exec::class) {
    val os = System.getProperty("os.name")
    val host = when {
        os.startsWith("Mac") -> "darwin-x86_64"
        os.startsWith("Windows") -> "windows-x86_64"
        else -> "linux-x86_64"
    }
    val bin = file("$sdkPath/ndk/$ndkRevision/toolchains/llvm/prebuilt/$host/bin")
    val exe = if (host.startsWith("windows")) ".cmd" else ""
    workingDir(repo)
    environment("CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER", bin.resolve("aarch64-linux-android26-clang$exe"))
    environment("CARGO_TARGET_DIR", repo.resolve("target"))
    commandLine("cargo", "build", "--locked", "--release", "-p", "opods-bridge", "--target", "aarch64-linux-android")
    inputs.files(repo.resolve("Cargo.toml"), repo.resolve("Cargo.lock"), fileTree(repo.resolve("native")))
    inputs.property("ndkRevision", ndkRevision)
    val out = rustOutput.get().file("arm64-v8a/libopods.so").asFile
    outputs.file(out)
    doLast {
        out.parentFile.mkdirs()
        repo.resolve("target/aarch64-linux-android/release/libopods.so").copyTo(out, overwrite = true)
    }
}

android {
    namespace = "dev.pedroz.opods"
    buildFeatures { buildConfig = true }
    compileSdk = 37
    buildToolsVersion = "37.0.0"
    ndkVersion = ndkRevision
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    defaultConfig {
        applicationId = "dev.pedroz.opods"
        manifestPlaceholders["opodsLabel"] = "OPods"
        minSdk = 26
        targetSdk = 37
        versionCode = flutter.versionCode
        versionName = flutter.versionName
        ndk { abiFilters.clear(); abiFilters.add("arm64-v8a") }
    }
    sourceSets.getByName("main").jniLibs.srcDir(rustOutput.get().asFile)
    // URL metadata only. Product images are fetched on demand.
    sourceSets.getByName("main").assets.srcDir(repo.resolve("catalog"))
    sourceSets.getByName("main").assets.srcDir(artworkAssets.get().asFile)
    buildTypes.getByName("release").apply {
        // Only an isolated preview may use the runner's disposable debug key.
        if (System.getenv("OBUDS_PREVIEW") == "true") {
            applicationIdSuffix = ".preview"
            manifestPlaceholders["opodsLabel"] = "@string/preview_name"
            signingConfig = signingConfigs.getByName("debug")
        }
        proguardFiles("proguard-rules.pro")
    }
}

tasks.named("preBuild").configure { dependsOn(buildRust, prepareArtworkModels) }
kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }
dependencies {
    val filament = "1.82.0"
    implementation("com.google.android.filament:filament-android:$filament")
    implementation("com.google.android.filament:gltfio-android:$filament")
    implementation("com.google.android.filament:filament-utils-android:$filament")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}
flutter { source = "../.." }
