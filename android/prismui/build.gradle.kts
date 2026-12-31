plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.prismui"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
}

kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }

dependencies {
    val compose = "1.13.1"
    api("androidx.compose.ui:ui:$compose")
    api("androidx.compose.ui:ui-graphics:$compose")
    api("androidx.compose.ui:ui-text:$compose")
    api("androidx.compose.foundation:foundation:$compose")
    api("androidx.compose.animation:animation:$compose")
    api("androidx.graphics:graphics-shapes:1.1.0")
    implementation("androidx.core:core-ktx:1.19.0")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.navigationevent:navigationevent:1.2.0")
    testImplementation("junit:junit:4.13.2")
}
