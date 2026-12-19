package com.example.automatic_piano_pico.importing

import com.example.automatic_piano_pico.library.ScoreSourceType
import java.io.File

internal class FakeScoreConverter(
    private val supportedType: ScoreSourceType,
    private val result: ConversionResult,
) : ScoreConverter {
    override val name: String = "test-only-fake-converter"
    override val version: String = "test"

    override fun supports(sourceType: ScoreSourceType): Boolean = sourceType == supportedType

    override suspend fun convert(
        source: LocalScoreSource,
        outputDirectory: File,
        onProgress: suspend (Int) -> Unit,
    ): ConversionResult {
        onProgress(90)
        return result
    }
}
