package com.victoryukpong.universalmediaplayerpro.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.victoryukpong.universalmediaplayerpro.app.FolderView
import com.victoryukpong.universalmediaplayerpro.app.UmpPreferences
import com.victoryukpong.universalmediaplayerpro.storage.RenameEngine
import com.victoryukpong.universalmediaplayerpro.storage.ZipTools
import com.victoryukpong.universalmediaplayerpro.ui.components.ViewControls
import com.victoryukpong.universalmediaplayerpro.external.ExternalOpenRouter
import com.victoryukpong.universalmediaplayerpro.media.ThumbnailScheduler
import com.victoryukpong.universalmediaplayerpro.model.BrowserFilter
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import com.victoryukpong.universalmediaplayerpro.model.MediaKind
import com.victoryukpong.universalmediaplayerpro.model.ViewMode
import com.victoryukpong.universalmediaplayerpro.storage.FileManagerHelpers
import com.victoryukpong.universalmediaplayerpro.storage.FileOps
import com.victoryukpong.universalmediaplayerpro.storage.LocalFileRepository
import com.victoryukpong.universalmediaplayerpro.ui.components.MediaGridTile
import com.victoryukpong.universalmediaplayerpro.ui.components.MediaListRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

/** Full file manager over the real file system (requires "All files access"). */
@Composable
fun DeviceFilesScreen(
    prefs: UmpPreferences,
    thumbnails: ThumbnailScheduler,
    animatedEnabled: Boolean,
    onOpenFile: (FileEntry) -> Unit,
    onOpenPanorama: (FileEntry) -> Unit
) {
    val context = LocalContext.current
    val repository = remember { LocalFileRepository(context.applicationContext) }
    val lifecycleOwner = LocalLifecycleOwner.current

    var granted by remember { mutableStateOf(repository.hasAllFilesAccess()) }
    // The permission is changed in system settings, so re-check every time we come back.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted = repository.hasAllFilesAccess()
                BrowserMemory.reload++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val legacyRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = repository.hasAllFilesAccess()
    }

    if (!granted) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // ASSET-UMP-02 (illustration): Image(painterResource(R.drawable.ump_device_access)) goes here.
                Text("Browse the whole device", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Allow “All files access” to open, copy, move, rename and compress files anywhere Android permits. " +
                        "You can turn it off again in system settings.",
                    style = MaterialTheme.typography.bodySmall
                )
                Button(onClick = {
                    val intent = repository.allFilesSettingsIntent()
                    if (intent != null) context.startActivity(intent)
                    else legacyRequest.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                }) { Text("Allow access") }
            }
        }
        return
    }

    val volumes = remember { repository.volumes() }
    @Suppress("DEPRECATION")
    val home = Environment.getExternalStorageDirectory().absolutePath
    val path = BrowserMemory.path ?: home
    var entries by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(BrowserFilter.ALL) }
    var showHidden by rememberSaveable { mutableStateOf(false) }
    // Remembered separately for every folder.
    var view by remember(path) { mutableStateOf(prefs.folderView(path)) }
    fun changeView(next: FolderView) {
        view = next
        prefs.saveFolderView(path, next)
    }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var menuFor by remember { mutableStateOf<FileEntry?>(null) }
    var renameFor by remember { mutableStateOf<FileEntry?>(null) }
    var detailsFor by remember { mutableStateOf<FileEntry?>(null) }
    var batchRename by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var zipFor by remember { mutableStateOf<List<String>>(emptyList()) }
    var groupFor by remember { mutableStateOf<List<String>>(emptyList()) }
    var extensionFor by remember { mutableStateOf<FileEntry?>(null) }
    var trials by remember { mutableStateOf(prefs.extensionTrials) }
    fun saveTrials(next: Set<String>) {
        trials = next
        prefs.extensionTrials = next
    }
    var newFolder by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }

    fun openFolder(folder: File) {
        BrowserMemory.path = folder.absolutePath
        query = ""
        selected = emptySet()
        BrowserMemory.message = null
    }

    fun runOperation(done: String, block: (isCancelled: () -> Boolean) -> Any?) {
        selected = emptySet()
        BrowserMemory.run(done, block)
    }

    val current = File(path)
    BackHandler(enabled = selected.isNotEmpty() || (current.parentFile != null && volumes.none { it.directory.absolutePath == path })) {
        if (selected.isNotEmpty()) selected = emptySet() else current.parentFile?.let(::openFolder)
    }

    LaunchedEffect(path, showHidden, BrowserMemory.reload) {
        loading = true
        val listed = withContext(Dispatchers.IO) { repository.list(File(path), showHidden) }
        entries = listed.orEmpty()
        if (listed == null) BrowserMemory.message = "Android does not allow apps to read this folder without root."
        loading = false
    }

    val visible = remember(entries, query, filter, view) {
        FileManagerHelpers.filterAndSort(entries, query, filter, view.sortField, view.sortOrder, hideMaterialSidecars = false)
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            volumes.forEach { volume ->
                FilterChip(
                    selected = path == volume.directory.absolutePath,
                    onClick = { openFolder(volume.directory) },
                    label = { Text(volume.label) }
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(enabled = current.parentFile != null, onClick = { current.parentFile?.let(::openFolder) }) { Text("Up") }
            Text(
                path,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState())
            )
            TextButton(onClick = { input = ""; newFolder = true }) { Text("New folder") }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Filter this folder…") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BrowserFilter.entries.forEach { option ->
                FilterChip(selected = filter == option, onClick = { filter = option }, label = { Text(option.label) })
            }
            FilterChip(selected = showHidden, onClick = { showHidden = !showHidden }, label = { Text("Hidden") })
            FilterChip(
                selected = view.mode == ViewMode.GRID,
                onClick = { changeView(view.copy(mode = if (view.mode == ViewMode.GRID) ViewMode.LIST else ViewMode.GRID)) },
                label = { Text("Grid") }
            )
        }
        ViewControls(view, ::changeView)
        if (selected.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                Text("${selected.size} selected", style = MaterialTheme.typography.labelMedium)
                TextButton(onClick = { selected = visible.mapNotNull { it.documentId }.toSet() }) { Text("All") }
                TextButton(onClick = { BrowserMemory.clipboard = selected.toList(); BrowserMemory.clipboardMoves = false; selected = emptySet() }) { Text("Copy") }
                TextButton(onClick = { BrowserMemory.clipboard = selected.toList(); BrowserMemory.clipboardMoves = true; selected = emptySet() }) { Text("Move") }
                TextButton(onClick = { batchRename = visible.filter { it.documentId in selected } }) { Text("Rename…") }
                TextButton(onClick = { input = ""; groupFor = selected.toList() }) { Text("Into new folder") }
                TextButton(onClick = { zipFor = selected.toList() }) { Text("ZIP") }
                TextButton(onClick = { selected = emptySet() }) { Text("Clear") }
            }
        }
        // Extensions on trial in this folder wait here until kept or undone.
        trials.filter { File(it.substringBeforeLast('|')).parent == path }.forEach { trial ->
            val file = File(trial.substringBeforeLast('|'))
            val original = trial.substringAfterLast('|')
            if (file.exists()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Trying .${file.extension} on “$original”", maxLines = 1, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { onOpenFile(repository.entryFor(file)) }) { Text("Test") }
                    TextButton(onClick = { saveTrials(trials - trial) }) { Text("Keep") }
                    TextButton(onClick = {
                        saveTrials(trials - trial)
                        runOperation("Extension removed.") { FileOps.rename(file, original) }
                    }) { Text("Undo") }
                }
            }
        }
        BrowserMemory.renameUndo?.takeIf { it.first == path }?.let { (folder, steps) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${steps.size} renamed", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                TextButton(enabled = !BrowserMemory.busy, onClick = {
                    BrowserMemory.renameUndo = null
                    runOperation("Names restored.") { RenameEngine.apply(File(folder), steps) }
                }) { Text("Undo rename") }
                TextButton(onClick = { BrowserMemory.renameUndo = null }) { Text("Keep") }
            }
        }
        val clipboard = BrowserMemory.clipboard
        val clipboardMoves = BrowserMemory.clipboardMoves
        if (clipboard.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${clipboard.size} item(s) to ${if (clipboardMoves) "move" else "copy"}", modifier = Modifier.weight(1f))
                TextButton(onClick = { BrowserMemory.clipboard = emptyList() }) { Text("Cancel") }
                Button(onClick = {
                    val sources = clipboard
                    val moves = clipboardMoves
                    val target = current
                    BrowserMemory.clipboard = emptyList()
                    runOperation(if (moves) "Moved." else "Copied.") { cancelled ->
                        sources.forEach {
                            if (moves) FileOps.move(File(it), target, cancelled) else FileOps.copy(File(it), target, cancelled)
                        }
                    }
                }) { Text("Paste here") }
            }
        }
        val progress = BrowserMemory.progress
        if (progress != null) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        else if (loading || BrowserMemory.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        BrowserMemory.message?.let {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                if (BrowserMemory.busy) TextButton(onClick = { BrowserMemory.stop() }) { Text("Stop") }
            }
        }

        fun click(entry: FileEntry) {
            val id = entry.documentId ?: return
            when {
                selected.isNotEmpty() -> selected = if (id in selected) selected - id else selected + id
                entry.isDirectory -> openFolder(File(id))
                else -> onOpenFile(entry)
            }
        }
        fun longClick(entry: FileEntry) {
            val id = entry.documentId ?: return
            selected = if (id in selected) selected - id else selected + id
        }

        @Composable
        fun Menu(entry: FileEntry) {
            DropdownMenu(expanded = menuFor?.documentId == entry.documentId, onDismissRequest = { menuFor = null }) {
                if (entry.kind == MediaKind.IMAGE || entry.kind == MediaKind.VIDEO) {
                    DropdownMenuItem(text = { Text("Open as 360°") }, onClick = { menuFor = null; onOpenPanorama(entry) })
                }
                if (!entry.isDirectory) {
                    DropdownMenuItem(text = { Text("Open with…") }, onClick = {
                        menuFor = null
                        ExternalOpenRouter.open(context, entry.uri, entry.mimeType).onFailure { BrowserMemory.message = it.message }
                    })
                    DropdownMenuItem(text = { Text("Share") }, onClick = {
                        menuFor = null
                        runCatching {
                            val uri: Uri = FileProvider.getUriForFile(
                                context, "${context.packageName}.files", File(requireNotNull(entry.documentId))
                            )
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = entry.mimeType
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(send, entry.displayName))
                        }.onFailure { BrowserMemory.message = it.message }
                    })
                }
                DropdownMenuItem(text = { Text("Select") }, onClick = { menuFor = null; longClick(entry) })
                DropdownMenuItem(text = { Text("Rename") }, onClick = { menuFor = null; input = entry.displayName; renameFor = entry })
                DropdownMenuItem(text = { Text("Details") }, onClick = { menuFor = null; detailsFor = entry })
                DropdownMenuItem(text = { Text("Compress to ZIP") }, onClick = {
                    menuFor = null
                    zipFor = listOfNotNull(entry.documentId)
                })
                if (!entry.isDirectory && entry.extension.isEmpty()) {
                    DropdownMenuItem(text = { Text("Try an extension…") }, onClick = {
                        menuFor = null
                        input = ""
                        extensionFor = entry
                    })
                }
            }
        }

        if (view.mode == ViewMode.GRID) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(view.tileSize.dp),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(visible, key = { it.documentId.orEmpty() }) { entry ->
                    Box {
                        MediaGridTile(
                            entry = entry, selected = entry.documentId in selected, animatedEnabled = animatedEnabled,
                            thumbnails = thumbnails, onClick = { click(entry) }, onLongClick = { longClick(entry) },
                            onMenuClick = { menuFor = entry }
                        )
                        Menu(entry)
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(visible, key = { it.documentId.orEmpty() }) { entry ->
                    Box {
                        MediaListRow(
                            entry = entry, selected = entry.documentId in selected, animatedEnabled = animatedEnabled,
                            thumbnails = thumbnails, onClick = { click(entry) }, onLongClick = { longClick(entry) },
                            onMenuClick = { menuFor = entry }
                        )
                        Menu(entry)
                    }
                }
            }
        }
    }

    if (batchRename.isNotEmpty()) {
        BatchRenameDialog(
            targets = batchRename,
            existing = remember(batchRename) { current.list()?.toList().orEmpty() },
            onDismiss = { batchRename = emptyList() },
            onApply = { steps ->
                val folder = current
                batchRename = emptyList()
                runOperation("Renamed.") {
                    val undo = RenameEngine.apply(folder, steps)
                    BrowserMemory.renameUndo = folder.absolutePath to undo
                    "Renamed ${undo.size} item(s)."
                }
            }
        )
    }

    if (zipFor.isNotEmpty()) {
        ZipDialog(
            sources = zipFor.map(::File),
            onDismiss = { zipFor = emptyList() },
            onStart = { name, preset ->
                val sources = zipFor.map(::File)
                val folder = current
                zipFor = emptyList()
                runOperation("Compressed.") { cancelled ->
                    BrowserMemory.progress = 0f
                    val target = FileOps.freeName(folder, "$name.zip")
                    val report = ZipTools.compress(sources, target, preset, { BrowserMemory.progress = it }, cancelled)
                    "Created ${target.name}: ${FileManagerHelpers.formatBytes(report.inputBytes)} → " +
                        FileManagerHelpers.formatBytes(report.outputBytes)
                }
            }
        )
    }

    if (groupFor.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { groupFor = emptyList() },
            title = { Text("Move ${groupFor.size} item(s) into a new folder") },
            text = { OutlinedTextField(value = input, onValueChange = { input = it }, singleLine = true, label = { Text("Folder name") }) },
            confirmButton = {
                TextButton(enabled = FileManagerHelpers.isSafeFileName(input), onClick = {
                    val name = input
                    val parent = current
                    val sources = groupFor.map(::File)
                    groupFor = emptyList()
                    runOperation("Moved into “$name”.") { cancelled ->
                        val folder = FileOps.createFolder(parent, name)
                        sources.forEach { FileOps.move(it, folder, cancelled) }
                    }
                }) { Text("Move") }
            },
            dismissButton = { TextButton(onClick = { groupFor = emptyList() }) { Text("Cancel") } }
        )
    }

    extensionFor?.let { entry ->
        val extension = input.trim().trimStart('.')
        AlertDialog(
            onDismissRequest = { extensionFor = null },
            title = { Text("Try an extension") },
            text = {
                Column {
                    Text("The file is renamed for now. Test it, then choose Keep or Undo.", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = input, onValueChange = { input = it }, singleLine = true, label = { Text("Extension") })
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("jpg", "png", "mp4", "mp3", "pdf", "txt", "html", "glb", "zip").forEach {
                            FilterChip(selected = extension == it, onClick = { input = it }, label = { Text(it) })
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = extension.isNotEmpty() && FileManagerHelpers.isSafeFileName(extension), onClick = {
                    val file = File(requireNotNull(entry.documentId))
                    val target = File(file.parentFile, "${file.name}.$extension")
                    extensionFor = null
                    saveTrials(trials + "${target.absolutePath}|${file.name}")
                    runOperation("Renamed for testing.") { FileOps.rename(file, target.name) }
                }) { Text("Apply") }
            },
            dismissButton = { TextButton(onClick = { extensionFor = null }) { Text("Cancel") } }
        )
    }

    if (newFolder || renameFor != null) {
        val target = renameFor
        fun close() { newFolder = false; renameFor = null }
        AlertDialog(
            onDismissRequest = { close() },
            title = { Text(if (target == null) "New folder" else "Rename") },
            text = { OutlinedTextField(value = input, onValueChange = { input = it }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = FileManagerHelpers.isSafeFileName(input), onClick = {
                    val name = input
                    val parent = current
                    close()
                    if (target == null) {
                        runOperation("Folder created.") { FileOps.createFolder(parent, name) }
                    } else {
                        runOperation("Renamed.") { FileOps.rename(File(requireNotNull(target.documentId)), name) }
                    }
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { close() }) { Text("Cancel") } }
        )
    }

    detailsFor?.let { entry ->
        AlertDialog(
            onDismissRequest = { detailsFor = null },
            title = { Text(entry.displayName) },
            text = {
                Text(
                    "Path: ${entry.documentId}\nType: ${entry.mimeType}\n" +
                        "Size: ${if (entry.isDirectory) "Folder" else FileManagerHelpers.formatBytes(entry.sizeBytes)}\n" +
                        "Modified: ${DateFormat.getDateTimeInstance().format(Date(entry.lastModifiedMs))}\n" +
                        "Writable: ${if (entry.supportsWrite) "yes" else "no"}"
                )
            },
            confirmButton = { TextButton(onClick = { detailsFor = null }) { Text("Close") } }
        )
    }
}
