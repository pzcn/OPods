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
    val profiles = repo.resolve("native/engine/src/profiles.txt")
    val models = artworkAssets.map { it.file("artwork-models.txt") }
    inputs.file(profiles)
    outputs.file(models)
    doLast {
        val output = models.get().asFile
        output.parentFile.mkdirs()
        output.writeText(profiles.readLines().mapNotNull { line ->
            val parts = line.split('|', limit = 3)
            val name = parts.getOrNull(1) ?: return@mapNotNull null
            if (name.startsWith("OPPO ") || name.startsWith("OnePlus ")) "${parts[0]}|$name" else null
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
            versionNameSuffix = "-preview"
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
