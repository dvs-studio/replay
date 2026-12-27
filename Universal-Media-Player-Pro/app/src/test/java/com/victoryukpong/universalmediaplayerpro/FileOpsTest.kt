package com.victoryukpong.universalmediaplayerpro

import com.victoryukpong.universalmediaplayerpro.storage.FileOps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class FileOpsTest {
    private fun sandbox(): File = Files.createTempDirectory("ump-ops").toFile()

    @Test
    fun copyNeverOverwrites() {
        val root = sandbox()
        val source = File(root, "a.txt").apply { writeText("new") }
        val target = File(root, "out").apply { mkdir() }
        File(target, "a.txt").writeText("old")
        val copy = FileOps.copy(source, target)
        assertEquals("a (2).txt", copy.name)
        assertEquals("old", File(target, "a.txt").readText())
        root.deleteRecursively()
    }

    @Test
    fun folderCannotGoInsideItself() {
        val root = sandbox()
        val folder = File(root, "f").apply { mkdir() }
        val child = File(folder, "child").apply { mkdir() }
        try {
            FileOps.move(folder, child)
            fail("Expected refusal")
        } catch (_: IOException) {
        }
        assertTrue(child.isDirectory)
        root.deleteRecursively()
    }

    @Test
    fun deleteDoesNotFollowLinks() {
        val root = sandbox()
        val keep = File(root, "keep").apply { mkdir() }
        File(keep, "data").writeText("x")
        val doomed = File(root, "doomed").apply { mkdir() }
        Files.createSymbolicLink(File(doomed, "link").toPath(), keep.toPath())
        FileOps.delete(doomed)
        assertFalse(doomed.exists())
        assertTrue(File(keep, "data").exists())
        root.deleteRecursively()
    }

    @Test
    fun cancelledCopyLeavesNothingBehind() {
        val root = sandbox()
        val source = File(root, "big").apply { writeBytes(ByteArray(300_000)) }
        val target = File(root, "out").apply { mkdir() }
        var calls = 0
        try {
            FileOps.copy(source, target) { ++calls > 2 }
            fail("Expected cancellation")
        } catch (_: InterruptedException) {
        }
        assertEquals(0, target.listFiles()!!.size)
        root.deleteRecursively()
    }
}
