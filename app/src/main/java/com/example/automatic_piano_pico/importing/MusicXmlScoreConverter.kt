package com.example.automatic_piano_pico.importing

import com.example.automatic_piano_pico.domain.Hand
import com.example.automatic_piano_pico.domain.NoteEndEvent
import com.example.automatic_piano_pico.domain.Performance
import com.example.automatic_piano_pico.domain.PerformanceGenerator
import com.example.automatic_piano_pico.domain.PerformanceNote
import com.example.automatic_piano_pico.domain.PerformanceSource
import com.example.automatic_piano_pico.domain.PerformanceValidator
import com.example.automatic_piano_pico.domain.TempoPoint
import com.example.automatic_piano_pico.library.ImportLimits
import com.example.automatic_piano_pico.library.ScoreSourceType
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource

class MusicXmlScoreConverter(
    private val archiveLimits: MxlArchiveLimits = MxlArchiveLimits(),
) : ScoreConverter {
    override val name: String = NAME
    override val version: String = VERSION

    override fun supports(sourceType: ScoreSourceType): Boolean =
        sourceType == ScoreSourceType.MUSIC_XML || sourceType == ScoreSourceType.MXL

    override suspend fun convert(
        source: LocalScoreSource,
        outputDirectory: File,
        onProgress: suspend (Int) -> Unit,
    ): ConversionResult {
        val coroutineContext = currentCoroutineContext()
        val cancellationCheck = { coroutineContext.ensureActive() }
        onProgress(45)
        val xml =
            when (source.sourceType) {
                ScoreSourceType.MXL ->
                    SecureMxlReader(archiveLimits, cancellationCheck).read(source.localFile)
                ScoreSourceType.MUSIC_XML ->
                    readBounded(
                        source.localFile,
                        ImportLimits.MAX_INPUT_FILE_BYTES,
                        cancellationCheck,
                    )
                else ->
                    throw ScoreConversionException(
                        "MUSICXML_SOURCE_TYPE",
                        "Unsupported MusicXML source type ${source.sourceType.storageValue}",
                    )
            }
        coroutineContext.ensureActive()
        onProgress(60)
        val parsed = MusicXmlParser(cancellationCheck).parse(source.originalName, xml)
        coroutineContext.ensureActive()
        onProgress(76)
        val performance = parsed.toPerformance(source, cancellationCheck)
        onProgress(86)
        val result =
            normalizeAndValidate(
                performance,
                outputDirectory,
                parsed.diagnostics,
                cancellationCheck,
            )
        onProgress(90)
        return result
    }

    companion object {
        const val NAME = "automatic-piano-musicxml"
        const val VERSION = "2.0.0"
    }
}

data class MxlArchiveLimits(
    val maxEntries: Int = 128,
    val maxEntryBytes: Long = 50L * 1024L * 1024L,
    val maxTotalBytes: Long = 64L * 1024L * 1024L,
    val maxContainerBytes: Long = 1L * 1024L * 1024L,
    val maxCompressionRatio: Long = 100L,
)

private class SecureMxlReader(
    private val limits: MxlArchiveLimits,
    private val cancellationCheck: () -> Unit,
) {
    fun read(file: File): ByteArray {
        if (file.length() > ImportLimits.MAX_INPUT_FILE_BYTES) {
            fail("MXL_FILE_TOO_LARGE", "MXL exceeds the input size limit")
        }
        try {
            validateActualContent(file)
            ZipFile(file).use { zip ->
                val entries = zip.entries().toList()
                if (entries.size !in 1..limits.maxEntries) {
                    fail("MXL_ENTRY_LIMIT", "MXL entry count is outside 1..${limits.maxEntries}")
                }
                val names = mutableSetOf<String>()
                var declaredTotal = 0L
                entries.forEach { entry ->
                    cancellationCheck()
                    validateEntryName(entry.name)
                    if (!names.add(entry.name)) {
                        fail("MXL_DUPLICATE_ENTRY", "MXL contains duplicate entry '${entry.name}'")
                    }
                    if (!entry.isDirectory) {
                        val size = entry.size
                        val compressed = entry.compressedSize
                        if (size > limits.maxEntryBytes) {
                            fail("MXL_ENTRY_TOO_LARGE", "MXL entry '${entry.name}' is too large")
                        }
                        if (size >= 0) {
                            declaredTotal = checkedAdd(declaredTotal, size)
                            if (declaredTotal > limits.maxTotalBytes) {
                                fail("MXL_TOTAL_TOO_LARGE", "MXL expanded content is too large")
                            }
                            if (size > 0 && compressed <= 0) {
                                fail(
                                    "MXL_SUSPICIOUS_COMPRESSION",
                                    "MXL entry '${entry.name}' has an invalid compressed size",
                                )
                            }
                            if (
                                size > 0 &&
                                    compressed > 0 &&
                                    size.toDouble() / compressed.toDouble() >
                                        limits.maxCompressionRatio.toDouble()
                            ) {
                                fail(
                                    "MXL_COMPRESSION_RATIO",
                                    "MXL entry '${entry.name}' exceeds the compression-ratio limit",
                                )
                            }
                        }
                    }
                }
                val containerEntry =
                    zip.getEntry(CONTAINER_PATH)
                        ?: fail("MXL_MISSING_CONTAINER", "MXL is missing $CONTAINER_PATH")
                if (containerEntry.isDirectory) {
                    fail("MXL_INVALID_CONTAINER", "$CONTAINER_PATH must be a file")
                }
                val containerBytes =
                    zip.getInputStream(containerEntry).use {
                        readBounded(
                            it,
                            limits.maxContainerBytes,
                            "MXL_CONTAINER_TOO_LARGE",
                            cancellationCheck,
                        )
                    }
                val container =
                    SecureXml.parse("$CONTAINER_PATH", containerBytes)
                val containerRoot = container.documentElement
                if (
                    containerRoot.localTag() != "container" ||
                        containerRoot.namespaceURI != CONTAINER_NAMESPACE
                ) {
                    fail(
                        "MXL_INVALID_CONTAINER",
                        "MXL container must use the standard <container> namespace",
                    )
                }
                val rootfiles =
                    containerRoot.childElements("rootfiles").singleOrNull()
                        ?.childElements("rootfile")
                        ?: fail(
                            "MXL_INVALID_CONTAINER",
                            "MXL container must contain exactly one <rootfiles> element",
                        )
                if (rootfiles.size != 1) {
                    fail(
                        "MXL_INVALID_CONTAINER",
                        "MXL container must declare exactly one rootfile",
                    )
                }
                val rootPath = rootfiles.single().getAttribute("full-path").trim()
                validateEntryName(rootPath)
                rootfiles.single().getAttribute("media-type").trim()
                    .takeIf { it.isNotEmpty() }
                    ?.let { mediaType ->
                        if (mediaType !in SUPPORTED_ROOT_MEDIA_TYPES) {
                            fail(
                                "MXL_UNSUPPORTED_MEDIA_TYPE",
                                "MXL rootfile media type '$mediaType' is unsupported",
                            )
                        }
                    }
                if (rootPath.equals(CONTAINER_PATH, ignoreCase = true)) {
                    fail("MXL_INVALID_ROOTFILE", "MXL rootfile cannot be the container document")
                }
                val rootEntry =
                    zip.getEntry(rootPath)
                        ?: fail(
                            "MXL_MISSING_ROOTFILE",
                            "MXL rootfile '$rootPath' does not exist",
                        )
                if (rootEntry.isDirectory) {
                    fail("MXL_INVALID_ROOTFILE", "MXL rootfile must be a file")
                }
                return zip.getInputStream(rootEntry).use {
                    readBounded(
                        it,
                        limits.maxEntryBytes,
                        "MXL_ROOTFILE_TOO_LARGE",
                        cancellationCheck,
                    )
                }
            }
        } catch (error: ScoreConversionException) {
            throw error
        } catch (error: ZipException) {
            throw ScoreConversionException("MXL_INVALID_ZIP", "Invalid MXL ZIP: ${error.message}", error)
        } catch (error: java.io.IOException) {
            throw ScoreConversionException("MXL_IO", "Unable to read MXL: ${error.message}", error)
        }
    }

    private fun validateActualContent(file: File) {
        var entryCount = 0
        var total = 0L
        ZipInputStream(file.inputStream().buffered()).use { input ->
            while (true) {
                cancellationCheck()
                val entry = input.nextEntry ?: break
                entryCount += 1
                if (entryCount > limits.maxEntries) {
                    fail("MXL_ENTRY_LIMIT", "MXL exceeds the ${limits.maxEntries} entry limit")
                }
                validateEntryName(entry.name)
                if (!entry.isDirectory) {
                    var entryBytes = 0L
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        cancellationCheck()
                        val count = input.read(buffer)
                        if (count < 0) break
                        entryBytes = checkedAdd(entryBytes, count.toLong())
                        total = checkedAdd(total, count.toLong())
                        if (entryBytes > limits.maxEntryBytes) {
                            fail("MXL_ENTRY_TOO_LARGE", "MXL entry '${entry.name}' is too large")
                        }
                        if (total > limits.maxTotalBytes) {
                            fail("MXL_TOTAL_TOO_LARGE", "MXL expanded content is too large")
                        }
                    }
                }
                input.closeEntry()
            }
        }
        if (entryCount == 0) fail("MXL_EMPTY", "MXL archive is empty")
    }

    private fun validateEntryName(name: String) {
        val normalized = name.removeSuffix("/")
        if (
            normalized.isBlank() ||
                normalized.startsWith("/") ||
                normalized.startsWith("\\") ||
                Regex("^[A-Za-z]:").containsMatchIn(normalized) ||
                '\\' in normalized ||
                normalized.split('/').any { it == ".." || it.isEmpty() }
        ) {
            fail("MXL_UNSAFE_PATH", "MXL contains unsafe entry path '$name'")
        }
    }

    private fun checkedAdd(
        left: Long,
        right: Long,
    ): Long {
        if (right < 0 || left > Long.MAX_VALUE - right) {
            fail("MXL_SIZE_OVERFLOW", "MXL expanded size overflow")
        }
        return left + right
    }

    private fun fail(
        code: String,
        message: String,
    ): Nothing = throw ScoreConversionException(code, message)

    private companion object {
        const val CONTAINER_PATH = "META-INF/container.xml"
        const val CONTAINER_NAMESPACE = "urn:oasis:names:tc:opendocument:xmlns:container"
        val SUPPORTED_ROOT_MEDIA_TYPES =
            setOf(
                "application/vnd.recordare.musicxml+xml",
                "application/xml",
                "text/xml",
            )
    }
}

