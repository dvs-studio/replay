package com.victoryukpong.universalmediaplayerpro.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.drawable.Animatable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.widget.ImageView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import com.victoryukpong.universalmediaplayerpro.storage.DocumentTreeRepository
import com.victoryukpong.universalmediaplayerpro.storage.FileManagerHelpers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

/**
 * Lifecycle-aware animated thumbnail preview for GIF / animated WebP on API 28+.
 * Automatically stops off-screen or when paused via [isActive].
 * APNG frame compositing is NOT claimed here; static PNG fallback + honest detection note is used.
 */
@Composable
fun AnimatedImagePreview(
    source: Uri,
    modifier: Modifier = Modifier,
    isActive: Boolean = true,
    maxEdge: Int = 720,
    scaleType: ImageView.ScaleType = ImageView.ScaleType.CENTER_CROP
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var lifecycleResumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    var decodedDrawable by remember(source, maxEdge) { mutableStateOf<Drawable?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> lifecycleResumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> lifecycleResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val shouldAnimate = isActive && lifecycleResumed

    // Keep all decoding off the UI thread (including API < 28 / fallback bitmap decode).
    LaunchedEffect(source, maxEdge) {
        decodedDrawable = null
        val decoded = withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching {
                    val imageSource = ImageDecoder.createSource(context.contentResolver, source)
                    ImageDecoder.decodeDrawable(imageSource) { decoder, info, _ ->
                        val maxDim = max(info.size.width, info.size.height)
                        if (maxDim > maxEdge) {
                            val ratio = maxEdge.toFloat() / maxDim
                            decoder.setTargetSize(
                                (info.size.width * ratio).toInt().coerceAtLeast(1),
                                (info.size.height * ratio).toInt().coerceAtLeast(1)
                            )
                        }
                    }
                }.getOrNull()
            } else {
                null
            } ?: runCatching {
                decodeSampledBitmapWithExif(context, source, maxEdge)?.let {
                    BitmapDrawable(context.resources, it)
                }
            }.getOrNull()
        }
        decodedDrawable = decoded
    }

    DisposableEffect(decodedDrawable) {
        onDispose {
            (decodedDrawable as? Animatable)?.stop()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { viewContext ->
            ImageView(viewContext).apply {
                this.scaleType = scaleType
            }
        },
        update = { image ->
            image.scaleType = scaleType
            val sourceKey = "$source|$maxEdge"
            val tagState = image.tag as? String
            if (tagState == null || tagState != sourceKey) {
                (image.drawable as? Animatable)?.stop()
                image.setImageDrawable(null)
                image.tag = sourceKey
            }

            val drawable = decodedDrawable
            if (drawable != null) {
                if (image.drawable !== drawable) image.setImageDrawable(drawable)
                val animatable = drawable as? Animatable
                if (shouldAnimate) animatable?.start() else animatable?.stop()
            }
        },
        onRelease = { image ->
            (image.drawable as? Animatable)?.stop()
            image.setImageDrawable(null)
        }
    )
}

