package com.victoryukpong.universalmediaplayerpro.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

enum class TranscodeMode(val label: String, val outputMime: String, val suggestedExt: String) {
    REMUX_MP4("Remux to MP4 (lossless copy)", "video/mp4", "mp4"),
    EXTRACT_AUDIO_M4A("Extract audio to M4A (copy)", "audio/mp4", "m4a"),
    TRANSCODE_AAC("Transcode audio to AAC (M4A)", "audio/mp4", "m4a")
}

data class TranscodeReport(
    val ok: Boolean,
    val message: String,
    val trackCount: Int = 0,
    val durationMs: Long = 0L,
    val outputBytes: Long = 0L
)

/**
 * Native MediaExtractor + MediaCodec + MediaMuxer transcode pipeline.
 * - Never claims encoder support without querying MediaCodecList.
 * - Uses bounded streaming buffers (never decodes whole source into RAM).
 * - Cleans up codecs, extractors, muxer, descriptors and temp files on completion or cancel.
 * - Validates output tracks & duration before reporting success.
 */
class TranscodePipeline(private val context: Context) {

    fun execute(
        sourceUri: Uri,
        destUri: Uri,
        mode: TranscodeMode,
        audioBitrateBps: Int = 192_000,
        cancelled: AtomicBoolean = AtomicBoolean(false),
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): TranscodeReport {
        val tempOut = File(context.cacheDir, "ump_tx_${System.nanoTime()}.${mode.suggestedExt}")
        return try {
            val report = when (mode) {
                TranscodeMode.REMUX_MP4 -> remux(sourceUri, tempOut, includeVideo = true, includeAudio = true, cancelled, onProgress)
                TranscodeMode.EXTRACT_AUDIO_M4A -> remux(sourceUri, tempOut, includeVideo = false, includeAudio = true, cancelled, onProgress)
                TranscodeMode.TRANSCODE_AAC -> transcodeAudioToAac(sourceUri, tempOut, audioBitrateBps, cancelled, onProgress)
            }
            if (!report.ok) return report
            if (cancelled.get()) return TranscodeReport(false, "Job cancelled.")

            val validated = validateOutput(tempOut)
            if (!validated.ok) return validated

            onProgress(0.95f, "Writing output to selected destination…")
            context.contentResolver.openOutputStream(destUri)?.use { out ->
                tempOut.inputStream().use { inp ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (cancelled.get()) return TranscodeReport(false, "Job cancelled during output write.")
                        val n = inp.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                    out.flush()
                }
            } ?: return TranscodeReport(false, "Could not open output destination URI for writing.")

            onProgress(1f, "Completed & verified")
            validated.copy(
                message = "Output verified: ${validated.trackCount} track(s), ${validated.durationMs / 1000}s, ${validated.outputBytes} bytes"
            )
        } catch (t: Throwable) {
            TranscodeReport(false, t.message ?: "Transcode failed.")
        } finally {
            runCatching { if (tempOut.exists()) tempOut.delete() }
        }
    }

