package com.victoryukpong.universalmediaplayerpro.media

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.LruCache
import com.victoryukpong.universalmediaplayerpro.graphics.NativeRenderer
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import com.victoryukpong.universalmediaplayerpro.model.MediaKind
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Shared bounded thumbnail & animated-video-keyframe scheduler.
 * - Never instantiates a full ExoPlayer per grid tile.
 * - Adapts LRU memory budget to the device heap and responds to onTrimMemory + thermal pressure.
 * - Caches compact JPEG thumbnails on disk under app cacheDir keyed by URI + size + modified + version.
 */
class ThumbnailScheduler(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val cacheDir = File(context.cacheDir, "ump_thumbs_v1").apply { mkdirs() }
    private val maxWorkers = computeWorkerCount(context)
    private val queue = CoalescingQueue(maxWorkers) { block -> mainHandler.post(block) }
    private val savesSinceTrim = AtomicInteger()
    // Separate worker pool for video clips so still tiles stay instant while clips decode concurrently.
    private val clipQueue = CoalescingQueue(maxWorkers.coerceIn(1, 3)) { block -> mainHandler.post(block) }
    private val clipCache = object : LruCache<String, Pair<List<Bitmap>, Long>>(computeMemoryBudgetBytes()) {
        override fun sizeOf(key: String, value: Pair<List<Bitmap>, Long>): Int = value.first.sumOf { it.byteCount }
    }

    private val memoryCache: LruCache<String, Bitmap> = object : LruCache<String, Bitmap>(computeMemoryBudgetBytes()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private fun computeMemoryBudgetBytes(): Int {
        val maxMem = Runtime.getRuntime().maxMemory().coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        return (maxMem / 16).coerceAtLeast(8 * 1024 * 1024)
    }

    private fun computeWorkerCount(ctx: Context): Int {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val lowRam = am?.isLowRamDevice == true
        return if (lowRam) 1 else (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 3)
    }

    fun isUnderThermalPressure(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
    }

    fun cacheKey(entry: FileEntry, targetPx: Int, frameIndex: Int = 0): String {
        val raw = "${entry.uri}|${entry.sizeBytes}|${entry.lastModifiedMs}|$targetPx|$frameIndex|$DECODER_VERSION"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    fun getCached(key: String): Bitmap? = memoryCache.get(key)

    fun loadThumbnail(
        entry: FileEntry,
        targetPx: Int = 256,
        onResult: (Bitmap?) -> Unit
    ): () -> Unit {
        val key = cacheKey(entry, targetPx, 0)
        memoryCache.get(key)?.let {
            onResult(it)
            return {}
        }
        return queue.request(key, {
            (loadFromDisk(key) ?: decodeStillThumbnail(entry, targetPx)?.also { saveToDisk(key, it) })
                ?.also { memoryCache.put(key, it) }
        }) { onResult(it as? Bitmap) }
    }

    /**
     * Decodes a short continuous stretch of a video as small frames, described by [ClipPlan].
     * Frames are cached on disk, so the slow decode happens once per file and setting.
     */
    fun loadVideoClip(
        entry: FileEntry,
        seconds: Int,
        fps: Int,
        targetPx: Int = 176,
        onClip: (List<Bitmap>, Long) -> Unit
    ): () -> Unit {
        if (isUnderThermalPressure()) return {}
        val key = "clip_${cacheKey(entry, targetPx, seconds * 100 + fps)}"
        clipCache.get(key)?.let { (cachedFrames, frameMs) ->
            onClip(cachedFrames, frameMs)
            return {}
        }
        val expectedFrameMs = (1000L / fps.coerceAtLeast(1)).coerceAtLeast(33L)
        val maxFrames = (seconds.coerceAtLeast(1) * fps.coerceAtLeast(1)).coerceAtMost(48)
        return clipQueue.request(key, decode@{
            clipCache.get(key)?.let { return@decode it }

            // Fast disk-cache hit: NEVER touch MediaMetadataRetriever if frames are already cached.
            val diskFrames = loadClipFramesFromDisk(key, maxFrames)
            if (diskFrames.isNotEmpty()) {
                val packed = diskFrames to expectedFrameMs
                clipCache.put(key, packed)
                return@decode packed
            }

            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, entry.uri)
                val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
                val plan = ClipPlan.of(duration, seconds, fps)
                val frames = ArrayList<Bitmap>(plan.times.size)
                var emittedProgressive = false
                for ((index, timeUs) in plan.times.withIndex()) {
                    if (Thread.currentThread().isInterrupted) return@decode null
                    val frameKey = "${key}_$index"
                    val frame = loadFromDisk(frameKey) ?: clipFrameFast(retriever, timeUs, targetPx)
                        ?.also { saveToDisk(frameKey, it) }
                    // A frame the decoder cannot give repeats the one before, keeping the timing.
                    (frame ?: frames.lastOrNull())?.let { frames.add(it) }
                    // Start animating early as soon as 4 frames are ready instead of waiting for all frames.
                    if (!emittedProgressive && frames.size >= 4 && frames.size < plan.times.size) {
                        emittedProgressive = true
                        val snapshot = ArrayList(frames)
                        mainHandler.post { onClip(snapshot, plan.frameDurationMs) }
                    }
                }
                if (frames.isEmpty()) return@decode null
                val packed = frames to plan.frameDurationMs
                clipCache.put(key, packed)
                packed
            } finally {
                runCatching { retriever.release() }
            }
        }) { result ->
            val pair = result as? Pair<*, *> ?: return@request
            onClip((pair.first as List<*>).filterIsInstance<Bitmap>(), pair.second as Long)
        }
    }

    private fun loadClipFramesFromDisk(key: String, maxFrames: Int): List<Bitmap> {
        val frames = ArrayList<Bitmap>(minOf(maxFrames, 16))
        for (index in 0 until maxFrames) {
            val file = File(cacheDir, "${key}_$index.img")
            if (!file.exists()) break
            file.setLastModified(System.currentTimeMillis())
            val bmp = runCatching {
                val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
                BitmapFactory.decodeFile(file.absolutePath, opts)
            }.getOrNull() ?: break
            frames.add(bmp)
        }
        return frames
    }

    private fun clipFrameFast(retriever: MediaMetadataRetriever, timeUs: Long, targetPx: Int): Bitmap? {
        // OPTION_CLOSEST_SYNC avoids long-GOP full software decode stalls so live tiles start immediately.
        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, targetPx, targetPx)
        } else {
            retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { scaleDown(it, targetPx) }
        } ?: return null
        // Half the memory of ARGB_8888; video frames have no transparency.
        val rgb565 = raw.copy(Bitmap.Config.RGB_565, false)
        if (rgb565 != null && rgb565 !== raw) {
            raw.recycle()
            return rgb565
        }
        return raw
    }

    fun loadAudioArt(entry: FileEntry, targetPx: Int = 256, onResult: (Bitmap?) -> Unit): () -> Unit {
        val key = cacheKey(entry, targetPx, 99)
        memoryCache.get(key)?.let {
            onResult(it)
            return {}
        }
        return queue.request(key, {
            (loadFromDisk(key) ?: decodeEmbeddedAudioArt(entry.uri, targetPx)?.also { saveToDisk(key, it) })
                ?.also { memoryCache.put(key, it) }
        }) { onResult(it as? Bitmap) }
    }

    private fun decodeStillThumbnail(entry: FileEntry, targetPx: Int): Bitmap? {
        return when (entry.kind) {
            MediaKind.IMAGE, MediaKind.ANIMATED_IMAGE -> decodeImageSampled(entry.uri, targetPx)
            MediaKind.VIDEO -> decodeSingleVideoFrame(entry.uri, targetPx)
            MediaKind.AUDIO -> decodeEmbeddedAudioArt(entry.uri, targetPx)
            MediaKind.MODEL_3D -> renderModelThumbnail(entry, targetPx)
            else -> null
        }
    }

    /** Software-rendered, so no GL context is needed. Large or unreadable models keep the icon. */
    private fun renderModelThumbnail(entry: FileEntry, targetPx: Int): Bitmap? {
        if (entry.extension !in DecoderRegistry.NATIVE_CPP_MODEL_EXTENSIONS) return null
        if (entry.sizeBytes !in 1L..MAX_MODEL_THUMBNAIL_BYTES || NativeRenderer.loadError != null) return null
        val bytes = context.contentResolver.openInputStream(entry.uri)?.use { it.readBytes() } ?: return null
        val pixels = NativeRenderer.nativeRenderThumbnail(entry.extension, bytes, targetPx) ?: return null
        return Bitmap.createBitmap(pixels, targetPx, targetPx, Bitmap.Config.ARGB_8888)
    }

    private fun decodeImageSampled(uri: Uri, targetPx: Int): Bitmap? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    val maxDim = max(info.size.width, info.size.height)
                    if (maxDim > targetPx) {
                        val scale = targetPx.toFloat() / maxDim.toFloat()
                        decoder.setTargetSize(
                            (info.size.width * scale).roundToInt().coerceAtLeast(1),
                            (info.size.height * scale).roundToInt().coerceAtLeast(1)
                        )
                    }
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            }.getOrNull()
        } else {
            decodeWithBitmapFactory(uri, targetPx)
        }
    }

    private fun decodeWithBitmapFactory(uri: Uri, targetPx: Int): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / sample > targetPx * 2) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val raw = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return@runCatching null
            val rotated = applyExifOrientation(uri, raw)
            scaleDown(rotated, targetPx)
        }.getOrNull()
    }

    private fun applyExifOrientation(uri: Uri, bmp: Bitmap): Bitmap {
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        }.getOrNull() ?: return bmp

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(-90f); matrix.postScale(-1f, 1f) }
            else -> return bmp
        }
        val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
        if (rotated !== bmp) bmp.recycle()
        return rotated
    }

    private fun decodeSingleVideoFrame(uri: Uri, targetPx: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, targetPx, targetPx)
            } else {
                retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { scaleDown(it, targetPx) }
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun decodeEmbeddedAudioArt(uri: Uri, targetPx: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val bytes = retriever.embeddedPicture ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / sample > targetPx * 2) sample *= 2
            val raw = BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample }
            ) ?: return null
            scaleDown(raw, targetPx)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun scaleDown(bitmap: Bitmap, targetPx: Int): Bitmap {
        val maxDim = max(bitmap.width, bitmap.height)
        if (maxDim <= targetPx) return bitmap
        val ratio = targetPx.toFloat() / maxDim.toFloat()
        val w = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val h = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }

    private fun loadFromDisk(key: String): Bitmap? {
        val file = File(cacheDir, "$key.img")
        if (!file.exists()) return null
        file.setLastModified(System.currentTimeMillis()) // marks it as recently used
        return runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
    }

    private fun saveToDisk(key: String, bitmap: Bitmap) {
        val file = File(cacheDir, "$key.img")
        val tmp = File(cacheDir, "$key.img.tmp")
        runCatching {
            FileOutputStream(tmp).use { out ->
                // PNG keeps transparency; opaque pictures stay compact as JPEG.
                val format = if (bitmap.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                bitmap.compress(format, 78, out)
            }
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        }.onFailure {
            runCatching { tmp.delete() }
        }
        if (savesSinceTrim.incrementAndGet() >= 32) {
            savesSinceTrim.set(0)
            trimCacheDirectory(cacheDir, MAX_DISK_CACHE_BYTES)
        }
    }

    fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) clipCache.evictAll()
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> memoryCache.evictAll()
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE -> memoryCache.trimToSize(memoryCache.size() / 2)
        }
    }

    fun diskCacheSizeBytes(): Long =
        cacheDir.listFiles()?.sumOf { it.length() } ?: 0L

    fun clearCache() {
        memoryCache.evictAll()
        clipCache.evictAll()
        queue.cancelAll()
        clipQueue.cancelAll()
        cacheDir.listFiles()?.forEach { runCatching { it.delete() } }
    }

    fun shutdown() {
        queue.shutdown()
        clipQueue.shutdown()
    }

    companion object {
        private const val DECODER_VERSION = 2
        private const val MAX_DISK_CACHE_BYTES = 192L * 1024 * 1024
        private const val MAX_MODEL_THUMBNAIL_BYTES = 24L * 1024 * 1024
    }
}