/**
 * Full-screen centered native image viewer with pan, pinch zoom, double-tap reset and 90° rotation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NativeImageViewerScreen(
    entry: FileEntry,
    onBack: () -> Unit,
    onOpenExternal: () -> Unit,
    onOpenPanorama: () -> Unit
) {
    val context = LocalContext.current
    var bitmap by remember(entry.uri) { mutableStateOf<Bitmap?>(null) }
    var isAnimatedDrawable by remember(entry.uri) { mutableStateOf(false) }
    var isApngDetected by remember(entry.uri) { mutableStateOf(false) }
    var errorMessage by remember(entry.uri) { mutableStateOf<String?>(null) }
    var loading by remember(entry.uri) { mutableStateOf(true) }

    var scale by remember(entry.uri) { mutableFloatStateOf(1f) }
    var offset by remember(entry.uri) { mutableStateOf(Offset.Zero) }
    var rotationDeg by remember(entry.uri) { mutableFloatStateOf(0f) }
    var imageDims by remember(entry.uri) { mutableStateOf("") }
    var reloadKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(entry.uri, reloadKey) {
        loading = true
        errorMessage = null
        bitmap = null
        val ext = entry.extension.lowercase()
        val result = withContext(Dispatchers.IO) {
            if (ext == "png" || ext == "apng") {
                isApngDetected = runCatching {
                    context.contentResolver.openInputStream(entry.uri)?.use(DecoderRegistry::sniffIsApng) == true
                }.getOrDefault(false)
            }
            val animatedWebp = if (ext == "webp") {
                runCatching {
                    context.contentResolver.openInputStream(entry.uri)?.use(DecoderRegistry::sniffIsAnimatedWebp) == true
                }.getOrDefault(false)
            } else false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && (ext == "gif" || animatedWebp)) {
                isAnimatedDrawable = true
                return@withContext null
            }
            isAnimatedDrawable = false
            runCatching {
                decodeFullImageWithFallback(context, entry.uri, preferredMaxEdge = 4096)
            }
        }
        loading = false
        if (isAnimatedDrawable) {
            imageDims = "Animated image"
        } else {
            val loaded = result?.getOrNull()
            if (loaded != null) {
                bitmap = loaded
                imageDims = "${loaded.width} × ${loaded.height}"
            } else {
                errorMessage = result?.exceptionOrNull()?.message
                    ?: "This image format is not supported by the device decoder yet."
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(entry.displayName, maxLines = 1)
                        Text(
                            listOfNotNull(
                                imageDims.takeIf { it.isNotBlank() },
                                FileManagerHelpers.formatBytes(entry.sizeBytes)
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { rotationDeg = (rotationDeg + 90f) % 360f }) {
                        Icon(Icons.Default.RotateRight, contentDescription = "Rotate 90 degrees")
                    }
                    IconButton(onClick = { scale = 1f; offset = Offset.Zero; rotationDeg = 0f }) {
                        Icon(Icons.Default.FitScreen, contentDescription = "Fit to screen")
                    }
                    IconButton(onClick = onOpenPanorama) {
                        Icon(Icons.Default.ViewInAr, contentDescription = "Open as 360-degree panorama")
                    }
                    IconButton(onClick = onOpenExternal) {
                        Icon(Icons.Default.OpenInNew, contentDescription = "Open with external app")
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (isApngDetected) {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "APNG detected (acTL chunk). Showing first frame until the dedicated multi-frame APNG compositor lands in M2.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .pointerInput(entry.uri) {
                        detectTapGestures(onDoubleTap = {
                            if (scale > 1.2f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.5f
                            }
                        })
                    }
                    .pointerInput(entry.uri) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (scale * zoom).coerceIn(1f, 8f)
                            scale = nextScale
                            offset = if (nextScale > 1.01f) offset + pan else Offset.Zero
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                when {
                    loading -> CircularProgressIndicator()
                    isAnimatedDrawable -> AnimatedImagePreview(
                        source = entry.uri,
                        isActive = true,
                        maxEdge = 1080,
                        scaleType = ImageView.ScaleType.FIT_CENTER,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offset.x,
                                translationY = offset.y,
                                rotationZ = rotationDeg
                            )
                    )
                    bitmap != null -> Image(
                        bitmap = bitmap!!.asImageBitmap(),
                        contentDescription = entry.displayName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offset.x,
                                translationY = offset.y,
                                rotationZ = rotationDeg
                            )
                    )
                    else -> Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Text(errorMessage ?: "Unable to decode image.", color = Color.White)
                        Row {
                            androidx.compose.material3.Button(onClick = onOpenExternal) {
                                Icon(Icons.Default.OpenInNew, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Open with external app")
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Bounded native text / markup viewer for .txt, .md, .json, .xml, .csv, .mtl, etc.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NativeTextViewerScreen(
    entry: FileEntry,
    documents: DocumentTreeRepository,
    onBack: () -> Unit,
    onOpenExternal: () -> Unit
) {
    var content by remember(entry.uri) { mutableStateOf("") }
    var truncated by remember(entry.uri) { mutableStateOf(false) }
    var error by remember(entry.uri) { mutableStateOf<String?>(null) }

    LaunchedEffect(entry.uri) {
        val res = withContext(Dispatchers.IO) {
            runCatching { documents.readTextPreview(entry.uri, maxChars = 256 * 1024) }
        }
        res.onSuccess { (text, isTrunc) ->
            content = text
            truncated = isTrunc
        }.onFailure {
            error = it.message ?: "Could not read file."
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(entry.displayName, maxLines = 1)
                        Text(
                            FileManagerHelpers.formatBytes(entry.sizeBytes),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    IconButton(onClick = onOpenExternal) { Icon(Icons.Default.OpenInNew, contentDescription = "Open external") }
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (truncated) {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Showing first 256 KB to keep memory bounded.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
            if (error != null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(error!!, color = MaterialTheme.colorScheme.error)
                }
            } else {
                Text(
                    text = content,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp)
                )
            }
        }
    }
}

private fun decodeFullImageWithFallback(
    context: android.content.Context,
    uri: Uri,
    preferredMaxEdge: Int
): Bitmap? {
    return try {
        decodeImageBounded(context, uri, preferredMaxEdge)
    } catch (_: OutOfMemoryError) {
        decodeImageBounded(context, uri, (preferredMaxEdge / 2).coerceAtLeast(1024))
    }
}

private fun decodeImageBounded(context: android.content.Context, uri: Uri, maxEdge: Int): Bitmap? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val src = ImageDecoder.createSource(context.contentResolver, uri)
        ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            val largest = max(info.size.width, info.size.height)
            if (largest > maxEdge) {
                val ratio = maxEdge.toFloat() / largest.toFloat()
                decoder.setTargetSize(
                    (info.size.width * ratio).toInt().coerceAtLeast(1),
                    (info.size.height * ratio).toInt().coerceAtLeast(1)
                )
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } else {
        decodeSampledBitmapWithExif(context, uri, maxEdge)
    }
}

internal fun decodeSampledBitmapWithExif(
    context: android.content.Context,
    uri: Uri,
    maxEdge: Int
): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, bounds)
    }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / sample > maxEdge) sample *= 2
    val raw = context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: return null

    val orientation = runCatching {
        context.contentResolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }
    }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

    val matrix = Matrix().apply {
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(-90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
            else -> return raw
        }
    }
    val transformed = runCatching {
        Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
    }.getOrNull() ?: return raw
    if (transformed !== raw) raw.recycle()
    return transformed
}
