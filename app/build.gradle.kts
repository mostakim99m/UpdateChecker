plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.updatechecker.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.updatechecker.app"
        minSdk = 26
        targetSdk = 35
        // Every CI build gets a higher versionCode, so updates install over the old app.
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionName = "2.0"   // two parts, the second 0 to 9: 1.9 is followed by 2.0
        // The app is in English only, so the translations of the libraries are left out.
        resourceConfigurations += "en"
    }

    // Always the same key, so new builds install over the old app. Never change it.
    signingConfigs {
        create("updatechecker") {
            // The key is not in the repo: the build writes it from the repository secrets.
            storeFile = file(System.getenv("SIGNING_KEYSTORE") ?: "signing.jks")
            storePassword = System.getenv("SIGNING_STORE_PASSWORD")
            keyAlias = System.getenv("SIGNING_KEY_ALIAS")
            keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("updatechecker")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources.excludes += setOf("kotlin/**", "DebugProbesKt.bin", "META-INF/*.version", "META-INF/**/*.version")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.13.1")
}
