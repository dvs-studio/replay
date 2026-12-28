package com.victoryukpong.universalmediaplayerpro

import com.victoryukpong.universalmediaplayerpro.storage.ZipItem
import com.victoryukpong.universalmediaplayerpro.storage.ZipPreset
import com.victoryukpong.universalmediaplayerpro.storage.ZipTools
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Random
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

class ZipToolsTest {
    private fun sample(root: File): File {
        val folder = File(root, "set").apply { mkdirs() }
        File(folder, "text.txt").writeText("the same line again and again\n".repeat(4000))
        File(folder, "noise.bin").writeBytes(ByteArray(50_000).also { Random(1).nextBytes(it) })
        File(folder, "photo.jpg").writeBytes(ByteArray(3000) { (it % 7).toByte() })
        File(folder, "empty").mkdir()
        return folder
    }

    @Test
    fun everyPresetRoundTrips() {
        val root = Files.createTempDirectory("ump-zip").toFile()
        val folder = sample(root)
        ZipPreset.entries.forEach { preset ->
            val target = File(root, "${preset.name}.zip")
            var last = 0f
            val report = ZipTools.compress(listOf(folder), target, preset, progress = { assert(it >= last); last = it })
            assertEquals(3, report.files)
            assertEquals(1f, last)
            ZipFile(target).use { zip ->
                listOf("text.txt", "noise.bin", "photo.jpg").forEach { name ->
                    assertArrayEquals("$preset $name", File(folder, name).readBytes(),
                        zip.getInputStream(zip.getEntry("set/$name")).readBytes())
                }
            }
            // The streaming reader is stricter about stored entries.
            ZipInputStream(target.inputStream()).use { while (it.nextEntry != null) it.readBytes() }
            println("$preset: ${report.inputBytes} -> ${report.outputBytes}")
        }
        root.deleteRecursively()
    }

    @Test
    fun cancelLeavesNothingAndNeverOverwrites() {
        val root = Files.createTempDirectory("ump-zip").toFile()
        val folder = sample(root)
        val target = File(root, "out.zip")
        try {
            ZipTools.compress(listOf(folder), target, ZipPreset.DEFAULT, isCancelled = { true })
            fail()
        } catch (_: InterruptedException) {
        }
        assertFalse(target.exists())
        assertEquals(listOf("set"), root.list()!!.toList())
        target.writeText("keep")
        runCatching { ZipTools.compress(listOf(folder), target, ZipPreset.DEFAULT) }
        assertEquals("keep", target.readText())
        root.deleteRecursively()
    }

    @Test
    fun listsOneFolderLevel() {
        val items = listOf(ZipItem("a/b/c.txt", false, 1), ZipItem("z.txt", false, 1), ZipItem("a/d.txt", false, 1))
        assertEquals(listOf("a/", "z.txt"), ZipTools.childrenOf(items, "").map { it.path })
        assertEquals(listOf("a/b/", "a/d.txt"), ZipTools.childrenOf(items, "a/").map { it.path })
    }
}
