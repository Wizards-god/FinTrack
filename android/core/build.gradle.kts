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

/*
 * The website lives on the main branch, so it isn't in this checkout. The tests still check the
 * Kotlin against the website's own code, so before they run Gradle unpacks the parts they need
 * (public/js, public/demo and sync/) from the main branch into build/website, with git.
 * The branch can be changed with -Pfintrack.websiteRef=... (the default is origin/main).
 */
val websiteRef = (project.findProperty("fintrack.websiteRef") as String?) ?: "origin/main"
val websiteArchive = layout.buildDirectory.file("website.zip")
val websiteFolder = layout.buildDirectory.dir("website")

val archiveWebsite = tasks.register<Exec>("archiveWebsite") {
    workingDir = rootProject.file("..") // the repository's root, where public/ sits on main
    commandLine("git", "archive", "--format=zip", "-o", websiteArchive.get().asFile.absolutePath, websiteRef, "public/js", "public/demo", "sync")
    outputs.file(websiteArchive)
    outputs.upToDateWhen { false } // cheap, and the branch may have moved on
}

val fetchWebsite = tasks.register<Sync>("fetchWebsite") {
    dependsOn(archiveWebsite)
    from(zipTree(websiteArchive))
    into(websiteFolder)
}

/**
 * Runs the WEBSITE's own code on the demo data and saves its answers (tools/export-web-answers.mjs),
 * for the tests to compare the Kotlin against. Gradle runs it again only when something it reads has
 * changed: the website's code, the demo data, the morning-summary script or the export scripts.
 * Needs Node.js (and Python, for the morning summary).
 */
val exportWebAnswers = tasks.register<Exec>("exportWebAnswers") {
    dependsOn(fetchWebsite)
    workingDir = rootProject.projectDir
    commandLine("node", "tools/export-web-answers.mjs")
    environment("FINTRACK_WEBSITE", websiteFolder.get().asFile.absolutePath)

    inputs.dir(websiteFolder)
    inputs.dir(rootProject.file("tools"))
    outputs.dir(layout.buildDirectory.dir("web-answers"))
}

// The answers become test resources, read as /web-answers/<name>.json.
sourceSets.test {
    resources.srcDir(exportWebAnswers.map { layout.buildDirectory.dir("web-answers").get() })
}

tasks.test {
    // The tests read the website's made-up demo database, so both apps are checked on the same data,
    // and compare the app's own copies of the demo and the verses with the website's (WebsiteCopiesTest).
    val demoFolder = websiteFolder.get().dir("public/demo").asFile
    val appAssets = rootProject.file("app/src/main/assets")
    inputs.dir(appAssets)
    systemProperty("fintrack.demoDir", demoFolder.absolutePath)
    systemProperty("fintrack.appAssetsDir", appAssets.absolutePath)
}

/**
 * The app carries its own copies of the website's demo data and verse list (app/src/main/assets), so
 * it builds without the website. After either changes on main, run "gradlew updateAppCopies" to
 * refresh them; WebsiteCopiesTest fails until then, so they can't drift apart unnoticed.
 */
val updateAppDemo = tasks.register<Sync>("updateAppDemo") {
    dependsOn(fetchWebsite)
    from(websiteFolder.map { folder -> folder.dir("public/demo") })
    into(rootProject.file("app/src/main/assets/demo"))
}

val updateAppVerses = tasks.register<Copy>("updateAppVerses") {
    dependsOn(exportWebAnswers)
    from(layout.buildDirectory.file("web-answers/web-answers/verses.json"))
    into(rootProject.file("app/src/main/assets"))
}

tasks.register("updateAppCopies") {
    dependsOn(updateAppDemo, updateAppVerses)
}
