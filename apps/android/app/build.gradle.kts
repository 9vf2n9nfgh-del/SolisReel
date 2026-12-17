plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.chaquo.python")
}

android {
    namespace = "com.solisreel.android"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.solisreel.android"
        minSdk = 24
        targetSdk = 35
        val vCode = System.getenv("ANDROID_VERSION_CODE")?.toIntOrNull() ?: 1
        versionCode = vCode
        versionName = "0.1.$vCode"

        val abisProp = (project.findProperty("solisAbis") as? String)?.trim()
            ?: System.getenv("SOLIS_ANDROID_ABIS")?.trim()
            ?: "arm64-v8a"
        val selectedAbis = abisProp.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        ndk {
            abiFilters += selectedAbis
        }
        buildConfigField("String", "SOLIS_ABI_TAG", "\"${selectedAbis.joinToString("-")}\"")
    }

    flavorDimensions += "device"
    productFlavors {
        create("mobile") {
            dimension = "device"
            applicationId = "com.solisreel.android"
            buildConfigField("boolean", "IS_TV_FLAVOR", "false")
            buildConfigField("boolean", "IS_CAR_FLAVOR", "false")
            resValue("string", "app_name", "SolisReel 曜影")
        }
        create("tv") {
            dimension = "device"
            applicationId = "com.solisreel.tv"
            buildConfigField("boolean", "IS_TV_FLAVOR", "true")
            buildConfigField("boolean", "IS_CAR_FLAVOR", "false")
            resValue("string", "app_name", "SolisReel 曜影 TV")
        }
        create("car") {
            dimension = "device"
            applicationId = "com.solisreel.car"
            buildConfigField("boolean", "IS_TV_FLAVOR", "false")
            buildConfigField("boolean", "IS_CAR_FLAVOR", "true")
            resValue("string", "app_name", "SolisReel 曜影 车机")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            pickFirsts += listOf("**/libc++_shared.so")
            useLegacyPackaging = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf(
            "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api"
        )
    }

val keystorePath = System.getenv("ANDROID_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
val keystoreFile = keystorePath?.let { file(it) }
    val hasReleaseKey = keystoreFile?.exists() == true
        val fixedDebugKey = file("solis_debug.jks")
    signingConfigs {
            getByName("debug") {
                if (fixedDebugKey.exists()) {
                    storeFile = fixedDebugKey
                    storePassword = "android"
                    keyAlias = "androiddebugkey"
                    keyPassword = "android"
                }
            }
        create("release") {
            if (hasReleaseKey) {
                storeFile = keystoreFile
                storePassword = System.getenv("ANDROID_STORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
isDebuggable = false
        }
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.0.4")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation(platform("androidx.compose:compose-bom:2024.10.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.4.1")
    implementation("androidx.media3:media3-exoplayer-rtsp:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
    implementation("io.github.abdallahmehiz:mpv-android-lib:0.1.12")

    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
implementation("com.squareup.okhttp3:okhttp:4.12.0")
implementation("com.google.code.gson:gson:2.10.1")
implementation("org.jsoup:jsoup:1.17.2")
    implementation("com.google.zxing:core:3.5.3")
    implementation("androidx.room:room-runtime:2.6.1")
implementation("androidx.preference:preference:1.2.1")
}
chaquopy {
    defaultConfig {
        version = "3.11"
        pip {
            install("requests")
            install("beautifulsoup4")
            install("pycryptodome")
            install("urllib3")
        }
    }
}
