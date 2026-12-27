package com.victoryukpong.universalmediaplayerpro

import com.victoryukpong.universalmediaplayerpro.media.WebPaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

class WebPathsTest {
    @Test
    fun relativeFilesStayInsideThePageFolder() {
        val root = Files.createTempDirectory("ump-web").toFile()
        val site = File(root, "site").apply { mkdir() }
        File(site, "app.js").writeText("x")
        File(root, "secret.txt").writeText("x")
        assertNotNull(WebPaths.resolveInside(site, "app.js"))
        assertNull(WebPaths.resolveInside(site, "../secret.txt"))
        assertNull(WebPaths.resolveInside(site, "missing.png"))
        root.deleteRecursively()
    }

    @Test
    fun addressBarRules() {
        assertEquals("https://example.com", WebPaths.toWebAddress("example.com"))
        assertEquals("http://localhost:8080", WebPaths.toWebAddress("localhost:8080"))
        assertNull(WebPaths.toWebAddress("javascript:alert(1)"))
        assertNull(WebPaths.toWebAddress("file:///sdcard/a.html"))
        assertNull(WebPaths.toWebAddress("two words"))
    }
}