private object SecureXml {
    fun parse(
        name: String,
        bytes: ByteArray,
    ): Document {
        try {
            rejectForbiddenDeclarations(name, bytes)
            val factory = DocumentBuilderFactory.newInstance()
            factory.isNamespaceAware = true
            runCatching { factory.isXIncludeAware = false }
            runCatching { factory.isExpandEntityReferences = false }
            setFeatureIfSupported(
                factory,
                "http://apache.org/xml/features/disallow-doctype-decl",
                true,
            )
            setFeatureIfSupported(
                factory,
                "http://xml.org/sax/features/external-general-entities",
                false,
            )
            setFeatureIfSupported(
                factory,
                "http://xml.org/sax/features/external-parameter-entities",
                false,
            )
            setFeatureIfSupported(
                factory,
                "http://apache.org/xml/features/nonvalidating/load-external-dtd",
                false,
            )
            runCatching { factory.setAttribute(ACCESS_EXTERNAL_DTD_PROPERTY, "") }
            runCatching { factory.setAttribute(ACCESS_EXTERNAL_SCHEMA_PROPERTY, "") }
            val builder = factory.newDocumentBuilder()
            builder.setEntityResolver { _, _ ->
                throw ScoreConversionException(
                    "MUSICXML_EXTERNAL_ENTITY",
                    "$name: external entities are forbidden",
                )
            }
            val document = builder.parse(InputSource(ByteArrayInputStream(bytes)))
            if (document.doctype != null) {
                throw ScoreConversionException(
                    "MUSICXML_DOCTYPE_FORBIDDEN",
                    "$name: DOCTYPE and entity declarations are forbidden",
                )
            }
            if (
                document.getElementsByTagNameNS(
                    "http://www.w3.org/2001/XInclude",
                    "*",
                ).length > 0
            ) {
                throw ScoreConversionException(
                    "MUSICXML_XINCLUDE_FORBIDDEN",
                    "$name: XInclude is forbidden",
                )
            }
            return document
        } catch (error: ScoreConversionException) {
            throw error
        } catch (error: Exception) {
            throw ScoreConversionException(
                "MUSICXML_INVALID_XML",
                "$name: invalid or unsafe XML: ${error.message}",
                error,
            )
        }
    }

    private fun rejectForbiddenDeclarations(
        name: String,
        bytes: ByteArray,
    ) {
        if (
            bytes.containsEncoded("<!DOCTYPE") ||
                bytes.containsEncoded("<!ENTITY")
        ) {
            throw ScoreConversionException(
                "MUSICXML_DOCTYPE_FORBIDDEN",
                "$name: DOCTYPE and entity declarations are forbidden",
            )
        }
    }

    private fun setFeatureIfSupported(
        factory: DocumentBuilderFactory,
        name: String,
        enabled: Boolean,
    ) {
        // Android's platform DocumentBuilderFactory only recognizes namespace and validation
        // features. The declaration preflight and resolver above remain authoritative there.
        runCatching { factory.setFeature(name, enabled) }
    }

    private fun ByteArray.containsEncoded(token: String): Boolean {
        val codePoints = token.map { it.code }
        val zero = 0.toByte()
        val prefix = take(4).map { it.toInt() and 0xff }
        val pattern =
            when {
                prefix.hasPrefix(0x00, 0x00, 0xfe, 0xff) ||
                    prefix.hasPrefix(0x00, 0x00, 0x00, 0x3c) ->
                    codePoints.flatMap { listOf(zero, zero, zero, it.toByte()) }.toByteArray()
                prefix.hasPrefix(0xff, 0xfe, 0x00, 0x00) ||
                    prefix.hasPrefix(0x3c, 0x00, 0x00, 0x00) ->
                    codePoints.flatMap { listOf(it.toByte(), zero, zero, zero) }.toByteArray()
                prefix.hasPrefix(0xfe, 0xff) ||
                    prefix.hasPrefix(0x00, 0x3c, 0x00, 0x3f) ->
                    codePoints.flatMap { listOf(zero, it.toByte()) }.toByteArray()
                prefix.hasPrefix(0xff, 0xfe) ||
                    prefix.hasPrefix(0x3c, 0x00, 0x3f, 0x00) ->
                    codePoints.flatMap { listOf(it.toByte(), zero) }.toByteArray()
                else -> codePoints.map { it.toByte() }.toByteArray()
            }
        return containsSubsequence(pattern)
    }

    private fun List<Int>.hasPrefix(vararg expected: Int): Boolean =
        size >= expected.size && expected.indices.all { index -> this[index] == expected[index] }

    private fun ByteArray.containsSubsequence(pattern: ByteArray): Boolean {
        if (pattern.isEmpty() || pattern.size > size) return false
        for (start in 0..size - pattern.size) {
            var matched = true
            for (offset in pattern.indices) {
                if (this[start + offset] != pattern[offset]) {
                    matched = false
                    break
                }
            }
            if (matched) return true
        }
        return false
    }
}

private data class XmlTempo(
    val beat: Double,
    val bpm: Double,
    val order: Int,
)

