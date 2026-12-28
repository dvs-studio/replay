package com.victoryukpong.universalmediaplayerpro.media

/** Which moments of a video make up its moving tile preview. */
data class ClipPlan(val times: List<Long>, val frameDurationMs: Long) {
    companion object {
        const val MIN_SECONDS = 1
        const val MAX_SECONDS = 6
        const val MIN_FPS = 4
        const val MAX_FPS = 12
        /** Keeps memory and first-time decoding bounded; long clips get a lower frame rate. */
        const val MAX_FRAMES = 48

        /** One continuous stretch starting 15% in (past black intros), at [fps], in microseconds. */
        fun of(durationMs: Long, seconds: Int, fps: Int): ClipPlan {
            val wanted = seconds.coerceIn(MIN_SECONDS, MAX_SECONDS) * 1000L
            val length = if (durationMs in 1 until wanted) durationMs else wanted
            val rate = fps.coerceIn(MIN_FPS, MAX_FPS)
            val count = (length * rate / 1000).toInt().coerceIn(2, MAX_FRAMES)
            val step = (length / count).coerceAtLeast(1)
            val start = if (durationMs > length) minOf(durationMs * 15 / 100, durationMs - length) else 0L
            return ClipPlan(List(count) { (start + it * step) * 1000 }, step)
        }
    }
}
