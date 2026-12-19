package com.example.automatic_piano_pico.importing

import com.example.automatic_piano_pico.library.ScoreSourceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoreFileScannerTest {
    @Test
    fun supportedExtensionsAreCaseInsensitiveAndCompoundJsonIsPreserved() {
        val result =
            ScoreFileScanner().scan(
                listOf(
                    file("one.PERFORMANCE.JSON"),
                    file("two.Json"),
                    file("three.MUSICXML"),
                    file("four.Xml"),
                    file("five.MXL"),
                    file("six.MID"),
                    file("seven.MiDi"),
                )
            )

        assertEquals(7, result.candidates.size)
        assertEquals(
            "performance.json",
            result.candidates.first { it.descriptor.name == "one.PERFORMANCE.JSON" }.extension,
        )
        assertEquals(
            listOf(
                ScoreSourceType.MXL,
                ScoreSourceType.MUSIC_XML,
                ScoreSourceType.PERFORMANCE_JSON,
                ScoreSourceType.MIDI,
                ScoreSourceType.MIDI,
                ScoreSourceType.MUSIC_XML,
                ScoreSourceType.PERFORMANCE_JSON,
            ),
            result.candidates.map { it.sourceType },
        )
    }

    @Test
    fun hiddenAndUnsupportedFilesAreIgnoredWithoutFailureTasks() {
        val result =
            ScoreFileScanner().scan(
                listOf(
                    file(".hidden.performance.json"),
                    file("cover.png"),
                    file("notes.txt"),
                    file("valid.json"),
                )
            )

        assertEquals(listOf("valid.json"), result.candidates.map { it.descriptor.name })
        assertEquals(3, result.ignoredCount)
        assertTrue(result.issues.isEmpty())
    }

    @Test
    fun oversizedFilesAndScanLimitReturnExplicitIssues() {
        val scanner = ScoreFileScanner(maxFileBytes = 10, maxFiles = 2)
        val result =
            scanner.scan(
                listOf(
                    file("a.json", 11),
                    file("b.json", 1),
                    file("c.musicxml", 1),
                    file("d.mid", 1),
                )
            )

        assertEquals(1, result.candidates.size)
        assertEquals(setOf("FILE_TOO_LARGE", "SCAN_FILE_LIMIT"), result.issues.map { it.code }.toSet())
        assertTrue(result.issues.first { it.code == "FILE_TOO_LARGE" }.message.contains("a.json"))
    }

    private fun file(
        name: String,
        size: Long = 1,
    ) =
        FolderFileDescriptor(
            documentUri = "content://scores/$name",
            name = name,
            mimeType = null,
            size = size,
            lastModified = 1,
        )
}
