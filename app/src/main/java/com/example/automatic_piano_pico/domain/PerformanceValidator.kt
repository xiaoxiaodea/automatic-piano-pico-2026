package com.example.automatic_piano_pico.domain

class PerformanceValidationException(message: String) : IllegalArgumentException(message)

class PerformanceValidator {
    internal fun validate(
        fileName: String,
        document: JsonValue,
        maxNotes: Int? = null,
        maxEvents: Int? = null,
    ): Performance {
        val root =
            document as? JsonValue.Object
                ?: rootError(fileName, "root", "expected a JSON object")

        val schema = root.requiredString(fileName, "schema")
        if (schema != SCHEMA) {
            rootError(fileName, "root.schema", "expected '$SCHEMA', found '$schema'")
        }

        val version = root.requiredInt(fileName, "version")
        if (version !in SUPPORTED_VERSIONS) {
            rootError(
                fileName,
                "root.version",
                "expected one of ${SUPPORTED_VERSIONS.joinToString()}, found $version",
            )
        }

        val declaredDuration = root.requiredFiniteDouble(fileName, "duration")
        if (declaredDuration !in 0.0..MAX_DURATION_SECONDS) {
            rootError(
                fileName,
                "root.duration",
                "must be in range 0..$MAX_DURATION_SECONDS seconds",
            )
        }

        val notesValue =
            root.fields["notes"]
                ?: rootError(fileName, "root.notes", "field is required")
        val notesArray =
            notesValue as? JsonValue.Array
                ?: rootError(fileName, "root.notes", "must be an array")
        if (notesArray.values.isEmpty()) {
            rootError(fileName, "root.notes", "must not be empty")
        }
        if (maxNotes != null && notesArray.values.size > maxNotes) {
            rootError(fileName, "root.notes", "exceeds the $maxNotes note limit")
        }
        if (notesArray.values.size > MAX_NOTES) {
            rootError(fileName, "root.notes", "exceeds the $MAX_NOTES note limit")
        }

        val seenIds = mutableSetOf<Int>()
        val notes =
            notesArray.values.mapIndexed { index, value ->
                val note = parseNote(fileName, version, index, value)
                if (!seenIds.add(note.id)) {
                    noteError(fileName, index, "id", "duplicate id ${note.id}")
                }
                note
            }
        val controls = parseControls(fileName, version, root.fields["controls"])
        val eventCount = notes.size * 2L + controls.size
        val effectiveMaxEvents = maxEvents?.coerceAtMost(MAX_EVENTS) ?: MAX_EVENTS
        if (eventCount > effectiveMaxEvents) {
            rootError(
                fileName,
                "root",
                "contains $eventCount scheduled events, exceeding the $effectiveMaxEvents event limit",
            )
        }

        val sortedNotes =
            notes.sortedWith(
                compareBy<PerformanceNote> { it.start }
                    .thenBy { it.channel }
                    .thenBy { it.hand.ordinal }
                    .thenBy { it.midi }
                    .thenBy { it.id }
            )
        val endEvents =
            notes.map { NoteEndEvent(it.end, it) }
                .sortedWith(compareBy<NoteEndEvent> { it.time }.thenBy { it.note.id })
        val actualDuration =
            maxOf(
                declaredDuration,
                notes.maxOf { it.end },
                controls.maxOfOrNull { it.time } ?: 0.0,
            )
        val title = root.requiredString(fileName, "title")
        if (title.isBlank() || title.length > MAX_TITLE_CHARS) {
            rootError(
                fileName,
                "root.title",
                "must contain 1..$MAX_TITLE_CHARS characters",
            )
        }

        return Performance(
            schema = schema,
            version = version,
            title = title,
            duration = actualDuration,
            source = parseSource(fileName, root.fields["source"]),
            generator = parseGenerator(fileName, root.fields["generator"]),
            tempos = parseTempos(fileName, root.fields["tempos"]),
            notes = sortedNotes,
            noteEndEvents = endEvents,
            controls = controls,
        )
    }

