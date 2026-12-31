import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val ndkRevision = "30.0.16248370"
val rustOutput = layout.buildDirectory.dir("generated/opods/jni")
val repo = rootProject.projectDir.parentFile
// Generate only the public names and IDs. Never build a web URL from a Bluetooth alias.
val artworkAssets = layout.buildDirectory.dir("generated/opods/artwork")
val prepareArtworkModels = tasks.register("prepareArtworkModels") {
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
val noticeAssets = layout.buildDirectory.dir("generated/opods/notices")
val prepareNotices = tasks.register<Sync>("prepareNotices") {
    from(repo.resolve("licenses")) { include("*.txt") }
    from(repo.resolve("LICENSE"))
    into(noticeAssets.map { it.dir("licenses") })
}
val sdkPath = System.getenv("ANDROID_HOME") ?: Properties().run {
    rootProject.file("local.properties").inputStream().use { load(it) }
    getProperty("sdk.dir")
}
val buildRust = tasks.register<Exec>("buildRust") {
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
    sourceSets.getByName("main") {
        java.directories.clear()
        jniLibs.directories.add(rustOutput.get().asFile.absolutePath)
        assets.directories.add(noticeAssets.get().asFile.absolutePath)
        assets.directories.add(repo.resolve("catalog").absolutePath)
        assets.directories.add(artworkAssets.get().asFile.absolutePath)
    }
    testOptions.unitTests.isIncludeAndroidResources = true
    namespace = "dev.pedroz.opods"
    buildFeatures { buildConfig = true; compose = true; aidl = true }
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    buildToolsVersion = "37.0.0"
    ndkVersion = ndkRevision
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    val baseline = providers.fileContents(rootProject.layout.projectDirectory.file("../VERSION")).asText.get().trim()
    defaultConfig {
        applicationId = "dev.pedroz.opods"
        manifestPlaceholders["opodsLabel"] = "OPods"
        minSdk = 26
        targetSdk = 37
        versionCode = providers.environmentVariable("VERSION_CODE").orNull?.toInt() ?: baseline.substringAfter("+").toInt()
        versionName = providers.environmentVariable("VERSION_NAME").getOrElse(baseline.substringBefore("+"))
        ndk { abiFilters.clear(); abiFilters.add("arm64-v8a") }
    }
    buildTypes.getByName("release").apply {
        // Only an isolated preview may use the runner's disposable debug key.
        if (System.getenv("OBUDS_PREVIEW") == "true") {
            applicationIdSuffix = ".preview"
            manifestPlaceholders["opodsLabel"] = "@string/preview_name"
            signingConfig = signingConfigs.getByName("debug")
        }
        isMinifyEnabled = true
        isShrinkResources = true
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
}

tasks.named("preBuild").configure { dependsOn(buildRust, prepareArtworkModels, prepareNotices) }
kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }
dependencies {
    implementation(project(":prismui"))
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation("com.github.topjohnwu.libsu:core:6.0.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    val miuix = "0.9.5-rc08"
    implementation("top.yukonga.miuix.kmp:miuix-ui-android:$miuix")
    implementation("top.yukonga.miuix.kmp:miuix-preference-android:$miuix")
    implementation("top.yukonga.miuix.kmp:miuix-material-android:$miuix")
    implementation("top.yukonga.miuix.kmp:miuix-blur-android:$miuix")
    implementation("top.yukonga.miuix.kmp:miuix-glass-android:$miuix")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.window:window:1.5.0")
    val lifecycle = "2.11.1"
    implementation("androidx.lifecycle:lifecycle-runtime-compose:$lifecycle")
    implementation("androidx.lifecycle:lifecycle-viewmodel:$lifecycle")
    val compose = "1.13.1"
    implementation("androidx.compose.foundation:foundation:$compose")
    implementation("androidx.compose.animation:animation:$compose")
    implementation("androidx.compose.material3:material3:1.5.0")
    val filament = "1.82.0"
    implementation("com.google.android.filament:filament-android:$filament")
    implementation("com.google.android.filament:gltfio-android:$filament")
    implementation("com.google.android.filament:filament-utils-android:$filament")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    testImplementation("androidx.compose.ui:ui-test-junit4:$compose")
    debugImplementation("androidx.compose.ui:ui-test-manifest:$compose")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20261213")
}

val demoSnapshots = layout.buildDirectory.file("generated/opods/test/preview.json")
val prepareDemoSnapshots = tasks.register<Exec>("prepareDemoSnapshots") {
    workingDir(repo)
    inputs.files(repo.resolve("Cargo.toml"), repo.resolve("Cargo.lock"), fileTree(repo.resolve("native/engine")))
    outputs.file(demoSnapshots)
    commandLine("cargo", "run", "--locked", "--quiet", "-p", "opods-core", "--example", "ui_snapshot")
    doFirst { standardOutput = demoSnapshots.get().asFile.outputStream() }
}
tasks.withType<Test>().configureEach {
    dependsOn(prepareDemoSnapshots)
    inputs.file(demoSnapshots)
    systemProperty("opods.demo", demoSnapshots.get().asFile.absolutePath)
    systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
    maxHeapSize = "2g"
}
