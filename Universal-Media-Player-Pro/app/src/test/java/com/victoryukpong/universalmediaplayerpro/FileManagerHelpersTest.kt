package com.victoryukpong.universalmediaplayerpro

import com.victoryukpong.universalmediaplayerpro.storage.FileManagerHelpers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileManagerHelpersTest {
    @Test
    fun rejectsUnsafeFileNames() {
        assertFalse(FileManagerHelpers.isSafeFileName(""))
        assertFalse(FileManagerHelpers.isSafeFileName("."))
        assertFalse(FileManagerHelpers.isSafeFileName(".."))
        assertFalse(FileManagerHelpers.isSafeFileName("foo/bar.png"))
        assertFalse(FileManagerHelpers.isSafeFileName("foo\\bar.png"))
        assertTrue(FileManagerHelpers.isSafeFileName("scene_final.glb"))
    }

    @Test
    fun sidecarMatcherPrefersExactAndFlagsAmbiguity() {
        val candidates = listOf("albedo.png", "hero.jpg", "hero.png")

        val exact = FileManagerHelpers.matchSidecarName("textures/albedo.png", candidates)
        assertEquals(listOf("albedo.png"), exact.exactMatches)

        val ambiguous = FileManagerHelpers.matchSidecarName("hero.tga", candidates)
        assertTrue(ambiguous.exactMatches.isEmpty())
        assertEquals(2, ambiguous.baseMatches.size)

        val missing = FileManagerHelpers.matchSidecarName("missing.png", candidates)
        assertTrue(missing.exactMatches.isEmpty())
        assertTrue(missing.baseMatches.isEmpty())
    }

    @Test
    fun formatsBytesAndDuration() {
        assertEquals("512 B", FileManagerHelpers.formatBytes(512L))
        assertEquals("1.5 KB", FileManagerHelpers.formatBytes(1536L))
        assertEquals("1:05", FileManagerHelpers.formatDuration(65_000L))
        assertEquals("1:01:02", FileManagerHelpers.formatDuration(3_662_000L))
    }
}
