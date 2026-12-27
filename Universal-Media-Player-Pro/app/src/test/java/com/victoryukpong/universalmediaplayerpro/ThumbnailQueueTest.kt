package com.victoryukpong.universalmediaplayerpro

import com.victoryukpong.universalmediaplayerpro.media.CoalescingQueue
import com.victoryukpong.universalmediaplayerpro.media.trimCacheDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ThumbnailQueueTest {
    @Test
    fun sharesDecodesRunsNewestFirstAndCancels() {
        val queue = CoalescingQueue(1) { it() }
        val gate = CountDownLatch(1)
        val done = CountDownLatch(4)
        val order = Collections.synchronizedList(ArrayList<String>())
        val sharedRuns = AtomicInteger()
        queue.request("block", { gate.await() }) { done.countDown() }
        queue.request("old", { order.add("old") }) { done.countDown() }
        queue.request("shared", { sharedRuns.incrementAndGet(); order.add("shared") }) { done.countDown() }
        queue.request("shared", { sharedRuns.incrementAndGet() }) { done.countDown() }
        val cancel = queue.request("gone", { order.add("gone") }) { }
        cancel()
        gate.countDown()
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(1, sharedRuns.get())
        assertEquals(listOf("shared", "old"), order.toList())
        queue.shutdown()
    }

    @Test
    fun diskCacheDropsOldestFirst() {
        val dir = Files.createTempDirectory("ump-cache").toFile()
        val old = File(dir, "old").apply { writeBytes(ByteArray(600)); setLastModified(1_000L) }
        val fresh = File(dir, "fresh").apply { writeBytes(ByteArray(600)) }
        trimCacheDirectory(dir, 1000)
        assertFalse(old.exists())
        assertTrue(fresh.exists())
        dir.deleteRecursively()
    }
}
