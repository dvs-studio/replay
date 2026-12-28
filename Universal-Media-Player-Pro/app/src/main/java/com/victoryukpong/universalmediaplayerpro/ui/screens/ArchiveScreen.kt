package com.victoryukpong.universalmediaplayerpro.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.victoryukpong.universalmediaplayerpro.graphics.NativeRenderer
import com.victoryukpong.universalmediaplayerpro.media.DecoderRegistry
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import com.victoryukpong.universalmediaplayerpro.model.MediaKind
import com.victoryukpong.universalmediaplayerpro.storage.FileManagerHelpers
import com.victoryukpong.universalmediaplayerpro.storage.ZipItem
import com.victoryukpong.universalmediaplayerpro.storage.ZipTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

private const val MAX_PREVIEW_BYTES = 150L * 1024 * 1024
private const val MAX_THUMBNAIL_BYTES = 8L * 1024 * 1024

private class Still(val picture: Bitmap? = null, val text: String? = null)

/** Looks inside a ZIP without extracting it: listing plus still previews. */
@Composable
internal fun ArchiveScreen(entry: FileEntry, onBack: () -> Unit, onOpenExternal: () -> Unit) {
    val context = LocalContext.current
    var archive by remember(entry.uri) { mutableStateOf<ZipFile?>(null) }
    var entries by remember(entry.uri) { mutableStateOf<List<ZipItem>>(emptyList()) }
    var failure by remember(entry.uri) { mutableStateOf<String?>(null) }
    var folder by remember(entry.uri) { mutableStateOf("") }
    var chosen by remember(entry.uri) { mutableStateOf<ZipItem?>(null) }
    var showExtract by remember { mutableStateOf(false) }

    LaunchedEffect(entry.uri) {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val zip = openArchive(context, entry)
                zip to zip.entries().asSequence().map { ZipItem(it.name, it.isDirectory, it.size) }.toList()
            }
        }
        result.onSuccess { archive = it.first; entries = it.second }
            .onFailure { failure = "This ZIP could not be read: ${it.message}" }
    }
    DisposableEffect(entry.uri) {
        onDispose {
            runCatching { archive?.close() }
            File(context.cacheDir, "zip_preview").deleteRecursively()
        }
    }
    BackHandler { if (folder.isEmpty()) onBack() else folder = folder.dropLast(1).substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" } }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("Close") }
                Text(entry.displayName, maxLines = 1, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = { showExtract = true }) { Text("Open with…") }
            }
            Text("/$folder · preview only", maxLines = 1, style = MaterialTheme.typography.labelSmall)
            failure?.let { Text(it, Modifier.padding(16.dp)) }
            if (archive == null && failure == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            val shown = remember(entries, folder) { ZipTools.childrenOf(entries, folder) }
            LazyColumn(Modifier.fillMaxSize()) {
                items(shown, key = { it.path }) { item ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            if (item.isDirectory) folder = item.path else chosen = item
                        }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ItemIcon(archive, item)
                        Column {
                            Text(item.path.removePrefix(folder).removeSuffix("/"), maxLines = 1)
                            if (!item.isDirectory) Text(FileManagerHelpers.formatBytes(item.size), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }

    chosen?.let { item ->
        val still by produceState<Still?>(null, item) {
            value = withContext(Dispatchers.IO) {
                runCatching { render(context, requireNotNull(archive), item) }
                    .getOrElse { Still(text = it.message ?: "No preview for this file.") }
            }
        }
        AlertDialog(
            onDismissRequest = { chosen = null },
            title = { Text(item.path.substringAfterLast('/'), maxLines = 2) },
            text = {
                Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                    val current = still
                    if (current == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    current?.picture?.let {
                        Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth())
                    }
                    current?.text?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = { TextButton(onClick = { chosen = null }) { Text("Close") } }
        )
    }

    if (showExtract) {
        AlertDialog(
            onDismissRequest = { showExtract = false },
            title = { Text("Looking only") },
            text = {
                Text(
                    "This app does not delete files or unpack ZIP files. The developer wants it to be a safe tool " +
                        "for everyday file management. If enough people vote for these features, they may be considered.\n\n" +
                        "You can open the whole ZIP with another app instead."
                )
            },
            confirmButton = { TextButton(onClick = { showExtract = false; onOpenExternal() }) { Text("Open with another app") } },
            dismissButton = { TextButton(onClick = { showExtract = false }) { Text("Close") } }
        )
    }
}

@Composable
private fun ItemIcon(archive: ZipFile?, item: ZipItem) {
    val kind = DecoderRegistry.classify(item.path.substringAfterLast('/'), null, item.isDirectory)
    val thumbnail by produceState<Bitmap?>(null, archive, item) {
        if (archive != null && (kind == MediaKind.IMAGE || kind == MediaKind.ANIMATED_IMAGE) && item.size in 1..MAX_THUMBNAIL_BYTES) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = archive.getInputStream(archive.getEntry(item.path)).use { it.readUpTo(MAX_THUMBNAIL_BYTES) }
                    decodeSampled(bytes, 128)
                }.getOrNull()
            }
        }
    }
    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
        val picture = thumbnail
        if (picture != null) Image(picture.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Icon(if (item.isDirectory) Icons.Default.Folder else Icons.Default.InsertDriveFile, contentDescription = null)
    }
}

