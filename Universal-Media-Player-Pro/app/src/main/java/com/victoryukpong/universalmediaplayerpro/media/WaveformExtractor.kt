package com.victoryukpong.universalmediaplayerpro.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import com.victoryukpong.universalmediaplayerpro.model.WaveformEnvelope
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

data class AudioMetadata(
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val bitrateBps: Long,
    val mimeType: String,
    val hasEmbeddedArt: Boolean
)

/**
 * Extracts compact audio tags without writing embedded artwork to the user's gallery.
 */
object AudioMetadataExtractor {
    fun extract(context: Context, entry: FileEntry): AudioMetadata {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, entry.uri)
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() } ?: entry.displayName.substringBeforeLast('.')
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() } ?: "Unknown artist"
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.takeIf { it.isNotBlank() } ?: ""
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val bitrateBps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toLongOrNull() ?: 0L
            val mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
                ?: entry.mimeType
            val hasArt = retriever.embeddedPicture != null
            AudioMetadata(title, artist, album, durationMs, bitrateBps, mime, hasArt)
        } catch (_: Throwable) {
            AudioMetadata(
                title = entry.displayName.substringBeforeLast('.'),
                artist = "Unknown artist",
                album = "",
                durationMs = 0L,
                bitrateBps = 0L,
                mimeType = entry.mimeType,
                hasEmbeddedArt = false
            )
        } finally {
            runCatching { retriever.release() }
        }
    }
}

/**
 * Streaming MediaExtractor + MediaCodec PCM waveform peak/RMS extractor.
 * Never buffers an entire track into RAM. Computes compact buckets and caches them on disk.
 */
class WaveformExtractor(private val context: Context) {
    private val cacheDir = File(context.cacheDir, "ump_waveforms_v1").apply { mkdirs() }

    private fun cacheFile(entry: FileEntry, bucketCount: Int): File {
        val raw = "${entry.uri}|${entry.sizeBytes}|${entry.lastModifiedMs}|$bucketCount|$DECODER_VERSION"
        val hash = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(32)
        return File(cacheDir, "$hash.wpk")
    }

    fun readCached(entry: FileEntry, bucketCount: Int = 96): WaveformEnvelope? {
        val file = cacheFile(entry, bucketCount)
        if (!file.exists()) return null
        return runCatching {
            DataInputStream(FileInputStream(file)).use { input ->
                val version = input.readInt()
                if (version != DECODER_VERSION) return null
                val durationMs = input.readLong()
                val sampleRate = input.readInt()
                val channels = input.readInt()
                val count = input.readInt()
                if (count <= 0 || count > 4096) return null
                val peaks = FloatArray(count) { input.readFloat() }.toList()
                val rms = FloatArray(count) { input.readFloat() }.toList()
                WaveformEnvelope(peaks, rms, durationMs, sampleRate, channels, isComplete = true)
            }
        }.getOrNull()
    }

    private fun writeCache(entry: FileEntry, bucketCount: Int, envelope: WaveformEnvelope) {
        val file = cacheFile(entry, bucketCount)
        runCatching {
            DataOutputStream(FileOutputStream(file)).use { out ->
                out.writeInt(DECODER_VERSION)
                out.writeLong(envelope.durationMs)
                out.writeInt(envelope.sampleRate)
                out.writeInt(envelope.channels)
                out.writeInt(envelope.peaks.size)
                envelope.peaks.forEach { out.writeFloat(it) }
                envelope.rms.forEach { out.writeFloat(it) }
            }
        }
    }

    /**
     * Decodes audio in streaming windows and invokes [onProgress] with normalized progressive peaks.
     */
    fun extract(
        entry: FileEntry,
        bucketCount: Int = 96,
        cancelled: AtomicBoolean = AtomicBoolean(false),
        onProgress: (WaveformEnvelope) -> Unit = {}
    ): WaveformEnvelope? {
        readCached(entry, bucketCount)?.let {
            onProgress(it)
            return it
        }
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            extractor.setDataSource(context, entry.uri, null)
            var audioTrack = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    format = f
                    break
                }
            }
            if (audioTrack < 0 || format == null) return null
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            val sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            val channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2

            extractor.selectTrack(audioTrack)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val bucketPeak = FloatArray(bucketCount)
            val bucketSqSum = DoubleArray(bucketCount)
            val bucketCounts = LongArray(bucketCount)
            val info = MediaCodec.BufferInfo()

            var inputDone = false
            var outputDone = false
            var lastEmitMs = System.currentTimeMillis()
            var fallbackSampleIndex = 0L
            val estimatedTotalSamples = if (durationUs > 0L) (durationUs * sampleRate) / 1_000_000L else 0L

            while (!outputDone && !cancelled.get()) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf: ByteBuffer = codec.getInputBuffer(inIdx) ?: continue
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime.coerceAtLeast(0L), 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        val slice = outBuf.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                        slice.position(info.offset)
                        slice.limit(info.offset + info.size)
                        val shortCount = info.size / 2
                        val frameBucket = if (durationUs > 0L && info.presentationTimeUs >= 0L) {
                            ((info.presentationTimeUs.toDouble() / durationUs.toDouble()) * bucketCount)
                                .toInt().coerceIn(0, bucketCount - 1)
                        } else {
                            fallbackSampleIndex += shortCount / max(1, channels)
                            val denom = max(1L, estimatedTotalSamples)
                            ((fallbackSampleIndex.toDouble() / denom.toDouble()) * bucketCount)
                                .toInt().coerceIn(0, bucketCount - 1)
                        }
                        // Sample stride for very large buffers while preserving peak shape.
                        val stride = if (shortCount > 1024) max(1, channels * 4) else max(1, channels)
                        var i = 0
                        while (i + 1 <= shortCount) {
                            val sample = slice.getShort(info.offset + i * 2)
                            val norm = abs(sample.toInt()) / 32768f
                            if (norm > bucketPeak[frameBucket]) bucketPeak[frameBucket] = norm
                            bucketSqSum[frameBucket] += (norm * norm).toDouble()
                            bucketCounts[frameBucket]++
                            i += stride
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }

                    val now = System.currentTimeMillis()
                    if (now - lastEmitMs > 180L) {
                        lastEmitMs = now
                        onProgress(buildEnvelope(bucketPeak, bucketSqSum, bucketCounts, durationUs / 1000L, sampleRate, channels, false))
                    }
                }
            }
            if (cancelled.get()) return null
            val finalEnv = buildEnvelope(bucketPeak, bucketSqSum, bucketCounts, durationUs / 1000L, sampleRate, channels, true)
            writeCache(entry, bucketCount, finalEnv)
            onProgress(finalEnv)
            finalEnv
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun buildEnvelope(
        peaks: FloatArray,
        sqSum: DoubleArray,
        counts: LongArray,
        durationMs: Long,
        sampleRate: Int,
        channels: Int,
        complete: Boolean
    ): WaveformEnvelope {
        val maxPeak = peaks.maxOrNull()?.takeIf { it > 0.01f } ?: 1f
        val normPeaks = peaks.map { (it / maxPeak).coerceIn(0f, 1f) }
        val rms = peaks.indices.map { i ->
            if (counts[i] > 0L) sqrt((sqSum[i] / counts[i]).toFloat()).coerceIn(0f, 1f) else 0f
        }
        return WaveformEnvelope(normPeaks, rms, durationMs, sampleRate, channels, complete)
    }

    fun clearCache() {
        cacheDir.listFiles()?.forEach { runCatching { it.delete() } }
    }

    companion object {
        private const val DECODER_VERSION = 1
    }
}
