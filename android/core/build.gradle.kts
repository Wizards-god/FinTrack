// :core is plain Kotlin with no Android in it: the records and the money logic.
// Keeping it free of Android means its tests run in a second on any computer.

import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // "api" because the app reads the raw JSON types too (for example to save a copy on the phone).
    api(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
}

/**
 * Runs the WEBSITE's own code on the demo data and saves its answers (tools/export-web-answers.mjs),
 * for the tests to compare the Kotlin against. Gradle runs it again only when something it reads has
 * changed: the website's code, the demo data, the morning-summary script or the export scripts.
 * Needs Node.js (and Python, for the morning summary).
 */
val exportWebAnswers = tasks.register<Exec>("exportWebAnswers") {
    val repositoryRoot = rootProject.file("..")
    workingDir = repositoryRoot
    commandLine("node", "android/tools/export-web-answers.mjs")

    inputs.dir(rootProject.file("../public/js"))
    inputs.dir(rootProject.file("../public/demo"))
    inputs.file(rootProject.file("../sync/morning_notification.py"))
    inputs.dir(rootProject.file("tools"))
    outputs.dir(layout.buildDirectory.dir("web-answers"))
}

// The answers become test resources, read as /web-answers/<name>.json.
sourceSets.test {
    resources.srcDir(exportWebAnswers.map { layout.buildDirectory.dir("web-answers").get() })
}

tasks.test {
    // The tests read the website's made-up demo database, so both apps are checked on the same data.
    val demoFolder = rootProject.file("../public/demo")
    inputs.dir(demoFolder)
    systemProperty("fintrack.demoDir", demoFolder.absolutePath)
}