private data class XmlNoteDraft(
    val startBeat: Double,
    var endBeat: Double,
    val midi: Int,
    val velocity: Int,
    val measure: Int,
    val staff: Int,
    val voice: String,
    val partOrder: Int,
    val order: Int,
)

private data class ParsedMusicXml(
    val title: String,
    val tempos: List<XmlTempo>,
    val notes: List<XmlNoteDraft>,
    val measureCount: Int,
    val diagnostics: List<ConversionDiagnostic>,
) {
    fun toPerformance(
        source: LocalScoreSource,
        cancellationCheck: () -> Unit,
    ): Performance {
        val tempoMap = XmlTempoMap(tempos)
        val drafts =
            notes.sortedWith(
                compareBy<XmlNoteDraft> { it.startBeat }
                    .thenBy { it.partOrder }
                    .thenBy { it.order }
                    .thenBy { it.midi }
            )
        if (drafts.size > ImportLimits.MAX_PERFORMANCE_NOTES) {
            throw ScoreConversionException(
                "MUSICXML_NOTE_LIMIT",
                "MusicXML exceeds the ${ImportLimits.MAX_PERFORMANCE_NOTES} note limit",
            )
        }
        val performanceNotes =
            drafts.mapIndexed { id, note ->
                if (id and 0x3ff == 0) cancellationCheck()
                val start = tempoMap.secondsAt(note.startBeat)
                val end = tempoMap.secondsAt(note.endBeat)
                val hand = if (note.staff == 2 || note.midi < 60) Hand.LEFT else Hand.RIGHT
                PerformanceNote(
                    id = id,
                    start = start,
                    duration = end - start,
                    midi = note.midi,
                    velocity = note.velocity,
                    hand = hand,
                    finger = Math.floorMod(note.midi - if (hand == Hand.LEFT) 21 else 60, 5) + 1,
                    measure = note.measure,
                    staff = note.staff,
                    cost = 0.0,
                )
            }
        if (performanceNotes.isEmpty()) {
            throw ScoreConversionException(
                "MUSICXML_NO_PIANO_NOTES",
                "MusicXML contains no playable notes in the 21..108 range",
            )
        }
        val endEvents =
            performanceNotes.map { NoteEndEvent(it.end, it) }
                .sortedWith(compareBy<NoteEndEvent> { it.time }.thenBy { it.note.id })
        return Performance(
            schema = PerformanceValidator.SCHEMA,
            version = PerformanceValidator.VERSION,
            title = title,
            duration = performanceNotes.maxOf { it.end },
            source =
                PerformanceSource(
                    file = source.originalName,
                    sha256 = source.sourceHash,
                    timeUnit = "seconds",
                    startMeasure = 1,
                    measureCount = measureCount,
                ),
            generator =
                PerformanceGenerator(
                    name = MusicXmlScoreConverter.NAME,
                    version = MusicXmlScoreConverter.VERSION,
                    handSize = null,
                    depth = null,
                ),
            tempos = tempoMap.performanceTempos,
            notes = performanceNotes,
            noteEndEvents = endEvents,
        )
    }
}

private class XmlTempoMap(events: List<XmlTempo>) {
    private data class Segment(
        val beat: Double,
        val bpm: Double,
        val seconds: Double,
    )

    private val segments: List<Segment>
    val performanceTempos: List<TempoPoint>

    init {
        val chosen = linkedMapOf<Double, XmlTempo>()
        chosen[0.0] = XmlTempo(0.0, 120.0, -1)
        events.sortedWith(compareBy<XmlTempo> { it.beat }.thenBy { it.order })
            .forEach { chosen[it.beat] = it }
        var previousBeat = 0.0
        var previousBpm = 120.0
        var seconds = 0.0
        val built = mutableListOf<Segment>()
        chosen.toSortedMap().forEach { (beat, tempo) ->
            seconds += (beat - previousBeat) * 60.0 / previousBpm
            built += Segment(beat, tempo.bpm, seconds)
            previousBeat = beat
            previousBpm = tempo.bpm
        }
        segments = built
        performanceTempos = segments.map { TempoPoint(it.beat, it.bpm, it.seconds) }
    }

    fun secondsAt(beat: Double): Double {
        val segment = segments.last { it.beat <= beat + EPSILON }
        return segment.seconds + (beat - segment.beat) * 60.0 / segment.bpm
    }
}

