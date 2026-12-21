package com.victoryukpong.universalmediaplayerpro.media

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min

/**
 * Compact or full-width seekable waveform component.
 * Never pass a full decoded PCM buffer — feed normalized compact bucket peaks only.
 */
@Composable
fun WaveformPreview(
    peaks: List<Float>,
    modifier: Modifier = Modifier,
    progress: Float = 0f,
    playedColor: Color = Color(0xFF5AD8C7),
    unplayedColor: Color = Color(0x669FB0C4),
    onSeekFraction: ((Float) -> Unit)? = null
) {
    val gestureModifier = if (onSeekFraction != null) {
        modifier
            .pointerInput(onSeekFraction) {
                detectTapGestures { pos ->
                    if (size.width > 0) onSeekFraction((pos.x / size.width.toFloat()).coerceIn(0f, 1f))
                }
            }
            .pointerInput(onSeekFraction) {
                detectHorizontalDragGestures { change, _ ->
                    if (size.width > 0) {
                        change.consume()
                        onSeekFraction((change.position.x / size.width.toFloat()).coerceIn(0f, 1f))
                    }
                }
            }
    } else {
        modifier
    }

    Canvas(modifier = gestureModifier.clipToBounds()) {
        if (peaks.isEmpty()) return@Canvas
        val mid = size.height / 2f
        val step = size.width / peaks.size.toFloat()
        val strokeW = max(1.5f, step * 0.62f)
        val clampedProgress = progress.coerceIn(0f, 1f)
        peaks.forEachIndexed { index, raw ->
            val amplitude = max(0.05f, min(1f, raw)) * size.height * 0.44f
            val x = index * step + step / 2f
            val frac = index.toFloat() / peaks.size.toFloat()
            val barColor = if (onSeekFraction != null && frac > clampedProgress) unplayedColor else playedColor
            drawLine(
                color = barColor,
                start = Offset(x, mid - amplitude),
                end = Offset(x, mid + amplitude),
                strokeWidth = strokeW
            )
        }
    }
}

/**
 * Audio tile strictly following docs/07_AUDIO_ARTWORK_WAVEFORM.md:
 * 1) With album art: center-cropped cover image + clipped waveform strip across the lower edge.
 * 2) Without art: waveform preview fills the tile background.
 * 3) Neither: distinct generic audio tile icon.
 */
@Composable
fun AudioArtworkTile(
    albumArtBitmap: Bitmap?,
    peaks: List<Float>,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clipToBounds()
            .background(
                Brush.linearGradient(
                    listOf(
                        MaterialTheme.colorScheme.surfaceVariant,
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        when {
            albumArtBitmap != null -> {
                Image(
                    bitmap = albumArtBitmap.asImageBitmap(),
                    contentDescription = "Album artwork",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                if (peaks.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(34.dp)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                                )
                            )
                            .clipToBounds()
                    ) {
                        WaveformPreview(
                            peaks = peaks,
                            playedColor = Color(0xFF78E9D8),
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
            peaks.isNotEmpty() -> {
                WaveformPreview(
                    peaks = peaks,
                    playedColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxSize()
                )
            }
            else -> {
                Icon(
                    imageVector = Icons.Default.MusicNote,
                    contentDescription = "Audio file",
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                )
            }
        }
    }
}
