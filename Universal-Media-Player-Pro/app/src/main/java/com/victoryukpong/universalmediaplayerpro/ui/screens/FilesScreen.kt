package com.victoryukpong.universalmediaplayerpro.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.victoryukpong.universalmediaplayerpro.app.UmpPreferences
import com.victoryukpong.universalmediaplayerpro.external.ExternalOpenRouter
import com.victoryukpong.universalmediaplayerpro.media.DecoderRegistry
import com.victoryukpong.universalmediaplayerpro.media.ThumbnailScheduler
import com.victoryukpong.universalmediaplayerpro.model.BreadcrumbItem
import com.victoryukpong.universalmediaplayerpro.model.BrowserFilter
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import com.victoryukpong.universalmediaplayerpro.model.SavedTreeGrant
import com.victoryukpong.universalmediaplayerpro.model.SortField
import com.victoryukpong.universalmediaplayerpro.model.SortOrder
import com.victoryukpong.universalmediaplayerpro.model.ViewMode
import com.victoryukpong.universalmediaplayerpro.storage.DocumentTreeRepository
import com.victoryukpong.universalmediaplayerpro.storage.FileManagerHelpers
import com.victoryukpong.universalmediaplayerpro.ui.components.MediaGridTile
import com.victoryukpong.universalmediaplayerpro.ui.components.MediaListRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val DIRECTORY_PAGE_SIZE = 200

