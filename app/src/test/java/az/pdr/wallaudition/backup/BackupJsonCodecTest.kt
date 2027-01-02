package az.pdr.wallaudition.backup

import az.pdr.wallaudition.editor.EditState
import az.pdr.wallaudition.live.DayNightPair
import az.pdr.wallaudition.live.RotationConfig
import az.pdr.wallaudition.live.RotationMode
import az.pdr.wallaudition.live.RotationOrder
import az.pdr.wallaudition.live.RotationPeriod
import az.pdr.wallaudition.live.RotationSlotRule
import az.pdr.wallaudition.live.RotationSourceType
import az.pdr.wallaudition.live.TagMatchMode
import az.pdr.wallaudition.sorting.Decision
import az.pdr.wallaudition.sorting.ScreenTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupJsonCodecTest {
    @Test
    fun roundTripsArabicTextQuotesAndAllV2Sections() {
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
            rotationConfig = RotationConfig(
                mode = RotationMode.STATIC_SCHEDULE,
                intervalMinutes = 60,
                order = RotationOrder.SEQUENTIAL,
                dayStartMinuteOfDay = 6 * 60 + 30,
                nightStartMinuteOfDay = 19 * 60 + 15,
                excludeRejected = true,
                keepOnly = true,
                applySavedEdits = false,
                mergeHomeAndLock = true,
                autoTopContrast = true,
            ),
            rotationSlotRules = listOf(
                RotationSlotRule(
                    target = ScreenTarget.HOME,
                    period = RotationPeriod.DAY,
                    sourceType = RotationSourceType.TAGS,
                    tagIds = setOf("calm", "custom_1"),
                    tagMatchMode = TagMatchMode.ALL,
                ),
                RotationSlotRule(
                    target = ScreenTarget.LOCK,
                    period = RotationPeriod.NIGHT,
                    sourceType = RotationSourceType.SUBFOLDER,
                    subfolderRootUri = "content://root",
                    subfolderId = "sub_1",
                    subfolderName = "قفل ليلي",
                ),
            ),
        )

        val encoded = BackupJsonCodec.encode(payload)
        val decoded = BackupJsonCodec.decode(encoded)
        assertTrue(decoded is BackupDecodeResult.Success)
        val result = (decoded as BackupDecodeResult.Success).payload
        assertEquals(2, result.schemaVersion)
        assertEquals(2, result.decisions.size)
        assertEquals(1, result.edits.size)
        assertEquals(0.35f, result.edits[0].edit.dim, 0.001f)
        assertEquals(1, result.customTagCount)
        assertEquals("ليل \"هادئ\" \\ جبال", result.tags[1].name)
        assertEquals(1, result.wallpaperTags.size)
        assertEquals("صباح.jpg", result.dayNightPairs[0].dayName)
        assertEquals(RotationMode.STATIC_SCHEDULE, result.rotationConfig?.mode)
        assertEquals(60, result.rotationConfig?.intervalMinutes)
        assertEquals(RotationOrder.SEQUENTIAL, result.rotationConfig?.order)
        assertEquals(6 * 60 + 30, result.rotationConfig?.dayStartMinuteOfDay)
        assertEquals(true, result.rotationConfig?.keepOnly)
        assertEquals(2, result.rotationSlotRules.size)
        assertEquals(TagMatchMode.ALL, result.rotationSlotRules[0].tagMatchMode)
        assertEquals(setOf("calm", "custom_1"), result.rotationSlotRules[0].tagIds)
        assertEquals("قفل ليلي", result.rotationSlotRules[1].subfolderName)
    }

    @Test
    fun decodesLegacyV1BackupSeamlessly() {
        val v1Json = """
            {"format":"WallAuditionBackup","schemaVersion":1,"exportedAtMillis":999,"decisions":[{"fp":"fp1","target":"SHARED","decision":"KEEP"}],"edits":[],"tags":[],"wallpaperTags":[],"dayNightPairs":[]}
        """.trimIndent()
        val decoded = BackupJsonCodec.decode(v1Json)
        assertTrue(decoded is BackupDecodeResult.Success)
        val result = (decoded as BackupDecodeResult.Success).payload
        assertEquals(1, result.schemaVersion)
        assertEquals(1, result.decisions.size)
        assertNull(result.rotationConfig)
        assertTrue(result.rotationSlotRules.isEmpty())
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
