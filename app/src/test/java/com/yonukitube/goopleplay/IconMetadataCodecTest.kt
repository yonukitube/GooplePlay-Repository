package com.yonukitube.goopleplay

import org.junit.Assert.*
import org.junit.Test

class IconMetadataCodecTest {

    @Test
    fun allEightAppsRoundTrip() {
        val apps = listOf(
            IconMetadataCodec.Metadata("Press", "https://github.com/rayanwasim259-hue/To/releases/download/Gg/Press.apk", "6.7", "com.ps.press"),
            IconMetadataCodec.Metadata("YonoDuck", "https://github.com/yonukitube/YonoDuck/releases/download/no/YonoDuck.0.1.0.Bata.apk", "0.1.0", "com.yonukitube.yonoduck"),
            IconMetadataCodec.Metadata("i.Tube", "https://github.com/yonukitube/i.tube/releases/download/v2.2.0/i.tube.v2.2.0.apk", "2.2.0", "com.videoplatform"),
            IconMetadataCodec.Metadata("Yono PC Keyboard", "https://github.com/yonukitube/Yono-PC-keyboard/releases/download/Keyboard/Yono.PC.Keyboard.0.2.0.apk", "0.2.0", "com.yonuk.yonopckeyboard"),
            IconMetadataCodec.Metadata("TermuxGPT", "https://github.com/yonukitube/TermuxGPT/releases/download/v1.0.0/TermuxGPT-v1.0.0.apk", "1.0", "com.termuxgpt.app"),
            IconMetadataCodec.Metadata("alertify", "https://github.com/yonukitube/Application-Library/releases/download/Applications/alertify.apk", "2.0.13", "com.github.gotify"),
            IconMetadataCodec.Metadata("Shizuku Termux", "https://github.com/yonukitube/Application-Library/releases/download/Applications/ShizukuTermux.apk", "1.3.0", "io.github.order52.shizukutermux"),
            IconMetadataCodec.Metadata("ShizuStore", "https://github.com/yonukitube/Application-Library/releases/download/Applications/ShizuStore-1.5.2.apk", "1.5.2", "me.timschneeberger.shizustore")
        )

        apps.forEach { original ->
            val filename = IconMetadataCodec.encode(original)
            val decoded = IconMetadataCodec.decode(filename)

            assertNotNull("Decode failed: ${original.name}", decoded)
            assertEquals(original, decoded)
            assertTrue(filename.startsWith("gp1_"))
            assertTrue(filename.endsWith(".png"))
            assertTrue(filename.toByteArray(Charsets.UTF_8).size <= 255)

            println("${original.name}: ${filename.toByteArray(Charsets.UTF_8).size} bytes")
        }
    }

    @Test
    fun rejectsInvalidFilename() {
        assertNull(IconMetadataCodec.decode("random-icon.png"))
        assertNull(IconMetadataCodec.decode("gp2_invalid.png"))
        assertNull(IconMetadataCodec.decode("gp1_%%%invalid.png"))
    }


    private fun pngChunk(type: String, data: ByteArray): ByteArray {
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        val crc = java.util.zip.CRC32().apply {
            update(typeBytes)
            update(data)
        }.value

        val output = java.io.ByteArrayOutputStream()
        val header = java.nio.ByteBuffer.allocate(4)
            .order(java.nio.ByteOrder.BIG_ENDIAN)

        header.putInt(data.size)
        output.write(header.array())
        output.write(typeBytes)
        output.write(data)

        header.clear()
        header.putInt(crc.toInt())
        output.write(header.array())

        return output.toByteArray()
    }

    private fun createTestPng(): ByteArray {
        val signature = byteArrayOf(
            137.toByte(), 80, 78, 71, 13, 10, 26, 10
        )

        val ihdr = java.nio.ByteBuffer.allocate(13)
            .order(java.nio.ByteOrder.BIG_ENDIAN)
            .putInt(1)
            .putInt(1)
            .put(8)
            .put(6)
            .put(0)
            .put(0)
            .put(0)
            .array()

        val rawPixel = byteArrayOf(0, 255.toByte(), 0, 0, 255.toByte())
        val compressed = java.io.ByteArrayOutputStream()

        java.util.zip.DeflaterOutputStream(compressed).use {
            it.write(rawPixel)
        }

        return java.io.ByteArrayOutputStream().apply {
            write(signature)
            write(pngChunk("IHDR", ihdr))
            write(pngChunk("IDAT", compressed.toByteArray()))
            write(pngChunk("IEND", byteArrayOf()))
        }.toByteArray()
    }

    @Test
    fun pngMetadataRoundTrip() {
        val original = IconMetadataCodec.Metadata(
            "Goople Metadata Test",
            "https://github.com/example/test/releases/download/v1/test.apk",
            "1.0",
            "com.example.test"
        )

        val originalPng = createTestPng()
        val encodedPng = IconMetadataCodec.encodePng(originalPng, original)

        assertTrue(
            encodedPng.copyOfRange(0, 8).contentEquals(
                originalPng.copyOfRange(0, 8)
            )
        )

        assertEquals(original, IconMetadataCodec.decodePng(encodedPng))
        assertNull(IconMetadataCodec.decodePng(originalPng))
    }

    @Test
    fun replacingPngMetadataKeepsOnlyLatestValue() {
        val first = IconMetadataCodec.Metadata(
            "First",
            "https://github.com/example/first.apk",
            "1",
            "com.example.first"
        )

        val second = IconMetadataCodec.Metadata(
            "Second",
            "https://github.com/example/second.apk",
            "2",
            "com.example.second"
        )

        val once = IconMetadataCodec.encodePng(createTestPng(), first)
        val twice = IconMetadataCodec.encodePng(once, second)

        assertEquals(second, IconMetadataCodec.decodePng(twice))

        val textChunks = Regex("iTXt").findAll(
            String(twice, Charsets.ISO_8859_1)
        ).count()

        assertEquals(1, textChunks)
    }

    @Test
    fun rejectsCorruptedPngMetadata() {
        val metadata = IconMetadataCodec.Metadata(
            "Test",
            "https://github.com/example/test.apk",
            "1",
            "com.example.test"
        )

        val encoded = IconMetadataCodec.encodePng(createTestPng(), metadata)
        val corrupted = encoded.copyOf()

        val marker = "GooplePlay".toByteArray(Charsets.US_ASCII)
        val index = encoded.indices.firstOrNull { start ->
            start + marker.size <= encoded.size &&
            encoded.copyOfRange(start, start + marker.size)
                .contentEquals(marker)
        }

        assertNotNull(index)
        corrupted[index!! + marker.size + 5] =
            (corrupted[index + marker.size + 5].toInt() xor 1).toByte()

        assertNull(IconMetadataCodec.decodePng(corrupted))
    }

    @org.junit.Test
    fun pngMetadataPreservesPublisherOwner() {
        val metadata = IconMetadataCodec.Metadata(
            "Owner Test",
            "https://github.com/example/app/releases/download/v2/app.apk",
            "2.0.0",
            "com.example.app",
            "example"
        )
        val png = java.io.File("src/test/resources/press-original.png").readBytes()
        val encoded = IconMetadataCodec.encodePng(png, metadata)
        val decoded = IconMetadataCodec.decodePng(encoded)
        assertEquals("example", decoded?.owner)
        assertEquals("com.example.app", decoded?.packageName)
    }

}
