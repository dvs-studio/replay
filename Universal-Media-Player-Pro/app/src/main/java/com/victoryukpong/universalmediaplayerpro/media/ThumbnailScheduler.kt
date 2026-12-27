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
        return queue.request(groupKey, {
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
                    if (Thread.currentThread().isInterrupted) return@forEachIndexed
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
            }
            frames
        }) { result -> onFrames((result as? List<*>)?.filterIsInstance<Bitmap>().orEmpty()) }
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
        val file = File(cacheDir, "$key.img")
        if (!file.exists()) return null
        file.setLastModified(System.currentTimeMillis()) // marks it as recently used
        return runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
    }

    private fun saveToDisk(key: String, bitmap: Bitmap) {
        val file = File(cacheDir, "$key.img")
        runCatching {
            FileOutputStream(file).use { out ->
                // PNG keeps transparency; opaque pictures stay compact as JPEG.
                val format = if (bitmap.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                bitmap.compress(format, 78, out)
            }
        }
        if (savesSinceTrim.incrementAndGet() >= 32) {
            savesSinceTrim.set(0)
            trimCacheDirectory(cacheDir, MAX_DISK_CACHE_BYTES)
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
        queue.cancelAll()
        cacheDir.listFiles()?.forEach { runCatching { it.delete() } }
    }

    fun shutdown() {
        queue.shutdown()
    }

    companion object {
        private const val DECODER_VERSION = 2
        private const val MAX_DISK_CACHE_BYTES = 96L * 1024 * 1024
        private const val MAX_MODEL_THUMBNAIL_BYTES = 24L * 1024 * 1024
    }
}
