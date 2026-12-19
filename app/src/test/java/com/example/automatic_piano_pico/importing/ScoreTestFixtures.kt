package com.example.automatic_piano_pico.importing

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal object ScoreTestFixtures {
    fun midi(
        format: Int,
        ppq: Int = 480,
        tracks: List<ByteArray>,
    ): ByteArray =
        ByteArrayOutputStream().apply {
            writeAscii("MThd")
            writeU32(6)
            writeU16(format)
            writeU16(tracks.size)
            writeU16(ppq)
            tracks.forEach { track ->
                writeAscii("MTrk")
                writeU32(track.size)
                write(track)
            }
        }.toByteArray()

    fun track(vararg events: ByteArray): ByteArray =
        ByteArrayOutputStream().apply {
            events.forEach { write(it) }
            write(event(0, 0xff, 0x2f, 0x00))
        }.toByteArray()

    fun event(
        delta: Int,
        vararg bytes: Int,
    ): ByteArray =
        ByteArrayOutputStream().apply {
            write(vlq(delta))
            bytes.forEach(::write)
        }.toByteArray()

    fun tempo(
        delta: Int,
        microsecondsPerQuarter: Int,
    ): ByteArray =
        event(
            delta,
            0xff,
            0x51,
            0x03,
            microsecondsPerQuarter ushr 16 and 0xff,
            microsecondsPerQuarter ushr 8 and 0xff,
            microsecondsPerQuarter and 0xff,
        )

    fun namedTrack(
        name: String,
        vararg events: ByteArray,
    ): ByteArray =
        track(
            event(
                0,
                0xff,
                0x03,
                name.toByteArray(Charsets.UTF_8).size,
                *name.toByteArray(Charsets.UTF_8).map { it.toInt() and 0xff }.toIntArray(),
            ),
            *events,
        )

    fun minimalMusicXml(
        body: String,
        title: String = "Generated Test Score",
    ): String =
        """
        |<?xml version="1.0" encoding="UTF-8"?>
        |<score-partwise version="4.0">
        |  <work><work-title>$title</work-title></work>
        |  <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
        |  <part id="P1">$body</part>
        |</score-partwise>
        """.trimMargin()

    fun writeMxl(
        file: File,
        scoreXml: String,
        rootPath: String = "scores/score.musicxml",
        mediaType: String = "application/vnd.recordare.musicxml+xml",
        containerNamespace: String = "urn:oasis:names:tc:opendocument:xmlns:container",
        includeRootFile: Boolean = true,
        extraEntries: List<Pair<String, ByteArray>> = emptyList(),
    ) {
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            fun entry(
                name: String,
                bytes: ByteArray,
            ) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            entry(
                "META-INF/container.xml",
                """
                |<?xml version="1.0" encoding="UTF-8"?>
                |<container xmlns="$containerNamespace">
                |  <rootfiles>
                |    <rootfile full-path="$rootPath" media-type="$mediaType"/>
                |  </rootfiles>
                |</container>
                """.trimMargin().toByteArray(Charsets.UTF_8),
            )
            if (includeRootFile) {
                entry(rootPath, scoreXml.toByteArray(Charsets.UTF_8))
            }
            extraEntries.forEach { (name, bytes) -> entry(name, bytes) }
        }
    }

    fun writeZip(
        file: File,
        entries: List<Pair<String, ByteArray>>,
    ) {
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }

    private fun vlq(value: Int): ByteArray {
        require(value in 0..0x0fff_ffff)
        var remaining = value
        val reversed = mutableListOf(remaining and 0x7f)
        remaining = remaining ushr 7
        while (remaining > 0) {
            reversed += (remaining and 0x7f) or 0x80
            remaining = remaining ushr 7
        }
        return reversed.asReversed().map(Int::toByte).toByteArray()
    }

    private fun ByteArrayOutputStream.writeAscii(value: String) {
        write(value.toByteArray(Charsets.US_ASCII))
    }

    private fun ByteArrayOutputStream.writeU16(value: Int) {
        write(value ushr 8 and 0xff)
        write(value and 0xff)
    }

    private fun ByteArrayOutputStream.writeU32(value: Int) {
        write(value ushr 24 and 0xff)
        write(value ushr 16 and 0xff)
        write(value ushr 8 and 0xff)
        write(value and 0xff)
    }
}
