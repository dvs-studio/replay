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
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import com.victoryukpong.universalmediaplayerpro.model.MediaKind
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future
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
    private val executor = Executors.newFixedThreadPool(maxWorkers)
    private val inFlight = ConcurrentHashMap<String, Future<*>>()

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
        val future = executor.submit {
            val bitmap = runCatching {
                loadFromDisk(key) ?: decodeStillThumbnail(entry, targetPx)?.also { bmp ->
                    saveToDisk(key, bmp)
                }
            }.getOrNull()
            if (bitmap != null) memoryCache.put(key, bitmap)
            inFlight.remove(key)
            mainHandler.post { onResult(bitmap) }
        }
        inFlight[key] = future
        return {
            inFlight.remove(key)
            future.cancel(true)
        }
    }

    /**
     * Generates a short low-resolution keyframe sequence (default 4 frames) from a single
     * MediaMetadataRetriever instance so visible video tiles animate silently without
     * spawning per-tile players.
     */
    fun loadVideoPreviewFrames(
        entry: FileEntry,
        targetPx: Int = 192,
        frameCount: Int = 4,
        onFrames: (List<Bitmap>) -> Unit
    ): () -> Unit {
        if (isUnderThermalPressure()) {
            return loadThumbnail(entry, targetPx) { bmp ->
                onFrames(if (bmp != null) listOf(bmp) else emptyList())
            }
        }
        val keys = (0 until frameCount).map { cacheKey(entry, targetPx, it) }
        val cached = keys.mapNotNull { memoryCache.get(it) }
        if (cached.size == frameCount) {
            onFrames(cached)
            return {}
        }
        val groupKey = "vidseq_${keys[0]}"
        val future = executor.submit {
            val frames = ArrayList<Bitmap>()
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, entry.uri)
                val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
                val fractions = if (frameCount <= 1) listOf(0.1) else List(frameCount) { idx ->
                    0.08 + (0.82 * idx / (frameCount - 1).toDouble())
                }
                fractions.forEachIndexed { index, frac ->
                    if (Thread.currentThread().isInterrupted) return@submit
                    val k = keys[index]
                    val existing = memoryCache.get(k) ?: loadFromDisk(k)
                    if (existing != null) {
                        memoryCache.put(k, existing)
                        frames.add(existing)
                    } else {
                        val timeUs = if (durationMs > 0L) (durationMs * 1000.0 * frac).toLong() else 0L
                        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                            retriever.getScaledFrameAtTime(
                                timeUs,
                                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                                targetPx,
                                targetPx
                            )
                        } else {
                            retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                                ?.let { scaleDown(it, targetPx) }
                        }
                        if (raw != null) {
                            memoryCache.put(k, raw)
                            saveToDisk(k, raw)
                            frames.add(raw)
                        }
                    }
                }
            } catch (_: Throwable) {
                // Unsupported container/codec yields empty sequence -> UI keeps static fallback.
            } finally {
                runCatching { retriever.release() }
                inFlight.remove(groupKey)
            }
            if (!Thread.currentThread().isInterrupted) {
                mainHandler.post { onFrames(frames) }
            }
        }
        inFlight[groupKey] = future
        return {
            inFlight.remove(groupKey)
            future.cancel(true)
        }
    }

    fun loadAudioArt(entry: FileEntry, targetPx: Int = 256, onResult: (Bitmap?) -> Unit): () -> Unit {
        val key = cacheKey(entry, targetPx, 99)
        memoryCache.get(key)?.let {
            onResult(it)
            return {}
        }
        val future = executor.submit {
            val bitmap = runCatching {
                loadFromDisk(key) ?: decodeEmbeddedAudioArt(entry.uri, targetPx)?.also { saveToDisk(key, it) }
            }.getOrNull()
            if (bitmap != null) memoryCache.put(key, bitmap)
            inFlight.remove(key)
            mainHandler.post { onResult(bitmap) }
        }
        inFlight[key] = future
        return {
            inFlight.remove(key)
            future.cancel(true)
        }
    }

    private fun decodeStillThumbnail(entry: FileEntry, targetPx: Int): Bitmap? {
        return when (entry.kind) {
            MediaKind.IMAGE, MediaKind.ANIMATED_IMAGE -> decodeImageSampled(entry.uri, targetPx)
            MediaKind.VIDEO -> decodeSingleVideoFrame(entry.uri, targetPx)
            MediaKind.AUDIO -> decodeEmbeddedAudioArt(entry.uri, targetPx)
            else -> null
        }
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
            else -> return bmp
        }
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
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
        val file = File(cacheDir, "$key.jpg")
        if (!file.exists()) return null
        return runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
    }

    private fun saveToDisk(key: String, bitmap: Bitmap) {
        val file = File(cacheDir, "$key.jpg")
        runCatching {
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 78, out)
            }
        }
    }

    fun onTrimMemory(level: Int) {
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
        inFlight.values.forEach { it.cancel(true) }
        inFlight.clear()
        cacheDir.listFiles()?.forEach { runCatching { it.delete() } }
    }

    fun shutdown() {
        inFlight.values.forEach { it.cancel(true) }
        inFlight.clear()
        executor.shutdownNow()
    }

    companion object {
        private const val DECODER_VERSION = 1
    }
}
