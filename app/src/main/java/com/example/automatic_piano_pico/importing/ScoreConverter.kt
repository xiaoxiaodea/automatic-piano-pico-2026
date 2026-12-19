package com.example.automatic_piano_pico.importing

import com.example.automatic_piano_pico.domain.Performance
import com.example.automatic_piano_pico.domain.PerformanceParser
import com.example.automatic_piano_pico.library.ImportLimits
import com.example.automatic_piano_pico.library.ScoreSourceType
import java.io.File
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

data class LocalScoreSource(
    val id: String,
    val originalName: String,
    val sourceType: ScoreSourceType,
    val sourceHash: String,
    val localFile: File,
)

sealed interface ConversionResult {
    data class Ready(
        val performance: Performance,
        val normalizedPerformanceFile: File,
        val diagnostics: List<ConversionDiagnostic> = emptyList(),
    ) : ConversionResult

    data class WaitingForConverter(val message: String) : ConversionResult
}

enum class DiagnosticSeverity {
    INFO,
    WARNING,
}

data class ConversionDiagnostic(
    val code: String,
    val severity: DiagnosticSeverity,
    val message: String,
)

class ScoreConversionException(
    val code: String,
    message: String,
    cause: Throwable? = null,
) : IllegalArgumentException(message, cause)

interface ScoreConverter {
    val name: String
    val version: String

    fun supports(sourceType: ScoreSourceType): Boolean

    suspend fun convert(
        source: LocalScoreSource,
        outputDirectory: File,
        onProgress: suspend (Int) -> Unit,
    ): ConversionResult
}

class ScoreConverterRegistry(
    private val converters: List<ScoreConverter>,
) {
    fun converterFor(sourceType: ScoreSourceType): ScoreConverter =
        converters.firstOrNull { it.supports(sourceType) }
            ?: throw IllegalArgumentException("No converter registered for ${sourceType.storageValue}")
}

class PerformanceJsonImporter(
    private val parser: PerformanceParser = PerformanceParser(),
    private val maxNotes: Int = ImportLimits.MAX_PERFORMANCE_NOTES,
) : ScoreConverter {
    override val name: String = NAME
    override val version: String = VERSION

    override fun supports(sourceType: ScoreSourceType): Boolean =
        sourceType == ScoreSourceType.PERFORMANCE_JSON

    override suspend fun convert(
        source: LocalScoreSource,
        outputDirectory: File,
        onProgress: suspend (Int) -> Unit,
    ): ConversionResult {
        val coroutineContext = currentCoroutineContext()
        onProgress(45)
        val json = readCancellable(source.localFile)
        coroutineContext.ensureActive()
        onProgress(65)
        val performance = parser.parse(source.originalName, json, maxNotes)
        onProgress(82)
        val result =
            normalizeAndValidate(performance, outputDirectory, emptyList()) {
                coroutineContext.ensureActive()
            }
        onProgress(90)
        return result
    }

    private suspend fun readCancellable(file: File): String {
        val output = StringBuilder(file.length().coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        file.bufferedReader(Charsets.UTF_8).use { reader ->
            val buffer = CharArray(16 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = reader.read(buffer)
                if (count < 0) break
                output.append(buffer, 0, count)
            }
        }
        return output.toString()
    }

    companion object {
        const val NAME = "performance-json-importer"
        const val VERSION = "2.0.0"
        const val PERFORMANCE_FILE_V1 = "performance.v1.json"
        const val PERFORMANCE_FILE_V2 = "performance.v2.json"

        fun performanceFileName(version: Int): String =
            when (version) {
                1 -> PERFORMANCE_FILE_V1
                2 -> PERFORMANCE_FILE_V2
                else -> throw IllegalArgumentException("Unsupported Performance version $version")
            }
    }
}
