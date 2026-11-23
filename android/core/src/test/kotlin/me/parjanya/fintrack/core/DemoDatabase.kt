// Loads the website's made-up demo database (public/demo) for the tests, so the Android app and the
// website are checked on exactly the same data.

package me.parjanya.fintrack.core

import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.buildDatabase
import me.parjanya.fintrack.core.data.readRawDatabase
import java.io.File

object DemoDatabase {
    /** The folder holding the demo files. core/build.gradle.kts tells the tests where it is. */
    val folder: File by lazy {
        val path = System.getProperty("fintrack.demoDir") ?: error("The fintrack.demoDir system property isn't set.")
        File(path)
    }

    /** The demo database, built once and shared by every test. */
    val database: Database by lazy {
        val raw = readRawDatabase(DataSource.DEMO, fetchedAt = "2026-10-16T08:00:00Z") { fileName ->
            File(folder, fileName).takeIf { file -> file.isFile }?.readText(Charsets.UTF_8)
        }
        buildDatabase(raw)
    }
}
