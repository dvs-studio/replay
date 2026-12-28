package com.victoryukpong.universalmediaplayerpro

import com.victoryukpong.universalmediaplayerpro.media.ClipPlan
import com.victoryukpong.universalmediaplayerpro.storage.NumberOrder
import com.victoryukpong.universalmediaplayerpro.storage.NumberStyle
import com.victoryukpong.universalmediaplayerpro.storage.RenameEngine
import com.victoryukpong.universalmediaplayerpro.storage.RenameRules
import com.victoryukpong.universalmediaplayerpro.storage.RenameSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class RenameEngineTest {
    @Test
    fun numberPrefixKeepsBookNamesInDateOrder() {
        val books = listOf(RenameSource("Zebra.pdf", createdMs = 1), RenameSource("Apple.epub", createdMs = 2))
        val rules = RenameRules(numberStyle = NumberStyle.DIGITS, padding = 3, separator = " - ", order = NumberOrder.CREATED)
        assertEquals(
            listOf("001 - Zebra.pdf", "002 - Apple.epub"),
            RenameEngine.plan(books, rules, books.map { it.name }).map { it.to }
        )
    }

    @Test
    fun eraseMidfixSuffixAndStyles() {
        val rules = RenameRules(erase = "IMG_", prefix = "p-", midfix = "+", midfixAt = 2, suffix = "-s")
        assertEquals("p-20+24-s.jpg", RenameEngine.plan(listOf(RenameSource("IMG_2024.jpg")), rules, emptyList())[0].to)
        assertEquals("ab", RenameEngine.number(28, NumberStyle.LOWER, 0))
        assertEquals("XIV", RenameEngine.number(14, NumberStyle.ROMAN, 0))
    }

    @Test
    fun clashesAreReported() {
        val plan = RenameEngine.plan(
            listOf(RenameSource("a.txt"), RenameSource("b.txt")),
            RenameRules(keepName = false, newName = "x"), listOf("a.txt", "b.txt")
        )
        plan.forEach { assertNotNull(it.problem) }
        val taken = RenameEngine.plan(listOf(RenameSource("a.txt")), RenameRules(keepName = false, newName = "C"), listOf("a.txt", "c.txt"))
        assertNotNull(taken[0].problem)
        val caseOnly = RenameEngine.plan(listOf(RenameSource("a.txt")), RenameRules(keepName = false, newName = "A"), listOf("a.txt"))
        assertNull(caseOnly[0].problem)
    }

    @Test
    fun renumberingThatReusesNamesWorksAndCanBeUndone() {
        val dir = Files.createTempDirectory("ump-rename").toFile()
        listOf("1.txt" to "one", "2.txt" to "two").forEach { dir.resolve(it.first).writeText(it.second) }
        val items = listOf(RenameSource("2.txt"), RenameSource("1.txt"))
        val steps = RenameEngine.plan(items, RenameRules(keepName = false, numberStyle = NumberStyle.DIGITS), listOf("1.txt", "2.txt"))
        val undo = RenameEngine.apply(dir, steps)
        assertEquals("two", dir.resolve("1.txt").readText())
        assertEquals("one", dir.resolve("2.txt").readText())
        RenameEngine.apply(dir, undo)
        assertEquals("one", dir.resolve("1.txt").readText())
        assertEquals(2, dir.list()!!.size)
        dir.deleteRecursively()
    }

    @Test
    fun clipPlanHonoursSecondsAndCap() {
        val plan = ClipPlan.of(60_000, seconds = 3, fps = 8)
        assertEquals(24, plan.times.size)
        assertEquals(125, plan.frameDurationMs)
        assertEquals(ClipPlan.MAX_FRAMES, ClipPlan.of(60_000, 6, 12).times.size)
        assertTrue(ClipPlan.of(1_500, 5, 8).times.all { it < 1_500_000 })
    }
}
