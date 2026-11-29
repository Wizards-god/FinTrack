// :app is the Android app itself: Jetpack Compose screens styled for Samsung's One UI.
// The records and the money logic it shows live in :core.

import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "me.parjanya.fintrack"
    // Android 17, what One UI 9 is built on, at its minor release 37.2. Compose 1.13 (the 2026.11 BOM) needs
    // at least 37.1 to compile against. This only changes which APIs the code may call; targetSdk below
    // is what changes how Android treats the app, and minSdk which phones it installs on.
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "me.parjanya.fintrack"
        minSdk = 29 // Android 10: far older than the Galaxy S26, and everything the app uses works there
        targetSdk = 37
        // A build from GitHub Actions passes its build number (-Pfintrack.buildNumber=42): one more than the
        // newest android-build-N tag, so every release has a higher version than the last and installs
        // over it. A build on the PC is 1.
        val buildNumber = (project.findProperty("fintrack.buildNumber") as String?)?.toIntOrNull()
        versionCode = buildNumber ?: 1
        versionName = if (buildNumber != null) "0.1.$buildNumber" else "0.1.0"
    }

    // GitHub Actions passes the owner's debug keystore by its path (-Pfintrack.keystore=...), so the
    // release is signed with exactly that key. Left to itself, Gradle on a build server makes up a
    // debug key of its own, and Google sign-in then fails (code 8) because Google Cloud only knows
    // the owner's key. On the PC the property isn't set and the usual debug key is used.
    val keystorePath = project.findProperty("fintrack.keystore") as String?
    if (keystorePath != null) {
        signingConfigs {
            create("owner") {
                storeFile = file(keystorePath)
                storePassword = "android" // the standard debug keystore's passwords and alias
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        release {
            // The release build is the one to put on the phone: it is shrunk and optimized, and noticeably
            // smoother than a debug build. It is signed with the debug key so it installs without any
            // key set-up; this app is sideloaded, never published to a store.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (keystorePath != null) "owner" else "debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// The demo data (assets/demo) and the verse list (assets/verses.json) are the app's own copies of
// the website's, kept in git so the app's build never depends on the website. "gradlew updateAppCopies"
// refreshes them from public/ (core/build.gradle.kts).

dependencies {
    implementation(project(":core"))

    // Jetpack Compose
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.text.google.fonts) // the font choice: Poppins and others, through Play services
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    // Storage for small settings (theme, Hide amounts)
    implementation(libs.androidx.datastore.preferences)

    // The home-screen widget
    implementation(libs.androidx.glance.appwidget)

    // The daily 5 am sync
    implementation(libs.androidx.work.runtime)

    // "Lock FinTrack": Android's fingerprint / face / PIN prompt
    implementation(libs.androidx.biometric)

    // Google sign-in, for read-only access to Drive
    implementation(libs.play.services.auth)
    implementation(libs.kotlinx.coroutines.play.services)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
}

// A release build runs every test first: the core tests, the parity tests against the website, and this
// module's unit tests. A failing test stops the build before the APK (or bundle) is written, so a broken
// release never gets made, on the PC or on GitHub. GitHub's release workflow runs the same tests in a job of their own just before, so its
// build passes -Pfintrack.skipReleaseTests=true rather than run them twice.
val skipReleaseTests = (project.findProperty("fintrack.skipReleaseTests") as String?).toBoolean()
if (!skipReleaseTests) {
    // On the step that writes the APK or bundle, not just on assembleRelease: with parallel builds on,
    // the APK could otherwise be written while a test was still failing.
    tasks.named { name -> name == "packageRelease" || name == "packageReleaseBundle" }.configureEach {
        dependsOn(":core:test", "test")
    }
}
