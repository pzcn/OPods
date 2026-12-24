buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies { classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.5.0") }
}

tasks.register<Delete>("clean") {
    delete(rootProject.layout.buildDirectory)
    delete(project(":app").layout.buildDirectory)
}
