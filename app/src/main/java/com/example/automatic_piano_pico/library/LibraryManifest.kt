package com.example.automatic_piano_pico.library

data class LibraryManifest(
    val pieceId: String,
    val title: String,
    val sourceHash: String,
    val sourceType: String,
    val converterName: String,
    val converterVersion: String,
    val performanceSchema: String,
    val performanceVersion: Int,
    val performancePath: String,
) {
    fun toJson(): String =
        """
        {
          "format": "automatic-piano-library-piece",
          "version": 2,
          "pieceId": "${pieceId.jsonEscaped()}",
          "title": "${title.jsonEscaped()}",
          "sourceHash": "${sourceHash.jsonEscaped()}",
          "sourceType": "${sourceType.jsonEscaped()}",
          "converter": {
            "name": "${converterName.jsonEscaped()}",
            "version": "${converterVersion.jsonEscaped()}"
          },
          "performance": {
            "schema": "${performanceSchema.jsonEscaped()}",
            "version": $performanceVersion,
            "path": "${performancePath.jsonEscaped()}"
          }
        }
        """.trimIndent() + "\n"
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