    private fun parseNote(
        fileName: String,
        version: Int,
        index: Int,
        value: JsonValue,
    ): PerformanceNote {
        val note =
            value as? JsonValue.Object
                ?: noteError(fileName, index, "note", "must be an object")

        val start = note.requiredFiniteDouble(fileName, index, "start")
        if (start !in 0.0..MAX_DURATION_SECONDS) {
            noteError(fileName, index, "start", "must be in range 0..$MAX_DURATION_SECONDS")
        }

        val duration = note.requiredFiniteDouble(fileName, index, "duration")
        if (duration <= 0.0 || duration > MAX_DURATION_SECONDS) {
            noteError(fileName, index, "duration", "must be in range (0, $MAX_DURATION_SECONDS]")
        }
        if (!(start + duration).isFinite()) {
            noteError(fileName, index, "duration", "start + duration must be finite")
        }
        if (start + duration > MAX_DURATION_SECONDS) {
            noteError(
                fileName,
                index,
                "duration",
                "start + duration must not exceed $MAX_DURATION_SECONDS seconds",
            )
        }

        val midi = note.requiredInt(fileName, index, "midi")
        if (midi !in MIN_MIDI..MAX_MIDI) {
            noteError(fileName, index, "midi", "must be in range $MIN_MIDI..$MAX_MIDI, found $midi")
        }

        val velocity = note.requiredInt(fileName, index, "velocity")
        if (velocity !in 1..127) {
            noteError(fileName, index, "velocity", "must be in range 1..127, found $velocity")
        }

        val handValue = note.requiredString(fileName, index, "hand")
        val hand =
            Hand.fromWireValue(handValue)
                ?: noteError(fileName, index, "hand", "must be 'left' or 'right', found '$handValue'")

        val finger = note.requiredInt(fileName, index, "finger")
        if (finger !in 1..5) {
            noteError(fileName, index, "finger", "must be in range 1..5, found $finger")
        }
        val channel =
            if (version >= VERSION_2) {
                note.requiredInt(fileName, index, "channel")
            } else {
                0
            }
        if (channel !in MIN_CHANNEL..MAX_CHANNEL) {
            noteError(
                fileName,
                index,
                "channel",
                "must be in range $MIN_CHANNEL..$MAX_CHANNEL, found $channel",
            )
        }

        val id = note.requiredInt(fileName, index, "id")
        if (id < 0) {
            noteError(fileName, index, "id", "must be greater than or equal to 0")
        }
        val measure = note.optionalInt(fileName, index, "measure") ?: 0
        if (measure !in 0..MAX_MEASURE_NUMBER) {
            noteError(fileName, index, "measure", "must be in range 0..$MAX_MEASURE_NUMBER")
        }
        val staff = note.optionalInt(fileName, index, "staff") ?: 0
        if (staff !in 0..MAX_STAFF_NUMBER) {
            noteError(fileName, index, "staff", "must be in range 0..$MAX_STAFF_NUMBER")
        }
        val cost = note.optionalFiniteDouble(fileName, index, "cost") ?: 0.0
        if (cost !in 0.0..MAX_COST) {
            noteError(fileName, index, "cost", "must be in range 0..$MAX_COST")
        }

        return PerformanceNote(
            id = id,
            start = start,
            duration = duration,
            midi = midi,
            velocity = velocity,
            hand = hand,
            finger = finger,
            measure = measure,
            staff = staff,
            cost = cost,
            channel = channel,
        )
    }

