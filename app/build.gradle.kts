import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Firebase settings live in firebase.properties (out of Git): apiKey, appId, projectId, senderId, appCheckDebugToken.
val fb = Properties().apply {
    val f = rootProject.file("firebase.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun fbValue(key: String) = "\"" + (fb.getProperty(key) ?: "") + "\""

android {
    namespace = "com.ibnkabed.health"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.ibnkabed.health.hybrid"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        buildConfigField("String", "FB_API_KEY", fbValue("apiKey"))
        buildConfigField("String", "FB_APP_ID", fbValue("appId"))
        buildConfigField("String", "FB_PROJECT_ID", fbValue("projectId"))
        buildConfigField("String", "FB_SENDER_ID", fbValue("senderId"))
        // A debug token registered in App Check, so a judge's install works without registering its own (not in Git).
        buildConfigField("String", "APPCHECK_TOKEN", fbValue("appCheckDebugToken"))
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.06.01")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.core:core-ktx:1.17.0")

    implementation("androidx.health.connect:connect-client:1.1.0")
    implementation("com.google.firebase:firebase-ai:18.2.0")
    implementation("com.google.firebase:firebase-ai-ondevice:16.0.0-beta08")
    implementation("com.google.firebase:firebase-appcheck-debug:20.1.0")
    implementation("com.google.firebase:firebase-config:24.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.10.2")
}