private class MusicXmlMeasureExpander(
    private val fileName: String,
    private val partId: String,
    private val cancellationCheck: () -> Unit,
) {
    private data class RepeatPair(
        val start: Int,
        val end: Int,
        val times: Int,
    )

    private data class MeasureInfo(
        val element: Element,
        val sourceIndex: Int,
        val number: String,
        val endingNumbers: Set<Int>,
        val navigation: NavigationInfo,
    )

    private data class NavigationInfo(
        val segnos: Set<String> = emptySet(),
        val codas: Set<String> = emptySet(),
        val fine: Boolean = false,
        val command: NavigationCommand? = null,
    )

    private sealed interface NavigationCommand {
        data class DaCapo(
            val stopAtFine: Boolean,
            val useCoda: Boolean,
        ) : NavigationCommand

        data class DalSegno(
            val target: String,
            val stopAtFine: Boolean,
            val useCoda: Boolean,
        ) : NavigationCommand

        data class ToCoda(val target: String) : NavigationCommand
    }

    fun expand(measures: List<Element>): List<Element> {
        if (measures.isEmpty()) return emptyList()
        if (measures.size > MAX_SOURCE_MEASURES) {
            fail(
                "MUSICXML_MEASURE_LIMIT",
                "source measure count exceeds $MAX_SOURCE_MEASURES",
            )
        }
        val endingNumbers = endingNumbers(measures)
        val repeatPairs = repeatPairs(measures)
        endingNumbers.forEachIndexed { index, numbers ->
            if (numbers.isEmpty()) return@forEachIndexed
            val owner =
                repeatPairs.filter { index in it.start..it.end }
                    .minByOrNull { it.end - it.start }
                    ?: repeatPairs.filter { it.end < index }.maxByOrNull { it.end }
                    ?: failAt(
                        "MUSICXML_ENDING_WITHOUT_REPEAT",
                        index,
                        "volta ending is not associated with a repeat",
                    )
            if (numbers.any { it > owner.times }) {
                failAt(
                    "MUSICXML_INVALID_ENDING",
                    index,
                    "volta number exceeds its repeat count ${owner.times}",
                )
            }
        }
        val infos =
            measures.mapIndexed { index, measure ->
                MeasureInfo(
                    element = measure,
                    sourceIndex = index,
                    number = measure.getAttribute("number").ifBlank { (index + 1).toString() },
                    endingNumbers = endingNumbers[index],
                    navigation = navigation(measure, index),
                )
            }
        return expandNavigation(expandRepeats(infos, repeatPairs)).map { it.element }
    }

    private fun repeatPairs(measures: List<Element>): List<RepeatPair> {
        val starts = mutableListOf<Int>()
        val pairs = mutableListOf<RepeatPair>()
        measures.forEachIndexed { index, measure ->
            cancellationCheck()
            val repeats =
                measure.getElementsByTagNameNS("*", "repeat").let { nodes ->
                    (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
                }
            val forward = repeats.filter { it.getAttribute("direction") == "forward" }
            val backward = repeats.filter { it.getAttribute("direction") == "backward" }
            if (forward.size > 1 || backward.size > 1) {
                failAt(
                    "MUSICXML_AMBIGUOUS_REPEAT",
                    index,
                    "multiple repeat markers in one direction occur in one measure",
                )
            }
            repeats.firstOrNull {
                it.getAttribute("direction") !in setOf("forward", "backward")
            }?.let {
                failAt(
                    "MUSICXML_INVALID_REPEAT",
                    index,
                    "repeat direction must be 'forward' or 'backward'",
                )
            }
            forward.forEach {
                starts += index
            }
            backward.forEach { repeat ->
                val start = starts.removeLastOrNull() ?: 0
                val times =
                    repeat.getAttribute("times").takeIf { it.isNotBlank() }?.toIntOrNull() ?: 2
                if (times !in 2..MAX_REPEAT_TIMES) {
                    failAt(
                        "MUSICXML_REPEAT_TIMES",
                        index,
                        "repeat times must be in 2..$MAX_REPEAT_TIMES",
                    )
                }
                pairs += RepeatPair(start, index, times)
            }
        }
        if (starts.isNotEmpty()) {
            failAt(
                "MUSICXML_UNCLOSED_REPEAT",
                starts.last(),
                "forward repeat has no matching backward repeat",
            )
        }
        return pairs.sortedWith(compareBy<RepeatPair> { it.start }.thenByDescending { it.end })
    }

    private fun endingNumbers(measures: List<Element>): List<Set<Int>> {
        var active = emptySet<Int>()
        return measures.mapIndexed { index, measure ->
            val endings =
                measure.getElementsByTagNameNS("*", "ending").let { nodes ->
                    (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
                }
            endings.filter { it.getAttribute("type") == "start" }.forEach { ending ->
                if (active.isNotEmpty()) {
                    failAt(
                        "MUSICXML_AMBIGUOUS_ENDING",
                        index,
                        "nested or overlapping volta endings are ambiguous",
                    )
                }
                active = parseEndingNumbers(index, ending.getAttribute("number"))
            }
            val result = active
            if (
                endings.any {
                    it.getAttribute("type") == "stop" ||
                        it.getAttribute("type") == "discontinue"
                }
            ) {
                active = emptySet()
            }
            result
        }.also {
            if (active.isNotEmpty()) {
                fail("MUSICXML_UNCLOSED_ENDING", "volta ending has no stop/discontinue marker")
            }
        }
    }

    private fun parseEndingNumbers(
        measureIndex: Int,
        value: String,
    ): Set<Int> {
        val result = mutableSetOf<Int>()
        value.split(',').map(String::trim).filter(String::isNotEmpty).forEach { token ->
            if ('-' in token) {
                val bounds = token.split('-', limit = 2).map { it.trim().toIntOrNull() }
                val start = bounds.getOrNull(0)
                val end = bounds.getOrNull(1)
                if (start == null || end == null || start !in 1..end || end > MAX_REPEAT_TIMES) {
                    failAt(
                        "MUSICXML_INVALID_ENDING",
                        measureIndex,
                        "ending number '$value' is invalid",
                    )
                }
                result += start..end
            } else {
                val number = token.toIntOrNull()
                if (number == null || number !in 1..MAX_REPEAT_TIMES) {
                    failAt(
                        "MUSICXML_INVALID_ENDING",
                        measureIndex,
                        "ending number '$value' is invalid",
                    )
                }
                result += number
            }
        }
        if (result.isEmpty()) {
            failAt("MUSICXML_INVALID_ENDING", measureIndex, "ending number is required")
        }
        return result
    }

    private fun expandRepeats(
        infos: List<MeasureInfo>,
        pairs: List<RepeatPair>,
    ): List<MeasureInfo> {
        val output = mutableListOf<MeasureInfo>()
        val passByEnd = mutableMapOf<Int, Int>()
        var index = 0
        var steps = 0
        while (index < infos.size) {
            cancellationCheck()
            steps += 1
            if (steps > MAX_EXPANSION_STEPS) {
                failAt(
                    "MUSICXML_REPEAT_LOOP",
                    index,
                    "repeat expansion exceeded the bounded step limit",
                )
            }
            val info = infos[index]
            val containing =
                pairs.filter { index in it.start..it.end }
                    .minByOrNull { it.end - it.start }
            val preceding =
                pairs.filter { it.end < index && passByEnd.containsKey(it.end) }
                    .maxByOrNull { it.end }
            val pass =
                (containing ?: preceding)?.let { passByEnd[it.end] ?: 1 } ?: 1
            val include =
                info.endingNumbers.isEmpty() || pass in info.endingNumbers
            if (include) {
                output += info
                if (output.size > MAX_EXPANDED_MEASURES) {
                    failAt(
                        "MUSICXML_EXPANDED_MEASURE_LIMIT",
                        index,
                        "expanded score exceeds $MAX_EXPANDED_MEASURES measures",
                    )
                }
            }
            val endingPair = pairs.filter { it.end == index }.minByOrNull { it.start }
            if (endingPair != null && include) {
                val currentPass = passByEnd[endingPair.end] ?: 1
                if (currentPass < endingPair.times) {
                    passByEnd[endingPair.end] = currentPass + 1
                    pairs.filter {
                        it !== endingPair &&
                            it.start >= endingPair.start &&
                            it.end <= endingPair.end
                    }.forEach { nested -> passByEnd.remove(nested.end) }
                    index = endingPair.start
                } else {
                    passByEnd[endingPair.end] = currentPass
                    index += 1
                }
            } else {
                index += 1
            }
        }
        return output
    }

    private fun expandNavigation(repeated: List<MeasureInfo>): List<MeasureInfo> {
        if (repeated.isEmpty()) return emptyList()
        val segnos = markerLocations(repeated) { it.navigation.segnos }
        val codas = markerLocations(repeated) { it.navigation.codas }
        val output = mutableListOf<MeasureInfo>()
        val executed = mutableSetOf<String>()
        var index = 0
        var steps = 0
        var jumpCount = 0
        var afterJump = false
        var stopAtFine = false
        var useCoda = false
        while (index in repeated.indices) {
            cancellationCheck()
            steps += 1
            if (steps > MAX_NAVIGATION_STEPS) {
                failAt(
                    "MUSICXML_NAVIGATION_LOOP",
                    repeated[index].sourceIndex,
                    "navigation expansion exceeded the bounded step limit",
                )
            }
            val info = repeated[index]
            output += info
            if (output.size > MAX_EXPANDED_MEASURES) {
                failAt(
                    "MUSICXML_EXPANDED_MEASURE_LIMIT",
                    info.sourceIndex,
                    "expanded score exceeds $MAX_EXPANDED_MEASURES measures",
                )
            }
            if (afterJump && stopAtFine && info.navigation.fine) break

            val command = info.navigation.command
            val commandKey = "${info.sourceIndex}:${command?.javaClass?.simpleName}"
            val isLastCommandOccurrence =
                command == null ||
                    repeated.subList(index + 1, repeated.size)
                        .none { it.sourceIndex == info.sourceIndex && it.navigation.command != null }
            val nextIndex =
                when {
                    command is NavigationCommand.DaCapo &&
                        isLastCommandOccurrence &&
                        executed.add(commandKey) -> {
                        jumpCount += 1
                        afterJump = true
                        stopAtFine = command.stopAtFine
                        useCoda = command.useCoda
                        0
                    }
                    command is NavigationCommand.DalSegno &&
                        isLastCommandOccurrence &&
                        executed.add(commandKey) -> {
                        jumpCount += 1
                        afterJump = true
                        stopAtFine = command.stopAtFine
                        useCoda = command.useCoda
                        markerTarget(
                            segnos,
                            command.target,
                            info,
                            "segno",
                            "MUSICXML_MISSING_SEGNO",
                        )
                    }
                    command is NavigationCommand.ToCoda &&
                        afterJump &&
                        useCoda &&
                        executed.add(commandKey) -> {
                        jumpCount += 1
                        markerTarget(
                            codas,
                            command.target,
                            info,
                            "coda",
                            "MUSICXML_MISSING_CODA",
                            afterIndex = index,
                        )
                    }
                    else -> index + 1
                }
            if (jumpCount > MAX_NAVIGATION_JUMPS) {
                failAt(
                    "MUSICXML_NAVIGATION_LOOP",
                    info.sourceIndex,
                    "navigation exceeds $MAX_NAVIGATION_JUMPS jumps",
                )
            }
            index = nextIndex
        }
        return output
    }

    private fun markerLocations(
        infos: List<MeasureInfo>,
        selector: (MeasureInfo) -> Set<String>,
    ): Map<String, List<Int>> {
        val result = linkedMapOf<String, MutableList<Int>>()
        infos.forEachIndexed { index, info ->
            selector(info).forEach { marker ->
                result.getOrPut(marker) { mutableListOf() } += index
            }
        }
        return result
    }

    private fun markerTarget(
        markers: Map<String, List<Int>>,
        requested: String,
        info: MeasureInfo,
        label: String,
        code: String,
        afterIndex: Int? = null,
    ): Int {
        val key = requested.ifBlank { DEFAULT_MARKER }
        val candidates =
            markers[key]
                ?: if (key == DEFAULT_MARKER && markers.size == 1) markers.values.single() else null
        val target =
            afterIndex?.let { boundary -> candidates?.firstOrNull { it > boundary } }
                ?: candidates?.firstOrNull()
        return target
            ?: failAt(
                code,
                info.sourceIndex,
                "$label target '$requested' is not declared unambiguously",
            )
    }

    private fun navigation(
        measure: Element,
        measureIndex: Int,
    ): NavigationInfo {
        val segnos = mutableSetOf<String>()
        val codas = mutableSetOf<String>()
        var fine = false
        val commands = mutableListOf<NavigationCommand>()
        val sounds =
            measure.getElementsByTagNameNS("*", "sound").let { nodes ->
                (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
            }
        sounds.forEach { sound ->
            val hasJump =
                listOf("dacapo", "dalsegno", "tocoda").any {
                    sound.getAttribute(it).isNotBlank()
                }
            sound.getAttribute("segno").takeIf { it.isNotBlank() }?.let(segnos::add)
            sound.getAttribute("coda").takeIf { it.isNotBlank() }?.let(codas::add)
            if (!hasJump && sound.getAttribute("fine").isNotBlank()) fine = true
            val alFine = sound.getAttribute("fine").isNotBlank()
            val alCoda = sound.getAttribute("tocoda").isNotBlank()
            when {
                sound.getAttribute("dacapo").isNotBlank() ->
                    commands += NavigationCommand.DaCapo(alFine, alCoda)
                sound.getAttribute("dalsegno").isNotBlank() ->
                    commands +=
                        NavigationCommand.DalSegno(
                            target = sound.getAttribute("dalsegno"),
                            stopAtFine = alFine,
                            useCoda = alCoda,
                        )
                sound.getAttribute("tocoda").isNotBlank() ->
                    commands += NavigationCommand.ToCoda(sound.getAttribute("tocoda"))
            }
        }
        val visualSegnoCount = measure.getElementsByTagNameNS("*", "segno").length
        val visualCodaCount = measure.getElementsByTagNameNS("*", "coda").length
        if (visualSegnoCount > 1 && segnos.isEmpty()) {
            failAt(
                "MUSICXML_AMBIGUOUS_NAVIGATION",
                measureIndex,
                "multiple unnamed segno markers occur in one measure",
            )
        }
        if (visualCodaCount > 1 && codas.isEmpty()) {
            failAt(
                "MUSICXML_AMBIGUOUS_NAVIGATION",
                measureIndex,
                "multiple unnamed coda markers occur in one measure",
            )
        }
        if (visualSegnoCount > 0 && segnos.isEmpty()) {
            segnos += DEFAULT_MARKER
        }
        if (visualCodaCount > 0 && codas.isEmpty()) {
            codas += DEFAULT_MARKER
        }
        val words =
            measure.getElementsByTagNameNS("*", "words").let { nodes ->
                (0 until nodes.length).joinToString(" ") { nodes.item(it).textContent.orEmpty() }
            }.uppercase(Locale.US).replace(Regex("[^A-Z]+"), " ").trim()
        val padded = " $words "
        val alFine = " AL FINE " in padded
        val alCoda = " AL CODA " in padded
        if (commands.isEmpty()) {
            when {
                " D C " in padded || " DA CAPO " in padded ->
                    commands += NavigationCommand.DaCapo(alFine, alCoda)
                " D S " in padded || " DAL SEGNO " in padded ->
                    commands += NavigationCommand.DalSegno(DEFAULT_MARKER, alFine, alCoda)
                " TO CODA " in padded -> commands += NavigationCommand.ToCoda(DEFAULT_MARKER)
                words == "FINE" -> fine = true
            }
        } else if (words == "FINE") {
            fine = true
        }
        if (commands.distinct().size > 1) {
            failAt(
                "MUSICXML_AMBIGUOUS_NAVIGATION",
                measureIndex,
                "multiple playback-navigation commands occur in one measure",
            )
        }
        return NavigationInfo(
            segnos = segnos,
            codas = codas,
            fine = fine,
            command = commands.distinct().singleOrNull(),
        )
    }

    private fun failAt(
        code: String,
        measureIndex: Int,
        reason: String,
    ): Nothing =
        fail(
            code,
            "measure ${measureIndex + 1}: $reason",
        )

    private fun fail(
        code: String,
        reason: String,
    ): Nothing =
        throw ScoreConversionException(
            code,
            "$fileName: part $partId: $reason",
        )

    private companion object {
        const val MAX_SOURCE_MEASURES = 10_000
        const val MAX_EXPANDED_MEASURES = 20_000
        const val MAX_EXPANSION_STEPS = 100_000
        const val MAX_NAVIGATION_STEPS = 100_000
        const val MAX_REPEAT_TIMES = 16
        const val MAX_NAVIGATION_JUMPS = 16
        const val DEFAULT_MARKER = "default"
    }
}

private class MusicXmlParser(
    private val cancellationCheck: () -> Unit,
) {
    private val diagnostics = linkedMapOf<String, ConversionDiagnostic>()
    private val tempos = mutableListOf<XmlTempo>()
    private val notes = mutableListOf<XmlNoteDraft>()
    private val pendingTies = mutableMapOf<TieKey, XmlNoteDraft>()
    private var eventOrder = 0

    private data class TieKey(
        val part: String,
        val voice: String,
        val staff: Int,
        val midi: Int,
    )

    fun parse(
        fileName: String,
        bytes: ByteArray,
    ): ParsedMusicXml {
        if (bytes.size.toLong() > ImportLimits.MAX_INPUT_FILE_BYTES) {
            fail("MUSICXML_FILE_TOO_LARGE", "$fileName exceeds the input size limit")
        }
        val document = SecureXml.parse(fileName, bytes)
        val root = document.documentElement
        if (root.localTag() != "score-partwise") {
            fail(
                "MUSICXML_UNSUPPORTED_ROOT",
                "$fileName: only score-partwise MusicXML is supported",
            )
        }
        rejectUnsupported(root, fileName)
        val title =
            root.firstDescendantText("work-title")
                ?: root.firstDescendantText("movement-title")
                ?: fileName.substringBeforeLast('.')
        val parts = root.childElements("part")
        if (parts.isEmpty()) fail("MUSICXML_NO_PARTS", "$fileName: score has no parts")
        var maxMeasureCount = 0
        parts.forEachIndexed { partOrder, part ->
            cancellationCheck()
            val partId = part.getAttribute("id").ifBlank { "part-${partOrder + 1}" }
            val expandedMeasures =
                MusicXmlMeasureExpander(fileName, partId, cancellationCheck)
                    .expand(part.childElements("measure"))
            parsePart(fileName, partId, expandedMeasures, partOrder)
            maxMeasureCount = maxOf(maxMeasureCount, expandedMeasures.size)
        }
        if (pendingTies.isNotEmpty()) {
            val key = pendingTies.keys.first()
            fail(
                "MUSICXML_UNCLOSED_TIE",
                "$fileName: unclosed tie for part ${key.part}, voice ${key.voice}, MIDI ${key.midi}",
            )
        }
        return ParsedMusicXml(
            title = title.ifBlank { "Untitled score" }.take(256),
            tempos = tempos,
            notes = notes,
            measureCount = maxMeasureCount,
            diagnostics = diagnostics.values.toList(),
        )
    }

    private fun parsePart(
        fileName: String,
        partId: String,
        measures: List<Element>,
        partOrder: Int,
    ) {
        var divisions = 0
        var measureStart = 0.0
        var velocity = DEFAULT_VELOCITY
        measures.forEachIndexed { measureIndex, measure ->
            cancellationCheck()
            var cursor = measureStart
            var furthest = measureStart
            var lastNoteStart: Double? = null
            var lastChordAnchorWasPitched = false
            val pendingGraceNotes = mutableListOf<Element>()
            val measureNumber =
                measure.getAttribute("number").toIntOrNull()?.takeIf { it >= 0 }
                    ?: measureIndex + 1
            measure.childElements().forEach { element ->
                cancellationCheck()
                when (element.localTag()) {
                    "attributes" -> {
                        element.firstDirectText("divisions")?.let { text ->
                            divisions =
                                text.toIntOrNull()?.takeIf { it > 0 }
                                    ?: fail(
                                        "MUSICXML_INVALID_DIVISIONS",
                                        "$fileName: divisions must be a positive integer",
                                    )
                        }
                    }
                    "direction" -> {
                        requireDivisionsIfOffset(element, divisions, fileName)
                        val offsetText = element.firstDirectText("offset")
                        val offset =
                            if (offsetText == null) {
                                0.0
                            } else {
                                offsetText.toDoubleOrNull()
                                    ?.takeIf { it.isFinite() }
                                    ?.div(divisions)
                                    ?: fail(
                                        "MUSICXML_INVALID_OFFSET",
                                        "$fileName: direction offset is invalid",
                                    )
                            }
                        val beat = cursor + offset
                        element.childElements("sound").firstOrNull()?.let { sound ->
                            sound.getAttribute("tempo").takeIf { it.isNotBlank() }?.let { value ->
                                addTempo(fileName, beat, value.toDoubleOrNull())
                            }
                            sound.getAttribute("dynamics").takeIf { it.isNotBlank() }?.let { value ->
                                velocity = dynamicsToVelocity(fileName, value)
                            }
                        }
                        element.getElementsByTagNameNS("*", "metronome").let { metronomes ->
                            if (metronomes.length > 0) {
                                val metronome = metronomes.item(0) as Element
                                val perMinute =
                                    metronome.firstDescendantText("per-minute")?.toDoubleOrNull()
                                val beatUnit = metronome.firstDescendantText("beat-unit")
                                val dots =
                                    metronome.getElementsByTagNameNS("*", "beat-unit-dot").length
                                addTempo(
                                    fileName,
                                    beat,
                                    metronomeBpm(fileName, perMinute, beatUnit, dots),
                                )
                            }
                        }
                        directionVelocity(element)?.let { velocity = it }
                    }
                    "backup" -> {
                        if (pendingGraceNotes.isNotEmpty()) {
                            fail(
                                "MUSICXML_GRACE_WITHOUT_PRINCIPAL",
                                "$fileName: part $partId measure $measureNumber: " +
                                    "grace notes must be followed by a principal note",
                            )
                        }
                        val duration = durationBeats(fileName, element, divisions)
                        cursor -= duration
                        if (cursor < measureStart - EPSILON) {
                            fail(
                                "MUSICXML_BACKUP_BEFORE_MEASURE",
                                "$fileName: backup moves before measure $measureNumber",
                            )
                        }
                        lastNoteStart = null
                        lastChordAnchorWasPitched = false
                    }
                    "forward" -> {
                        if (pendingGraceNotes.isNotEmpty()) {
                            fail(
                                "MUSICXML_GRACE_WITHOUT_PRINCIPAL",
                                "$fileName: part $partId measure $measureNumber: " +
                                    "grace notes must be followed by a principal note",
                            )
                        }
                        cursor += durationBeats(fileName, element, divisions)
                        furthest = maxOf(furthest, cursor)
                        lastNoteStart = null
                        lastChordAnchorWasPitched = false
                    }
                    "note" -> {
                        val chord = element.firstDirectChild("chord") != null
                        val rest = element.firstDirectChild("rest") != null
                        val grace = element.firstDirectChild("grace") != null
                        if (grace) {
                            if (chord || rest) {
                                fail(
                                    "MUSICXML_UNSUPPORTED_GRACE",
                                    "$fileName: part $partId measure $measureNumber: " +
                                        "grace chords and grace rests are unsupported",
                                )
                            }
                            if (
                                element.childElements("tie").isNotEmpty() ||
                                    element.getElementsByTagNameNS("*", "ornaments").length > 0
                            ) {
                                fail(
                                    "MUSICXML_UNSUPPORTED_GRACE",
                                    "$fileName: part $partId measure $measureNumber: " +
                                        "grace ties and grace ornaments are unsupported",
                                )
                            }
                            pendingGraceNotes += element
                            return@forEach
                        }
                        if (chord && (!lastChordAnchorWasPitched || rest)) {
                            fail(
                                "MUSICXML_ORPHAN_CHORD",
                                "$fileName: chord note must follow a pitched non-chord anchor",
                            )
                        }
                        val duration = durationBeats(fileName, element, divisions)
                        validateTimeModification(fileName, partId, measureNumber, element)
                        val writtenStart =
                            if (chord) {
                                lastNoteStart
                                    ?: fail(
                                        "MUSICXML_ORPHAN_CHORD",
                                        "$fileName: chord note has no preceding note",
                                    )
                            } else {
                                cursor.also {
                                    lastChordAnchorWasPitched = !rest
                                }
                            }
                        if (pendingGraceNotes.isNotEmpty() && (chord || rest)) {
                            fail(
                                "MUSICXML_GRACE_WITHOUT_PRINCIPAL",
                                "$fileName: part $partId measure $measureNumber: " +
                                    "grace group requires a pitched principal note",
                            )
                        }
                        val graceDuration =
                            if (pendingGraceNotes.isEmpty()) {
                                0.0
                            } else {
                                minOf(GRACE_GROUP_BEATS, duration * GRACE_FOLLOWING_FRACTION)
                            }
                        if (pendingGraceNotes.isNotEmpty()) {
                            val eachDuration = graceDuration / pendingGraceNotes.size
                            pendingGraceNotes.forEachIndexed { graceIndex, graceNote ->
                                val graceStart = writtenStart + graceIndex * eachDuration
                                parsePitchedNote(
                                    fileName,
                                    partId,
                                    partOrder,
                                    measureNumber,
                                    graceNote,
                                    graceStart,
                                    graceStart + eachDuration,
                                    velocity,
                                )
                            }
                            pendingGraceNotes.clear()
                        }
                        val start = writtenStart + graceDuration
                        if (!chord) {
                            lastNoteStart = start
                        }
                        val end = writtenStart + duration
                        furthest = maxOf(furthest, end)
                        if (!rest) {
                            parsePitchedNote(
                                fileName,
                                partId,
                                partOrder,
                                measureNumber,
                                element,
                                start,
                                end,
                                velocity,
                            )
                        }
                        if (!chord) cursor += duration
                    }
                    "sound" -> {
                        element.getAttribute("tempo").takeIf { it.isNotBlank() }?.let { value ->
                            addTempo(fileName, cursor, value.toDoubleOrNull())
                        }
                    }
                    "print", "barline", "harmony", "figured-bass", "grouping", "link", "bookmark" ->
                        warn(
                            "MUSICXML_PRESENTATION_IGNORED",
                            "Presentation and analysis elements are safely ignored.",
                        )
                }
            }
            if (pendingGraceNotes.isNotEmpty()) {
                fail(
                    "MUSICXML_GRACE_WITHOUT_PRINCIPAL",
                    "$fileName: part $partId measure $measureNumber: " +
                        "grace notes must be followed by a principal note",
                )
            }
            measureStart = maxOf(furthest, cursor)
        }
    }

    private fun parsePitchedNote(
        fileName: String,
        partId: String,
        partOrder: Int,
        measure: Int,
        note: Element,
        start: Double,
        end: Double,
        currentVelocity: Int,
    ) {
        if (note.firstDirectChild("unpitched") != null) {
            fail("MUSICXML_UNPITCHED_UNSUPPORTED", "$fileName: unpitched notes are unsupported")
        }
        val pitch =
            note.firstDirectChild("pitch")
                ?: fail("MUSICXML_MISSING_PITCH", "$fileName: note is missing pitch")
        val step = pitch.firstDirectText("step")?.uppercase(Locale.US)
        val octave =
            pitch.firstDirectText("octave")?.toIntOrNull()
                ?: fail("MUSICXML_INVALID_PITCH", "$fileName: pitch octave is invalid")
        val alterText = pitch.firstDirectText("alter") ?: "0"
        val alterNumber =
            alterText.toDoubleOrNull()
                ?: fail("MUSICXML_INVALID_PITCH", "$fileName: pitch alter is invalid")
        if (alterNumber % 1.0 != 0.0) {
            fail(
                "MUSICXML_MICROTONE_UNSUPPORTED",
                "$fileName: fractional pitch alterations are unsupported",
            )
        }
        val semitone =
            when (step) {
                "C" -> 0
                "D" -> 2
                "E" -> 4
                "F" -> 5
                "G" -> 7
                "A" -> 9
                "B" -> 11
                else -> fail("MUSICXML_INVALID_PITCH", "$fileName: pitch step '$step' is invalid")
            }
        val midiLong = (octave.toLong() + 1L) * 12L + semitone + alterNumber.toLong()
        if (midiLong !in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) {
            fail("MUSICXML_INVALID_PITCH", "$fileName: pitch overflows MIDI range")
        }
        val midi = midiLong.toInt()
        if (midi !in PerformanceValidator.MIN_MIDI..PerformanceValidator.MAX_MIDI) {
            warn(
                "MUSICXML_OUT_OF_RANGE_IGNORED",
                "Notes outside the 88-key MIDI range 21..108 are ignored.",
            )
            return
        }
        val voice = note.firstDirectText("voice")?.ifBlank { "1" } ?: "1"
        val staff =
            note.firstDirectText("staff")?.toIntOrNull()?.takeIf { it > 0 }
                ?: 1
        val velocity =
            note.getAttribute("dynamics").takeIf { it.isNotBlank() }?.let {
                dynamicsToVelocity(fileName, it)
            } ?: currentVelocity
        val tieTypes =
            note.childElements("tie").map { it.getAttribute("type") }.toSet() +
                note.getElementsByTagNameNS("*", "tied").let { tied ->
                    (0 until tied.length).mapNotNull {
                        (tied.item(it) as? Element)?.getAttribute("type")
                    }
                }
        val tieStart = "start" in tieTypes
        val tieStop = "stop" in tieTypes
        val ornament = ornamentKind(fileName, partId, measure, note)
        if (ornament != null) {
            if (tieStart || tieStop) {
                fail(
                    "MUSICXML_AMBIGUOUS_ORNAMENT",
                    "$fileName: part $partId measure $measure: " +
                        "ornaments combined with ties are unsupported",
                )
            }
            addOrnamentDrafts(
                fileName = fileName,
                partId = partId,
                measure = measure,
                kind = ornament,
                baseMidi = midi,
                velocity = velocity,
                staff = staff,
                voice = voice,
                partOrder = partOrder,
                start = start,
                end = end,
            )
            return
        }
        val key = TieKey(partId, voice, staff, midi)
        val existing = pendingTies[key]
        when {
            tieStop -> {
                val draft =
                    existing
                        ?: fail(
                            "MUSICXML_UNMATCHED_TIE",
                            "$fileName: tie stop has no start for MIDI $midi",
                        )
                if (kotlin.math.abs(start - draft.endBeat) > EPSILON) {
                    fail(
                        "MUSICXML_DISCONTINUOUS_TIE",
                        "$fileName: tie for MIDI $midi is not contiguous",
                    )
                }
                draft.endBeat = maxOf(draft.endBeat, end)
                if (!tieStart) {
                    pendingTies.remove(key)
                    addDraft(fileName, partId, measure, draft)
                }
            }
            tieStart -> {
                if (existing != null) {
                    fail("MUSICXML_DUPLICATE_TIE", "$fileName: duplicate tie start for MIDI $midi")
                }
                pendingTies[key] =
                    XmlNoteDraft(
                        start,
                        end,
                        midi,
                        velocity,
                        measure,
                        staff,
                        voice,
                        partOrder,
                        eventOrder++,
                    )
            }
            else ->
                addDraft(
                    fileName,
                    partId,
                    measure,
                    XmlNoteDraft(
                        start,
                        end,
                        midi,
                        velocity,
                        measure,
                        staff,
                        voice,
                        partOrder,
                        eventOrder++,
                    ),
                )
        }
    }

    private fun validateTimeModification(
        fileName: String,
        partId: String,
        measure: Int,
        note: Element,
    ) {
        val modification = note.firstDirectChild("time-modification") ?: return
        val actual = modification.firstDirectText("actual-notes")?.toIntOrNull()
        val normal = modification.firstDirectText("normal-notes")?.toIntOrNull()
        if (actual == null || normal == null || actual !in 1..MAX_TUPLET_RATIO || normal !in 1..MAX_TUPLET_RATIO) {
            fail(
                "MUSICXML_INVALID_TUPLET",
                "$fileName: part $partId measure $measure: " +
                    "time-modification requires actual-notes and normal-notes in 1..$MAX_TUPLET_RATIO",
            )
        }
    }

    private enum class OrnamentKind {
        TRILL,
        MORDENT,
        INVERTED_MORDENT,
        TURN,
        INVERTED_TURN,
    }

    private fun ornamentKind(
        fileName: String,
        partId: String,
        measure: Int,
        note: Element,
    ): OrnamentKind? {
        val ornaments =
            note.getElementsByTagNameNS("*", "ornaments").let { nodes ->
                (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
            }
        if (ornaments.isEmpty()) return null
        val supported =
            mapOf(
                "trill-mark" to OrnamentKind.TRILL,
                "mordent" to OrnamentKind.MORDENT,
                "inverted-mordent" to OrnamentKind.INVERTED_MORDENT,
                "turn" to OrnamentKind.TURN,
                "inverted-turn" to OrnamentKind.INVERTED_TURN,
            )
        val kinds = mutableListOf<OrnamentKind>()
        ornaments.flatMap { it.childElements() }.forEach { child ->
            val tag = child.localTag()
            supported[tag]?.let(kinds::add)
                ?: fail(
                    "MUSICXML_UNSUPPORTED_ORNAMENT",
                    "$fileName: part $partId measure $measure: ornament '$tag' is unsupported",
                )
        }
        if (kinds.size > 1) {
            fail(
                "MUSICXML_AMBIGUOUS_ORNAMENT",
                "$fileName: part $partId measure $measure: " +
                    "multiple ornaments on one note are unsupported",
            )
        }
        return kinds.singleOrNull()
    }

    private fun addOrnamentDrafts(
        fileName: String,
        partId: String,
        measure: Int,
        kind: OrnamentKind,
        baseMidi: Int,
        velocity: Int,
        staff: Int,
        voice: String,
        partOrder: Int,
        start: Double,
        end: Double,
    ) {
        val pattern =
            when (kind) {
                OrnamentKind.TRILL -> List(TRILL_SUBDIVISIONS) { if (it % 2 == 0) 0 else 1 }
                OrnamentKind.MORDENT -> listOf(0, -1, 0)
                OrnamentKind.INVERTED_MORDENT -> listOf(0, 1, 0)
                OrnamentKind.TURN -> listOf(1, 0, -1, 0)
                OrnamentKind.INVERTED_TURN -> listOf(-1, 0, 1, 0)
            }
        val duration = (end - start) / pattern.size
        pattern.forEachIndexed { index, offset ->
            val midi = baseMidi + offset
            if (midi !in PerformanceValidator.MIN_MIDI..PerformanceValidator.MAX_MIDI) {
                fail(
                    "MUSICXML_ORNAMENT_RANGE",
                    "$fileName: part $partId measure $measure: " +
                        "ornament neighbor is outside MIDI 21..108",
                )
            }
            addDraft(
                fileName,
                partId,
                measure,
                XmlNoteDraft(
                    startBeat = start + index * duration,
                    endBeat = start + (index + 1) * duration,
                    midi = midi,
                    velocity = velocity,
                    measure = measure,
                    staff = staff,
                    voice = voice,
                    partOrder = partOrder,
                    order = eventOrder++,
                ),
            )
        }
    }

    private fun addDraft(
        fileName: String,
        partId: String,
        measure: Int,
        draft: XmlNoteDraft,
    ) {
        if (notes.size >= ImportLimits.MAX_PERFORMANCE_NOTES) {
            fail(
                "MUSICXML_NOTE_LIMIT",
                "$fileName: part $partId measure $measure: expanded notes exceed " +
                    ImportLimits.MAX_PERFORMANCE_NOTES,
            )
        }
        notes += draft
    }

    private fun rejectUnsupported(
        root: Element,
        fileName: String,
    ) {
        val unsupported =
            linkedMapOf(
                "measure-repeat" to "measure repeats",
                "transpose" to "transposing instruments",
            )
        unsupported.forEach { (tag, label) ->
            if (root.getElementsByTagNameNS("*", tag).length > 0) {
                fail(
                    "MUSICXML_UNSUPPORTED_STRUCTURE",
                    "$fileName: $label are not supported and cannot be converted safely",
                )
            }
        }
    }

    private fun durationBeats(
        fileName: String,
        element: Element,
        divisions: Int,
    ): Double {
        if (divisions <= 0) {
            fail(
                "MUSICXML_MISSING_DIVISIONS",
                "$fileName: divisions must be declared before timed content",
            )
        }
        val duration =
            element.firstDirectText("duration")?.toLongOrNull()?.takeIf { it > 0 }
                ?: fail(
                    "MUSICXML_INVALID_DURATION",
                    "$fileName: duration must be a positive integer",
                )
        return duration.toDouble() / divisions
    }

    private fun requireDivisionsIfOffset(
        element: Element,
        divisions: Int,
        fileName: String,
    ) {
        if (element.firstDirectText("offset") != null && divisions <= 0) {
            fail("MUSICXML_MISSING_DIVISIONS", "$fileName: direction offset requires divisions")
        }
    }

    private fun addTempo(
        fileName: String,
        beat: Double,
        bpm: Double?,
    ) {
        val valid =
            bpm?.takeIf { it.isFinite() && it > 0.0 && it <= MAX_BPM }
                ?: fail("MUSICXML_INVALID_TEMPO", "$fileName: tempo must be in (0, $MAX_BPM]")
        if (beat < -EPSILON || !beat.isFinite()) {
            fail("MUSICXML_INVALID_TEMPO", "$fileName: tempo position is invalid")
        }
        tempos += XmlTempo(beat.coerceAtLeast(0.0), valid, eventOrder++)
    }

    private fun metronomeBpm(
        fileName: String,
        perMinute: Double?,
        beatUnit: String?,
        dots: Int,
    ): Double {
        val value =
            perMinute?.takeIf { it.isFinite() && it > 0.0 }
                ?: fail("MUSICXML_INVALID_TEMPO", "$fileName: metronome per-minute is invalid")
        val multiplier =
            when (beatUnit) {
                "whole" -> 4.0
                "half" -> 2.0
                "quarter" -> 1.0
                "eighth" -> 0.5
                "16th" -> 0.25
                else ->
                    fail(
                        "MUSICXML_UNSUPPORTED_BEAT_UNIT",
                        "$fileName: metronome beat-unit '$beatUnit' is unsupported",
                    )
            }
        val dotMultiplier =
            when (dots) {
                0 -> 1.0
                1 -> 1.5
                else ->
                    fail(
                        "MUSICXML_UNSUPPORTED_BEAT_UNIT",
                        "$fileName: multiple metronome dots are unsupported",
                    )
            }
        return value * multiplier * dotMultiplier
    }

    private fun directionVelocity(direction: Element): Int? {
        val dynamics = direction.getElementsByTagNameNS("*", "dynamics")
        if (dynamics.length == 0) return null
        val element = dynamics.item(0) as? Element ?: return null
        val symbol =
            element.childElements().firstOrNull()?.localTag()
                ?: return null
        return when (symbol) {
            "ppp" -> 24
            "pp" -> 36
            "p" -> 48
            "mp" -> 60
            "mf" -> 76
            "f" -> 92
            "ff" -> 108
            "fff" -> 120
            else -> {
                warn(
                    "MUSICXML_DYNAMICS_IGNORED",
                    "Unknown symbolic dynamics '$symbol' is safely ignored.",
                )
                null
            }
        }
    }

    private fun dynamicsToVelocity(
        fileName: String,
        value: String,
    ): Int {
        val percent =
            value.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
                ?: fail("MUSICXML_INVALID_DYNAMICS", "$fileName: dynamics value is invalid")
        return (percent * 0.9).toInt().coerceIn(1, 127)
    }

    private fun warn(
        code: String,
        message: String,
    ) {
        diagnostics.putIfAbsent(
            code,
            ConversionDiagnostic(code, DiagnosticSeverity.WARNING, message),
        )
    }

    private fun fail(
        code: String,
        message: String,
    ): Nothing = throw ScoreConversionException(code, message)

    private companion object {
        const val DEFAULT_VELOCITY = 80
        const val MAX_BPM = 1_000.0
        const val MAX_TUPLET_RATIO = 64
        const val GRACE_GROUP_BEATS = 0.125
        const val GRACE_FOLLOWING_FRACTION = 0.25
        const val TRILL_SUBDIVISIONS = 8
    }
}

private fun readBounded(
    file: File,
    maxBytes: Long,
    cancellationCheck: () -> Unit,
): ByteArray =
    file.inputStream().buffered().use {
        readBounded(it, maxBytes, "MUSICXML_FILE_TOO_LARGE", cancellationCheck)
    }

private fun readBounded(
    input: InputStream,
    maxBytes: Long,
    errorCode: String,
    cancellationCheck: () -> Unit,
): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    var total = 0L
    while (true) {
        cancellationCheck()
        val count = input.read(buffer)
        if (count < 0) break
        total += count
        if (total > maxBytes) {
            throw ScoreConversionException(errorCode, "Expanded input exceeds the size limit")
        }
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}

private fun Element.localTag(): String = localName ?: tagName.substringAfter(':')

private fun Element.childElements(tag: String? = null): List<Element> =
    buildList {
        var child: Node? = firstChild
        while (child != null) {
            if (child is Element && (tag == null || child.localTag() == tag)) add(child)
            child = child.nextSibling
        }
    }

private fun Element.firstDirectChild(tag: String): Element? = childElements(tag).firstOrNull()

private fun Element.firstDirectText(tag: String): String? =
    firstDirectChild(tag)?.textContent?.trim()?.takeIf { it.isNotEmpty() }

private fun Element.firstDescendantText(tag: String): String? {
    val elements = getElementsByTagNameNS("*", tag)
    return if (elements.length == 0) null else elements.item(0).textContent?.trim()
}

private const val EPSILON = 1e-9
private const val ACCESS_EXTERNAL_DTD_PROPERTY =
    "http://javax.xml.XMLConstants/property/accessExternalDTD"
private const val ACCESS_EXTERNAL_SCHEMA_PROPERTY =
    "http://javax.xml.XMLConstants/property/accessExternalSchema"
