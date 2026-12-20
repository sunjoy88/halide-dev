import java.util.Base64

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.cinemacamera"
    compileSdk = 36

    val appVersionName = (project.findProperty("appVersionName") as? String)
        ?.trim()
        ?.removePrefix("v")
        ?.ifBlank { null }
        ?: "0.2.6"
    val appVersionCode = (project.findProperty("appVersionCode") as? String)
        ?.trim()
        ?.toIntOrNull()
        ?: 206

    defaultConfig {
        applicationId = "com.cinemacamera.rahklk"
        minSdk = 33
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName
    }

    // Optional shared debug keystore: restore from debug.keystore.base64 when present,
    // and only override AGP's built-in debug signingConfig if the keystore is non-empty and readable.
    // Otherwise AGP automatically generates and uses ~/.android/debug.keystore (never fails CI).
    val customDebugKeystore = rootProject.file("debug.keystore")
    val base64DebugKeystore = rootProject.file("debug.keystore.base64")
    if ((!customDebugKeystore.isFile || customDebugKeystore.length() == 0L) && base64DebugKeystore.isFile) {
        runCatching {
            val decoded = Base64.getMimeDecoder().decode(base64DebugKeystore.readText())
            if (decoded.isNotEmpty()) {
                customDebugKeystore.writeBytes(decoded)
            }
        }
    }

    signingConfigs {
        getByName("debug") {
            if (customDebugKeystore.isFile && customDebugKeystore.length() > 0L) {
                storeFile = customDebugKeystore
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(project(":core-domain"))
    implementation(project(":core-camera"))
    implementation(project(":core-motion"))
    implementation(project(":core-gimbal"))
    implementation(project(":core-remote"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.foundation)

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
