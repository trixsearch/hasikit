import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.dagger.hilt.android")
    id("org.jetbrains.kotlin.kapt")
}

android {
    namespace = "com.trixsearch.hasikit"
    compileSdk = 35

    val localProps = Properties().apply {
        val f = rootProject.file("local.properties")
        if (f.exists()) load(f.inputStream())
    }

    defaultConfig {
        applicationId = "com.trixsearch.hasikit"
        minSdk = 26
        targetSdk = 35
        // v1.1.12 — versionCode 14 keeps the strict increase over 1.1.11 (code 13) so
        // the in-app updater installs as a real upgrade over any previous build.
        // The updater reads the /releases/latest feed and ALWAYS offers the newest
        // release (users on ANY older version jump straight to whatever is latest —
        // the same always-latest logic, unchanged).
        // v1.1.13 — versionCode 15 (strict increase over 1.1.12 code 14).
        // v1.1.14 — versionCode 16 (strict increase over 1.1.13 code 15). This is
        // a z-level bump, so the updater keeps its SOFT prompt + update
        // notification (now ON by default) — x/y bumps are the forced ones.
        // v1.1.15 — versionCode 17 (strict increase over 1.1.14 code 16). Another
        // z-level bump → SOFT update (one-tap Update now downloads, installs and
        // RELAUNCHES automatically — Metrolist parity); x/y bumps stay forced.
        // v1.1.16 — versionCode 18 (strict increase over 1.1.15 code 17). Another
        // z-level bump → SOFT update prompt; x/y bumps stay forced.
        // v1.1.17 — versionCode 19 (strict increase over 1.1.16 code 18). Another
        // z-level bump → SOFT update prompt; x/y bumps stay forced.
        // v1.1.18 — versionCode 20 (strict increase over 1.1.17 code 19). Another
        // z-level bump → SOFT update prompt; x/y bumps stay forced.
        // v1.1.19 — versionCode 21 (strict increase over 1.1.18 code 20). Another
        // z-level bump → SOFT update prompt; x/y bumps stay forced.
        // v1.1.20 — versionCode 22 (strict increase over 1.1.19 code 21). Another
        // z-level bump → SOFT update prompt; x/y bumps are forced.
        // v1.1.21 — versionCode 23 (strict increase over 1.1.20 code 22). Another
        // z-level bump → SOFT update prompt; x/y bumps are forced.
        versionCode = 23
        versionName = "1.1.21"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("int", "TELEGRAM_API_ID", localProps.getProperty("TELEGRAM_API_ID", "0"))
        buildConfigField("String", "TELEGRAM_API_HASH", "\"${localProps.getProperty("TELEGRAM_API_HASH", "")}\"")
        buildConfigField("String", "TELEGRAM_SOURCE_CHANNEL", "\"${localProps.getProperty("TELEGRAM_SOURCE_CHANNEL", "")}\"")
        // Feature flag: controls whether users can add their own Telegram sources
        buildConfigField("boolean", "ALLOW_USER_SOURCES", localProps.getProperty("ALLOW_USER_SOURCES", "true"))
        // Main channel gate (PDF request): comma-separated list — first entry is the invite
        // link shown in the "Join our channel" popup, remaining entries are @usernames
        // resolvable via SearchPublicChat for the membership check.
        // Values provided by the project owner; override via local.properties / CI secret.
        buildConfigField(
            "String",
            "TELEGRAM_MAIN_CHANNEL_URL",
            "\"${localProps.getProperty("TELEGRAM_MAIN_CHANNEL_URL", "https://t.me/+WH4Ju9TD-dA2MDll,https://t.me/testhasikit")}\""
        )
        // In-app update feed (Metrolist-style versioning) — public GitHub Releases API
        buildConfigField("String", "UPDATE_FEED_URL", "\"https://api.github.com/repos/trixsearch/hasikit/releases/latest\"")
    }

    signingConfigs {
        create("upload") {
            val ksPath = System.getenv("KEYSTORE_PATH")
                ?: localProps.getProperty("KEYSTORE_PATH")
            val ksPassword = System.getenv("KEYSTORE_PASSWORD")
                ?: localProps.getProperty("KEYSTORE_PASSWORD")
            val ksAlias = System.getenv("KEY_ALIAS")
                ?: localProps.getProperty("KEY_ALIAS")
            val kPassword = System.getenv("KEY_PASSWORD")
                ?: localProps.getProperty("KEY_PASSWORD")
            // Only create the config when every input is present — otherwise the
            // release build falls back to the debug signing config below.
            if (ksPath != null && File(ksPath).exists() && !ksPassword.isNullOrBlank() &&
                !ksAlias.isNullOrBlank() && !kPassword.isNullOrBlank()
            ) {
                storeFile = File(ksPath)
                storePassword = ksPassword
                keyAlias = ksAlias
                keyPassword = kPassword
            }
        }
    }
    buildTypes {
        release {
            // Production build (PDF request): R8 shrinking + resource shrinking ON —
            // shrinks DEX/resources; the native TDLib .so files are handled by splits below.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Graceful signing: use the upload keystore when provided (CI env vars
            // from KEYSTORE_* secrets, or local.properties KEYS_* entries for dev
            // machines); otherwise fall back to the debug key so the APK is still
            // installable (sideload/dev use).
            signingConfig = signingConfigs.findByName("upload")
                ?.takeIf { it.storeFile != null }
                ?: signingConfigs.getByName("debug")
        }
        debug {
            // Debug mode OFF for production behaviour: keep the debug build type for
            // development only; nothing in the app reads this flag at runtime.
            isMinifyEnabled = false
        }
    }

    // App size (PDF request): the four bundled TDLib ABIs make the universal APK ~110 MB.
    // Release builds are split per-ABI (arm64-v8a / armeabi-v7a) plus one universal APK;
    // the release workflow publishes all three so any device has an installable file.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = true
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    kotlinOptions {
        jvmTarget = "21"
        freeCompilerArgs += listOf("-opt-in=androidx.compose.material3.ExperimentalMaterial3Api")
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }

    // P2 tests: SearchEngine.scoreVideo logs via android.util.Log — return default
    // values instead of throwing "not mocked" in local unit tests.
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    // v1.1.18 Watch Party (issue #16, "Sangam drishya"): MQTT over WebSocket/TLS to
    // free public brokers — the no-server sync bus. Pure-Java Paho core client
    // (the old android-service artifact is dead; the plain client is maintained,
    // tiny and dependency-free). Payloads are AES-GCM encrypted with the room code.
    implementation("org.eclipse.paho:org.eclipse.paho.client.mqttv3:1.2.5")
    // v1.1.18 Android Auto: coroutine → ListenableFuture bridge for the
    // MediaLibraryService callbacks.
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-guava:1.10.1")
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)

    // Hilt
    implementation(libs.hilt.android)
    kapt(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    // Room
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    kapt(libs.androidx.room.compiler)

    // Media3
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.datasource)
    // v1.1.13 — Chromecast (media3-cast CastPlayer + MediaRouter chooser dialog)
    implementation(libs.androidx.media3.cast)
    implementation(libs.androidx.mediarouter)
    // v1.1.14 — AppCompat base theme (MediaRouter dialogs resolve appcompat attrs)
    implementation(libs.androidx.appcompat)

    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.documentfile:documentfile:1.0.1")

    // Coil
    implementation(libs.coil.compose)

    // Firebase — disabled until google-services.json is configured
    // Future: implementation(platform(libs.firebase.bom))
    // Future: implementation(libs.firebase.config.ktx)
    // Future: implementation(libs.firebase.analytics.ktx)

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.datastore.preferences)
    // WorkManager — survives app kills and device reboots for background downloads
    implementation(libs.androidx.work.runtime.ktx)
    // Hilt-Work — injects dependencies into WorkManager workers
    implementation(libs.androidx.hilt.work)
    // androidx.hilt compiler — required for @HiltWorker annotation processing
    kapt("androidx.hilt:hilt-compiler:1.2.0")

    // TDLib — local AAR placed at app/libs/tdlib.aar
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar", "*.jar"))))

    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}

kapt {
    correctErrorTypes = true
}

kotlin {
    jvmToolchain(21)
}
