plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.ernestlph.mahjong"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.ernestlph.mahjong"
        minSdk = 33
        targetSdk = 33
        versionCode = 1
        versionName = "1.0"
    }

    signingConfigs {
        // Bespoke single-device install: sign release with the local debug key.
        getByName("debug")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    androidResources {
        // PNG atlases are already optimised; WAVs must stay uncompressed for SoundPool.
        noCompress += listOf("png", "wav")
    }

    packaging {
        resources.excludes += listOf("META-INF/*.kotlin_module", "kotlin/**", "DebugProbesKt.bin")
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(project(":core"))
}
