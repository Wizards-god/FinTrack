// Checks the download checks against the website's own (web-answers/download-check.json): for a spread of
// good and bad downloads, the same problems in the same words.

package me.parjanya.fintrack.core

import me.parjanya.fintrack.core.data.problemsWithDownload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadCheckAnswersTest {
    private val web = WebAnswers.load("download-check.json")

    @Test
    fun `every download gets the same problems as on the website`() {
        for (scenario in web.list("scenarios").objects()) {
            val monthFiles = LinkedHashMap<String, String>()
            for ((name, file) in scenario.obj("files")) monthFiles[name] = file.toString()

            val actual = problemsWithDownload(scenario.obj("meta").toString(), monthFiles)
            assertEquals(scenario.text("name"), scenario.list("problems").texts(), actual)
        }
    }

    @Test
    fun `a file that is not JSON is a problem, not a crash`() {
        val problems = problemsWithDownload("""{"months":["2026-10"]}""", mapOf("txns-2026-10.json" to "{ cut off"))
        assertEquals(listOf("txns-2026-10.json can't be read"), problems)
    }

    @Test
    fun `the demo passes`() {
        val monthFiles = LinkedHashMap<String, String>()
        val meta = java.io.File(DemoDatabase.folder, "meta.json").readText(Charsets.UTF_8)
        for (file in DemoDatabase.folder.listFiles().orEmpty().sortedBy { it.name }) {
            if (file.name.startsWith("txns-")) monthFiles[file.name] = file.readText(Charsets.UTF_8)
        }
        assertTrue(monthFiles.isNotEmpty())
        assertEquals(emptyList<String>(), problemsWithDownload(meta, monthFiles))
    }
}