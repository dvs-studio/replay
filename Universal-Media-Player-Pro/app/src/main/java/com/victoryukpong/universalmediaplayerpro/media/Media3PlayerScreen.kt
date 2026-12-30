package com.victoryukpong.universalmediaplayerpro.media

import android.graphics.Bitmap
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import com.victoryukpong.universalmediaplayerpro.model.WaveformEnvelope
import com.victoryukpong.universalmediaplayerpro.storage.FileManagerHelpers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Native Media3 ExoPlayer video screen with playback speed selector, lifecycle safety
 * and ACTION_VIEW external fallback for unsupported container/codec combinations.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NativeVideoPlayerScreen(
    entry: FileEntry,
    onBack: () -> Unit,
    onOpenExternal: () -> Unit,
    onOpenPanorama: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var playbackError by remember(entry.uri) { mutableStateOf<String?>(null) }
    var speed by remember(entry.uri) { mutableFloatStateOf(1f) }

    val player = remember(entry.uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(entry.uri))
            prepare()
            playWhenReady = true
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                playbackError = "${error.errorCodeName}: ${error.message ?: "Unsupported codec or container."}"
            }
        }
        player.addListener(listener)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) player.pause()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            player.removeListener(listener)
            player.clearVideoSurface()
            player.release()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(entry.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${entry.extension.uppercase()} · ${FileManagerHelpers.formatBytes(entry.sizeBytes)}",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    if (onOpenPanorama != null) {
                        androidx.compose.material3.TextButton(onClick = onOpenPanorama) { Text("360°") }
                    }
                    IconButton(onClick = onOpenExternal) { Icon(Icons.Default.OpenInNew, contentDescription = "Open external") }
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).background(Color.Black)) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (playbackError != null) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Playback unavailable", style = MaterialTheme.typography.titleMedium)
                            Text(playbackError!!, style = MaterialTheme.typography.bodySmall)
                            Text(
                                "Media3 uses this device's hardware and software decoders. Try opening with an external player.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(onClick = onOpenExternal) {
                                Icon(Icons.Default.OpenInNew, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Open with external player")
                            }
                        }
                    }
                } else {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                layoutParams = FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                useController = true
                                keepScreenOn = true
                                this.player = player
                            }
                        },
                        update = { it.player = player },
                        onRelease = {
                            it.keepScreenOn = false
                            it.player = null
                        }
                    )
                }
            }
            if (playbackError == null) {
                Row(
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Speed", style = MaterialTheme.typography.labelMedium)
                    listOf(0.5f, 1f, 1.5f, 2f).forEach { r ->
                        FilterChip(
                            selected = speed == r,
                            onClick = {
                                speed = r
                                player.playbackParameters = PlaybackParameters(r)
                            },
                            label = { Text("${r}×") }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Native Media3 audio player with embedded cover art, tags, streaming seekable waveform,
 * repeat toggle, speed controls and external fallback.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NativeAudioPlayerScreen(
    entry: FileEntry,
    thumbnails: ThumbnailScheduler,
    onBack: () -> Unit,
    onOpenExternal: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val waveformExtractor = remember(context) { WaveformExtractor(context) }
    val cancelFlag = remember(entry.uri) { AtomicBoolean(false) }

    var metadata by remember(entry.uri) { mutableStateOf<AudioMetadata?>(null) }
    var artBitmap by remember(entry.uri) { mutableStateOf<Bitmap?>(null) }
    var envelope by remember(entry.uri) { mutableStateOf<WaveformEnvelope?>(null) }
    var extractingWaveform by remember(entry.uri) { mutableStateOf(false) }
    var playbackError by remember(entry.uri) { mutableStateOf<String?>(null) }

    var isPlaying by remember(entry.uri) { mutableStateOf(false) }
    var positionMs by remember(entry.uri) { mutableLongStateOf(0L) }
    var durationMs by remember(entry.uri) { mutableLongStateOf(0L) }
    var repeatOne by remember(entry.uri) { mutableStateOf(false) }
    var speed by remember(entry.uri) { mutableFloatStateOf(1f) }

    val player = remember(entry.uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(entry.uri))
            prepare()
            playWhenReady = true
        }
    }

    LaunchedEffect(entry.uri) {
        metadata = withContext(Dispatchers.IO) { AudioMetadataExtractor.extract(context, entry) }
    }

    DisposableEffect(entry.uri) {
        val cancelArt = thumbnails.loadAudioArt(entry, targetPx = 512) { artBitmap = it }
        onDispose { cancelArt() }
    }

    LaunchedEffect(entry.uri) {
        extractingWaveform = true
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        withContext(Dispatchers.IO) {
            waveformExtractor.extract(entry, bucketCount = 96, cancelled = cancelFlag) { env ->
                mainHandler.post { envelope = env }
            }
        }
        extractingWaveform = false
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
            override fun onPlaybackStateChanged(state: Int) {
                if (player.duration > 0L) durationMs = player.duration
            }
            override fun onPlayerError(error: PlaybackException) {
                playbackError = "${error.errorCodeName}: ${error.message ?: "Unsupported audio format."}"
            }
        }
        player.addListener(listener)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_DESTROY) cancelFlag.set(true)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            cancelFlag.set(true)
            lifecycleOwner.lifecycle.removeObserver(observer)
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(player) {
        while (true) {
            positionMs = player.currentPosition.coerceAtLeast(0L)
            if (player.duration > 0L) durationMs = player.duration
            delay(200L)
        }
    }

    val effectiveDuration = durationMs.takeIf { it > 0L } ?: metadata?.durationMs ?: 0L
    val progressFraction = if (effectiveDuration > 0L) {
        (positionMs.toFloat() / effectiveDuration.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Audio Player") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    IconButton(onClick = onOpenExternal) { Icon(Icons.Default.OpenInNew, contentDescription = "Open external") }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.76f)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (artBitmap != null) {
                    Image(
                        bitmap = artBitmap!!.asImageBitmap(),
                        contentDescription = "Cover art",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(72.dp)
                    )
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    metadata?.title ?: entry.displayName,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    listOfNotNull(
                        metadata?.artist?.takeIf { it.isNotBlank() },
                        metadata?.album?.takeIf { it.isNotBlank() }
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (playbackError != null) {
                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(12.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(playbackError!!, style = MaterialTheme.typography.bodySmall)
                        Button(onClick = onOpenExternal) { Text("Open with external player") }
                    }
                }
            }

            // Full seekable streaming waveform
            val peaks = envelope?.peaks.orEmpty()
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (peaks.isNotEmpty()) {
                    WaveformPreview(
                        peaks = peaks,
                        progress = progressFraction,
                        playedColor = MaterialTheme.colorScheme.primary,
                        unplayedColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                        modifier = Modifier.fillMaxWidth().height(76.dp),
                        onSeekFraction = { frac ->
                            if (effectiveDuration > 0L) player.seekTo((frac * effectiveDuration).toLong())
                        }
                    )
                } else {
                    Slider(
                        value = progressFraction,
                        onValueChange = { frac ->
                            if (effectiveDuration > 0L) player.seekTo((frac * effectiveDuration).toLong())
                        }
                    )
                }
                if (extractingWaveform) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Extracting streaming waveform…", style = MaterialTheme.typography.labelSmall)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(FileManagerHelpers.formatDuration(positionMs), style = MaterialTheme.typography.labelSmall)
                    Text(FileManagerHelpers.formatDuration(effectiveDuration), style = MaterialTheme.typography.labelSmall)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {
                    repeatOne = !repeatOne
                    player.repeatMode = if (repeatOne) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                }) {
                    Icon(
                        if (repeatOne) Icons.Default.RepeatOne else Icons.Default.Repeat,
                        contentDescription = "Toggle repeat",
                        tint = if (repeatOne) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = { if (player.isPlaying) player.pause() else player.play() },
                    modifier = Modifier.height(52.dp)
                ) {
                    Icon(
                        if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play"
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (isPlaying) "Pause" else "Play")
                }
                FilledTonalButton(onClick = {
                    val next = when (speed) {
                        1f -> 1.25f
                        1.25f -> 1.5f
                        1.5f -> 2f
                        else -> 0.75f
                    }
                    speed = next
                    player.playbackParameters = PlaybackParameters(next)
                }) {
                    Text("${speed}×")
                }
            }
        }
    }
}