    private fun remux(
        sourceUri: Uri,
        tempOut: File,
        includeVideo: Boolean,
        includeAudio: Boolean,
        cancelled: AtomicBoolean,
        onProgress: (Float, String) -> Unit
    ): TranscodeReport {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        return try {
            extractor.setDataSource(context, sourceUri, null)
            muxer = MediaMuxer(tempOut.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val trackMap = HashMap<Int, Int>()
            var maxDurationUs = 0L
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                val keep = (includeVideo && mime.startsWith("video/")) || (includeAudio && mime.startsWith("audio/"))
                if (!keep) continue
                val muxIdx = runCatching { muxer.addTrack(fmt) }.getOrNull() ?: continue
                extractor.selectTrack(i)
                trackMap[i] = muxIdx
                if (fmt.containsKey(MediaFormat.KEY_DURATION)) {
                    maxDurationUs = maxOf(maxDurationUs, fmt.getLong(MediaFormat.KEY_DURATION))
                }
            }
            if (trackMap.isEmpty()) {
                return TranscodeReport(false, "No MP4/M4A-compatible tracks found for lossless remux. Try AAC transcode or another tool.")
            }

            onProgress(0.05f, "Remuxing ${trackMap.size} track(s)…")
            muxer.start()
            muxerStarted = true

            val buffer = ByteBuffer.allocate(512 * 1024)
            val info = MediaCodec.BufferInfo()
            while (!cancelled.get()) {
                val srcTrack = extractor.sampleTrackIndex
                if (srcTrack < 0) break
                val dstTrack = trackMap[srcTrack]
                if (dstTrack == null) {
                    extractor.advance()
                    continue
                }
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.offset = 0
                info.size = size
                info.presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    MediaCodec.BUFFER_FLAG_KEY_FRAME
                } else 0
                muxer.writeSampleData(dstTrack, buffer, info)
                if (maxDurationUs > 0L) {
                    onProgress((info.presentationTimeUs.toFloat() / maxDurationUs.toFloat()).coerceIn(0.05f, 0.9f), "Remuxing…")
                }
                extractor.advance()
            }
            if (cancelled.get()) TranscodeReport(false, "Remux cancelled.")
            else TranscodeReport(true, "Remux complete", trackMap.size, maxDurationUs / 1000L)
        } catch (t: Throwable) {
            TranscodeReport(false, "Remux failed: ${t.message ?: "unsupported codec in MP4 container"}")
        } finally {
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun transcodeAudioToAac(
        sourceUri: Uri,
        tempOut: File,
        bitrateBps: Int,
        cancelled: AtomicBoolean,
        onProgress: (Float, String) -> Unit
    ): TranscodeReport {
        if (!CodecCapabilityProbe.hasEncoder(MediaFormat.MIMETYPE_AUDIO_AAC)) {
            return TranscodeReport(false, "This device does not advertise an AAC MediaCodec encoder.")
        }
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        return try {
            extractor.setDataSource(context, sourceUri, null)
            var audioTrack = -1
            var inFmt: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                    audioTrack = i
                    inFmt = f
                    break
                }
            }
            if (audioTrack < 0 || inFmt == null) {
                return TranscodeReport(false, "Source file contains no audio track.")
            }
            val inMime = inFmt.getString(MediaFormat.KEY_MIME) ?: return TranscodeReport(false, "Unknown audio MIME.")
            val sampleRate = if (inFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) inFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            val channels = if (inFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) inFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
            val durationUs = if (inFmt.containsKey(MediaFormat.KEY_DURATION)) inFmt.getLong(MediaFormat.KEY_DURATION) else 0L

            extractor.selectTrack(audioTrack)
            decoder = MediaCodec.createDecoderByType(inMime)
            decoder.configure(inFmt, null, null, 0)
            decoder.start()

            val outFmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(outFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            muxer = MediaMuxer(tempOut.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxTrack = -1
            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()

            var extractorDone = false
            var decoderDone = false
            var encoderDone = false
            onProgress(0.05f, "Transcoding audio to AAC…")

            while (!encoderDone && !cancelled.get()) {
                // Feed extractor -> decoder
                if (!extractorDone) {
                    val inIdx = decoder.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val buf = decoder.getInputBuffer(inIdx) ?: continue
                        val sampleSize = extractor.readSampleData(buf, 0)
                        if (sampleSize < 0) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            extractorDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime.coerceAtLeast(0L), 0)
                            extractor.advance()
                        }
                    }
                }

                // Drain decoder -> encoder
                if (!decoderDone) {
                    val decOutIdx = decoder.dequeueOutputBuffer(decInfo, 5_000L)
                    if (decOutIdx >= 0) {
                        val decBuf = decoder.getOutputBuffer(decOutIdx)
                        val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        val encInIdx = encoder.dequeueInputBuffer(10_000L)
                        if (encInIdx >= 0) {
                            val encBuf = encoder.getInputBuffer(encInIdx)
                            if (encBuf != null && decBuf != null && decInfo.size > 0) {
                                decBuf.position(decInfo.offset)
                                decBuf.limit(decInfo.offset + decInfo.size)
                                encBuf.clear()
                                val copyBytes = minOf(decBuf.remaining(), encBuf.remaining())
                                val slice = decBuf.slice()
                                slice.limit(copyBytes)
                                encBuf.put(slice)
                                encoder.queueInputBuffer(
                                    encInIdx, 0, copyBytes,
                                    decInfo.presentationTimeUs.coerceAtLeast(0L),
                                    if (isEos) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
                                )
                            } else if (isEos) {
                                encoder.queueInputBuffer(encInIdx, 0, 0, decInfo.presentationTimeUs.coerceAtLeast(0L), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            }
                            if (isEos) decoderDone = true
                            decoder.releaseOutputBuffer(decOutIdx, false)
                        }
                        if (durationUs > 0L) {
                            onProgress((decInfo.presentationTimeUs.toFloat() / durationUs.toFloat()).coerceIn(0.05f, 0.9f), "Encoding AAC…")
                        }
                    }
                }

                // Drain encoder -> muxer
                val encOutIdx = encoder.dequeueOutputBuffer(encInfo, 5_000L)
                if (encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED && !muxerStarted) {
                    muxTrack = muxer.addTrack(encoder.outputFormat)
                    muxer.start()
                    muxerStarted = true
                } else if (encOutIdx >= 0) {
                    val encBuf = encoder.getOutputBuffer(encOutIdx)
                    if (encBuf != null && encInfo.size > 0 && muxerStarted &&
                        (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                    ) {
                        encBuf.position(encInfo.offset)
                        encBuf.limit(encInfo.offset + encInfo.size)
                        muxer.writeSampleData(muxTrack, encBuf, encInfo)
                    }
                    if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        encoderDone = true
                    }
                    encoder.releaseOutputBuffer(encOutIdx, false)
                }
            }
            if (cancelled.get()) TranscodeReport(false, "AAC transcode cancelled.")
            else TranscodeReport(true, "AAC transcode complete", 1, durationUs / 1000L)
        } catch (t: Throwable) {
            TranscodeReport(false, "AAC transcode failed: ${t.message ?: "codec error"}")
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun validateOutput(file: File): TranscodeReport {
        if (!file.exists() || file.length() <= 0L) {
            return TranscodeReport(false, "Transcode produced an empty output file.")
        }
        val validator = MediaExtractor()
        return try {
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            pfd.use {
                validator.setDataSource(it.fileDescriptor)
                val count = validator.trackCount
                var maxDurMs = 0L
                for (i in 0 until count) {
                    val f = validator.getTrackFormat(i)
                    if (f.containsKey(MediaFormat.KEY_DURATION)) {
                        maxDurMs = maxOf(maxDurMs, f.getLong(MediaFormat.KEY_DURATION) / 1000L)
                    }
                }
                if (count == 0) TranscodeReport(false, "Output validation failed: no readable tracks.")
                else TranscodeReport(true, "Validated", count, maxDurMs, file.length())
            }
        } catch (t: Throwable) {
            TranscodeReport(false, "Output validation failed: ${t.message}")
        } finally {
            runCatching { validator.release() }
        }
    }
}
