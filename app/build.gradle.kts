import java.util.Base64

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Stable fallback signing key (decoded from debug.keystore.base64) so CI releases and local
// debug builds keep one signature and each new APK updates over the previous install.
// For a private store key, define KEYSTORE_PATH / KEYSTORE_PASSWORD / KEY_ALIAS / KEY_PASSWORD
// (the GitHub workflow fills these from repository secrets).
val fallbackKeystoreB64 = rootProject.file("debug.keystore.base64")
val fallbackKeystore = layout.buildDirectory.file("keystore/fallback.p12").get().asFile
val fallbackKeystoreReady: Boolean = run {
    if (!fallbackKeystoreB64.exists()) return@run false
    try {
        val bytes = Base64.getMimeDecoder().decode(fallbackKeystoreB64.readText())
        fallbackKeystore.parentFile?.mkdirs()
        if (!fallbackKeystore.exists() || !fallbackKeystore.readBytes().contentEquals(bytes)) {
            fallbackKeystore.writeBytes(bytes)
        }
        true
    } catch (_: Exception) {
        false
    }
}

val envKeystorePath: String? = System.getenv("KEYSTORE_PATH")
val envKeystorePassword: String? = System.getenv("KEYSTORE_PASSWORD")
val envKeyAlias: String? = System.getenv("KEY_ALIAS")
val envKeyPassword: String? = System.getenv("KEY_PASSWORD")
val customKeystoreReady = !envKeystorePath.isNullOrBlank() &&
    file(envKeystorePath).exists() &&
    !envKeystorePassword.isNullOrBlank() &&
    !envKeyAlias.isNullOrBlank() &&
    !envKeyPassword.isNullOrBlank()

android {
    namespace = "com.example"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.aistudio.salviavocalo.qrvxmk"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "1.0.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (customKeystoreReady) {
            create("release") {
                storeFile = file(envKeystorePath!!)
                storePassword = envKeystorePassword
                keyAlias = envKeyAlias
                keyPassword = envKeyPassword
            }
        } else if (fallbackKeystoreReady) {
            create("release") {
                storeFile = fallbackKeystore
                storePassword = "salviavocalo"
                keyAlias = "salviavocalo"
                keyPassword = "salviavocalo"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            // Share the stable key so debug and release builds update over each other cleanly.
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.jump3r)

    testImplementation(libs.junit)
}