/** ZIP files need random access, so anything that is not a plain file is copied to the cache first. */
private fun openArchive(context: Context, entry: FileEntry): ZipFile {
    val file = if (entry.uri.scheme == "file") {
        File(requireNotNull(entry.uri.path))
    } else {
        val copy = File(context.cacheDir, "preview.zip")
        context.contentResolver.openInputStream(entry.uri).use { input ->
            requireNotNull(input) { "The file is not available." }
            copy.outputStream().use { output -> input.copyTo(output) }
        }
        copy
    }
    // Old ZIP tools write names that are not UTF-8.
    return runCatching { ZipFile(file, Charsets.UTF_8) }.getOrElse { ZipFile(file, Charsets.ISO_8859_1) }
}

/** Reads at most [limit] bytes; the size written in a ZIP cannot be trusted. */
private fun InputStream.readUpTo(limit: Long): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (out.size() < limit) {
        val n = read(buffer, 0, minOf(buffer.size.toLong(), limit - out.size()).toInt())
        if (n < 0) break
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}

private fun decodeSampled(bytes: ByteArray, target: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > target * 2) sample *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
}

/** One still picture or piece of text for [item]. Any temporary copy is removed before returning. */
private fun render(context: Context, zip: ZipFile, item: ZipItem): Still {
    val name = item.path.substringAfterLast('/')
    val extension = name.substringAfterLast('.', "").lowercase()
    val kind = DecoderRegistry.classify(name, null, false)
    val source = requireNotNull(zip.getEntry(item.path))

    if (kind == MediaKind.TEXT || kind == MediaKind.HTML || kind == MediaKind.MATERIAL_SIDECAR) {
        return Still(text = String(zip.getInputStream(source).use { it.readUpTo(32 * 1024) }))
    }
    val folder = File(context.cacheDir, "zip_preview").apply { mkdirs() }
    // The name inside the ZIP is never used as a path.
    val temporary = File.createTempFile("item", ".bin", folder)
    try {
        zip.getInputStream(source).use { input ->
            temporary.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    require(total <= MAX_PREVIEW_BYTES) { "Too large to preview inside the ZIP." }
                    output.write(buffer, 0, n)
                }
            }
        }
        return when {
            extension == "pdf" -> ParcelFileDescriptor.open(temporary, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                PdfRenderer(descriptor).use { pdf ->
                    pdf.openPage(0).use { page ->
                        val width = 900
                        val height = (width.toLong() * page.height / page.width).toInt().coerceIn(1, 1800)
                        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(android.graphics.Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        Still(picture = bitmap, text = "Page 1 of ${pdf.pageCount}")
                    }
                }
            }
            kind == MediaKind.IMAGE || kind == MediaKind.ANIMATED_IMAGE -> {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(temporary.path, bounds)
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
                val picture = BitmapFactory.decodeFile(temporary.path, BitmapFactory.Options().apply { inSampleSize = sample })
                Still(picture, if (picture == null) "This picture format cannot be previewed." else "${bounds.outWidth} × ${bounds.outHeight}")
            }
            kind == MediaKind.VIDEO || kind == MediaKind.AUDIO -> {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(temporary.path)
                    val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    val picture = if (kind == MediaKind.VIDEO) retriever.getFrameAtTime(duration * 100)
                    else retriever.embeddedPicture?.let { decodeSampled(it, 800) }
                    val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty()
                    Still(picture, listOf(title, FileManagerHelpers.formatDuration(duration)).filter { it.isNotEmpty() }.joinToString(" · "))
                } finally {
                    runCatching { retriever.release() }
                }
            }
            kind == MediaKind.MODEL_3D && extension in DecoderRegistry.NATIVE_CPP_MODEL_EXTENSIONS &&
                temporary.length() <= 24L * 1024 * 1024 && NativeRenderer.loadError == null -> {
                val pixels = NativeRenderer.nativeRenderThumbnail(extension, temporary.readBytes(), 512)
                if (pixels == null) Still(text = "This model could not be drawn.")
                else Still(Bitmap.createBitmap(pixels, 512, 512, Bitmap.Config.ARGB_8888), "Shape only, without textures")
            }
            else -> Still(text = "No preview for this kind of file.")
        }
    } finally {
        temporary.delete()
    }
}
