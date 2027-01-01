package az.pdr.wallaudition.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerceptualHashAndDuplicatesTest {
    private fun analysis(
        uri: String,
        w: Int = 1080,
        h: Int = 2400,
        brightness: Float = 0.4f,
        dHash: Long = 0b1010101010L,
        variance: Float = 0.05f,
    ) = WallpaperAnalysis(
        uriString = uri,
        width = w,
        height = h,
        brightness = brightness,
        colorFamily = ColorFamily.NEUTRAL,
        topBrightness = brightness,
        topStdDev = 0.1f,
        suggestedDim = 0f,
        dHash = dHash,
        dHashVariance = variance,
        isLowQuality = false,
    )

    @Test
    fun flatAmoledImagesAreNeverMatchedAsVisualDuplicates() {
        val a = analysis("a", dHash = 0L, variance = 0.001f)
        val b = analysis("b", dHash = 0L, variance = 0.001f)
        assertFalse(PerceptualHash.areVisuallySimilar(a, b, SimilaritySensitivity.FLEXIBLE))
    }

    @Test
    fun dayNightVariantsAreProtectedByBrightnessGuard() {
        val day = analysis("day", brightness = 0.72f, dHash = 0x123456L, variance = 0.08f)
        val night = analysis("night", brightness = 0.25f, dHash = 0x123456L, variance = 0.08f)
        assertFalse(PerceptualHash.areVisuallySimilar(day, night, SimilaritySensitivity.FLEXIBLE))
    }

    @Test
    fun aspectRatioGuardRejectsCroppedMismatch() {
        val portrait = analysis("p", w = 1080, h = 2400, dHash = 0x123456L)
        val landscape = analysis("l", w = 2400, h = 1080, dHash = 0x123456L)
        assertFalse(PerceptualHash.areVisuallySimilar(portrait, landscape, SimilaritySensitivity.FLEXIBLE))
    }

    @Test
    fun exactAndSimilarGroupsStayDisjointAndRankHighestResolutionBest() {
        val items = listOf(
            DuplicateCandidate("u1", "fp_a", 1_000L, analysis("u1", w = 1080, h = 2400, dHash = 0x0FF0L)),
            DuplicateCandidate("u2", "fp_a", 2_000L, analysis("u2", w = 1440, h = 3200, dHash = 0x0FF0L)),
            DuplicateCandidate("u3", "fp_b", 1_500L, analysis("u3", w = 1080, h = 2400, dHash = 0x0FF1L)),
        )
        val report = DuplicateFinder.findDuplicates(items, SimilaritySensitivity.BALANCED)
        assertEquals(1, report.exactGroups.size)
        assertEquals("u2", report.exactGroups[0].bestUriString)
        // u2 (exact representative) clusters with u3 visually; u1 must NOT appear in similarGroups
        assertEquals(1, report.similarGroups.size)
        val simUris = report.similarGroups[0].members.map { it.uriString }.toSet()
        assertEquals(setOf("u2", "u3"), simUris)
        assertEquals("u2", report.similarGroups[0].bestUriString)
        // Redundant URIs are unique: u1 + u3 (never double-counting u1)
        assertEquals(setOf("u1", "u3"), report.redundantUris)
    }

    @Test
    fun sensitivityControlsHammingThreshold() {
        val a = analysis("a", dHash = 0L)
        val b = analysis("b", dHash = 0b111111L) // distance 6
        assertFalse(PerceptualHash.areVisuallySimilar(a, b, SimilaritySensitivity.STRICT))
        assertTrue(PerceptualHash.areVisuallySimilar(a, b, SimilaritySensitivity.BALANCED))
        assertTrue(PerceptualHash.areVisuallySimilar(a, b, SimilaritySensitivity.FLEXIBLE))
    }
}
