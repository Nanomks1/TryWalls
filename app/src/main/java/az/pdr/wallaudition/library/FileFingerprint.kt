package az.pdr.wallaudition.library

import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * Fast partial file fingerprint so decisions and edits stay attached to the
 * image itself rather than a mutable document URI. Hashes file size plus
 * small head and tail chunks, avoiding full reads for large libraries.
 */
object FileFingerprint {
    const val SAMPLE_BYTES = 64 * 1024

    fun compute(
        sizeBytes: Long,
        headBytes: ByteArray,
        tailBytes: ByteArray,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val sizeBuf = ByteBuffer.allocate(Long.SIZE_BYTES).putLong(sizeBytes).array()
        digest.update(sizeBuf)
        digest.update(headBytes)
        if (tailBytes.isNotEmpty()) {
            digest.update(tailBytes)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun readAndCompute(
        sizeBytes: Long,
        openStream: () -> InputStream?,
    ): String? {
        val stream = openStream() ?: return null
        return stream.use { input ->
            val head = readUpTo(input, SAMPLE_BYTES)
            val tail = when {
                sizeBytes <= SAMPLE_BYTES.toLong() -> ByteArray(0)
                sizeBytes <= SAMPLE_BYTES.toLong() * 2L -> {
                    val remaining = (sizeBytes - head.size).toInt().coerceAtLeast(0)
                    readUpTo(input, remaining)
                }
                else -> {
                    val skipTarget = sizeBytes - head.size - SAMPLE_BYTES.toLong()
                    skipFully(input, skipTarget)
                    readUpTo(input, SAMPLE_BYTES)
                }
            }
            compute(sizeBytes = sizeBytes, headBytes = head, tailBytes = tail)
        }
    }

    private fun readUpTo(input: InputStream, maxBytes: Int): ByteArray {
        if (maxBytes <= 0) return ByteArray(0)
        val buffer = ByteArray(maxBytes)
        var total = 0
        while (total < maxBytes) {
            val read = input.read(buffer, total, maxBytes - total)
            if (read <= 0) break
            total += read
        }
        return if (total == buffer.size) buffer else buffer.copyOf(total)
    }

    private fun skipFully(input: InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        val discard = ByteArray(8 * 1024)
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val read = input.read(discard, 0, minOf(discard.size.toLong(), remaining).toInt())
                if (read <= 0) break
                remaining -= read
            }
        }
    }
}
