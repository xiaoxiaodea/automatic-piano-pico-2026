package com.example.automatic_piano_pico.importing

import com.example.automatic_piano_pico.domain.Performance
import com.example.automatic_piano_pico.domain.PerformanceJsonWriter
import com.example.automatic_piano_pico.domain.PerformanceParser
import com.example.automatic_piano_pico.library.ImportLimits
import java.io.File

internal fun normalizeAndValidate(
    performance: Performance,
    outputDirectory: File,
    diagnostics: List<ConversionDiagnostic>,
    cancellationCheck: () -> Unit = {},
): ConversionResult.Ready {
    val performanceDirectory = File(outputDirectory, "performance")
    check(performanceDirectory.mkdirs() || performanceDirectory.isDirectory) {
        "Unable to create normalized performance directory"
    }
    val target =
        File(
            performanceDirectory,
            PerformanceJsonImporter.performanceFileName(performance.version),
        )
    val json = PerformanceJsonWriter().write(performance)
    cancellationCheck()
    target.writeText(json, Charsets.UTF_8)
    cancellationCheck()
    val validated =
        PerformanceParser().parse(
            target.name,
            json,
            ImportLimits.MAX_PERFORMANCE_NOTES,
            ImportLimits.MAX_PERFORMANCE_EVENTS,
        )
    cancellationCheck()
    writeConversionDiagnostics(outputDirectory, diagnostics)
    return ConversionResult.Ready(validated, target, diagnostics)
}

internal fun writeConversionDiagnostics(
    outputDirectory: File,
    diagnostics: List<ConversionDiagnostic>,
) {
    val directory = File(outputDirectory, "diagnostics")
    check(directory.mkdirs() || directory.isDirectory) {
        "Unable to create conversion diagnostics directory"
    }
    val entries =
        diagnostics.joinToString(",\n") { diagnostic ->
            """
            |    {
            |      "code": "${diagnostic.code.jsonEscaped()}",
            |      "severity": "${diagnostic.severity.name}",
            |      "message": "${diagnostic.message.jsonEscaped()}"
            |    }
            """.trimMargin()
        }
    File(directory, "conversion.json").writeText(
        """
        |{
        |  "status": "READY",
        |  "diagnostics": [
        |$entries
        |  ]
        |}
        """.trimMargin() + "\n",
        Charsets.UTF_8,
    )
}

internal fun String.jsonEscaped(): String =
    buildString(length) {
        this@jsonEscaped.forEach { character ->
            when (character) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else ->
                    if (character.code < 0x20) {
                        append("\\u")
                        append(character.code.toString(16).padStart(4, '0'))
                    } else {
                        append(character)
                    }
            }
        }
    }
