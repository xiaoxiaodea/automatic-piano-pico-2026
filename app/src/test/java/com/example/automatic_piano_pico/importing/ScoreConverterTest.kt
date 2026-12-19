package com.example.automatic_piano_pico.importing

import com.example.automatic_piano_pico.domain.PerformanceParser
import com.example.automatic_piano_pico.domain.PerformanceValidationException
import com.example.automatic_piano_pico.library.ScoreSourceType
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScoreConverterTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun validPerformanceJsonIsNormalizedAndRemainsStrictlyValid() = runBlocking {
        val source = source("valid.performance.json", resource("smoke.performance.json"))
        val output = temporaryFolder.newFolder("valid-output")
        val progress = mutableListOf<Int>()

        val result =
            PerformanceJsonImporter().convert(source, output) {
                progress += it
            } as ConversionResult.Ready

        val normalized = result.normalizedPerformanceFile.readText()
        val reparsed = PerformanceParser().parse(result.normalizedPerformanceFile.name, normalized)
        assertEquals("Smoke Test", reparsed.title)
        assertEquals(8, reparsed.notes.size)
        assertTrue(progress.contains(90))
    }

    @Test
    fun invalidPerformanceJsonKeepsTheFieldSpecificReason() {
        val source = source("invalid.performance.json", resource("invalid.performance.json"))

        val error =
            runCatching {
                runBlocking {
                    PerformanceJsonImporter().convert(
                        source,
                        temporaryFolder.newFolder("invalid-output"),
                    ) {}
                }
            }.exceptionOrNull()

        assertTrue(error is PerformanceValidationException)
        assertTrue(error?.message.orEmpty().contains("midi"))
    }

    @Test
    fun ordinaryJsonWithAnotherSchemaCannotEnterTheLibrary() {
        val source =
            source(
                "ordinary.json",
                """{"schema":"some-other-schema","version":1,"duration":1,"notes":[]}""",
            )

        val error =
            runCatching {
                runBlocking {
                    PerformanceJsonImporter().convert(
                        source,
                        temporaryFolder.newFolder("schema-output"),
                    ) {}
                }
            }.exceptionOrNull()

        assertTrue(error is PerformanceValidationException)
        assertTrue(error?.message.orEmpty().contains("root.schema"))
    }

    @Test
    fun noteLimitIsEnforcedWithAnExplicitMessage() {
        val source = source("too-many.json", resource("smoke.performance.json"))

        val error =
            runCatching {
                runBlocking {
                    PerformanceJsonImporter(maxNotes = 1).convert(
                        source,
                        temporaryFolder.newFolder("limit-output"),
                    ) {}
                }
            }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message.orEmpty().contains("1 note limit"))
    }

    @Test
    fun registryRoutesEveryPlayableTypeToAProductionConverter() {
        val registry =
            ScoreConverterRegistry(
                listOf(
                    PerformanceJsonImporter(),
                    MidiScoreConverter(),
                    MusicXmlScoreConverter(),
                )
            )

        assertTrue(registry.converterFor(ScoreSourceType.PERFORMANCE_JSON) is PerformanceJsonImporter)
        assertTrue(registry.converterFor(ScoreSourceType.MIDI) is MidiScoreConverter)
        assertTrue(registry.converterFor(ScoreSourceType.MUSIC_XML) is MusicXmlScoreConverter)
        assertTrue(registry.converterFor(ScoreSourceType.MXL) is MusicXmlScoreConverter)
        assertEquals("2.0.0", registry.converterFor(ScoreSourceType.MIDI).version)
        assertEquals("2.0.0", registry.converterFor(ScoreSourceType.MXL).version)
    }

    @Test
    fun converterRegistryCanUseATestOnlyFakeThroughTheProductionInterface() = runBlocking {
        val expected = ConversionResult.WaitingForConverter("test result")
        val fake =
            FakeScoreConverter(
                supportedType = ScoreSourceType.MIDI,
                result = expected,
            )
        val selected = ScoreConverterRegistry(listOf(fake)).converterFor(ScoreSourceType.MIDI)
        val output = temporaryFolder.newFolder("fake-output")
        val sourceFile = File(output, "source.mid").apply { writeText("MThd") }

        val actual =
            selected.convert(
                LocalScoreSource(
                    id = "fake",
                    originalName = sourceFile.name,
                    sourceType = ScoreSourceType.MIDI,
                    sourceHash = "0".repeat(64),
                    localFile = sourceFile,
                ),
                output,
            ) {}

        assertTrue(selected is FakeScoreConverter)
        assertEquals(expected, actual)
    }

    private fun source(
        name: String,
        json: String,
    ): LocalScoreSource {
        val file = temporaryFolder.newFile(name.replace('/', '_')).apply { writeText(json) }
        return LocalScoreSource(
            id = "source",
            originalName = name,
            sourceType = ScoreSourceType.PERFORMANCE_JSON,
            sourceHash = "0".repeat(64),
            localFile = file,
        )
    }

    private fun resource(name: String): String =
        requireNotNull(javaClass.classLoader?.getResource(name)) { "Missing test resource $name" }
            .readText()
}