@Composable
fun FilesScreen(
    documents: DocumentTreeRepository,
    prefs: UmpPreferences,
    thumbnails: ThumbnailScheduler,
    animatedEnabled: Boolean,
    onOpenFile: (FileEntry) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var grants by remember { mutableStateOf(documents.savedTreeGrants()) }
    var activeTreeUri by remember { mutableStateOf(documents.savedTreeUri()) }
    var breadcrumbs by remember { mutableStateOf<List<BreadcrumbItem>>(emptyList()) }
    var rawEntries by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var nextOffset by remember { mutableIntStateOf(0) }
    var hasMorePages by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var reloadTrigger by remember { mutableIntStateOf(0) }

    var searchQuery by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(BrowserFilter.ALL) }
    var viewMode by remember { mutableStateOf(prefs.viewMode) }
    var sortField by remember { mutableStateOf(prefs.sortField) }
    var sortOrder by remember { mutableStateOf(prefs.sortOrder) }
    var showSortMenu by remember { mutableStateOf(false) }

    var selectedUris by remember { mutableStateOf<Set<String>>(emptySet()) }
    var clipboardItems by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var clipboardIsMove by remember { mutableStateOf(false) }
    var clipboardSourceParent by remember { mutableStateOf<Uri?>(null) }

    var menuTarget by remember { mutableStateOf<FileEntry?>(null) }
    var detailTarget by remember { mutableStateOf<FileEntry?>(null) }
    var renameTarget by remember { mutableStateOf<FileEntry?>(null) }
    var deleteTarget by remember { mutableStateOf<FileEntry?>(null) }
    var showNewFolder by remember { mutableStateOf(false) }
    var textInput by remember { mutableStateOf("") }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            documents.saveTree(uri)
            grants = documents.savedTreeGrants()
            activeTreeUri = uri
            breadcrumbs = listOf(
                BreadcrumbItem(
                    uri = documents.rootDocumentUri(uri),
                    label = documents.displayName(uri) ?: "Folder"
                )
            )
            statusMessage = "Folder saved. Provider capabilities are checked per file."
            reloadTrigger++
        }
    }

    LaunchedEffect(activeTreeUri) {
        val tree = activeTreeUri
        if (tree != null && breadcrumbs.isEmpty()) {
            val label = documents.displayName(tree) ?: "Folder"
            breadcrumbs = listOf(BreadcrumbItem(documents.rootDocumentUri(tree), label))
        }
    }

    LaunchedEffect(activeTreeUri, breadcrumbs.lastOrNull()?.uri, reloadTrigger) {
        val tree = activeTreeUri ?: return@LaunchedEffect
        val parent = breadcrumbs.lastOrNull()?.uri ?: documents.rootDocumentUri(tree)
        loading = true
        rawEntries = emptyList()
        nextOffset = 0
        hasMorePages = false
        val res = withContext(Dispatchers.IO) {
            runCatching { documents.listChildrenPaged(tree, parent, offset = 0, limit = DIRECTORY_PAGE_SIZE + 1) }
        }
        loading = false
        res.onSuccess { page ->
            rawEntries = page.take(DIRECTORY_PAGE_SIZE)
            nextOffset = rawEntries.size
            hasMorePages = page.size > DIRECTORY_PAGE_SIZE
        }.onFailure {
            rawEntries = emptyList()
            statusMessage = "Could not read folder (grant may be revoked): ${it.message}"
        }
    }

    val visibleEntries = remember(rawEntries, searchQuery, filter, sortField, sortOrder) {
        FileManagerHelpers.filterAndSort(rawEntries, searchQuery, filter, sortField, sortOrder)
    }

    val activeGrant: SavedTreeGrant? = grants.firstOrNull { it.uriString == activeTreeUri?.toString() }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Saved SAF folder pills + Add folder button
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(onClick = { pickFolder.launch(null) }) {
                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add folder")
            }
            grants.forEach { grant ->
                FilterChip(
                    selected = grant.uriString == activeTreeUri?.toString(),
                    onClick = {
                        activeTreeUri = grant.uri
                        breadcrumbs = listOf(BreadcrumbItem(documents.rootDocumentUri(grant.uri), grant.label))
                        selectedUris = emptySet()
                    },
                    leadingIcon = if (grant.isRevoked) {
                        { Icon(Icons.Default.Warning, contentDescription = "Grant revoked", modifier = Modifier.size(16.dp)) }
                    } else null,
                    label = { Text(grant.label) }
                )
            }
        }

        if (activeGrant?.isRevoked == true) {
            Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Folder access was revoked. Re-select it to restore browsing.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { pickFolder.launch(null) }) { Text("Reselect") }
                }
            }
        }

        if (activeTreeUri == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ElevatedCard(Modifier.padding(20.dp)) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("Choose a folder with SAF", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Universal Media Player Pro uses least-privilege Storage Access Framework grants instead of asking for broad all-files permission.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(onClick = { pickFolder.launch(null) }) { Text("Choose folder") }
                    }
                }
            }
            return@Column
        }

        // Breadcrumbs + actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                breadcrumbs.forEachIndexed { index, crumb ->
                    if (index > 0) {
                        Icon(Icons.Default.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    TextButton(
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                        onClick = {
                            breadcrumbs = breadcrumbs.take(index + 1)
                            selectedUris = emptySet()
                        }
                    ) {
                        Text(crumb.label, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            IconButton(onClick = { textInput = ""; showNewFolder = true }) {
                Icon(Icons.Default.CreateNewFolder, contentDescription = "New folder")
            }
            IconButton(onClick = {
                viewMode = if (viewMode == ViewMode.GRID) ViewMode.LIST else ViewMode.GRID
                prefs.viewMode = viewMode
            }) {
                Icon(
                    if (viewMode == ViewMode.GRID) Icons.Default.ViewList else Icons.Default.GridView,
                    contentDescription = "Toggle grid/list"
                )
            }
            Box {
                IconButton(onClick = { showSortMenu = true }) {
                    Icon(Icons.Default.Sort, contentDescription = "Sort")
                }
                DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                    SortField.entries.forEach { field ->
                        DropdownMenuItem(
                            text = { Text("${field.label}${if (sortField == field) " (${sortOrder.name})" else ""}") },
                            onClick = {
                                if (sortField == field) {
                                    sortOrder = if (sortOrder == SortOrder.ASC) SortOrder.DESC else SortOrder.ASC
                                } else {
                                    sortField = field
                                    sortOrder = SortOrder.ASC
                                }
                                prefs.sortField = sortField
                                prefs.sortOrder = sortOrder
                                showSortMenu = false
                            }
                        )
                    }
                }
            }
        }

        // Search box
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Filter current folder…") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = if (searchQuery.isNotEmpty()) {
                { IconButton(onClick = { searchQuery = "" }) { Icon(Icons.Default.Close, contentDescription = "Clear") } }
            } else null,
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        // Filter chips
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BrowserFilter.entries.forEach { f ->
                FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label) })
            }
        }

        // Pending copy/move paste bar
        if (clipboardItems.isNotEmpty()) {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${clipboardItems.size} item(s) ready to ${if (clipboardIsMove) "move" else "copy"}",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { clipboardItems = emptyList() }) { Text("Cancel") }
                    Button(onClick = {
                        val destParent = breadcrumbs.lastOrNull()?.uri ?: return@Button
                        val items = clipboardItems
                        val isMove = clipboardIsMove
                        val srcParent = clipboardSourceParent
                        clipboardItems = emptyList()
                        scope.launch {
                            var okCount = 0
                            var failMsg: String? = null
                            withContext(Dispatchers.IO) {
                                items.forEach { item ->
                                    val r = if (isMove) documents.moveDocument(item, srcParent, destParent)
                                    else documents.copyDocumentStreaming(item, destParent)
                                    if (r.isSuccess) okCount++ else failMsg = r.exceptionOrNull()?.message
                                }
                            }
                            statusMessage = if (failMsg == null) "${if (isMove) "Moved" else "Copied"} $okCount item(s)."
                            else "Completed $okCount/${items.size}. Error: $failMsg"
                            reloadTrigger++
                        }
                    }) { Text("Paste here") }
                }
            }
        }

        // Multi-select toolbar
        if (selectedUris.isNotEmpty()) {
            val selectedItems = visibleEntries.filter { it.uri.toString() in selectedUris }
            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${selectedItems.size} selected", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f).padding(start = 6.dp))
                    IconButton(onClick = {
                        clipboardItems = selectedItems.filter { !it.isDirectory }
                        clipboardIsMove = false
                        clipboardSourceParent = breadcrumbs.lastOrNull()?.uri
                        selectedUris = emptySet()
                    }) { Icon(Icons.Default.ContentCopy, contentDescription = "Copy") }
                    IconButton(onClick = {
                        clipboardItems = selectedItems.filter { !it.isDirectory }
                        clipboardIsMove = true
                        clipboardSourceParent = breadcrumbs.lastOrNull()?.uri
                        selectedUris = emptySet()
                    }) { Icon(Icons.Default.DriveFileMove, contentDescription = "Move") }
                    IconButton(onClick = { selectedUris = emptySet() }) { Icon(Icons.Default.Close, contentDescription = "Clear selection") }
                }
            }
        }

        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        statusMessage?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        val handleItemClick: (FileEntry) -> Unit = { entry ->
            if (selectedUris.isNotEmpty()) {
                val k = entry.uri.toString()
                selectedUris = if (k in selectedUris) selectedUris - k else selectedUris + k
            } else if (entry.isDirectory) {
                breadcrumbs = breadcrumbs + BreadcrumbItem(entry.uri, entry.displayName)
            } else {
                onOpenFile(entry)
            }
        }
        val handleItemLongClick: (FileEntry) -> Unit = { entry ->
            val k = entry.uri.toString()
            selectedUris = if (k in selectedUris) selectedUris - k else selectedUris + k
        }

        if (visibleEntries.isEmpty() && !loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No matching items in this folder.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else if (viewMode == ViewMode.GRID) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(138.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(visibleEntries, key = { it.uri.toString() }) { entry ->
                    MediaGridTile(
                        entry = entry,
                        selected = entry.uri.toString() in selectedUris,
                        animatedEnabled = animatedEnabled,
                        thumbnails = thumbnails,
                        onClick = { handleItemClick(entry) },
                        onLongClick = { handleItemLongClick(entry) },
                        onMenuClick = { menuTarget = entry }
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(visibleEntries, key = { it.uri.toString() }) { entry ->
                    MediaListRow(
                        entry = entry,
                        selected = entry.uri.toString() in selectedUris,
                        animatedEnabled = animatedEnabled,
                        thumbnails = thumbnails,
                        onClick = { handleItemClick(entry) },
                        onLongClick = { handleItemLongClick(entry) },
                        onMenuClick = { menuTarget = entry }
                    )
                }
            }
        }

        if (hasMorePages && !loading) {
            OutlinedButton(
                onClick = {
                    val tree = activeTreeUri ?: return@OutlinedButton
                    val parent = breadcrumbs.lastOrNull()?.uri ?: documents.rootDocumentUri(tree)
                    val offset = nextOffset
                    loading = true
                    scope.launch {
                        val page = withContext(Dispatchers.IO) {
                            runCatching {
                                documents.listChildrenPaged(
                                    tree, parent,
                                    offset = offset,
                                    limit = DIRECTORY_PAGE_SIZE + 1
                                )
                            }
                        }
                        loading = false
                        page.onSuccess { batch ->
                            val visibleBatch = batch.take(DIRECTORY_PAGE_SIZE)
                            rawEntries = rawEntries + visibleBatch
                            nextOffset += visibleBatch.size
                            hasMorePages = batch.size > DIRECTORY_PAGE_SIZE
                        }.onFailure {
                            statusMessage = "Could not load the next folder page: ${it.message}"
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Load more files")
            }
        }
    }

    // Per-item action dialog
    menuTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { menuTarget = null },
            title = { Text(target.displayName, maxLines = 2) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    TextButton(onClick = { detailTarget = target; menuTarget = null }) {
                        Icon(Icons.Default.Info, contentDescription = null); Spacer(Modifier.width(8.dp)); Text("Details & format status")
                    }
                    TextButton(onClick = {
                        ExternalOpenRouter.open(context, target.uri, target.mimeType)
                            .onFailure { statusMessage = it.message }
                        menuTarget = null
                    }) {
                        Icon(Icons.Default.OpenInNew, contentDescription = null); Spacer(Modifier.width(8.dp)); Text("Open with external app")
                    }
                    if (!target.isDirectory) {
                        TextButton(onClick = {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = target.mimeType.ifBlank { "*/*" }
                                putExtra(Intent.EXTRA_STREAM, target.uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            runCatching { context.startActivity(Intent.createChooser(share, "Share file")) }
                                .onFailure { statusMessage = it.message }
                            menuTarget = null
                        }) {
                            Icon(Icons.Default.Share, contentDescription = null); Spacer(Modifier.width(8.dp)); Text("Share")
                        }
                        TextButton(onClick = {
                            clipboardItems = listOf(target)
                            clipboardIsMove = false
                            clipboardSourceParent = breadcrumbs.lastOrNull()?.uri
                            menuTarget = null
                        }) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null); Spacer(Modifier.width(8.dp)); Text("Copy")
                        }
                        TextButton(onClick = {
                            clipboardItems = listOf(target)
                            clipboardIsMove = true
                            clipboardSourceParent = breadcrumbs.lastOrNull()?.uri
                            menuTarget = null
                        }) {
                            Icon(Icons.Default.DriveFileMove, contentDescription = null); Spacer(Modifier.width(8.dp)); Text("Move")
                        }
                    }
                    TextButton(
                        enabled = target.supportsRename,
                        onClick = { textInput = target.displayName; renameTarget = target; menuTarget = null }
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = null); Spacer(Modifier.width(8.dp))
                        Text(if (target.supportsRename) "Rename" else "Rename (read-only provider)")
                    }
                    TextButton(
                        enabled = target.supportsDelete,
                        onClick = { deleteTarget = target; menuTarget = null }
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null); Spacer(Modifier.width(8.dp))
                        Text(if (target.supportsDelete) "Delete" else "Delete (unsupported by provider)")
                    }
                }
            },
            confirmButton = { TextButton(onClick = { menuTarget = null }) { Text("Close") } }
        )
    }

    detailTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { detailTarget = null },
            title = { Text("File Details") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Name: ${target.displayName}", style = MaterialTheme.typography.bodySmall)
                    Text("Type: ${target.kind.label} (${target.mimeType})", style = MaterialTheme.typography.bodySmall)
                    Text("Size: ${FileManagerHelpers.formatBytes(target.sizeBytes)}", style = MaterialTheme.typography.bodySmall)
                    Text("Route: ${DecoderRegistry.routeFor(target.displayName, target.mimeType, target.kind).label}", style = MaterialTheme.typography.bodySmall)
                    Text("Note: ${DecoderRegistry.nativeSupportNote(target.displayName, target.kind)}", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Provider caps: rename=${target.supportsRename} · delete=${target.supportsDelete} · copy=${target.supportsCopy} · move=${target.supportsMove}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = { TextButton(onClick = { detailTarget = null }) { Text("Close") } }
        )
    }

    if (showNewFolder) {
        AlertDialog(
            onDismissRequest = { showNewFolder = false },
            title = { Text("Create folder") },
            text = {
                OutlinedTextField(value = textInput, onValueChange = { textInput = it }, label = { Text("Folder name") }, singleLine = true)
            },
            confirmButton = {
                Button(onClick = {
                    val parent = breadcrumbs.lastOrNull()?.uri ?: return@Button
                    val name = textInput
                    showNewFolder = false
                    scope.launch {
                        val res = withContext(Dispatchers.IO) { documents.createFolder(parent, name) }
                        statusMessage = res.fold(
                            onSuccess = { "Created folder “$name”" },
                            onFailure = { "Create folder failed: ${it.message}" }
                        )
                        reloadTrigger++
                    }
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showNewFolder = false }) { Text("Cancel") } }
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename item") },
            text = {
                OutlinedTextField(value = textInput, onValueChange = { textInput = it }, label = { Text("New name") }, singleLine = true)
            },
            confirmButton = {
                Button(onClick = {
                    val newName = textInput
                    renameTarget = null
                    scope.launch {
                        val res = withContext(Dispatchers.IO) { documents.renameDocument(target.uri, newName) }
                        statusMessage = res.fold(
                            onSuccess = { "Renamed to “$newName”" },
                            onFailure = { "Rename failed: ${it.message}" }
                        )
                        reloadTrigger++
                    }
                }) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete “${target.displayName}”?") },
            text = { Text("This invokes DocumentsContract.deleteDocument on the selected storage provider.") },
            confirmButton = {
                Button(onClick = {
                    deleteTarget = null
                    scope.launch {
                        val res = withContext(Dispatchers.IO) { documents.deleteDocument(target.uri) }
                        statusMessage = res.fold(
                            onSuccess = { if (it) "Deleted “${target.displayName}”" else "Provider did not delete item." },
                            onFailure = { "Delete failed: ${it.message}" }
                        )
                        reloadTrigger++
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } }
        )
    }
}
