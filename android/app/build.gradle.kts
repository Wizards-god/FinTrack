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
        // A build from GitHub Actions passes its run number (-Pfintrack.buildNumber=42), so every
        // release has a higher version than the last and installs over it. A build on the PC is 1.
        val buildNumber = (project.findProperty("fintrack.buildNumber") as String?)?.toIntOrNull()
        versionCode = buildNumber ?: 1
        versionName = if (buildNumber != null) "0.1.$buildNumber" else "0.1.0"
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

/**
 * Writes the website's verses (public/js/data/verses.js) into the app as assets/verses.json, so the
 * verse at the foot of each page uses the very same list. It runs the website's file with Node (the
 * same Node the parity tests use), because the list is JavaScript.
 */
abstract class ExportVerses : DefaultTask() {
    @get:InputFile
    abstract val versesFile: RegularFileProperty

    @get:OutputDirectory
    abstract val assetsFolder: DirectoryProperty

    @get:Inject
    abstract val execOperations: ExecOperations

    @TaskAction
    fun export() {
        val output = assetsFolder.file("verses.json").get().asFile
        output.parentFile.mkdirs()
        // Reads the file and imports it as a module from its text (a data: address), so it works on any
        // Node that has modules, whether or not that Node can tell on its own that the file is one. The
        // list has no imports of its own, so nothing else is needed. Prints VERSES as JSON.
        val script = "const text = require('node:fs').readFileSync(process.argv[1], 'utf8');" +
            "import('data:text/javascript;base64,' + Buffer.from(text).toString('base64'))" +
            ".then((module) => process.stdout.write(JSON.stringify(module.VERSES)))"
        output.outputStream().use { stream ->
            execOperations.exec {
                commandLine("node", "-e", script, versesFile.get().asFile.absolutePath)
                standardOutput = stream
            }
        }
    }
}

val exportVerses = tasks.register<ExportVerses>("exportVerses") {
    versesFile.set(rootProject.layout.projectDirectory.file("../public/js/data/verses.js"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copyDemoData, CopyDemoData::assetsFolder)
        variant.sources.assets?.addGeneratedSourceDirectory(exportVerses, ExportVerses::assetsFolder)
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

    // "Lock FinTrack": Android's fingerprint / face / PIN prompt
    implementation(libs.androidx.biometric)

    // Google sign-in, for read-only access to Drive
    implementation(libs.play.services.auth)
    implementation(libs.kotlinx.coroutines.play.services)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
}
