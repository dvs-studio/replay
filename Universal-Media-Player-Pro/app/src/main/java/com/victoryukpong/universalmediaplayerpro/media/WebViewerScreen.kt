package com.victoryukpong.universalmediaplayerpro.media

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Dialog
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.webkit.ValueCallback
import android.view.View
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.ConsoleMessage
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.victoryukpong.universalmediaplayerpro.graphics.ModelSidecars
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import com.victoryukpong.universalmediaplayerpro.server.PreviewSession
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
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
fun WebViewerScreen(
    entry: FileEntry?,
    documents: DocumentTreeRepository,
    onBack: () -> Unit,
    hint: String? = null
) {
    val context = LocalContext.current
    val isArchive = entry?.extension == "mht" || entry?.extension == "mhtml"
    val saved = remember { context.getSharedPreferences("ump_web", Context.MODE_PRIVATE) }

    val panes = remember { mutableStateMapOf<Int, WebView>() }
    // (address, serial): every pane loads it once, so "Go" also works for the same address twice.
    var request by remember(entry?.uri) { mutableStateOf<Pair<String, Int>?>(null) }
    var address by remember(entry?.uri) { mutableStateOf("") }
    var title by remember(entry?.uri) { mutableStateOf(entry?.displayName ?: "Web") }
    var note by remember(entry?.uri) { mutableStateOf(hint) }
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
    // Plain full-screen web view by default; the address bar and device templates are secondary.
    var showTools by remember(entry?.uri) { mutableStateOf(entry == null) }
    var showDevices by remember(entry?.uri) { mutableStateOf(false) }
    var wantsInternet by remember(entry?.uri) { mutableStateOf(false) }
    var bookmarks by remember { mutableStateOf(saved.getStringSet("pages", emptySet()).orEmpty().sorted()) }

    // <input type="file"> and full-screen video need the app's help inside a WebView.
    var fileRequest by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        fileRequest?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data))
        fileRequest = null
    }
    var fullScreen by remember { mutableStateOf<Pair<View, WebChromeClient.CustomViewCallback>?>(null) }
    fullScreen?.let { (video, callback) ->
        Dialog(
            onDismissRequest = { callback.onCustomViewHidden(); fullScreen = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            AndroidView(factory = { video }, modifier = Modifier.fillMaxSize())
        }
    }
    val web = panes[0]
    val sidecars = remember(entry?.uri) { entry?.let { ModelSidecars(documents, it) } }
    val scope = rememberCoroutineScope()
    BackHandler { if (web?.canGoBack() == true) web.goBack() else onBack() }

    // Browser preview: lives exactly as long as this page is open (or until stopped).
    DisposableEffect(entry?.uri) {
        onDispose { PreviewSession.stop(context.applicationContext) }
    }
    fun openInBrowser() {
        val page = entry ?: return
        val started = runCatching {
            PreviewSession.start(
                context.applicationContext,
                page.displayName,
                { relative -> openPageFile(page, documents, sidecars, relative) },
                ::mimeOf
            )
        }.getOrElse {
            note = "The preview server could not start."
            return
        }
        runCatching {
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW, Uri.parse(started)), "Open with"))
        }.onFailure { note = "No browser could be opened. Copy the address instead." }
    }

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
                    // Archives are not rendered by browsers over HTTP, so only plain pages get this.
                    if (entry != null && !isArchive) {
                        TextButton(onClick = { openInBrowser() }) { Text("Browser") }
                    }
                    TextButton(onClick = { showTools = !showTools }) { Text(if (showTools) "Hide" else "Tools") }
                }
                PreviewSession.url?.let { served ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            served.substringBefore('?'), maxLines = 1,
                            modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall
                        )
                        // The copied address carries the session key, so it works in any browser here.
                        TextButton(onClick = {
                            context.getSystemService(ClipboardManager::class.java)
                                .setPrimaryClip(ClipData.newPlainText("Preview address", served))
                        }) { Text("Copy") }
                        TextButton(onClick = { PreviewSession.stop(context.applicationContext) }) { Text("Stop") }
                    }
                }
                if (showTools) OutlinedTextField(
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
                if (showTools) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = showDevices,
                        onClick = {
                            showDevices = !showDevices
                            if (!showDevices) {
                                viewport = DEVICE_TEMPLATES.first()
                                multiView = false
                                landscape = false
                            }
                        },
                        label = { Text("Device templates") }
                    )
                    if (showDevices) DEVICE_TEMPLATES.forEach { option ->
                        FilterChip(
                            selected = !multiView && viewport == option,
                            onClick = { multiView = false; viewport = option },
                            label = { Text(option.label) }
                        )
                    }
                    if (showDevices) {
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
                if (showTools && !multiView && viewport.label == "Custom") {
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
                if (showDevices && pan.maxValue > 0) {
                    Slider(
                        value = pan.value.toFloat(), valueRange = 0f..pan.maxValue.toFloat(),
                        onValueChange = { scope.launch { pan.scrollTo(it.toInt()) } }
                    )
                }
                note?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
                if (wantsInternet && !allowInternet && entry != null && !isArchive) {
                    TextButton(onClick = {
                        allowInternet = true
                        panes.values.forEach {
                            (it.webViewClient as? LocalPageClient)?.allowInternet = true
                            it.reload()
                        }
                    }) { Text("This page uses online files. Allow internet for it") }
                }
                if (progress < 100) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
            }
        }
    ) { padding ->
        // Only a sized template scrolls sideways; a scrolling parent would steal the page's touch drags.
        val framed = multiView || viewport.width != null
        Row(
            Modifier.fillMaxSize().padding(padding).then(if (framed) Modifier.horizontalScroll(pan) else Modifier),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val shown = if (multiView) MULTI_VIEW else listOf(viewport)
            shown.forEachIndexed { index, pane ->
                val width = if (landscape) pane.height else pane.width
                val height = if (landscape) pane.width else pane.height
                val size = if (width == null || height == null) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier.width(width.dp).height(height.dp)
                }
                // Panes keep their identity across size changes, so pages do not reload when resized.
                key(index) {
                    AndroidView(
                        modifier = size,
                        factory = { viewContext ->
                            WebView(viewContext).apply {
                                // Without explicit size the page lays out at content height (100vh pages collapse).
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                isFocusableInTouchMode = true
                                // The page owns its gestures: parents must not intercept drags or pinches.
                                setOnTouchListener { view, event ->
                                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                                        view.parent?.requestDisallowInterceptTouchEvent(true)
                                    }
                                    false
                                }
                                settings.setSupportZoom(true)
                                settings.defaultTextEncodingName = "utf-8"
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
                                    override fun onShowFileChooser(
                                        view: WebView?,
                                        callback: ValueCallback<Array<Uri>>,
                                        params: FileChooserParams
                                    ): Boolean {
                                        fileRequest?.onReceiveValue(null)
                                        fileRequest = callback
                                        val chooser = params.createIntent()
                                        if (params.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
                                            chooser.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                                        }
                                        return runCatching { filePicker.launch(chooser); true }.getOrElse {
                                            fileRequest = null
                                            false
                                        }
                                    }
                                    override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                                        fullScreen = view to callback
                                    }
                                    override fun onHideCustomView() {
                                        fullScreen = null
                                    }
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        if (index == 0) progress = newProgress
                                    }
                                    override fun onConsoleMessage(message: ConsoleMessage?): Boolean {
                                        val text = message?.message().orEmpty()
                                        if ("Content Security Policy" in text &&
                                            ("'http://" in text || "'https://" in text)
                                        ) wantsInternet = true
                                        return false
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
        val stream = openPageFile(page, repository, sidecars, relative) ?: return missing()
        val headers = if (allowInternet) emptyMap() else mapOf("Content-Security-Policy" to OFFLINE_POLICY)
        return WebResourceResponse(mimeOf(relative), null, 200, "OK", headers, stream)
    }

    private fun missing() =
        WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
}

/** Reads [relative] from the folder of [page]; null when missing or outside that folder. */
private fun openPageFile(
    page: FileEntry,
    documents: DocumentTreeRepository,
    sidecars: ModelSidecars?,
    relative: String
): InputStream? = runCatching {
    if (relative == page.displayName) {
        documents.openRead(page.uri)
    } else if (page.uri.scheme == "file") {
        val folder = requireNotNull(File(requireNotNull(page.uri.path)).parentFile)
        requireNotNull(WebPaths.resolveInside(folder, relative)).inputStream()
    } else {
        require(".." !in relative.split('/'))
        val found = sidecars?.let { synchronized(it) { it.find(Uri.encode(relative, "/")) } }
        documents.openRead(requireNotNull(found))
    }
}.getOrNull()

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
