// Firebase AI Logic is built with Kotlin 2.4, newer than the Kotlin bundled in AGP 9.5, so the build pins Kotlin 2.4.
buildscript {
    repositories { google(); mavenCentral() }
    dependencies { classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.0") }
}
plugins {
    id("com.android.application") version "9.5.3" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.0" apply false
}
