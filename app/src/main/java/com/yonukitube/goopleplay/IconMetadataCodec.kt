package com.yonukitube.goopleplay

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import org.json.JSONArray

object IconMetadataCodec {

    data class Metadata(
        val name: String,
        val downloadUrl: String,
        val version: String,
        val packageName: String,
        val owner: String = ""
    )

    private const val PREFIX = "gp1_"
    private const val MAX_FILENAME_BYTES = 255
    private const val MAX_METADATA_BYTES = 16384
    private const val KEYWORD = "GooplePlay"
    private const val MAX_PNG_BYTES = 10 * 1024 * 1024

    private val pngSignature = byteArrayOf(
        137.toByte(), 80, 78, 71, 13, 10, 26, 10
    )

    private fun metadataJson(metadata: Metadata): ByteArray {
        require(metadata.name.isNotBlank()) { "Application name is empty." }
        require(metadata.downloadUrl.isNotBlank()) { "Download URL is empty." }
        require(metadata.version.isNotBlank()) { "Version is empty." }

        return JSONArray().apply {
            put(metadata.name)
            put(metadata.downloadUrl)
            put(metadata.version)
            put(metadata.packageName)
            put(metadata.owner)
        }.toString().toByteArray(Charsets.UTF_8).also {
            require(it.size <= MAX_METADATA_BYTES) {
                "Metadata is too large."
            }
        }
    }

    private fun parseMetadata(bytes: ByteArray): Metadata? {
        return try {
            if (bytes.size > MAX_METADATA_BYTES) return null

            val array = JSONArray(String(bytes, Charsets.UTF_8))
            if (array.length() !in 4..5) return null

            Metadata(
                name = array.optString(0),
                downloadUrl = array.optString(1),
                version = array.optString(2),
                packageName = array.optString(3),
                owner = if (array.length() >= 5) array.optString(4) else ""
            ).takeIf {
                it.name.isNotBlank() &&
                it.downloadUrl.isNotBlank() &&
                it.version.isNotBlank()
            }
        } catch (_: Exception) {
            null
        }
    }

    // Legacy filename-based format. Kept for migration compatibility.
    fun encode(metadata: Metadata): String {
        val json = metadataJson(metadata)

        val output = ByteArrayOutputStream()
        DeflaterOutputStream(output, Deflater(9)).use {
            it.write(json)
        }

        val encoded = Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(output.toByteArray())

        val filename = "$PREFIX$encoded.png"

        require(filename.toByteArray(Charsets.UTF_8).size <= MAX_FILENAME_BYTES) {
            "Encoded filename exceeds GitHub's 255-byte limit."
        }

        return filename
    }

    fun decode(filename: String): Metadata? {
        return try {
            if (
                !filename.startsWith(PREFIX) ||
                !filename.endsWith(".png") ||
                filename.toByteArray(Charsets.UTF_8).size > MAX_FILENAME_BYTES
            ) return null

            val encoded = filename
                .removePrefix(PREFIX)
                .removeSuffix(".png")

            if (!encoded.matches(Regex("[A-Za-z0-9_-]+"))) return null

            val compressed = Base64.getUrlDecoder().decode(encoded)
            val raw = ByteArrayOutputStream()

            InflaterInputStream(ByteArrayInputStream(compressed)).use { input ->
                val buffer = ByteArray(1024)
                var total = 0

                while (true) {
                    val count = input.read(buffer)
                    if (count == -1) break

                    total += count
                    require(total <= MAX_METADATA_BYTES) {
                        "Metadata is too large."
                    }
                    raw.write(buffer, 0, count)
                }
            }

            parseMetadata(raw.toByteArray())
        } catch (_: Exception) {
            null
        }
    }

    private fun makeChunk(type: String, data: ByteArray): ByteArray {
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        require(typeBytes.size == 4)

        val crc = CRC32().apply {
            update(typeBytes)
            update(data)
        }.value

        val output = ByteArrayOutputStream()
        val buffer = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN)

        buffer.putInt(data.size)
        output.write(buffer.array())
        output.write(typeBytes)
        output.write(data)

        buffer.clear()
        buffer.putInt(crc.toInt())
        output.write(buffer.array())

