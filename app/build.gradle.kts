plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val stableKeystorePath = System.getenv("ANDROID_KEYSTORE_PATH")

android {
    namespace = "com.mani.manifire"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mani.manifire"
        minSdk = 26
        targetSdk = 35
        versionCode = providers.environmentVariable("GITHUB_RUN_NUMBER").orNull?.toInt() ?: 3
        versionName = "1.2"
    }

    signingConfigs {
        if (stableKeystorePath != null) {
            create("stable") {
                storeFile = file(stableKeystorePath)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("debug") {
            if (stableKeystorePath != null) {
                signingConfig = signingConfigs.getByName("stable")
            }
        }
        getByName("release") {
            if (stableKeystorePath != null) {
                signingConfig = signingConfigs.getByName("stable")
            }
            isMinifyEnabled = false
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
