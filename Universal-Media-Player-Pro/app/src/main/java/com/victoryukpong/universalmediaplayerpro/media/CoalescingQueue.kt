package com.victoryukpong.universalmediaplayerpro.media

import java.util.concurrent.FutureTask
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Bounded background work for thumbnails:
 * - newest requests run first, so what is on screen now beats what has scrolled away;
 * - requests with the same key share one decode;
 * - a decode is cancelled only when every requester has cancelled.
 */
class CoalescingQueue(workers: Int, private val deliver: (() -> Unit) -> Unit) {
    private class Pending {
        val listeners = ArrayList<(Any?) -> Unit>()
        lateinit var task: FutureTask<Unit>
    }

    private val queue = object : LinkedBlockingDeque<Runnable>() {
        override fun offer(e: Runnable): Boolean = offerFirst(e)
    }
    private val executor = ThreadPoolExecutor(workers, workers, 0L, TimeUnit.MILLISECONDS, queue)
    private val pending = HashMap<String, Pending>()

    /** Returns a function that withdraws this request. */
    fun request(key: String, work: () -> Any?, onResult: (Any?) -> Unit): () -> Unit {
        val entry: Pending
        synchronized(pending) {
            val existing = pending[key]
            if (existing != null) {
                existing.listeners.add(onResult)
                entry = existing
            } else {
                val created = Pending()
                created.listeners.add(onResult)
                created.task = FutureTask<Unit> {
                    val value = runCatching(work).getOrNull()
                    val listeners = synchronized(pending) {
                        if (pending[key] !== created) return@FutureTask
                        pending.remove(key)
                        created.listeners.toList()
                    }
                    deliver { listeners.forEach { it(value) } }
                }
                pending[key] = created
                entry = created
                executor.execute(created.task)
            }
        }
        return {
            synchronized(pending) {
                entry.listeners.remove(onResult)
                if (entry.listeners.isEmpty() && pending[key] === entry) {
                    pending.remove(key)
                    entry.task.cancel(true)
                    executor.remove(entry.task)
                }
            }
        }
    }

    fun cancelAll() {
        synchronized(pending) {
            pending.values.forEach { it.task.cancel(true) }
            pending.clear()
            queue.clear()
        }
    }

    fun shutdown() {
        cancelAll()
        executor.shutdownNow()
    }
}
