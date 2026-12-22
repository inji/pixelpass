package io.mosip.pixelpass.qr_generator.shared

import io.mosip.pixelpass.shared.CompressionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CompressionTypeTest {

    @Test
    fun `fromString reads a compression type in any case`() {
        val compressionType = CompressionType.fromString("BROTLI")

        assertEquals(CompressionType.BROTLI, compressionType)
    }

    @Test
    fun `fromString rejects a compression type PixelPass does not support`() {
        val error = assertFailsWith<IllegalArgumentException> { CompressionType.fromString("lz4") }

        assertEquals("Unsupported compression type: lz4", error.message)
    }
}
