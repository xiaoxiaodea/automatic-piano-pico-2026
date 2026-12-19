package com.example.automatic_piano_pico.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PerformanceParserTest {
    private val parser = PerformanceParser()

    @Test
    fun validJsonParses() {
        val performance = parser.parse("smoke.performance.json", resource("smoke.performance.json"))

        assertEquals("Smoke Test", performance.title)
        assertEquals(8, performance.notes.size)
        assertEquals(3.0, performance.duration, 0.000_001)
        assertEquals(listOf(0, 1, 2, 3), performance.notes.take(4).map { it.id })
    }

    @Test
    fun wrongSchemaIsRejected() {
        val error =
            expectValidationError(
                "wrong-schema.json",
                document(schema = "other-schema"),
            )

        assertTrue(error.message.orEmpty().contains("wrong-schema.json"))
        assertTrue(error.message.orEmpty().contains("root.schema"))
        assertTrue(error.message.orEmpty().contains("automatic-piano-performance"))
    }

    @Test
    fun titleIsRequiredInsteadOfFallingBackToTheFileName() {
        val withoutTitle =
            document().replace(
                "  \"title\": \"Test\",\n",
                "",
            )

        val error = expectValidationError("missing-title.performance.json", withoutTitle)

        assertTrue(error.message.orEmpty().contains("missing-title.performance.json"))
        assertTrue(error.message.orEmpty().contains("root.title"))
        assertTrue(error.message.orEmpty().contains("field is required"))
    }

    @Test
    fun unsupportedVersionIsRejected() {
        val error =
            expectValidationError(
                "wrong-version.json",
                document(version = 3),
            )

        assertTrue(error.message.orEmpty().contains("wrong-version.json"))
        assertTrue(error.message.orEmpty().contains("root.version"))
        assertTrue(error.message.orEmpty().contains("expected one of 1, 2"))
    }

    @Test
    fun invalidNoteFieldsIdentifyFileIndexAndField() {
        val cases =
            listOf(
                "start" to "\"start\": -0.1",
                "duration" to "\"duration\": 0.0",
                "midi" to "\"midi\": 109",
                "velocity" to "\"velocity\": 0",
                "hand" to "\"hand\": \"center\"",
                "finger" to "\"finger\": 6",
            )

        cases.forEach { (field, replacement) ->
            val json = document(noteOverrides = mapOf(field to replacement.substringAfter(": ")))
            val error = expectValidationError("invalid-$field.json", json)
            val message = error.message.orEmpty()
            assertTrue(message, message.contains("invalid-$field.json"))
            assertTrue(message, message.contains("notes[0].$field"))
        }
    }

    @Test
    fun nonFiniteLikeValuesAreRejectedAtTheirField() {
        val error =
            expectValidationError(
                "not-finite.json",
                document(noteOverrides = mapOf("start" to "1e309")),
            )

        assertTrue(error.message.orEmpty().contains("notes[0].start"))
        assertTrue(error.message.orEmpty().contains("must be finite"))
    }

    @Test
    fun excessivelyLargeStartIsRejectedAtStartField() {
        val error =
            expectValidationError(
                "overflowing-end.json",
                document(
                    noteOverrides =
                        mapOf(
                            "start" to "1.7e308",
                            "duration" to "1.7e308",
                        )
                ),
            )

        assertTrue(error.message.orEmpty().contains("notes[0].start"))
        assertTrue(error.message.orEmpty().contains("86400"))
    }

    @Test
    fun versionOneRemainsCompatibleWithImplicitChannelZero() {
        val performance = parser.parse("legacy-v1.json", document(version = 1))

        assertEquals(1, performance.version)
        assertEquals(0, performance.notes.single().channel)
        assertTrue(performance.controls.isEmpty())
    }

    @Test
    fun versionTwoParsesChannelsControlsAndCanonicalEqualTimeOrder() {
        val performance =
            parser.parse(
                "v2.json",
                """
                {
                  "schema": "automatic-piano-performance",
                  "version": 2,
                  "title": "Pedal",
                  "duration": 1.0,
                  "notes": [
                    ${note(id = 1, start = 0.0, duration = 0.5, overrides = mapOf("channel" to "3"))},
                    ${note(id = 2, start = 0.5, duration = 0.25, midi = 64, overrides = mapOf("channel" to "3"))}
                  ],
                  "controls": [
                    {"time": 0.25, "type": "sustain", "channel": 3, "down": true},
                    {"time": 0.5, "type": "sustain", "channel": 3, "down": false}
                  ]
                }
                """.trimIndent(),
            )

        assertEquals(listOf(3, 3), performance.notes.map { it.channel })
        assertEquals(listOf(true, false), performance.controls.map { it.down })
        assertEquals(
            listOf(
                PerformanceEvent.NoteOff::class,
                PerformanceEvent.Control::class,
                PerformanceEvent.NoteOn::class,
            ),
            performance.events.filter { it.time == 0.5 }.map { it::class },
        )
    }

    @Test
    fun versionTwoRequiresAValidChannelAndRejectsDuplicateControls() {
        val missingChannel =
            expectValidationError(
                "missing-channel.json",
                document(version = 2),
            )
        assertTrue(missingChannel.message.orEmpty().contains("notes[0].channel"))

        val duplicate =
            expectValidationError(
                "duplicate-control.json",
                """
                {
                  "schema": "automatic-piano-performance",
                  "version": 2,
                  "duration": 1.0,
                  "notes": [${note(overrides = mapOf("channel" to "0"))}],
                  "controls": [
                    {"time": 0.25, "type": "sustain", "channel": 0, "down": true},
                    {"time": 0.25, "type": "sustain", "channel": 0, "down": false}
                  ]
                }
                """.trimIndent(),
            )
        assertTrue(duplicate.message.orEmpty().contains("controls[1].time"))
        assertTrue(duplicate.message.orEmpty().contains("duplicate sustain event"))
    }

    @Test
    fun versionOneRejectsControlsInsteadOfSilentlyIgnoringThem() {
        val error =
            expectValidationError(
                "v1-controls.json",
                """
                {
                  "schema": "automatic-piano-performance",
                  "version": 1,
                  "duration": 1.0,
                  "notes": [${note()}],
                  "controls": []
                }
                """.trimIndent(),
            )

        assertTrue(error.message.orEmpty().contains("root.controls"))
        assertTrue(error.message.orEmpty().contains("version 2"))
    }

    @Test
    fun invalidFixtureLocatesMidi() {
        val error =
            expectValidationError(
                "invalid.performance.json",
                resource("invalid.performance.json"),
            )

        val message = error.message.orEmpty()
        assertTrue(message, message.contains("invalid.performance.json"))
        assertTrue(message, message.contains("notes[0].midi"))
        assertTrue(message, message.contains("21..108"))
    }

    @Test
    fun unsortedNotesUseDeterministicStartHandMidiIdOrder() {
        val json =
            """
            {
              "schema": "automatic-piano-performance",
              "version": 1,
              "title": "Sort",
              "duration": 2.0,
              "notes": [
                ${note(id = 9, start = 1.0, midi = 65, hand = "right")},
                ${note(id = 7, start = 0.0, midi = 64, hand = "right")},
                ${note(id = 5, start = 0.0, midi = 60, hand = "left")},
                ${note(id = 3, start = 0.0, midi = 60, hand = "right")},
                ${note(id = 1, start = 0.0, midi = 60, hand = "right")}
              ]
            }
            """.trimIndent()

        val performance = parser.parse("sort.json", json)

        assertEquals(listOf(5, 1, 3, 7, 9), performance.notes.map { it.id })
    }

    @Test
    fun endEventsUseEndTimeThenIdOrder() {
        val json =
            """
            {
              "schema": "automatic-piano-performance",
              "version": 1,
              "title": "Ends",
              "duration": 2.0,
              "notes": [
                ${note(id = 2, start = 0.0, duration = 1.0)},
                ${note(id = 1, start = 0.5, duration = 0.5)},
                ${note(id = 3, start = 0.0, duration = 0.25)}
              ]
            }
            """.trimIndent()

        val performance = parser.parse("ends.json", json)

        assertEquals(listOf(3, 1, 2), performance.noteEndEvents.map { it.note.id })
    }

    @Test
    fun actualDurationExtendsToLastNoteEnd() {
        val json =
            """
            {
              "schema": "automatic-piano-performance",
              "version": 1,
              "title": "Duration",
              "duration": 0.5,
              "notes": [${note(id = 0, start = 1.25, duration = 0.75)}]
            }
            """.trimIndent()

        val performance = parser.parse("duration.json", json)

        assertEquals(2.0, performance.duration, 0.000_001)
    }

    @Test
    fun configuredAggregateEventLimitRejectsBeforeScheduling() {
        val error =
            try {
                parser.parse("event-limit.json", document(), maxEvents = 1)
                fail("Expected PerformanceValidationException")
                error("unreachable")
            } catch (error: PerformanceValidationException) {
                error
            }

        assertTrue(error.message.orEmpty().contains("2 scheduled events"))
        assertTrue(error.message.orEmpty().contains("1 event limit"))
    }

    @Test
    fun maliciousNestingAndDuplicateObjectKeysAreRejectedAsSyntax() {
        val nested = "[".repeat(65) + "null" + "]".repeat(65)
        val nestingError = expectValidationError("nested.json", nested)
        assertTrue(nestingError.message.orEmpty().contains("nesting exceeds"))

        val duplicateKey =
            expectValidationError(
                "duplicate-key.json",
                """{"schema":"a","schema":"b"}""",
            )
        assertTrue(duplicateKey.message.orEmpty().contains("duplicate object key"))
    }

    @Test
    fun metadataAndOptionalNoteFieldsHaveHardBounds() {
        val titleError =
            expectValidationError(
                "title.json",
                document().replace("\"Test\"", "\"${"x".repeat(257)}\""),
            )
        assertTrue(titleError.message.orEmpty().contains("root.title"))

        val idError =
            expectValidationError(
                "id.json",
                document(noteOverrides = mapOf("id" to "-1")),
            )
        assertTrue(idError.message.orEmpty().contains("notes[0].id"))
    }

    private fun expectValidationError(
        fileName: String,
        json: String,
    ): PerformanceValidationException =
        try {
            parser.parse(fileName, json)
            fail("Expected PerformanceValidationException")
            error("unreachable")
        } catch (error: PerformanceValidationException) {
            error
        }

    private fun resource(name: String): String =
        requireNotNull(javaClass.classLoader?.getResource(name)) { "Missing test resource $name" }
            .readText()

    private fun document(
        schema: String = "automatic-piano-performance",
        version: Int = 1,
        noteOverrides: Map<String, String> = emptyMap(),
    ): String =
        """
        {
          "schema": "$schema",
          "version": $version,
          "title": "Test",
          "duration": 1.0,
          "notes": [${note(overrides = noteOverrides)}]
        }
        """.trimIndent()

    private fun note(
        id: Int = 0,
        start: Double = 0.0,
        duration: Double = 0.5,
        midi: Int = 60,
        hand: String = "right",
        overrides: Map<String, String> = emptyMap(),
    ): String {
        val fields =
            linkedMapOf(
                "id" to id.toString(),
                "start" to start.toString(),
                "duration" to duration.toString(),
                "midi" to midi.toString(),
                "velocity" to "96",
                "hand" to "\"$hand\"",
                "finger" to "1",
                "measure" to "1",
                "staff" to "0",
                "cost" to "0.0",
            )
        fields.putAll(overrides)
        return fields.entries.joinToString(prefix = "{", postfix = "}") { (key, value) ->
            "\"$key\": $value"
        }
    }
}
