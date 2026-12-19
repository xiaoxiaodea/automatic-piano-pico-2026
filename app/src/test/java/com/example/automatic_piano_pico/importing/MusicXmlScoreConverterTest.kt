package com.example.automatic_piano_pico.importing

import com.example.automatic_piano_pico.domain.PerformanceEvent
import com.example.automatic_piano_pico.library.ScoreSourceType
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MusicXmlScoreConverterTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun minimalMusicXmlProducesGoldenSingleNoteFields() = runBlocking {
        val xml =
            ScoreTestFixtures.minimalMusicXml(
                """
                |<measure number="1">
                |  <attributes><divisions>1</divisions></attributes>
                |  <note><pitch><step>A</step><octave>4</octave></pitch><duration>1</duration></note>
                |</measure>
                """.trimMargin(),
                title = "Minimal Golden",
            )

        val result = convert(xml).performance

        assertEquals("Minimal Golden", result.title)
        assertEquals(1, result.notes.size)
        assertEquals(69, result.notes.single().midi)
        assertEquals(0.0, result.notes.single().start, EPSILON)
        assertEquals(0.5, result.notes.single().end, EPSILON)
        assertEquals(80, result.notes.single().velocity)
        assertEquals(0, result.notes.single().channel)
        assertEquals(2, result.version)
        assertTrue(result.events[0] is PerformanceEvent.NoteOn)
        assertEquals(0.0, result.events[0].time, EPSILON)
        assertTrue(result.events[1] is PerformanceEvent.NoteOff)
        assertEquals(0.5, result.events[1].time, EPSILON)
        assertEquals(0.5, result.duration, EPSILON)
    }

    @Test
    fun chordRestTieAndTempoProduceMusicalTiming() = runBlocking {
        val xml =
            ScoreTestFixtures.minimalMusicXml(
                """
                |<measure number="1">
                |  <attributes><divisions>2</divisions></attributes>
                |  <direction><sound tempo="120" dynamics="80"/></direction>
                |  <note><pitch><step>C</step><octave>4</octave></pitch><duration>2</duration><voice>1</voice><staff>1</staff><tie type="start"/></note>
                |  <note><chord/><pitch><step>E</step><octave>4</octave></pitch><duration>2</duration><voice>1</voice><staff>1</staff></note>
                |</measure>
                |<measure number="2">
                |  <direction><direction-type><metronome><beat-unit>quarter</beat-unit><per-minute>60</per-minute></metronome></direction-type></direction>
                |  <note><pitch><step>C</step><octave>4</octave></pitch><duration>2</duration><voice>1</voice><staff>1</staff><tie type="stop"/></note>
                |  <note><rest/><duration>2</duration></note>
                |</measure>
                """.trimMargin(),
            )

        val result = convert(xml)

        assertEquals("Generated Test Score", result.performance.title)
        assertEquals(2, result.performance.notes.size)
        val c = result.performance.notes.first { it.midi == 60 }
        val e = result.performance.notes.first { it.midi == 64 }
        assertEquals(0.0, c.start, EPSILON)
        assertEquals(1.5, c.end, EPSILON)
        assertEquals(0.0, e.start, EPSILON)
        assertEquals(0.5, e.end, EPSILON)
        assertEquals(72, c.velocity)
        assertEquals(listOf(120.0, 60.0), result.performance.tempos.map { it.bpm })
    }

    @Test
    fun backupAndForwardKeepVoicesAndStaffAtIndependentPositions() = runBlocking {
        val xml =
            ScoreTestFixtures.minimalMusicXml(
                """
                |<measure number="7">
                |  <attributes><divisions>4</divisions></attributes>
                |  <note><pitch><step>C</step><octave>5</octave></pitch><duration>8</duration><voice>1</voice><staff>1</staff></note>
                |  <backup><duration>8</duration></backup>
                |  <forward><duration>4</duration></forward>
                |  <note><pitch><step>C</step><octave>3</octave></pitch><duration>4</duration><voice>2</voice><staff>2</staff></note>
                |</measure>
                """.trimMargin(),
            )

        val result = convert(xml).performance

        assertEquals(2, result.notes.size)
        assertEquals(0.0, result.notes.first { it.midi == 72 }.start, EPSILON)
        assertEquals(0.5, result.notes.first { it.midi == 48 }.start, EPSILON)
        assertEquals(2, result.notes.first { it.midi == 48 }.staff)
        assertEquals(7, result.notes.first { it.midi == 48 }.measure)
    }

    @Test
    fun safeMxlLocatesContainerRootfile() = runBlocking {
        val xml =
            ScoreTestFixtures.minimalMusicXml(
                """
                |<measure number="1">
                |  <attributes><divisions>1</divisions></attributes>
                |  <note><pitch><step>A</step><octave>4</octave></pitch><duration>1</duration></note>
                |</measure>
                """.trimMargin(),
                title = "Safe Archive",
            )
        val mxl = temporaryFolder.newFile("safe.mxl")
        ScoreTestFixtures.writeMxl(mxl, xml)

        val result = convertFile(mxl, ScoreSourceType.MXL)

        assertEquals("Safe Archive", result.performance.title)
        assertEquals(listOf(69), result.performance.notes.map { it.midi })
    }

    @Test
    fun zipSlipAndExpandedLimitAreRejected() {
        val xml = ScoreTestFixtures.minimalMusicXml("<measure number=\"1\"/>")
        val unsafe = temporaryFolder.newFile("unsafe.mxl")
        ScoreTestFixtures.writeMxl(unsafe, xml, rootPath = "../score.musicxml")
        assertCode(unsafe, MxlArchiveLimits(), "MXL_UNSAFE_PATH")

        val absolute = temporaryFolder.newFile("absolute-path.mxl")
        ScoreTestFixtures.writeMxl(absolute, xml, rootPath = "/score.musicxml")
        assertCode(absolute, MxlArchiveLimits(), "MXL_UNSAFE_PATH")

        val oversized = temporaryFolder.newFile("oversized.mxl")
        ScoreTestFixtures.writeMxl(
            oversized,
            xml,
            extraEntries = listOf("payload.bin" to ByteArray(4_096)),
        )
        assertCode(
            oversized,
            MxlArchiveLimits(
                maxEntries = 8,
                maxEntryBytes = 8_192,
                maxTotalBytes = 2_000,
                maxContainerBytes = 1_000,
                maxCompressionRatio = 10_000,
            ),
            "MXL_TOTAL_TOO_LARGE",
        )

        val tooManyEntries = temporaryFolder.newFile("too-many-entries.mxl")
        ScoreTestFixtures.writeMxl(
            tooManyEntries,
            xml,
            extraEntries =
                (1..4).map { index ->
                    "extra-$index.bin" to byteArrayOf(index.toByte())
                },
        )
        assertCode(
            tooManyEntries,
            MxlArchiveLimits(maxEntries = 5),
            "MXL_ENTRY_LIMIT",
        )
    }

    @Test
    fun unsupportedMxlMediaTypeAndInvalidDirectionOffsetAreRejected() {
        val xml =
            ScoreTestFixtures.minimalMusicXml(
                """
                |<measure number="1">
                |  <attributes><divisions>1</divisions></attributes>
                |  <note><pitch><step>C</step><octave>4</octave></pitch><duration>1</duration></note>
                |</measure>
                """.trimMargin()
            )
        val unsupported = temporaryFolder.newFile("unsupported-media.mxl")
        ScoreTestFixtures.writeMxl(unsupported, xml, mediaType = "application/octet-stream")
        assertCode(unsupported, MxlArchiveLimits(), "MXL_UNSUPPORTED_MEDIA_TYPE")

        val fakeContainer = temporaryFolder.newFile("fake-container.mxl")
        ScoreTestFixtures.writeMxl(
            fakeContainer,
            xml,
            containerNamespace = "https://example.invalid/not-mxl",
        )
        assertCode(fakeContainer, MxlArchiveLimits(), "MXL_INVALID_CONTAINER")

        val missingRootfile = temporaryFolder.newFile("missing-rootfile.mxl")
        ScoreTestFixtures.writeMxl(
            missingRootfile,
            xml,
            includeRootFile = false,
        )
        assertCode(missingRootfile, MxlArchiveLimits(), "MXL_MISSING_ROOTFILE")

        val missingContainer = temporaryFolder.newFile("missing-container.mxl")
        ScoreTestFixtures.writeZip(
            missingContainer,
            listOf("score.musicxml" to xml.toByteArray(Charsets.UTF_8)),
        )
        assertCode(missingContainer, MxlArchiveLimits(), "MXL_MISSING_CONTAINER")

        val invalidOffset =
            ScoreTestFixtures.minimalMusicXml(
                """
                |<measure number="1">
                |  <attributes><divisions>1</divisions></attributes>
                |  <direction><offset>not-a-number</offset><sound tempo="120"/></direction>
                |</measure>
                """.trimMargin()
            )
        assertXmlCode(invalidOffset, "MUSICXML_INVALID_OFFSET")
    }

    @Test
    fun repeatTimesAndVoltaExpandToDeterministicPlaybackOrder() = runBlocking {
        val repeat =
            ScoreTestFixtures.minimalMusicXml(
                """
                |<measure number="1">
                |  <attributes><divisions>1</divisions></attributes>
                |  <barline location="left"><repeat direction="forward"/></barline>
                |  <note><pitch><step>C</step><octave>4</octave></pitch><duration>1</duration></note>
                |</measure>
                |<measure number="2">
                |  <note><pitch><step>D</step><octave>4</octave></pitch><duration>1</duration></note>
                |  <barline location="right"><repeat direction="backward" times="3"/></barline>
                |</measure>
                """.trimMargin()
            )
        assertEquals(
            listOf(60, 62, 60, 62, 60, 62),
            convert(repeat).performance.notes.map { it.midi },
        )

        val volta =
            ScoreTestFixtures.minimalMusicXml(
                """
                |<measure number="1">
                |  <attributes><divisions>1</divisions></attributes>
                |  <barline location="left"><repeat direction="forward"/></barline>
                |  <note><pitch><step>C</step><octave>4</octave></pitch><duration>1</duration></note>
                |</measure>
                |<measure number="2">
                |  <barline location="left"><ending number="1" type="start"/></barline>
                |  <note><pitch><step>D</step><octave>4</octave></pitch><duration>1</duration></note>
                |  <barline location="right"><ending number="1" type="stop"/><repeat direction="backward"/></barline>
                |</measure>
                |<measure number="3">
                |  <barline location="left"><ending number="2" type="start"/></barline>
                |  <note><pitch><step>E</step><octave>4</octave></pitch><duration>1</duration></note>
                |  <barline location="right"><ending number="2" type="discontinue"/></barline>
                |</measure>
                """.trimMargin()
            )
        assertEquals(
            listOf(60, 62, 60, 64),
            convert(volta).performance.notes.map { it.midi },
        )
    }

    @Test
    fun nestedRepeatsRemainBoundedAndDeterministic() = runBlocking {
        val xml =
            ScoreTestFixtures.minimalMusicXml(
                """
                |<measure number="1">
                |  <attributes><divisions>1</divisions></attributes>
                |  <barline><repeat direction="forward"/></barline>
                |  <note><pitch><step>C</step><octave>4</octave></pitch><duration>1</duration></note>
                |</measure>
                |<measure number="2">
                |  <barline><repeat direction="forward"/></barline>
                |  <note><pitch><step>D</step><octave>4</octave></pitch><duration>1</duration></note>
                |</measure>
                |<measure number="3">
                |  <note><pitch><step>E</step><octave>4</octave></pitch><duration>1</duration></note>
                |  <barline><repeat direction="backward"/></barline>
                |</measure>
                |<measure number="4">
                |  <note><pitch><step>F</step><octave>4</octave></pitch><duration>1</duration></note>
                |  <barline><repeat direction="backward"/></barline>
                |</measure>
                """.trimMargin()
            )

        assertEquals(
            listOf(60, 62, 64, 62, 64, 65, 60, 62, 64, 62, 64, 65),
            convert(xml).performance.notes.map { it.midi },
        )
    }

    @Test
    fun daCapoAlFineAndDalSegnoAlCodaFollowDeclaredMarkers() = runBlocking {
        val dc =
            ScoreTestFixtures.minimalMusicXml(
                """
                |<measure number="1">
                |  <attributes><divisions>1</divisions></attributes>
                |  <note><pitch><step>C</step><octave>4</octave></pitch><duration>1</duration></note>
                |</measure>
                |<measure number="2">
                |  <direction><direction-type><words>Fine</words></direction-type></direction>
                |  <note><pitch><step>D</step><octave>4</octave></pitch><duration>1</duration></note>
                |</measure>
                |<measure number="3">
                |  <direction><direction-type><words>D.C. al Fine</words></direction-type></direction>
                |  <note><pitch><step>E</step><octave>4</octave></pitch><duration>1</duration></note>
                |</measure>
                """.trimMargin()
            )
        assertEquals(
            listOf(60, 62, 64, 60, 62),
            convert(dc).performance.notes.map { it.midi },
        )

        val ds =
            ScoreTestFixtures.minimalMusicXml(
                """
                |<measure number="1">
                |  <attributes><divisions>1</divisions></attributes>
                |  <note><pitch><step>C</step><octave>4</octave></pitch><duration>1</duration></note>
                |</measure>
                |<measure number="2">
                |  <direction><direction-type><segno/></direction-type></direction>
                |  <note><pitch><step>D</step><octave>4</octave></pitch><duration>1</duration></note>
                |</measure>
                |<measure number="3">
                |  <direction><direction-type><words>To Coda</words></direction-type></direction>
                |  <note><pitch><step>E</step><octave>4</octave></pitch><duration>1</duration></note>
                |</measure>
                |<measure number="4">
                |  <direction><sound dalsegno="default" tocoda="default"/></direction>
                |  <note><pitch><step>F</step><octave>4</octave></pitch><duration>1</duration></note>
                |</measure>
                |<measure number="5">
                |  <direction><direction-type><coda/></direction-type></direction>
                |  <note><pitch><step>G</step><octave>4</octave></pitch><duration>1</duration></note>
                |</measure>
                """.trimMargin()
            )
        assertEquals(
            listOf(60, 62, 64, 65, 62, 64, 67),
            convert(ds).performance.notes.map { it.midi },
        )
    }

    @Test
    fun tupletsGraceAndBasicOrnamentsUseDocumentedDeterministicTiming() = runBlocking {
        val xml =
            ScoreTestFixtures.minimalMusicXml(
                """
                |<measure number="1">
                |  <attributes><divisions>3</divisions></attributes>
                |  <note>
                |    <pitch><step>C</step><octave>4</octave></pitch><duration>1</duration>
                |    <time-modification><actual-notes>3</actual-notes><normal-notes>2</normal-notes></time-modification>
                |  </note>
                |  <note>
                |    <pitch><step>D</step><octave>4</octave></pitch><duration>1</duration>
                |    <time-modification><actual-notes>3</actual-notes><normal-notes>2</normal-notes></time-modification>
                |  </note>
                |  <note>
                |    <pitch><step>E</step><octave>4</octave></pitch><duration>1</duration>
                |    <time-modification><actual-notes>3</actual-notes><normal-notes>2</normal-notes></time-modification>
                |  </note>
                |</measure>
                |<measure number="2">
                |  <note><grace slash="yes"/><pitch><step>F</step><octave>4</octave></pitch></note>
                |  <note><pitch><step>G</step><octave>4</octave></pitch><duration>3</duration></note>
                |  <note>
                |    <pitch><step>A</step><octave>4</octave></pitch><duration>3</duration>
                |    <notations><ornaments><mordent/></ornaments></notations>
                |  </note>
                |</measure>
                """.trimMargin()
            )

        val result = convert(xml).performance

        assertEquals(listOf(60, 62, 64), result.notes.take(3).map { it.midi })
        assertEquals(1.0 / 6.0, result.notes[0].duration, EPSILON)
        val grace = result.notes.first { it.midi == 65 }
        val principal = result.notes.first { it.midi == 67 }
        assertEquals(0.0625, grace.duration, EPSILON)
        assertEquals(grace.end, principal.start, EPSILON)
        assertEquals(listOf(69, 68, 69), result.notes.takeLast(3).map { it.midi })
        val ornamentDurations = result.notes.takeLast(3).map { it.duration }
        assertTrue(
            ornamentDurations.all {
                kotlin.math.abs(it - ornamentDurations.first()) < EPSILON
            }
        )
    }

    @Test
    fun everySupportedBasicOrnamentHasAnExactChromaticPattern() = runBlocking {
        val xml =
            ScoreTestFixtures.minimalMusicXml(
                """
                |<measure number="1">
                |  <attributes><divisions>4</divisions></attributes>
                |  <note><pitch><step>C</step><octave>4</octave></pitch><duration>4</duration><notations><ornaments><trill-mark/></ornaments></notations></note>
                |  <note><pitch><step>D</step><octave>4</octave></pitch><duration>4</duration><notations><ornaments><mordent/></ornaments></notations></note>
                |  <note><pitch><step>E</step><octave>4</octave></pitch><duration>4</duration><notations><ornaments><inverted-mordent/></ornaments></notations></note>
                |  <note><pitch><step>F</step><octave>4</octave></pitch><duration>4</duration><notations><ornaments><turn/></ornaments></notations></note>
                |  <note><pitch><step>G</step><octave>4</octave></pitch><duration>4</duration><notations><ornaments><inverted-turn/></ornaments></notations></note>
                |</measure>
                """.trimMargin()
            )

        val result = convert(xml).performance

        assertEquals(
            listOf(
                60, 61, 60, 61, 60, 61, 60, 61,
                62, 61, 62,
                64, 65, 64,
                66, 65, 64, 65,
                66, 67, 68, 67,
            ),
            result.notes.map { it.midi },
        )
        assertTrue(result.notes.all { it.channel == 0 })
        assertEquals(2.5, result.duration, EPSILON)
    }

    @Test
    fun repeatAndNavigationExpansionBombsFailAtHardLimits() {
        val nestedRepeatMeasures =
            buildString {
                repeat(4) { index ->
                    append(
                        """
                        <measure number="${index + 1}">
                          ${if (index == 0) "<attributes><divisions>1</divisions></attributes>" else ""}
                          <barline><repeat direction="forward"/></barline>
                          <note><pitch><step>C</step><octave>4</octave></pitch><duration>1</duration></note>
                        </measure>
                        """.trimIndent()
                    )
                }
                repeat(4) { index ->
                    append(
                        """
                        <measure number="${index + 5}">
                          <note><pitch><step>D</step><octave>4</octave></pitch><duration>1</duration></note>
                          <barline><repeat direction="backward" times="16"/></barline>
                        </measure>
                        """.trimIndent()
                    )
                }
            }
        assertXmlCode(
            ScoreTestFixtures.minimalMusicXml(nestedRepeatMeasures),
            "MUSICXML_EXPANDED_MEASURE_LIMIT",
        )

        val navigationMeasures =
            buildString {
                repeat(17) { index ->
                    append(
                        """
                        <measure number="${index + 1}">
                          ${if (index == 0) "<attributes><divisions>1</divisions></attributes>" else ""}
                          <direction><direction-type><words>D.C.</words></direction-type></direction>
                          <note><pitch><step>E</step><octave>4</octave></pitch><duration>1</duration></note>
                        </measure>
                        """.trimIndent()
                    )
                }
            }
        assertXmlCode(
            ScoreTestFixtures.minimalMusicXml(navigationMeasures),
            "MUSICXML_NAVIGATION_LOOP",
        )
    }

    @Test
    fun ambiguousOrnamentDecorationAndVoltaWithoutRepeatAreRejected() {
        val accidentalOrnament =
            ScoreTestFixtures.minimalMusicXml(
                """
                |<measure number="1">
                |  <attributes><divisions>1</divisions></attributes>
                |  <note><pitch><step>C</step><octave>4</octave></pitch><duration>1</duration><notations><ornaments><trill-mark/><accidental-mark>sharp</accidental-mark></ornaments></notations></note>
                |</measure>
                """.trimMargin()
            )
        assertXmlCode(accidentalOrnament, "MUSICXML_UNSUPPORTED_ORNAMENT")

        val orphanEnding =
            ScoreTestFixtures.minimalMusicXml(
                """
                |<measure number="1">
                |  <attributes><divisions>1</divisions></attributes>
                |  <barline><ending number="1" type="start"/></barline>
                |  <note><pitch><step>C</step><octave>4</octave></pitch><duration>1</duration></note>
                |  <barline><ending number="1" type="stop"/></barline>
                |</measure>
                """.trimMargin()
            )
        assertXmlCode(orphanEnding, "MUSICXML_ENDING_WITHOUT_REPEAT")
    }

    @Test
    fun invalidExpansionAndUnsupportedPitchStructuresFailWithContext() {
        val excessiveRepeat =
            ScoreTestFixtures.minimalMusicXml(
                """
                |<measure number="1">
                |  <attributes><divisions>1</divisions></attributes>
                |  <barline><repeat direction="forward"/></barline>
                |  <note><pitch><step>C</step><octave>4</octave></pitch><duration>1</duration></note>
                |  <barline><repeat direction="backward" times="17"/></barline>
                |</measure>
                """.trimMargin()
            )
        assertXmlCode(excessiveRepeat, "MUSICXML_REPEAT_TIMES")

        val microtone =
            ScoreTestFixtures.minimalMusicXml(
                """
                |<measure number="1">
                |  <attributes><divisions>1</divisions></attributes>
                |  <note><pitch><step>C</step><alter>0.5</alter><octave>4</octave></pitch><duration>1</duration></note>
                |</measure>
                """.trimMargin()
            )
        assertXmlCode(microtone, "MUSICXML_MICROTONE_UNSUPPORTED")

        val missingSegno =
            ScoreTestFixtures.minimalMusicXml(
                """
                |<measure number="1">
                |  <attributes><divisions>1</divisions></attributes>
                |  <direction><direction-type><words>D.S. al Fine</words></direction-type></direction>
                |  <note><pitch><step>C</step><octave>4</octave></pitch><duration>1</duration></note>
                |</measure>
                """.trimMargin()
            )
        assertXmlCode(missingSegno, "MUSICXML_MISSING_SEGNO")
    }

    @Test
    fun doctypeAndExternalEntityAreRejected() {
        val xml =
            """
            |<?xml version="1.0"?>
            |<!DOCTYPE score-partwise [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
            |<score-partwise><part-list/><part id="P1">&xxe;</part></score-partwise>
            """.trimMargin()
        assertXmlCode(xml, "MUSICXML_DOCTYPE_FORBIDDEN")

        val xinclude =
            """
            |<?xml version="1.0"?>
            |<score-partwise xmlns:xi="http://www.w3.org/2001/XInclude">
            |  <part-list/>
            |  <xi:include href="https://example.invalid/external.musicxml"/>
            |  <part id="P1"/>
            |</score-partwise>
            """.trimMargin()
        assertXmlCode(xinclude, "MUSICXML_XINCLUDE_FORBIDDEN")
    }

    private suspend fun convert(xml: String): ConversionResult.Ready {
        val file = temporaryFolder.newFile("score-${System.nanoTime()}.musicxml")
        file.writeText(xml)
        return convertFile(file, ScoreSourceType.MUSIC_XML)
    }

    private suspend fun convertFile(
        file: File,
        type: ScoreSourceType,
        limits: MxlArchiveLimits = MxlArchiveLimits(),
    ): ConversionResult.Ready =
        MusicXmlScoreConverter(limits).convert(
            LocalScoreSource("source", file.name, type, "0".repeat(64), file),
            temporaryFolder.newFolder("xml-output-${System.nanoTime()}"),
        ) {} as ConversionResult.Ready

    private fun assertXmlCode(
        xml: String,
        code: String,
    ) {
        val error = runCatching { runBlocking { convert(xml) } }.exceptionOrNull()
        assertTrue(error is ScoreConversionException)
        assertEquals(code, (error as ScoreConversionException).code)
    }

    private fun assertCode(
        file: File,
        limits: MxlArchiveLimits,
        code: String,
    ) {
        val error =
            runCatching {
                runBlocking { convertFile(file, ScoreSourceType.MXL, limits) }
            }.exceptionOrNull()
        assertTrue(error is ScoreConversionException)
        assertEquals(code, (error as ScoreConversionException).code)
    }

    private companion object {
        const val EPSILON = 0.000_001
    }
}