        return output.toByteArray()
    }

    private fun makeInternationalText(metadata: Metadata): ByteArray {
        val json = metadataJson(metadata)

        val output = ByteArrayOutputStream()
        output.write(KEYWORD.toByteArray(Charsets.US_ASCII))
        output.write(0) // Keyword terminator
        output.write(0) // Compression flag: not compressed
        output.write(0) // Compression method
        output.write(0) // Empty language tag
        output.write(0) // Empty translated keyword
        output.write(json)

        return output.toByteArray()
    }

    /**
     * Inserts a UTF-8 iTXt metadata chunk into a PNG.
     * The original image data and visual appearance are preserved.
     */
    fun encodePng(png: ByteArray, metadata: Metadata): ByteArray {
        require(png.size in 33..MAX_PNG_BYTES) {
            "Invalid PNG size."
        }
        require(png.copyOfRange(0, 8).contentEquals(pngSignature)) {
            "Invalid PNG signature."
        }

        val metadataChunk = makeChunk(
            "iTXt",
            makeInternationalText(metadata)
        )

        val output = ByteArrayOutputStream()
        output.write(pngSignature)

        var offset = 8
        var inserted = false
        var foundHeader = false
        var foundImageData = false
        var foundEnd = false

        while (offset + 12 <= png.size) {
            val length = ByteBuffer.wrap(png, offset, 4)
                .order(ByteOrder.BIG_ENDIAN).int

            require(length >= 0 && length <= MAX_PNG_BYTES) {
                "Invalid PNG chunk length."
            }

            val chunkEnd = offset.toLong() + 12L + length
            require(chunkEnd <= png.size) {
                "Truncated PNG chunk."
            }

            val type = String(
                png,
                offset + 4,
                4,
                Charsets.US_ASCII
            )

            if (type == "IHDR") {
                require(offset == 8 && !foundHeader) {
                    "Invalid PNG header."
                }
                foundHeader = true
            }

            if (type == "IDAT") {
                require(foundHeader) { "PNG header is missing." }
                if (!inserted) {
                    output.write(metadataChunk)
                    inserted = true
                }
                foundImageData = true
            }

            // Replace an existing GooplePlay metadata chunk.
            if (type != "iTXt" || !isOurTextChunk(png, offset + 8, length)) {
                output.write(png, offset, (chunkEnd - offset).toInt())
            }

            offset = chunkEnd.toInt()

            if (type == "IEND") {
                foundEnd = true
                break
            }
        }

        require(foundHeader && foundImageData && foundEnd) {
            "PNG is incomplete or invalid."
        }
        require(offset == png.size) {
            "Unexpected data after PNG end."
        }

        return output.toByteArray()
    }

    private fun findZero(data: ByteArray, start: Int): Int {
        for (i in start until data.size) {
            if (data[i] == 0.toByte()) return i
        }
        return -1
    }

    private fun isOurTextChunk(
        png: ByteArray,
        dataOffset: Int,
        length: Int
    ): Boolean {
        if (length < KEYWORD.length + 5) return false

        val keyword = KEYWORD.toByteArray(Charsets.US_ASCII)

        for (i in keyword.indices) {
            if (png[dataOffset + i] != keyword[i]) return false
        }

        return png[dataOffset + keyword.size] == 0.toByte()
    }

    /**
     * Reads GooplePlay metadata from an uncompressed UTF-8 iTXt PNG chunk.
     */
    fun decodePng(png: ByteArray): Metadata? {
        return try {
            if (
                png.size !in 33..MAX_PNG_BYTES ||
                !png.copyOfRange(0, 8).contentEquals(pngSignature)
            ) return null

            var offset = 8

            while (offset + 12 <= png.size) {
                val length = ByteBuffer.wrap(png, offset, 4)
                    .order(ByteOrder.BIG_ENDIAN).int

                if (length < 0 || length > MAX_PNG_BYTES) return null

                val chunkEnd = offset.toLong() + 12L + length
                if (chunkEnd > png.size) return null

                val typeBytes = png.copyOfRange(offset + 4, offset + 8)
                val type = String(typeBytes, Charsets.US_ASCII)
                val dataOffset = offset + 8

                if (type == "iTXt" && isOurTextChunk(png, dataOffset, length)) {
                    val data = png.copyOfRange(dataOffset, dataOffset + length)
                    val keywordEnd = data.indexOf(0)
                    if (keywordEnd < 0) return null

                    var cursor = keywordEnd + 1
                    if (cursor + 2 > data.size) return null

                    val compressionFlag = data[cursor++].toInt()
                    val compressionMethod = data[cursor++].toInt()

                    if (compressionFlag != 0 || compressionMethod != 0) {
                        return null
                    }

                    val languageEnd = findZero(data, cursor)
                    if (languageEnd < 0) return null
                    cursor = languageEnd + 1

                    val translatedEnd = findZero(data, cursor)
                    if (translatedEnd < 0) return null
                    cursor = translatedEnd + 1

                    val text = data.copyOfRange(cursor, data.size)
                    val crcOffset = dataOffset + length

                    val expectedCrc = ByteBuffer.wrap(
                        png, crcOffset, 4
                    ).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xffffffffL

                    val actualCrc = CRC32().apply {
                        update(typeBytes)
                        update(data)
                    }.value

                    if (expectedCrc != actualCrc) return null

                    return parseMetadata(text)
                }

                offset = chunkEnd.toInt()
                if (type == "IEND") break
            }

            null
        } catch (_: Exception) {
            null
        }
    }
}
