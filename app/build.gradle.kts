import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.firch.agent"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.firch.agent"
        minSdk = 26
        targetSdk = 35
        versionCode = 53
        versionName = "0.53"
        // Repo GitHub tempat Firch mencari pembaruan, diisi otomatis oleh release.ps1.
        val updateRepo = (project.findProperty("firch.updateRepo") as String?) ?: ""
        buildConfigField("String", "UPDATE_REPO", "\"$updateRepo\"")
        // Hanya HP modern (64/32-bit ARM) supaya APK tidak membengkak oleh library Vosk.
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    // Kunci tanda tangan Firch: keystore.properties (tidak ikut ke GitHub). Tanpa file itu, pakai kunci debug.
    val keystoreFile = rootProject.file("keystore.properties")
    signingConfigs {
        if (keystoreFile.exists()) {
            val p = Properties().apply { keystoreFile.inputStream().use { load(it) } }
            create("firch") {
                storeFile = file(p.getProperty("storeFile"))
                storePassword = p.getProperty("storePassword")
                keyAlias = p.getProperty("keyAlias")
                keyPassword = p.getProperty("keyPassword")
            }
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("firch") ?: signingConfigs.getByName("debug")
        }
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
    // Deteksi "Firch" offline (gratis, open-source).
    implementation("com.alphacephei:vosk-android:0.3.47@aar")
    implementation("net.java.dev.jna:jna:5.13.0@aar")
    // Otak AI offline (model bahasa di HP, gratis)
    implementation("com.google.mediapipe:tasks-genai:0.10.35")
    testImplementation("junit:junit:4.13.2")
}