    private fun parseControls(
        fileName: String,
        version: Int,
        value: JsonValue?,
    ): List<PerformanceControl> {
        if (value == null || value == JsonValue.NullValue) {
            return emptyList()
        }
        if (version < VERSION_2) {
            rootError(fileName, "root.controls", "is available only in Performance version 2")
        }
        val array =
            value as? JsonValue.Array
                ?: rootError(fileName, "root.controls", "must be an array")
        if (array.values.size > MAX_CONTROLS) {
            rootError(fileName, "root.controls", "exceeds the $MAX_CONTROLS control limit")
        }
        data class ControlKey(
            val time: Double,
            val type: PerformanceControlType,
            val channel: Int,
        )
        val seen = mutableSetOf<ControlKey>()
        return array.values.mapIndexed { index, controlValue ->
            val control =
                controlValue as? JsonValue.Object
                    ?: controlError(fileName, index, "control", "must be an object")
            val time = control.requiredFiniteDouble(fileName, "time", "controls[$index]")
            if (time !in 0.0..MAX_DURATION_SECONDS) {
                controlError(
                    fileName,
                    index,
                    "time",
                    "must be in range 0..$MAX_DURATION_SECONDS",
                )
            }
            val typeValue = control.requiredString(fileName, "type", "controls[$index]")
            val type =
                PerformanceControlType.fromWireValue(typeValue)
                    ?: controlError(
                        fileName,
                        index,
                        "type",
                        "unsupported control type '$typeValue'",
                    )
            val channel = control.requiredInt(fileName, "channel", "controls[$index]")
            if (channel !in MIN_CHANNEL..MAX_CHANNEL) {
                controlError(
                    fileName,
                    index,
                    "channel",
                    "must be in range $MIN_CHANNEL..$MAX_CHANNEL, found $channel",
                )
            }
            val down = control.requiredBoolean(fileName, "down", "controls[$index]")
            val parsed = PerformanceControl(time, type, channel, down)
            if (!seen.add(ControlKey(time, type, channel))) {
                controlError(
                    fileName,
                    index,
                    "time",
                    "duplicate $typeValue event for channel $channel at $time",
                )
            }
            parsed
        }.sortedWith(
            compareBy<PerformanceControl> { it.time }
                .thenBy { it.channel }
                .thenBy { it.type.ordinal }
                .thenBy { it.down },
        )
    }

    private fun parseSource(fileName: String, value: JsonValue?): PerformanceSource? {
        if (value == null || value == JsonValue.NullValue) {
            return null
        }
        val source =
            value as? JsonValue.Object
                ?: rootError(fileName, "source", "must be an object")
        val sourceFile = source.optionalString(fileName, "file", "source")
        val sha256 = source.optionalString(fileName, "sha256", "source")
        val timeUnit = source.optionalString(fileName, "timeUnit", "source")
        val startMeasure = source.optionalInt(fileName, "startMeasure", "source")
        val measureCount = source.optionalInt(fileName, "measureCount", "source")
        sourceFile?.requireBounded(fileName, "source.file", MAX_METADATA_STRING_CHARS)
        sha256?.let {
            if (it.isNotEmpty() && !SHA256_PATTERN.matches(it)) {
                rootError(fileName, "source.sha256", "must be blank or 64 lowercase hex characters")
            }
        }
        timeUnit?.let {
            if (it != "seconds") {
                rootError(fileName, "source.timeUnit", "only 'seconds' is supported")
            }
        }
        if (startMeasure != null && startMeasure !in 0..MAX_MEASURE_NUMBER) {
            rootError(fileName, "source.startMeasure", "is outside the supported range")
        }
        if (measureCount != null && measureCount !in 0..MAX_MEASURE_NUMBER) {
            rootError(fileName, "source.measureCount", "is outside the supported range")
        }
        return PerformanceSource(sourceFile, sha256, timeUnit, startMeasure, measureCount)
    }

    private fun parseGenerator(fileName: String, value: JsonValue?): PerformanceGenerator? {
        if (value == null || value == JsonValue.NullValue) {
            return null
        }
        val generator =
            value as? JsonValue.Object
                ?: rootError(fileName, "generator", "must be an object")
        val name = generator.optionalString(fileName, "name", "generator")
        val version = generator.optionalString(fileName, "version", "generator")
        val handSize = generator.optionalString(fileName, "handSize", "generator")
        val depth = generator.optionalInt(fileName, "depth", "generator")
        name?.requireBounded(fileName, "generator.name", MAX_METADATA_STRING_CHARS)
        version?.requireBounded(fileName, "generator.version", MAX_METADATA_STRING_CHARS)
        handSize?.requireBounded(fileName, "generator.handSize", MAX_METADATA_STRING_CHARS)
        if (depth != null && depth !in 0..MAX_GENERATOR_DEPTH) {
            rootError(fileName, "generator.depth", "must be in range 0..$MAX_GENERATOR_DEPTH")
        }
        return PerformanceGenerator(name, version, handSize, depth)
    }

