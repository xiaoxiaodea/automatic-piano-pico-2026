package com.example.automatic_piano_pico.domain

class PerformanceJsonWriter {
    fun write(performance: Performance): String =
        buildString {
            appendLine("{")
            appendLine("  \"schema\": \"${performance.schema.escapeJson()}\",")
            appendLine("  \"version\": ${performance.version},")
            appendLine("  \"title\": \"${performance.title.escapeJson()}\",")
            appendLine("  \"duration\": ${performance.duration},")
            performance.source?.let { source ->
                appendLine("  \"source\": {")
                appendNullableString("file", source.file, trailingComma = true, indent = "    ")
                appendNullableString("sha256", source.sha256, trailingComma = true, indent = "    ")
                appendNullableString("timeUnit", source.timeUnit, trailingComma = true, indent = "    ")
                appendNullableNumber(
                    "startMeasure",
                    source.startMeasure,
                    trailingComma = true,
                    indent = "    ",
                )
                appendNullableNumber(
                    "measureCount",
                    source.measureCount,
                    trailingComma = false,
                    indent = "    ",
                )
                appendLine("  },")
            }
            performance.generator?.let { generator ->
                appendLine("  \"generator\": {")
                appendNullableString("name", generator.name, trailingComma = true, indent = "    ")
                appendNullableString("version", generator.version, trailingComma = true, indent = "    ")
                appendNullableString("handSize", generator.handSize, trailingComma = true, indent = "    ")
                appendNullableNumber("depth", generator.depth, trailingComma = false, indent = "    ")
                appendLine("  },")
            }
            if (performance.tempos.isNotEmpty()) {
                appendLine("  \"tempos\": [")
                performance.tempos.forEachIndexed { index, tempo ->
                    appendLine("    {")
                    appendLine("      \"beat\": ${tempo.beat},")
                    appendLine("      \"bpm\": ${tempo.bpm},")
                    appendLine("      \"time\": ${tempo.time}")
                    append("    }")
                    appendLine(if (index == performance.tempos.lastIndex) "" else ",")
                }
                appendLine("  ],")
            }
            appendLine("  \"notes\": [")
            performance.notes.forEachIndexed { index, note ->
                appendLine("    {")
                appendLine("      \"id\": ${note.id},")
                appendLine("      \"start\": ${note.start},")
                appendLine("      \"duration\": ${note.duration},")
                appendLine("      \"midi\": ${note.midi},")
                appendLine("      \"velocity\": ${note.velocity},")
                if (performance.version >= PerformanceValidator.VERSION_2) {
                    appendLine("      \"channel\": ${note.channel},")
                }
                appendLine("      \"hand\": \"${note.hand.wireValue}\",")
                appendLine("      \"finger\": ${note.finger},")
                appendLine("      \"measure\": ${note.measure},")
                appendLine("      \"staff\": ${note.staff},")
                appendLine("      \"cost\": ${note.cost}")
                append("    }")
                appendLine(if (index == performance.notes.lastIndex) "" else ",")
            }
            append("  ]")
            if (
                performance.version >= PerformanceValidator.VERSION_2 &&
                    performance.controls.isNotEmpty()
            ) {
                appendLine(",")
                appendLine("  \"controls\": [")
                performance.controls.forEachIndexed { index, control ->
                    appendLine("    {")
                    appendLine("      \"time\": ${control.time},")
                    appendLine("      \"type\": \"${control.type.wireValue}\",")
                    appendLine("      \"channel\": ${control.channel},")
                    appendLine("      \"down\": ${control.down}")
                    append("    }")
                    appendLine(if (index == performance.controls.lastIndex) "" else ",")
                }
                appendLine("  ]")
            } else {
                appendLine()
            }
            appendLine("}")
        }

    private fun StringBuilder.appendNullableString(
        name: String,
        value: String?,
        trailingComma: Boolean,
        indent: String,
    ) {
        append(indent)
        append('"')
        append(name)
        append("\": ")
        if (value == null) {
            append("null")
        } else {
            append('"')
            append(value.escapeJson())
            append('"')
        }
        if (trailingComma) append(',')
        appendLine()
    }

    private fun StringBuilder.appendNullableNumber(
        name: String,
        value: Int?,
        trailingComma: Boolean,
        indent: String,
    ) {
        append(indent)
        append('"')
        append(name)
        append("\": ")
        append(value?.toString() ?: "null")
        if (trailingComma) append(',')
        appendLine()
    }

    private fun String.escapeJson(): String =
        buildString(length) {
            this@escapeJson.forEach { character ->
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
}
