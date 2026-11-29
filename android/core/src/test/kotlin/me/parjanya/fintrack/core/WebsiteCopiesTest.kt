// The app carries its own copies of two things from the website, so it builds without the website:
// the demo database (app/src/main/assets/demo) and the verse list (app/src/main/assets/verses.json).
// These tests fail as soon as either differs from the website's own (in public/), so the copies
// can't drift apart unnoticed. "gradlew updateAppCopies" refreshes them.

package me.parjanya.fintrack.core

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WebsiteCopiesTest {
    private val appAssets = File(System.getProperty("fintrack.appAssetsDir") ?: error("fintrack.appAssetsDir isn't set."))

    /** Reads a file as text with Windows line endings made plain, since git may change them on checkout. */
    private fun textOf(file: File): String = file.readText(Charsets.UTF_8).replace("\r\n", "\n")

    @Test
    fun `the app's demo is the website's demo`() {
        val websiteFiles = DemoDatabase.folder.listFiles().orEmpty().filter { file -> file.isFile }.sortedBy { file -> file.name }
        val appFiles = File(appAssets, "demo").listFiles().orEmpty().filter { file -> file.isFile }.sortedBy { file -> file.name }
        val hint = "Run gradlew updateAppCopies to refresh the app's copy."

        assertTrue("The website's demo folder is empty.", websiteFiles.isNotEmpty())
        assertEquals("The demo's files differ. $hint", websiteFiles.map { file -> file.name }, appFiles.map { file -> file.name })
        for ((websiteFile, appFile) in websiteFiles.zip(appFiles)) {
            assertEquals("${appFile.name} differs from the website's. $hint", textOf(websiteFile), textOf(appFile))
        }
    }

    @Test
    fun `the app's verses are the website's verses`() {
        val website = Json.parseToJsonElement(WebAnswers::class.java.getResource("/web-answers/verses.json")!!.readText())
        val app = Json.parseToJsonElement(textOf(File(appAssets, "verses.json")))
        assertEquals("assets/verses.json differs from the website's list. Run gradlew updateAppCopies.", website, app)
    }
}
