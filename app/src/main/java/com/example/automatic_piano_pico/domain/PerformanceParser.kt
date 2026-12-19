package com.example.automatic_piano_pico.domain

class PerformanceParser(
    private val validator: PerformanceValidator = PerformanceValidator(),
) {
    fun parse(
        fileName: String,
        json: String,
        maxNotes: Int? = null,
        maxEvents: Int? = null,
    ): Performance {
        require(maxNotes == null || maxNotes >= 0) { "maxNotes must not be negative" }
        require(maxEvents == null || maxEvents >= 0) { "maxEvents must not be negative" }
        if (json.length > MAX_JSON_CHARS) {
            throw PerformanceValidationException(
                "$fileName: root.json: exceeds the $MAX_JSON_CHARS character limit"
            )
        }
        val document =
            try {
                SimpleJsonParser(
                    text = json,
                    maxArraySize = MAX_ARRAY_VALUES,
                    maxObjectFields = MAX_OBJECT_FIELDS,
                    maxNestingDepth = MAX_NESTING_DEPTH,
                    maxTotalValues = MAX_TOTAL_JSON_VALUES,
                ).parse()
            } catch (error: JsonSyntaxException) {
                throw PerformanceValidationException(
                    "$fileName: root.json: invalid JSON at offset ${error.offset}: ${error.message}"
                )
            }
        return validator.validate(fileName, document, maxNotes, maxEvents)
    }

    private companion object {
        const val MAX_JSON_CHARS = 50 * 1024 * 1024
        const val MAX_ARRAY_VALUES = 500_000
        const val MAX_OBJECT_FIELDS = 128
        const val MAX_NESTING_DEPTH = 64
        const val MAX_TOTAL_JSON_VALUES = 5_000_000
    }
}
