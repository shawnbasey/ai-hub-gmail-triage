plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.local.gmailtriage"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.local.gmailtriage"
        minSdk = 29
        targetSdk = 35
        versionCode = (project.findProperty("APP_VERSION_CODE") as String?)?.toIntOrNull() ?: 1
        versionName = (project.findProperty("APP_VERSION_NAME") as String?) ?: "0.1.0"

        // Override in local.properties or CI with your signed AI Host APK cert SHA-256 hex digest.
        buildConfigField(
            "String",
            "TRUSTED_AI_HOST_CERT_SHA256",
            "\"${project.findProperty("AI_HOST_CERT_SHA256") ?: System.getenv("AI_HOST_CERT_SHA256") ?: "REPLACE_WITH_AI_HOST_SIGNING_CERT_SHA256"}\""
        )
    }

    val keystorePath = System.getenv("ANDROID_KEYSTORE_PATH")
    signingConfigs {
        if (!keystorePath.isNullOrBlank() && file(keystorePath).exists()) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD") ?: ""
                keyAlias = System.getenv("ANDROID_KEY_ALIAS") ?: ""
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD") ?: ""
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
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

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// Permissive licenses only (Apache-2.0, MIT, BSD).
dependencies {
    implementation(project(":aihost-contract"))

    val composeBom = platform("androidx.compose:compose-bom:2025.02.00")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0") // Apache-2.0
    implementation("androidx.activity:activity-compose:1.10.0") // Apache-2.0
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7") // Apache-2.0
    implementation("androidx.compose.material3:material3") // Apache-2.0
    implementation("androidx.compose.material:material-icons-extended") // Apache-2.0
    implementation("androidx.compose.ui:ui") // Apache-2.0
    implementation("androidx.compose.ui:ui-tooling-preview") // Apache-2.0

    // Strict JSON parsing + coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.0") // Apache-2.0
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1") // Apache-2.0

    // Lightweight HTTP client for Gmail REST API v1
    implementation("com.squareup.okhttp3:okhttp:4.12.0") // Apache-2.0

    // Android OAuth AuthorizationClient (no client secret, package name + SHA-1 verified)
    implementation("com.google.android.gms:play-services-auth:21.3.0")
}
