import java.io.FileInputStream
import java.util.Properties

// Release signing (Phase 4): read keystore.properties in the repo root when
// present (storeFile/storePassword/keyAlias/keyPassword), else fall back to
// CODEPILOT_KEYSTORE* environment variables. With neither, assembleRelease
// still succeeds but produces an UNSIGNED apk (app-release-unsigned.apk
// renamed by the output rule below) — sign it before distribution.
// keystore.properties and *.keystore are git-ignored; never commit them.
val keystoreProps = Properties()
val keystorePropsFile = rootProject.file("keystore.properties")
if (keystorePropsFile.exists()) {
    keystoreProps.load(FileInputStream(keystorePropsFile))
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.codepilot.ai"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.codepilot.ai"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        // PRIMARY target: ARM32 (armeabi-v7a) — see docs/ARM32_COMPATIBILITY.md.
        // arm64-v8a is a secondary ABI in the same build. The app contains no
        // native libraries of its own, so no lib/ entries are required to run
        // on a 32-bit device; cloud/remote backends are reached over HTTPS.
        ndk {
            abiFilters.addAll(listOf("armeabi-v7a", "arm64-v8a"))
        }
    }

    signingConfigs {
        create("release") {
            val ksPath = keystoreProps.getProperty("storeFile")
                ?: System.getenv("CODEPILOT_KEYSTORE")
            if (!ksPath.isNullOrBlank()) {
                storeFile = file(ksPath)
                storePassword = keystoreProps.getProperty("storePassword")
                    ?: System.getenv("CODEPILOT_KEYSTORE_PASSWORD")
                keyAlias = keystoreProps.getProperty("keyAlias")
                    ?: System.getenv("CODEPILOT_KEY_ALIAS")
                keyPassword = keystoreProps.getProperty("keyPassword")
                    ?: System.getenv("CODEPILOT_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            // Debug stays unminified for fast iteration; signing is the
            // standard Android debug key.
        }
        release {
            // R8 + resource shrinking ON for release (Phase 4). Keep rules in
            // proguard-rules.pro cover Room/kotlinx-serialization/JSch/JGit.
            // SMOKE-TEST the release APK on device before distributing: if any
            // reflective path misbehaves, flip isMinifyEnabled back to false.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        // JGit (Phase 3) needs Java 8+ APIs on Android; desugaring supplies them.
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes.add("/META-INF/{AL2.0,LGPL2.1}")
        }
    }
}

// Stable artifact names (Phase 4): CodePilotAI-arm32-release.apk /
// CodePilotAI-arm32-debug.apk. The APK is a universal build whose ABI filters
// are armeabi-v7a-primary; all bundled deps are pure JVM (no .so of our own),
// so the arm32 artifact runs on the 32-bit-userspace target device.
androidComponents {
    onVariants { variant ->
        val outName = when (variant.buildType) {
            "release" -> "CodePilotAI-arm32-release.apk"
            "debug" -> "CodePilotAI-arm32-debug.apk"
            else -> null
        }
        if (outName != null) {
            variant.outputs.forEach { output ->
                (output as com.android.build.api.variant.ApkVariantOutput).outputFileName.set(outName)
            }
        }
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)

    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // Phase 2: HTTPS provider adapters (OkHttp) + JSON codec. All endpoints
    // are user-configured; the local IDE still works with no network at all.
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    // Phase 3: SSH remote terminal (JSch, pure Java) + Git (JGit, pure Java).
    implementation(libs.jsch)
    implementation(libs.jgit)
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    testImplementation(libs.junit)
}
