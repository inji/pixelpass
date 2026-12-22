package io.mosip.pixelpass.compressor

import io.mosip.pixelpass.exception.DecompressedSizeExceededException
import io.mosip.pixelpass.shared.MAX_DECOMPRESSED_SIZE
import java.io.ByteArrayOutputStream
import java.io.InputStream

internal fun InputStream.readBoundedBytes(maxBytes: Int = MAX_DECOMPRESSED_SIZE): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val read = read(buffer)
        if (read == -1) return output.toByteArray()
        if (output.size() + read > maxBytes) throw DecompressedSizeExceededException()
        output.write(buffer, 0, read)
    }
}
