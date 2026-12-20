package com.victoryukpong.universalmediaplayerpro.media

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.max
import kotlin.math.min

/**
 * Visual component only. Feed it compact normalized peaks from the streaming waveform
 * extractor; never pass a full decoded PCM buffer into this composable.
 */
@Composable
fun WaveformPreview(
    peaks: List<Float>,
    modifier: Modifier = Modifier,
    color: Color = Color(0xFF76D7C4)
) {
    Canvas(modifier = modifier) {
        if (peaks.isEmpty()) return@Canvas
        val mid = size.height / 2f
        val step = size.width / peaks.size.toFloat()
        peaks.forEachIndexed { index, raw ->
            val amplitude = min(1f, max(0f, raw)) * size.height * 0.46f
            val x = index * step + step / 2f
            drawLine(color, Offset(x, mid - amplitude), Offset(x, mid + amplitude), strokeWidth = max(1f, step * 0.62f))
        }
    }
}

@Composable
fun AudioArtworkTile(
    albumArt: android.net.Uri?,
    peaks: List<Float>,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        // Album artwork loader is connected in the media milestone. When absent, a
        // waveform-only visual takes over rather than a blank album placeholder.
        WaveformPreview(peaks = peaks, modifier = Modifier.fillMaxSize(), color = Color(0xFF78DCCC))
    }
}
