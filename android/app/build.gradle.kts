import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    id("kotlin-kapt")
}

// Release-signing credentials. Local builds read a gitignored `keystore.properties`
// at the repo root; CI reads environment variables injected from GitHub Actions
// secrets. Both are absent on a fresh clone — in which case the release build simply
// stays unsigned, so `assembleDebug` and project configuration still work for anyone
// who clones without a key. The keystore itself is NEVER committed (see .gitignore).
val keystoreProperties = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingValue(fileKey: String, envKey: String): String? =
    keystoreProperties.getProperty(fileKey) ?: System.getenv(envKey)

android {
    namespace = "com.nikhil.sentinelx"
    compileSdk = 35

    defaultConfig {
        // Its own app id: Sentinel Cloud installs next to SentinelX, never over it.
        // The Kotlin namespace stays com.nikhil.sentinelx (shared code, no mass rename).
        applicationId = "com.nikhil.sentinelcloud"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "1.2.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            val storePath = signingValue("storeFile", "SIGNING_STORE_FILE")
            if (storePath != null) {
                storeFile = file(storePath)
                storePassword = signingValue("storePassword", "SIGNING_STORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "SIGNING_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // R8 on: shrinks + obfuscates. Keep rules for Gson/Room/SQLCipher live
            // in proguard-rules.pro — the Gson ones are load-bearing, because
            // MasterBackup is serialised by field name and obfuscation would
            // silently break every existing backup archive.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Sign only when a keystore was actually provided; otherwise leave the
            // release unsigned so a credential-less clone still configures and builds.
            signingConfig = signingConfigs.getByName("release").takeIf { it.storeFile != null }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        compose = true
    }
}

// Room emits a JSON schema per version into app/schemas/. Commit these:
// they are the only record of what each shipped schema looked like, and they
// are what Room's migration tests diff against. Without them there is no way to
// verify a migration short of installing an old build.
kapt {
    arguments {
        arg("room.schemaLocation", "$projectDir/schemas")
    }
}

dependencies {
    // Core Libraries
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)

    // Activity & Fragment
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation("androidx.fragment:fragment-ktx:1.6.2")

    // Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)

    // 🛡️ Biometrics
    implementation("androidx.biometric:biometric:1.1.0")

    // 🗺️ Navigation
    implementation("androidx.navigation:navigation-compose:2.8.5")

    // --- ROOM DATABASE ---
    val room_version = "2.6.1"
    implementation("androidx.room:room-runtime:$room_version")
    implementation("androidx.room:room-ktx:$room_version")
    kapt("androidx.room:room-compiler:$room_version")

    // 🔐 SQLCipher — encrypts sentinel_vault.db at rest.
    // Pure on-device C library: opens no sockets, needs no network at runtime.
    implementation("net.zetetic:sqlcipher-android:4.6.1")
    implementation("androidx.sqlite:sqlite-ktx:2.4.0")

    // 🔒 Auto-lock: detects app going to background (ProcessLifecycleOwner)
    implementation("androidx.lifecycle:lifecycle-process:2.7.0")

    // 📸 CameraX
    val camerax_version = "1.3.1"
    implementation("androidx.camera:camera-core:$camerax_version")
    implementation("androidx.camera:camera-camera2:$camerax_version")
    implementation("androidx.camera:camera-lifecycle:$camerax_version")
    implementation("androidx.camera:camera-view:$camerax_version")

    // 🔍 ML Kit Text Recognition
    implementation("com.google.mlkit:text-recognition:16.0.0")

    // ☁️ Sentinel Cloud: Argon2id for the account password (lightweight API only, no
    // provider registered). The same library and parameters as the desktop app, so a
    // password derives the same keys on both.
    implementation("org.bouncycastle:bcprov-jdk18on:1.78.1")

    // 🖼️ Image Loading
    implementation("io.coil-kt:coil-compose:2.5.0")

    // ✂️ UCrop (Added -native for better compatibility)
    implementation("com.github.yalantis:ucrop:2.2.8-native")
    implementation("androidx.appcompat:appcompat:1.6.1")

    // Test Libraries
    testImplementation(libs.junit)
    // The sync tests are shared with the desktop app, which writes them with kotlin.test.
    testImplementation(kotlin("test"))
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    implementation("com.airbnb.android:lottie-compose:6.1.0")

    implementation("androidx.compose.material:material-icons-extended:1.7.0")

    implementation("com.google.code.gson:gson:2.10.1")

    // Reads a UPI ID off a photo of a payment QR code. Pure Java, no Android manifest,
    // so it cannot bring a permission in.
    implementation("com.google.zxing:core:3.5.3")
}