    private fun parseTempos(fileName: String, value: JsonValue?): List<TempoPoint> {
        if (value == null || value == JsonValue.NullValue) {
            return emptyList()
        }
        val tempos =
            value as? JsonValue.Array
                ?: rootError(fileName, "tempos", "must be an array")
        if (tempos.values.size > MAX_TEMPOS) {
            rootError(fileName, "root.tempos", "exceeds the $MAX_TEMPOS tempo limit")
        }
        return tempos.values.mapIndexed { index, tempoValue ->
            val tempo =
                tempoValue as? JsonValue.Object
                    ?: rootError(fileName, "tempos[$index]", "must be an object")
            val bpm = tempo.requiredFiniteDouble(fileName, "bpm", "tempos[$index]")
            if (bpm <= 0.0 || bpm > MAX_BPM) {
                rootError(fileName, "tempos[$index].bpm", "must be in range (0, $MAX_BPM]")
            }
            val beat = tempo.requiredFiniteDouble(fileName, "beat", "tempos[$index]")
            val time = tempo.requiredFiniteDouble(fileName, "time", "tempos[$index]")
            if (beat !in 0.0..MAX_TEMPO_BEAT) {
                rootError(fileName, "tempos[$index].beat", "must be in range 0..$MAX_TEMPO_BEAT")
            }
            if (time !in 0.0..MAX_DURATION_SECONDS) {
                rootError(
                    fileName,
                    "tempos[$index].time",
                    "must be in range 0..$MAX_DURATION_SECONDS",
                )
            }
            TempoPoint(
                beat = beat,
                bpm = bpm,
                time = time,
            )
        }
    }

    private fun JsonValue.Object.requiredBoolean(
        fileName: String,
        field: String,
        prefix: String = "root",
    ): Boolean {
        val value = fields[field] ?: rootError(fileName, "$prefix.$field", "field is required")
        return (value as? JsonValue.BooleanValue)?.value
            ?: rootError(fileName, "$prefix.$field", "must be a boolean")
    }

    private fun JsonValue.Object.requiredString(
        fileName: String,
        field: String,
        prefix: String = "root",
    ): String {
        val value = fields[field] ?: rootError(fileName, "$prefix.$field", "field is required")
        return (value as? JsonValue.StringValue)?.value
            ?: rootError(fileName, "$prefix.$field", "must be a string")
    }

    private fun JsonValue.Object.optionalString(
        fileName: String,
        field: String,
        prefix: String = "root",
    ): String? {
        val value = fields[field] ?: return null
        if (value == JsonValue.NullValue) return null
        return (value as? JsonValue.StringValue)?.value
            ?: rootError(fileName, "$prefix.$field", "must be a string")
    }

    private fun JsonValue.Object.requiredInt(
        fileName: String,
        field: String,
        prefix: String = "root",
    ): Int {
        val value = requiredFiniteDouble(fileName, field, prefix)
        if (value % 1.0 != 0.0 || value < Int.MIN_VALUE || value > Int.MAX_VALUE) {
            rootError(fileName, "$prefix.$field", "must be an integer")
        }
        return value.toInt()
    }

    private fun JsonValue.Object.optionalInt(
        fileName: String,
        field: String,
        prefix: String,
    ): Int? {
        val value = fields[field] ?: return null
        if (value == JsonValue.NullValue) return null
        val number =
            (value as? JsonValue.NumberValue)?.value
                ?: rootError(fileName, "$prefix.$field", "must be a number")
        if (!number.isFinite() || number % 1.0 != 0.0 || number < Int.MIN_VALUE || number > Int.MAX_VALUE) {
            rootError(fileName, "$prefix.$field", "must be a finite integer")
        }
        return number.toInt()
    }

    private fun JsonValue.Object.requiredFiniteDouble(
        fileName: String,
        field: String,
        prefix: String = "root",
    ): Double {
        val value = fields[field] ?: rootError(fileName, "$prefix.$field", "field is required")
        val number =
            (value as? JsonValue.NumberValue)?.value
                ?: rootError(fileName, "$prefix.$field", "must be a number")
        if (!number.isFinite()) {
            rootError(fileName, "$prefix.$field", "must be finite")
        }
        return number
    }

