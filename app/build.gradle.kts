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
        versionCode = 22
        versionName = "0.22"
        // Repo GitHub tempat Firch mencari pembaruan, diisi otomatis oleh release.ps1.
        val updateRepo = (project.findProperty("firch.updateRepo") as String?) ?: ""
        buildConfigField("String", "UPDATE_REPO", "\"$updateRepo\"")
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Ditandatangani dengan kunci debug supaya APK bisa langsung dipasang di HP sendiri.
            signingConfig = signingConfigs.getByName("debug")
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
