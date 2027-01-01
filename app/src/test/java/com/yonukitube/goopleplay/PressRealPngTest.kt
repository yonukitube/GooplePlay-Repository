package com.yonukitube.goopleplay

import org.junit.Assert.*
import org.junit.Test

class PressRealPngTest {

    @Test
    fun realPressIconKeepsImageAndMetadata() {
        val originalBytes = javaClass.classLoader!!
            .getResourceAsStream("press-original.png")!!
            .use { it.readBytes() }

        val metadata = IconMetadataCodec.Metadata(
            "Press",
            "https://github.com/rayanwasim259-hue/To/releases/download/Gg/Press.apk",
            "6.7",
            "com.ps.press"
        )

        val encoded = IconMetadataCodec.encodePng(originalBytes, metadata)
        val decoded = IconMetadataCodec.decodePng(encoded)

        assertEquals(metadata, decoded)

        assertTrue(
            originalBytes.copyOfRange(0, 8)
                .contentEquals(encoded.copyOfRange(0, 8))
        )

        val originalIdat = extractIdatChunks(originalBytes)
        val encodedIdat = extractIdatChunks(encoded)

        assertEquals(originalIdat.size, encodedIdat.size)

        originalIdat.indices.forEach { index ->
            assertTrue(
                "IDAT chunk $index was modified",
                originalIdat[index].contentEquals(encodedIdat[index])
            )
        }

        assertTrue(encoded.size > originalBytes.size)
        assertTrue(encoded.size < 10 * 1024 * 1024)

        println("Original PNG: ${originalBytes.size} bytes")
        println("Metadata PNG: ${encoded.size} bytes")
        println("IDAT chunks: ${originalIdat.size}")
        println("Image data preserved: SUCCESS")
    }

    private fun extractIdatChunks(png: ByteArray): List<ByteArray> {
        val result = mutableListOf<ByteArray>()
        var offset = 8

        while (offset + 12 <= png.size) {
            val length =
                ((png[offset].toInt() and 0xFF) shl 24) or
                ((png[offset + 1].toInt() and 0xFF) shl 16) or
                ((png[offset + 2].toInt() and 0xFF) shl 8) or
                (png[offset + 3].toInt() and 0xFF)

            require(length >= 0)

            val dataStart = offset + 8
            val chunkEnd = dataStart.toLong() + length + 4L
            require(chunkEnd <= png.size)

            val type = String(
                png,
                offset + 4,
                4,
                Charsets.US_ASCII
            )

            if (type == "IDAT") {
                result.add(png.copyOfRange(dataStart, dataStart + length))
            }

            offset = chunkEnd.toInt()

            if (type == "IEND") break
        }

        return result
    }
}
