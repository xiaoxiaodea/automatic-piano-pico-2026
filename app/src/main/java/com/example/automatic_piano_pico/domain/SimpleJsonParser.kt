package com.example.automatic_piano_pico.domain

internal sealed interface JsonValue {
    data class Object(val fields: Map<String, JsonValue>) : JsonValue

    data class Array(val values: List<JsonValue>) : JsonValue

    data class StringValue(val value: String) : JsonValue

    data class NumberValue(val value: Double) : JsonValue

    data class BooleanValue(val value: Boolean) : JsonValue

    data object NullValue : JsonValue
}

internal class JsonSyntaxException(
    val offset: Int,
    reason: String,
) : IllegalArgumentException(reason)

internal class SimpleJsonParser(
    private val text: String,
    private val maxArraySize: Int = Int.MAX_VALUE,
    private val maxObjectFields: Int = Int.MAX_VALUE,
    private val maxNestingDepth: Int = Int.MAX_VALUE,
    private val maxTotalValues: Int = Int.MAX_VALUE,
) {
    private var index = 0
    private var totalValues = 0

    fun parse(): JsonValue {
        skipWhitespace()
        if (index >= text.length) {
            fail("document is empty")
        }
        val value = readValue(depth = 0)
        skipWhitespace()
        if (index != text.length) {
            fail("unexpected trailing content")
        }
        return value
    }

    private fun readValue(depth: Int): JsonValue {
        if (depth > maxNestingDepth) {
            fail("JSON nesting exceeds the $maxNestingDepth level limit")
        }
        totalValues += 1
        if (totalValues > maxTotalValues) {
            fail("JSON value count exceeds the $maxTotalValues item limit")
        }
        skipWhitespace()
        if (index >= text.length) {
            fail("unexpected end of document")
        }
        return when (text[index]) {
            '{' -> readObject(depth)
            '[' -> readArray(depth)
            '"' -> JsonValue.StringValue(readString())
            't' -> {
                readLiteral("true")
                JsonValue.BooleanValue(true)
            }
            'f' -> {
                readLiteral("false")
                JsonValue.BooleanValue(false)
            }
            'n' -> {
                readLiteral("null")
                JsonValue.NullValue
            }
            '-', in '0'..'9' -> JsonValue.NumberValue(readNumber())
            else -> fail("unexpected character '${text[index]}'")
        }
    }

    private fun readObject(depth: Int): JsonValue.Object {
        expect('{')
        skipWhitespace()
        val fields = linkedMapOf<String, JsonValue>()
        if (consumeIf('}')) {
            return JsonValue.Object(fields)
        }
        while (true) {
            skipWhitespace()
            if (index >= text.length || text[index] != '"') {
                fail("object key must be a string")
            }
            val key = readString()
            skipWhitespace()
            expect(':')
            val value = readValue(depth + 1)
            if (fields.put(key, value) != null) {
                fail("duplicate object key '$key'")
            }
            if (fields.size > maxObjectFields) {
                fail("object exceeds the $maxObjectFields field limit")
            }
            skipWhitespace()
            if (consumeIf('}')) {
                return JsonValue.Object(fields)
            }
            expect(',')
        }
    }

    private fun readArray(depth: Int): JsonValue.Array {
        expect('[')
        skipWhitespace()
        val values = mutableListOf<JsonValue>()
        if (consumeIf(']')) {
            return JsonValue.Array(values)
        }
        while (true) {
            values += readValue(depth + 1)
            if (values.size > maxArraySize) {
                fail("array exceeds the $maxArraySize item limit")
            }
            skipWhitespace()
            if (consumeIf(']')) {
                return JsonValue.Array(values)
            }
            expect(',')
        }
    }

    private fun readString(): String {
        expect('"')
        val output = StringBuilder()
        while (index < text.length) {
            val character = text[index++]
            when (character) {
                '"' -> return output.toString()
                '\\' -> output.append(readEscapedCharacter())
                in '\u0000'..'\u001F' -> fail("unescaped control character in string")
                else -> output.append(character)
            }
        }
        fail("unterminated string")
    }

    private fun readEscapedCharacter(): Char {
        if (index >= text.length) {
            fail("unterminated escape sequence")
        }
        return when (val escaped = text[index++]) {
            '"', '\\', '/' -> escaped
            'b' -> '\b'
            'f' -> '\u000C'
            'n' -> '\n'
            'r' -> '\r'
            't' -> '\t'
            'u' -> readUnicodeEscape()
            else -> fail("invalid escape sequence '\\$escaped'")
        }
    }

    private fun readUnicodeEscape(): Char {
        if (index + 4 > text.length) {
            fail("incomplete unicode escape")
        }
        val hex = text.substring(index, index + 4)
        val value = hex.toIntOrNull(16) ?: fail("invalid unicode escape '$hex'")
        index += 4
        return value.toChar()
    }

    private fun readNumber(): Double {
        val start = index
        consumeIf('-')
        if (consumeIf('0')) {
            if (index < text.length && text[index].isDigit()) {
                fail("leading zero is not allowed")
            }
        } else {
            readDigits("expected digit")
        }
        if (consumeIf('.')) {
            readDigits("fraction must contain a digit")
        }
        if (index < text.length && (text[index] == 'e' || text[index] == 'E')) {
            index += 1
            if (index < text.length && (text[index] == '+' || text[index] == '-')) {
                index += 1
            }
            readDigits("exponent must contain a digit")
        }
        val literal = text.substring(start, index)
        return literal.toDoubleOrNull() ?: fail("invalid number '$literal'")
    }

    private fun readDigits(reason: String) {
        val start = index
        while (index < text.length && text[index].isDigit()) {
            index += 1
        }
        if (start == index) {
            fail(reason)
        }
    }

    private fun readLiteral(literal: String) {
        if (!text.regionMatches(index, literal, 0, literal.length)) {
            fail("expected '$literal'")
        }
        index += literal.length
    }

    private fun skipWhitespace() {
        while (index < text.length && text[index] in " \t\r\n") {
            index += 1
        }
    }

    private fun expect(expected: Char) {
        if (index >= text.length || text[index] != expected) {
            fail("expected '$expected'")
        }
        index += 1
    }

    private fun consumeIf(expected: Char): Boolean {
        if (index < text.length && text[index] == expected) {
            index += 1
            return true
        }
        return false
    }

    private fun fail(reason: String): Nothing = throw JsonSyntaxException(index, reason)
}
