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
    compileSdk = 37 // Android 17, what One UI 9 is built on

    defaultConfig {
        applicationId = "me.parjanya.fintrack"
        minSdk = 29 // Android 10: far older than the Galaxy S26, and everything the app uses works there
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            // The release build is the one to put on the phone: it is shrunk and optimized, and noticeably
            // smoother than a debug build. It is signed with the debug key so it installs without any
            // key set-up; this app is sideloaded, never published to a store.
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

/**
 * Copies the website's made-up demo database (public/demo) into the app, as assets/demo/…
 * The files are copied at build time, so there is only ever one copy of the demo in the repo.
 */
abstract class CopyDemoData : DefaultTask() {
    @get:InputDirectory
    abstract val demoFolder: DirectoryProperty

    @get:OutputDirectory
    abstract val assetsFolder: DirectoryProperty

    @get:Inject
    abstract val fileOperations: FileSystemOperations

    @TaskAction
    fun copy() {
        fileOperations.sync {
            from(demoFolder)
            into(assetsFolder.dir("demo"))
        }
    }
}

val copyDemoData = tasks.register<CopyDemoData>("copyDemoData") {
    demoFolder.set(rootProject.layout.projectDirectory.dir("../public/demo"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copyDemoData, CopyDemoData::assetsFolder)
    }
}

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
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    // Storage for small settings (theme, Hide amounts)
    implementation(libs.androidx.datastore.preferences)

    // The home-screen widget
    implementation(libs.androidx.glance.appwidget)

    // The daily 5 am sync
    implementation(libs.androidx.work.runtime)

    // Google sign-in, for read-only access to Drive
    implementation(libs.play.services.auth)
    implementation(libs.kotlinx.coroutines.play.services)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
}
