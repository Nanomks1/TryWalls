package az.pdr.wallaudition.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream

class FileFingerprintTest {

    @Test
    fun sameContentProducesSameFingerprint() {
        val bytes = ByteArray(200_000) { (it % 251).toByte() }
        val first = FileFingerprint.readAndCompute(bytes.size.toLong()) { ByteArrayInputStream(bytes) }
        val second = FileFingerprint.readAndCompute(bytes.size.toLong()) { ByteArrayInputStream(bytes) }
        assertEquals(first, second)
    }

    @Test
    fun changingTailBytesChangesFingerprint() {
        val size = 200_000
        val a = ByteArray(size) { 7 }
        val b = a.copyOf().apply { this[size - 1] = 8 }
        val hashA = FileFingerprint.readAndCompute(size.toLong()) { ByteArrayInputStream(a) }
        val hashB = FileFingerprint.readAndCompute(size.toLong()) { ByteArrayInputStream(b) }
        assertNotEquals(hashA, hashB)
    }

    @Test
    fun changingFileSizeChangesFingerprint() {
        val head = byteArrayOf(1, 2, 3, 4)
        val tail = byteArrayOf(5, 6, 7, 8)
        val hashA = FileFingerprint.compute(1000L, head, tail)
        val hashB = FileFingerprint.compute(1001L, head, tail)
        assertNotEquals(hashA, hashB)
    }

    @Test
    fun smallFileHashesWithoutError() {
        val tiny = "hello".toByteArray()
        val hash = FileFingerprint.readAndCompute(tiny.size.toLong()) { ByteArrayInputStream(tiny) }
        val direct = FileFingerprint.compute(tiny.size.toLong(), tiny, ByteArray(0))
        assertEquals(direct, hash)
    }

    @Test
    fun missingStreamReturnsNull() {
        assertNull(FileFingerprint.readAndCompute(100L) { null })
    }
}
