package az.pdr.wallaudition.backup

import az.pdr.wallaudition.editor.EditState
import az.pdr.wallaudition.live.DayNightPair
import az.pdr.wallaudition.sorting.Decision
import az.pdr.wallaudition.sorting.ScreenTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupJsonCodecTest {
    @Test
    fun roundTripsArabicTextQuotesAndAllSections() {
        val payload = BackupPayload(
            exportedAtMillis = 123456789L,
            decisions = listOf(
                BackupDecisionEntry("fp1", ScreenTarget.SHARED, Decision.KEEP),
                BackupDecisionEntry("fp2", ScreenTarget.LOCK, Decision.REJECT),
            ),
            edits = listOf(
                BackupEditEntry("fp1", ScreenTarget.HOME, EditState(scale = 1.5f, offsetX = 0.1f, offsetY = -0.1f, dim = 0.35f, blur = 0.2f)),
                BackupEditEntry("fp_default", ScreenTarget.SHARED, EditState()), // skipped on decode
            ),
            tags = listOf(
                BackupTagEntry("calm", "calm", isPreset = true),
                BackupTagEntry("custom_1", "ليل \"هادئ\" \\ جبال", isPreset = false),
            ),
            wallpaperTags = listOf(
                BackupTagLink("fp1", "custom_1"),
            ),
            dayNightPairs = listOf(
                DayNightPair(
                    target = ScreenTarget.SHARED,
                    dayUri = "content://d",
                    dayFingerprint = "fp1",
                    dayName = "صباح.jpg",
                    nightUri = "content://n",
                    nightFingerprint = "fp2",
                    nightName = "مساء.jpg",
                ),
            ),
        )

        val encoded = BackupJsonCodec.encode(payload)
        val decoded = BackupJsonCodec.decode(encoded)
        assertTrue(decoded is BackupDecodeResult.Success)
        val result = (decoded as BackupDecodeResult.Success).payload
        assertEquals(2, result.decisions.size)
        assertEquals(1, result.edits.size)
        assertEquals(0.35f, result.edits[0].edit.dim, 0.001f)
        assertEquals(1, result.customTagCount)
        assertEquals("ليل \"هادئ\" \\ جبال", result.tags[1].name)
        assertEquals(1, result.wallpaperTags.size)
        assertEquals("صباح.jpg", result.dayNightPairs[0].dayName)
    }

    @Test
    fun rejectsMalformedJsonWrongSignatureAndUnsupportedSchema() {
        assertTrue(BackupJsonCodec.decode("{broken").let { it is BackupDecodeResult.Invalid })
        assertTrue(
            BackupJsonCodec.decode("""{"format":"OtherApp","schemaVersion":1}""")
                is BackupDecodeResult.Invalid,
        )
        assertTrue(
            BackupJsonCodec.decode("""{"format":"WallAuditionBackup","schemaVersion":99}""")
                is BackupDecodeResult.Invalid,
        )
    }
}