    private fun JsonValue.Object.requiredString(
        fileName: String,
        noteIndex: Int,
        field: String,
    ): String {
        val value = fields[field] ?: noteError(fileName, noteIndex, field, "field is required")
        return (value as? JsonValue.StringValue)?.value
            ?: noteError(fileName, noteIndex, field, "must be a string")
    }

    private fun JsonValue.Object.requiredInt(
        fileName: String,
        noteIndex: Int,
        field: String,
    ): Int {
        val value = requiredFiniteDouble(fileName, noteIndex, field)
        if (value % 1.0 != 0.0 || value < Int.MIN_VALUE || value > Int.MAX_VALUE) {
            noteError(fileName, noteIndex, field, "must be an integer")
        }
        return value.toInt()
    }

    private fun JsonValue.Object.optionalInt(
        fileName: String,
        noteIndex: Int,
        field: String,
    ): Int? {
        val value = fields[field] ?: return null
        if (value == JsonValue.NullValue) return null
        val number =
            (value as? JsonValue.NumberValue)?.value
                ?: noteError(fileName, noteIndex, field, "must be a number")
        if (!number.isFinite() || number % 1.0 != 0.0 || number < Int.MIN_VALUE || number > Int.MAX_VALUE) {
            noteError(fileName, noteIndex, field, "must be a finite integer")
        }
        return number.toInt()
    }

    private fun JsonValue.Object.requiredFiniteDouble(
        fileName: String,
        noteIndex: Int,
        field: String,
    ): Double {
        val value = fields[field] ?: noteError(fileName, noteIndex, field, "field is required")
        val number =
            (value as? JsonValue.NumberValue)?.value
                ?: noteError(fileName, noteIndex, field, "must be a number")
        if (!number.isFinite()) {
            noteError(fileName, noteIndex, field, "must be finite")
        }
        return number
    }

    private fun JsonValue.Object.optionalFiniteDouble(
        fileName: String,
        noteIndex: Int,
        field: String,
    ): Double? {
        val value = fields[field] ?: return null
        if (value == JsonValue.NullValue) return null
        val number =
            (value as? JsonValue.NumberValue)?.value
                ?: noteError(fileName, noteIndex, field, "must be a number")
        if (!number.isFinite()) {
            noteError(fileName, noteIndex, field, "must be finite")
        }
        return number
    }

    private fun String.requireBounded(
        fileName: String,
        field: String,
        maxChars: Int,
    ) {
        if (length > maxChars) {
            rootError(fileName, field, "exceeds the $maxChars character limit")
        }
    }

    private fun rootError(
        fileName: String,
        field: String,
        reason: String,
    ): Nothing = throw PerformanceValidationException("$fileName: $field: $reason")

    private fun noteError(
        fileName: String,
        index: Int,
        field: String,
        reason: String,
    ): Nothing = throw PerformanceValidationException("$fileName: notes[$index].$field: $reason")

    private fun controlError(
        fileName: String,
        index: Int,
        field: String,
        reason: String,
    ): Nothing =
        throw PerformanceValidationException("$fileName: controls[$index].$field: $reason")

    companion object {
        const val SCHEMA = "automatic-piano-performance"
        const val VERSION_1 = 1
        const val VERSION_2 = 2
        const val VERSION = VERSION_2
        const val MIN_MIDI = 21
        const val MAX_MIDI = 108
        const val MIN_CHANNEL = 0
        const val MAX_CHANNEL = 15
        const val MAX_NOTES = 250_000
        const val MAX_CONTROLS = 250_000
        const val MAX_EVENTS = 500_000
        const val MAX_TEMPOS = 100_000
        const val MAX_DURATION_SECONDS = 86_400.0
        const val MAX_TITLE_CHARS = 256
        const val MAX_METADATA_STRING_CHARS = 1_024
        const val MAX_MEASURE_NUMBER = 1_000_000
        const val MAX_STAFF_NUMBER = 64
        const val MAX_GENERATOR_DEPTH = 10_000
        const val MAX_BPM = 1_000.0
        const val MAX_TEMPO_BEAT = 10_000_000.0
        const val MAX_COST = 1_000_000_000_000.0
        val SHA256_PATTERN = Regex("[0-9a-f]{64}")
        val SUPPORTED_VERSIONS = setOf(VERSION_1, VERSION_2)
    }
}
