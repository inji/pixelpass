package io.mosip.pixelpass.zlib

import io.mosip.pixelpass.compressor.Compressor
import io.mosip.pixelpass.compressor.readBoundedBytes
import java.util.zip.Deflater
import java.util.zip.DeflaterInputStream
import java.util.zip.InflaterInputStream

internal class ZLibCompressor : Compressor {
    override fun encode(input: ByteArray, qualityLevel: Int): ByteArray {
        // DeflaterInputStream does not end a Deflater it was given, so free its native memory here
        val deflater = Deflater(qualityLevel)
        try {
            return DeflaterInputStream(input.inputStream(), deflater).use { it.readBytes() }
        } finally {
            deflater.end()
        }
    }

    override fun decode(input: ByteArray): ByteArray =
        InflaterInputStream(input.inputStream()).use { it.readBoundedBytes() }
}