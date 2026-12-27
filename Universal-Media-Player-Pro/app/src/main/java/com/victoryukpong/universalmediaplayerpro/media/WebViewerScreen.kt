package com.victoryukpong.universalmediaplayerpro.media

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.height
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.victoryukpong.universalmediaplayerpro.graphics.ModelSidecars
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import com.victoryukpong.universalmediaplayerpro.storage.DocumentTreeRepository
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val LOCAL_HOST = "local.ump.invalid"
private const val OFFLINE_POLICY = "default-src 'self' 'unsafe-inline' 'unsafe-eval' data: blob:"

/** A device template. A null size means "fill the screen". */
private data class Viewport(val label: String, val width: Int?, val height: Int?)

private val DEVICE_TEMPLATES = listOf(
    Viewport("Fit", null, null),
    Viewport("Phone", 390, 844),
    Viewport("Tablet", 768, 1024),
    Viewport("Desktop", 1280, 800)
)
private val MULTI_VIEW = DEVICE_TEMPLATES.drop(1)

/**
 * Built-in HTML / MHTML previewer and light browser.
 * A local page is served from a private https origin limited to its own folder, so relative
 * scripts, styles, images and sub-pages work. Local pages are offline unless the user allows
 * the internet. No JavaScript bridge into the app is ever added.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebViewerScreen(
    entry: FileEntry?,
    documents: DocumentTreeRepository,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val isArchive = entry?.extension == "mht" || entry?.extension == "mhtml"
    val saved = remember { context.getSharedPreferences("ump_web", Context.MODE_PRIVATE) }

    val panes = remember { mutableStateMapOf<Int, WebView>() }
    // (address, serial): every pane loads it once, so "Go" also works for the same address twice.
    var request by remember(entry?.uri) { mutableStateOf<Pair<String, Int>?>(null) }
    var address by remember(entry?.uri) { mutableStateOf("") }
    var title by remember(entry?.uri) { mutableStateOf(entry?.displayName ?: "Web") }
    var note by remember(entry?.uri) { mutableStateOf<String?>(null) }
    var progress by remember { mutableIntStateOf(100) }
    var viewport by remember { mutableStateOf(DEVICE_TEMPLATES.first()) }
    var landscape by remember { mutableStateOf(false) }
    var multiView by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf(saved.getStringSet("sizes", emptySet()).orEmpty().sorted()) }
    var customWidth by remember { mutableFloatStateOf(600f) }
    var customHeight by remember { mutableFloatStateOf(900f) }
    var showSizes by remember { mutableStateOf(false) }
    val pan = rememberScrollState()
    var allowInternet by remember(entry?.uri) { mutableStateOf(false) }
    var showSaved by remember { mutableStateOf(false) }
    var bookmarks by remember { mutableStateOf(saved.getStringSet("pages", emptySet()).orEmpty().sorted()) }

    val web = panes[0]
    val scope = rememberCoroutineScope()
    BackHandler { if (web?.canGoBack() == true) web.goBack() else onBack() }

    var serial by remember { mutableIntStateOf(0) }
    fun go(url: String) {
        if (isArchive) panes.values.forEach { it.settings.blockNetworkLoads = false }
        serial++
        request = url to serial
    }

    // MHTML is only readable from a real .mhtml file, so work on a private copy.
    LaunchedEffect(entry?.uri) {
        val page = entry ?: return@LaunchedEffect
        if (isArchive) {
            val copy = withContext(Dispatchers.IO) {
                runCatching {
                    val target = File(context.cacheDir, "preview.mhtml")
                    documents.openRead(page.uri).use { input -> target.outputStream().use { input.copyTo(it) } }
                    target
                }.getOrNull()
            }
            if (copy == null) note = "This archive could not be read." else request = Uri.fromFile(copy).toString() to 0
        } else {
            request = "https://$LOCAL_HOST/${Uri.encode(page.displayName)}" to 0
        }
    }

    Scaffold(
        topBar = {
            Column(Modifier.padding(horizontal = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // ASSET-UMP-04 (icons): Close, back, forward and Reload text buttons become icon buttons.
                    TextButton(onClick = onBack) { Text("Close") }
                    Text(title, maxLines = 1, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = { panes.values.forEach { it.goBack() } }) { Text("‹") }
                    TextButton(onClick = { panes.values.forEach { it.goForward() } }) { Text("›") }
                    TextButton(onClick = { panes.values.forEach { it.reload() } }) { Text("Reload") }
                }
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    placeholder = { Text("Web address") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = {
                        val url = WebPaths.toWebAddress(address)
                        if (url == null) note = "That is not a web address." else go(url)
                    }),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DEVICE_TEMPLATES.forEach { option ->
                        FilterChip(
                            selected = !multiView && viewport == option,
                            onClick = { multiView = false; viewport = option },
                            label = { Text(option.label) }
                        )
                    }
                    FilterChip(
                        selected = !multiView && viewport.label == "Custom",
                        onClick = {
                            multiView = false
                            viewport = Viewport("Custom", customWidth.toInt(), customHeight.toInt())
                        },
                        label = { Text("Custom") }
                    )
                    FilterChip(selected = landscape, onClick = { landscape = !landscape }, label = { Text("Rotate") })
                    FilterChip(selected = multiView, onClick = { multiView = !multiView }, label = { Text("Multi-view") })
                    Box {
                        TextButton(onClick = { showSizes = true }) { Text("Sizes") }
                        DropdownMenu(expanded = showSizes, onDismissRequest = { showSizes = false }) {
                            DropdownMenuItem(text = { Text("Save custom size") }, onClick = {
                                showSizes = false
                                custom = (custom + "${customWidth.toInt()}x${customHeight.toInt()}").distinct().sorted()
                                saved.edit().putStringSet("sizes", custom.toSet()).apply()
                            })
                            custom.forEach { size ->
                                DropdownMenuItem(text = { Text(size) }, onClick = {
                                    showSizes = false
                                    val parts = size.split('x').mapNotNull { it.toFloatOrNull() }
                                    if (parts.size == 2) {
                                        customWidth = parts[0]
                                        customHeight = parts[1]
                                        multiView = false
                                        viewport = Viewport("Custom", parts[0].toInt(), parts[1].toInt())
                                    }
                                })
                            }
                        }
                    }
                    if (entry != null && !isArchive) {
                        FilterChip(
                            selected = allowInternet,
                            onClick = {
                                allowInternet = !allowInternet
                                panes.values.forEach {
                                    (it.webViewClient as? LocalPageClient)?.allowInternet = allowInternet
                                    it.reload()
                                }
                            },
                            label = { Text("Internet") }
                        )
                    }
                    Box {
                        TextButton(onClick = { showSaved = true }) { Text("Saved") }
                        DropdownMenu(expanded = showSaved, onDismissRequest = { showSaved = false }) {
                            DropdownMenuItem(text = { Text("Save address in bar") }, onClick = {
                                showSaved = false
                                val text = address.trim()
                                if (WebPaths.toWebAddress(text) == null) {
                                    note = "Type a web address first. Use {q} to make a template."
                                } else {
                                    bookmarks = (bookmarks + text).distinct().sorted()
                                    saved.edit().putStringSet("pages", bookmarks.toSet()).apply()
                                }
                            })
                            bookmarks.forEach { page ->
                                DropdownMenuItem(text = { Text(page, maxLines = 1) }, onClick = {
                                    showSaved = false
                                    // A template takes whatever is typed in the bar as {q}.
                                    val filled = WebPaths.fillTemplate(page, address.trim()) { Uri.encode(it) }
                                    WebPaths.toWebAddress(filled)?.let(::go)
                                })
                            }
                            if (bookmarks.isNotEmpty()) {
                                DropdownMenuItem(text = { Text("Clear saved") }, onClick = {
                                    showSaved = false
                                    bookmarks = emptyList()
                                    saved.edit().remove("pages").apply()
                                })
                            }
                        }
                    }
                }
                if (!multiView && viewport.label == "Custom") {
                    Text("${customWidth.toInt()} × ${customHeight.toInt()}", style = MaterialTheme.typography.labelSmall)
                    Slider(
                        value = customWidth, valueRange = 240f..1920f,
                        onValueChange = { customWidth = it },
                        onValueChangeFinished = { viewport = Viewport("Custom", customWidth.toInt(), customHeight.toInt()) }
                    )
                    Slider(
                        value = customHeight, valueRange = 320f..1600f,
                        onValueChange = { customHeight = it },
                        onValueChangeFinished = { viewport = Viewport("Custom", customWidth.toInt(), customHeight.toInt()) }
                    )
                }
                // Panning handle for previews wider than the screen (the page itself takes touch drags).
                if (pan.maxValue > 0) {
                    Slider(
                        value = pan.value.toFloat(), valueRange = 0f..pan.maxValue.toFloat(),
                        onValueChange = { scope.launch { pan.scrollTo(it.toInt()) } }
                    )
                }
                note?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
                if (progress < 100) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
            }
        }
    ) { padding ->
        Row(
            Modifier.fillMaxSize().padding(padding).horizontalScroll(pan),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val screenWidth = LocalConfiguration.current.screenWidthDp
            val shown = if (multiView) MULTI_VIEW else listOf(viewport)
            shown.forEachIndexed { index, pane ->
                val width = if (landscape) pane.height else pane.width
                val height = if (landscape) pane.width else pane.height
                val size = if (width == null || height == null) {
                    Modifier.width(screenWidth.dp).fillMaxHeight()
                } else {
                    Modifier.width(width.dp).height(height.dp)
                }
                // Panes keep their identity across size changes, so pages do not reload when resized.
                key(index) {
                    AndroidView(
                        modifier = size,
                        factory = { viewContext ->
                            WebView(viewContext).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.useWideViewPort = true
                                settings.loadWithOverviewMode = true
                                settings.builtInZoomControls = true
                                settings.displayZoomControls = false
                                settings.allowContentAccess = false
                                settings.allowFileAccess = isArchive
                                settings.blockNetworkLoads = isArchive
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        if (index == 0) progress = newProgress
                                    }
                                    override fun onReceivedTitle(view: WebView?, pageTitle: String?) {
                                        if (index == 0 && !pageTitle.isNullOrBlank()) title = pageTitle
                                    }
                                }
                                webViewClient = LocalPageClient(entry, documents) { url ->
                                    val parsed = Uri.parse(url)
                                    if (index == 0 && parsed.host != LOCAL_HOST && url.startsWith("http")) address = url
                                }.also { it.allowInternet = allowInternet }
                                panes[index] = this
                            }
                        },
                        update = { view ->
                            val wanted = request
                            if (wanted != null && view.tag != wanted) {
                                view.tag = wanted
                                view.loadUrl(wanted.first)
                            }
                        },
                        onRelease = { view ->
                            if (panes[index] === view) panes.remove(index)
                            view.destroy()
                        }
                    )
                }
            }
        }
    }
}

private class LocalPageClient(
    private val entry: FileEntry?,
    documents: DocumentTreeRepository,
    private val onPage: (String) -> Unit
) : WebViewClient() {
    private val sidecars = entry?.let { ModelSidecars(documents, it) }
    private val repository = documents

    @Volatile private var onLocalPage = true
    /** Applies to local pages only; a change takes effect on reload. */
    @Volatile var allowInternet = false

    override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
        url?.let(onPage)
    }

    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest): Boolean {
        val scheme = request.url.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return true // other schemes stay blocked
        // A local page may not send the user (or its data) to a website while offline.
        return onLocalPage && !allowInternet && request.url.host != LOCAL_HOST
    }

    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse? {
        val url = request.url
        if (request.isForMainFrame) onLocalPage = url.host == LOCAL_HOST
        if (url.host != LOCAL_HOST) return null
        // A remote page may not pull files out of the local folder.
        if (!onLocalPage) return missing()
        val page = entry ?: return missing()
        val relative = url.path.orEmpty().trimStart('/')
        val stream: InputStream = runCatching {
            if (relative == page.displayName) {
                repository.openRead(page.uri)
            } else if (page.uri.scheme == "file") {
                val folder = requireNotNull(File(requireNotNull(page.uri.path)).parentFile)
                requireNotNull(WebPaths.resolveInside(folder, relative)).inputStream()
            } else {
                require(".." !in relative.split('/'))
                repository.openRead(requireNotNull(sidecars?.find(Uri.encode(relative, "/"))))
            }
        }.getOrNull() ?: return missing()
        val headers = if (allowInternet) emptyMap() else mapOf("Content-Security-Policy" to OFFLINE_POLICY)
        return WebResourceResponse(mimeOf(relative), null, 200, "OK", headers, stream)
    }

    private fun missing() =
        WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), ByteArrayInputStream(ByteArray(0)))

    private fun mimeOf(path: String): String =
        when (val extension = path.substringAfterLast('.', "").lowercase()) {
            "js", "mjs" -> "text/javascript"
            "json" -> "application/json"
            "wasm" -> "application/wasm"
            "svg" -> "image/svg+xml"
            "css" -> "text/css"
            "htm", "html" -> "text/html"
            "xhtml" -> "application/xhtml+xml"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
        }
}
