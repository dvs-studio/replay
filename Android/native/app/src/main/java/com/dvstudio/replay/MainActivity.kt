package com.dvstudio.replay

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.webkit.CookieManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebResourceResponse
import android.webkit.MimeTypeMap
import android.webkit.WebView
import android.webkit.WebViewClient
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class MainActivity : Activity() {
    private lateinit var webView: WebView
    private lateinit var addressBar: EditText
    private lateinit var progressBar: ProgressBar
    private lateinit var onlineButton: Button
    private lateinit var statusLabel: TextView
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private var pendingFolderReply: JavaScriptReplyProxy? = null
    private var pendingFolderMessageId: String? = null
    private var pendingMediaReply: JavaScriptReplyProxy? = null
    private var pendingMediaMessageId: String? = null
    private var pendingShowRecent = false
    private val previewIndex = ConcurrentHashMap<String, DocumentFile>()
    @Volatile private var localHttpServer: ServerSocket? = null
    @Volatile private var localHttpThread: Thread? = null
    private val preferences by lazy { getSharedPreferences("replay-directory", MODE_PRIVATE) }

    companion object {
        private const val REQUEST_FILES = 7101
        private const val REQUEST_DIRECTORY = 7102
        private const val REQUEST_MEDIA_ACCESS = 7103
        private const val DIRECTORY_KEY = "tree_uri"
        private const val DIRECTORY_FLAGS_KEY = "tree_flags"
        private const val START_URL = "https://appassets.androidplatform.net/assets/index.html"
        private const val BRIDGE_ORIGIN = "https://appassets.androidplatform.net"
        private const val PREVIEW_HOST = "replay-files.invalid"
        private const val PREVIEW_ORIGIN = "https://replay-files.invalid"
        private const val ONLINE_MODE_KEY = "preview_online_mode"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(9, 12, 19)
        window.navigationBarColor = Color.rgb(9, 12, 19)
        webView = WebView(this)
        webView.setBackgroundColor(Color.rgb(7, 8, 12))
        buildNativeBrowserShell()
        configureWebView()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun buildNativeBrowserShell() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(9, 12, 19)) }
        val toolbar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(6), dp(5), dp(6), dp(5)); setBackgroundColor(Color.rgb(16, 21, 31)) }
        fun action(label: String, description: String, onClick: () -> Unit): Button = Button(this).apply {
            text = label; contentDescription = description; textSize = 12f; isAllCaps = false
            minWidth = dp(48); minimumWidth = dp(48); minHeight = dp(46); minimumHeight = dp(46)
            setPadding(dp(5), 0, dp(5), 0); setOnClickListener { onClick() }
            setTextColor(Color.WHITE)
        }
        val navRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        listOf(
            action("‹ Back", "Back") { navigateBack(false) },
            action("⌂ Home", "Replay home") { loadReplayHome() },
            action("★ Recent", "Recent files") { loadReplayRecent() },
            action("↻ Reload", "Reload current page") { webView.reload() }
        ).forEach { button -> navRow.addView(button, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(3) }) }
        toolbar.addView(navRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        val addressRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        addressBar = EditText(this).apply {
            setSingleLine(true); hint = "URL or local HTML project"; textSize = 13f
            setTextColor(Color.WHITE); setHintTextColor(Color.rgb(151, 160, 177))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO; setPadding(dp(10), 0, dp(10), 0); setSelectAllOnFocus(true)
            setBackgroundColor(Color.rgb(28, 35, 49))
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) { loadAddressBarUrl(); true } else false
            }
        }
        addressRow.addView(addressBar, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(4) })
        addressRow.addView(action("Go", "Open entered URL") { loadAddressBarUrl() }, LinearLayout.LayoutParams(dp(54), dp(46)).apply { marginEnd = dp(3) })
        onlineButton = action("Online", "Toggle remote HTML assets") {
            val enabled = !isOnlineMode(); setOnlineMode(enabled)
            if (webView.url?.startsWith("http://127.0.0.1:") == true || webView.url?.startsWith("https://") == true) webView.reload()
        }
        addressRow.addView(onlineButton, LinearLayout.LayoutParams(dp(82), dp(46)))
        toolbar.addView(addressRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        root.addView(toolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(108)))
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; progress = 0; visibility = ProgressBar.GONE }
        root.addView(progressBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)))
        statusLabel = TextView(this).apply { textSize = 11f; setTextColor(Color.rgb(166, 179, 199)); setPadding(dp(10), 0, dp(10), 0); gravity = Gravity.CENTER_VERTICAL; text = "Replay · local files stay on this device" }
        root.addView(statusLabel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(22)))
        root.addView(webView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root); setOnlineMode(isOnlineMode(), refresh = false)
    }
    private fun isOnlineMode(): Boolean = preferences.getBoolean(ONLINE_MODE_KEY, false)
    private fun setOnlineMode(enabled: Boolean, refresh: Boolean = false) {
        preferences.edit().putBoolean(ONLINE_MODE_KEY, enabled).apply()
        if (::webView.isInitialized) {
            webView.settings.mixedContentMode = if (enabled) WebSettings.MIXED_CONTENT_ALWAYS_ALLOW else WebSettings.MIXED_CONTENT_NEVER_ALLOW
            CookieManager.getInstance().setAcceptThirdPartyCookies(webView, enabled)
        }
        if (::onlineButton.isInitialized) onlineButton.text = if (enabled) "Online ON" else "Online OFF"
        if (::statusLabel.isInitialized) statusLabel.text = if (enabled) "Online resources enabled · HTTP/HTTPS assets allowed" else "Offline preview · local files only"
        if (refresh && ::webView.isInitialized) webView.reload()
    }
    private fun updateAddressBar(url: String?) { if (!url.isNullOrBlank() && ::addressBar.isInitialized && !addressBar.hasFocus()) addressBar.setText(url) }
    private fun setBrowserStatus(message: String) { if (::statusLabel.isInitialized) statusLabel.text = message }
    private fun loadAddressBarUrl() {
        var value = addressBar.text?.toString()?.trim().orEmpty(); if (value.isBlank()) return
        if (!value.contains("://")) value = "https://$value"
        val uri = runCatching { Uri.parse(value) }.getOrNull()
        if (uri == null || uri.host.isNullOrBlank() || (uri.scheme != "http" && uri.scheme != "https")) { setBrowserStatus("Only HTTP and HTTPS web addresses are supported."); return }
        setOnlineMode(true); addressBar.clearFocus(); webView.loadUrl(uri.toString())
    }
    private fun loadReplayHome() { pendingShowRecent = false; addressBar.clearFocus(); webView.loadUrl(START_URL) }
    private fun loadReplayRecent() {
        addressBar.clearFocus()
        if (webView.url?.startsWith(BRIDGE_ORIGIN) == true) {
            webView.evaluateJavascript("window.ReplayAndroidRecent ? window.ReplayAndroidRecent() : window.ReplayAndroidHome && window.ReplayAndroidHome()", null)
        } else {
            pendingShowRecent = true
            webView.loadUrl(START_URL)
        }
    }
    private fun navigateBack(finishIfUnhandled: Boolean) {
        if (!::webView.isInitialized) return
        if (webView.canGoBack()) { webView.goBack(); return }
        if (webView.url?.startsWith(BRIDGE_ORIGIN) != true) { loadReplayHome(); return }
        webView.evaluateJavascript("(function(){return window.ReplayAndroidHome ? window.ReplayAndroidHome() : false;})()") { result ->
            if (result != "true") loadReplayHome()
        }
    }
    private fun previewUrlForPath(path: String): String {
        val safePath = path.split('/').filter { it.isNotEmpty() }.joinToString("/") { Uri.encode(it) }
        return "$PREVIEW_ORIGIN/files/$safePath"
    }
    private fun configureWebView() {
        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
        val previewAssetLoader = WebViewAssetLoader.Builder()
            .setDomain(PREVIEW_HOST)
            .addPathHandler("/files/", ReadOnlyTreePathHandler())
            .addPathHandler("/media/", MediaStorePathHandler())
            .addPathHandler("/", RootTreePathHandler())
            .build()

        webView.settings.apply {
            cacheMode = WebSettings.LOAD_DEFAULT
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = true
            allowFileAccess = false
            allowContentAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            mixedContentMode = if (isOnlineMode()) WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE else WebSettings.MIXED_CONTENT_NEVER_ALLOW
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportZoom(true)
            builtInZoomControls = false
            displayZoomControls = false
            loadsImagesAutomatically = true
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
        }

        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(webView, "ReplayBridge", setOf(BRIDGE_ORIGIN)) {
                    _, message: WebMessageCompat, sourceOrigin, isMainFrame, replyProxy ->
                if (!isMainFrame || sourceOrigin.host != "appassets.androidplatform.net" || sourceOrigin.scheme != "https") {
                    return@addWebMessageListener
                }
                handleBridgeMessage(message.data ?: "", replyProxy)
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (request.url.host == PREVIEW_HOST) {
                    return previewAssetLoader.shouldInterceptRequest(request.url)
                        ?: errorResponse(404, "Not Found", "The selected local file was not found.")
                }
                val remoteScheme = request.url.scheme == "http" || request.url.scheme == "https"
                val localAppHost = request.url.host == "appassets.androidplatform.net"
                val localHttpHost = request.url.host == "127.0.0.1" || request.url.host == "localhost"
                if (remoteScheme && !localAppHost && !localHttpHost && !isOnlineMode()) {
                    return errorResponse(403, "Blocked", "Remote resources are disabled. Turn Online ON to load this asset.")
                }
                return assetLoader.shouldInterceptRequest(request.url)
            }

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                updateAddressBar(url); progressBar.progress = 0; progressBar.visibility = ProgressBar.VISIBLE
                setBrowserStatus(if (url.startsWith(PREVIEW_ORIGIN)) "Loading local HTML and sibling assets…" else "Loading page…")
            }
            override fun onPageFinished(view: WebView, url: String) {
                updateAddressBar(url); progressBar.progress = 100; progressBar.visibility = ProgressBar.GONE
                setBrowserStatus(if (url.startsWith("http://127.0.0.1:")) "Local HTTP project ready · assets served from the selected SAF folder" else if (url.startsWith(PREVIEW_ORIGIN)) "Legacy local preview" else if (url.startsWith(BRIDGE_ORIGIN)) "Replay home · choose an HTML file or folder" else "Page ready · ${if (isOnlineMode()) "online mode" else "offline mode"}")
                if (url.startsWith(BRIDGE_ORIGIN)) {
                    if (pendingShowRecent) {
                        pendingShowRecent = false
                        view.evaluateJavascript("window.ReplayAndroidRecent ? window.ReplayAndroidRecent() : window.ReplayAndroidResume && window.ReplayAndroidResume()", null)
                    } else view.evaluateJavascript("window.ReplayAndroidResume && window.ReplayAndroidResume()", null)
                }
            }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                if (request.isForMainFrame) setBrowserStatus("Page load failed: ${error.description}")
            }
            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
                if (request.isForMainFrame) setBrowserStatus("HTTP ${errorResponse.statusCode} · ${request.url.host}")
            }
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                if (uri.host == "appassets.androidplatform.net" && uri.path?.startsWith("/assets/") == true) return false
                if (uri.host == PREVIEW_HOST || uri.host == "127.0.0.1" || uri.host == "localhost") return false
                if (uri.scheme == "https" || uri.scheme == "http") {
                    if (isOnlineMode()) return false
                    setBrowserStatus("Online mode is OFF · enable Online to navigate to this address.")
                    return true
                }
                if (uri.scheme == "mailto" || uri.scheme == "tel") return runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)); true }.getOrDefault(true)
                return true
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progressBar.progress = newProgress
                progressBar.visibility = if (newProgress in 1..99) ProgressBar.VISIBLE else ProgressBar.GONE
            }
            override fun onShowFileChooser(
                view: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                fileChooserCallback?.onReceiveValue(null)
                fileChooserCallback = filePathCallback
                return try {
                    // Mixed extension-only entries (GLB/FBX/HTML) can otherwise inherit an image MIME.
                    val request = fileChooserParams.createIntent().apply {
                        type = "*/*"
                        removeExtra(Intent.EXTRA_MIME_TYPES)
                        addCategory(Intent.CATEGORY_OPENABLE)
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, fileChooserParams.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivityForResult(Intent.createChooser(request, "Choose files or 3D models"), REQUEST_FILES)
                    true
                } catch (_: Exception) {
                    fileChooserCallback = null
                    filePathCallback.onReceiveValue(null)
                    false
                }
            }
        }

        webView.loadUrl(START_URL)
    }

    private fun handleBridgeMessage(raw: String, replyProxy: JavaScriptReplyProxy) {
        val request = runCatching { JSONObject(raw) }.getOrNull() ?: return
        val id = request.optString("id")
        val method = request.optString("method")
        val args = request.optJSONObject("args") ?: JSONObject()
        if (id.isBlank()) return
        if (method == "pickDirectory") {
            pendingFolderReply = replyProxy
            pendingFolderMessageId = id
            runOnUiThread {
                runCatching {
                    val picker = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                    }
                    startActivityForResult(picker, REQUEST_DIRECTORY)
                }.onFailure {
                    finishFolderRequest(null, 0)
                }
            }
            return
        }
        if (method == "requestMediaIndex") {
            requestMediaIndex(replyProxy, id)
            return
        }
        if (method == "openLocalPreview") {
            val path = args.optString("path")
            Thread({
                val indexResult = buildPreviewIndex()
                val file = resolvePreviewDocument(path)
                val extension = file?.name?.substringAfterLast('.', "")?.lowercase(Locale.ROOT)
                if (file == null || !file.isFile || !file.canRead() || extension !in setOf("html", "htm", "xhtml")) {
                    replyProxy.postMessage(JSONObject().put("id", id).put("result", errorJson("HTML_NOT_FOUND", "Choose an HTML file inside the granted Android folder.")).toString())
                    return@Thread
                }
                val target = startLocalHttpServer(path)
                runOnUiThread {
                    setOnlineMode(true)
                    setBrowserStatus("Project indexed · ${indexResult.first} local files · ${if (indexResult.second) "index limit reached" else "local assets ready"} · online resources ON")
                    replyProxy.postMessage(JSONObject().put("id", id).put("result",
                        JSONObject().put("ok", true).put("url", target)
                            .put("indexedFiles", indexResult.first).put("truncated", indexResult.second)
                    ).toString())
                    webView.loadUrl(target)
                }
            }, "replay-html-project-preflight").start()
            return
        }
        val result = when (method) {
            "directoryInfo" -> directoryInfo()
            "setOnlineMode" -> {
                val enabled = args.optBoolean("enabled", false)
                runOnUiThread { setOnlineMode(enabled) }
                JSONObject().put("ok", true).put("enabled", enabled)
            }
            "getOnlineMode" -> JSONObject().put("ok", true).put("enabled", isOnlineMode())
            "listDirectory" -> listDirectory(args.optString("path"))
            "readDirectoryFile" -> readDirectoryFile(args.optString("path"), args.optLong("offset", 0), args.optInt("length", 196608))
            "renameDirectoryItem" -> renameDirectoryItem(args.optString("path"), args.optString("newName"))
            "copyDirectoryItem" -> copyDirectoryItem(args.optString("path"), args.optString("destination"), args.optString("newName"))
            "moveDirectoryItem" -> moveDirectoryItem(args.optString("path"), args.optString("destination"))
            "openExternalFile" -> openExternalFile(args.optString("path"), false)
            "shareDirectoryFile" -> openExternalFile(args.optString("path"), true)
            "releaseDirectory" -> releaseDirectory()
            else -> errorJson("UNKNOWN_METHOD", "Unsupported folder operation.")
        }
        replyProxy.postMessage(JSONObject().put("id", id).put("result", result).toString())
    }

    private fun storedTreeUri(): Uri? {
        val value = preferences.getString(DIRECTORY_KEY, null) ?: return null
        return runCatching { Uri.parse(value) }.getOrNull()
    }

    private fun storedTreeFlags(): Int {
        val uri = storedTreeUri() ?: return 0
        val saved = preferences.getInt(DIRECTORY_FLAGS_KEY, -1)
        if (saved >= 0) return saved
        val persisted = contentResolver.persistedUriPermissions.firstOrNull { it.uri == uri } ?: return 0
        var flags = 0
        if (persisted.isReadPermission) flags = flags or Intent.FLAG_GRANT_READ_URI_PERMISSION
        if (persisted.isWritePermission) flags = flags or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        preferences.edit().putInt(DIRECTORY_FLAGS_KEY, flags).apply()
        return flags
    }

    private fun rootDocument(): DocumentFile? {
        val uri = storedTreeUri() ?: return null
        return DocumentFile.fromTreeUri(this, uri)
    }

    private fun resolveDocument(relativePath: String): DocumentFile? {
        var current = rootDocument()?.takeIf { it.canRead() } ?: return null
        if (relativePath.contains('\\') || relativePath.contains('\u0000')) return null
        if (relativePath.isEmpty()) return current
        val segments = relativePath.split('/')
        if (segments.any { it == "." || it == ".." || it.isEmpty() }) return null
        for (segment in segments) current = current.findFile(segment) ?: return null
        return current
    }

    private fun errorJson(code: String, message: String): JSONObject =
        JSONObject().put("ok", false).put("error", code).put("message", message)

    private fun directoryInfo(): JSONObject {
        val root = rootDocument()
        val grantedFlags = storedTreeFlags()
        val readGranted = grantedFlags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0
        val writeGranted = grantedFlags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0
        return JSONObject().put("ok", true).put("granted", root != null && root.canRead() && readGranted)
            .put("readOnly", !writeGranted).put("writable", root != null && root.canWrite() && writeGranted)
            .put("name", root?.name ?: "")
    }

    private fun listDirectory(relativePath: String): JSONObject {
        return runCatching {
            val directory = resolveDocument(relativePath)
                ?: return errorJson("NOT_FOUND", "The selected folder or file no longer exists.")
            if (!directory.isDirectory) return errorJson("NOT_DIRECTORY", "The selected path is not a folder.")
            val children = directory.listFiles()
            val entries = JSONArray()
            children.sortedBy { (it.name ?: "").lowercase() }.take(2500).forEach { item ->
                val name = item.name ?: return@forEach
                val path = listOf(relativePath.trim('/'), name).filter { it.isNotEmpty() }.joinToString("/")
                entries.put(JSONObject()
                    .put("name", name)
                    .put("path", path)
                    .put("directory", item.isDirectory)
                    .put("size", if (item.isFile) item.length() else 0)
                    .put("mime", item.type ?: "")
                    .put("writable", item.canWrite()))
            }
            JSONObject().put("ok", true).put("entries", entries).put("truncated", children.size > 2500)
        }.getOrElse { errorJson("LIST_FAILED", it.message ?: "Folder listing failed.") }
    }

    private fun readDirectoryFile(relativePath: String, offset: Long, length: Int): JSONObject {
        return runCatching {
            val file = resolveDocument(relativePath)
                ?: return errorJson("NOT_FOUND", "The selected file no longer exists.")
            if (!file.isFile || !file.canRead()) return errorJson("NOT_READABLE", "The selected item is not a readable file.")
            val safeLength = length.coerceIn(1, 262144)
            val safeOffset = offset.coerceAtLeast(0)
            val input = contentResolver.openInputStream(file.uri)
                ?: return errorJson("OPEN_FAILED", "Android could not open this file.")
            input.use { stream ->
                skipFully(stream, safeOffset)
                val output = ByteArrayOutputStream(safeLength)
                val buffer = ByteArray(minOf(32768, safeLength))
                var total = 0
                while (total < safeLength) {
                    val count = stream.read(buffer, 0, minOf(buffer.size, safeLength - total))
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    total += count
                }
                val bytes = output.toByteArray()
                val fileSize = file.length()
                JSONObject()
                    .put("ok", true)
                    .put("size", fileSize)
                    .put("length", bytes.size)
                    .put("eof", bytes.isEmpty() || (fileSize > 0 && safeOffset + bytes.size >= fileSize) || bytes.size < safeLength)
                    .put("data", Base64.encodeToString(bytes, Base64.NO_WRAP))
            }
        }.getOrElse { errorJson("READ_FAILED", it.message ?: "File read failed.") }
    }

    private fun releaseDirectory(): JSONObject {
        val uri = storedTreeUri()
        if (uri != null) {
            val flags = storedTreeFlags().takeIf { it != 0 } ?: Intent.FLAG_GRANT_READ_URI_PERMISSION
            runCatching { contentResolver.releasePersistableUriPermission(uri, flags) }
        }
        preferences.edit().remove(DIRECTORY_KEY).remove(DIRECTORY_FLAGS_KEY).apply()
        previewIndex.clear()
        return JSONObject().put("ok", true).put("released", true)
    }




    private fun documentFlags(uri: Uri): Int {
        return runCatching {
            contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_FLAGS), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(0) else 0
            } ?: 0
        }.getOrDefault(0)
    }

    private fun splitRelativePath(path: String): Pair<String, String>? {
        if (path.isBlank() || path.contains('\\') || path.contains('\u0000')) return null
        val parts = path.split('/')
        if (parts.any { it.isBlank() || it == "." || it == ".." }) return null
        val name = parts.last()
        if (name.length > 240 || name.contains('/') || name.contains('\\')) return null
        return parts.dropLast(1).joinToString("/") to name
    }

    private fun validDisplayName(name: String): Boolean {
        return name.isNotBlank() && name.length <= 240 && name != "." && name != ".." &&
            !name.contains('/') && !name.contains('\\') && !name.contains('\u0000')
    }

    private fun mimeForName(name: String, fallback: String? = null): String {
        if (!fallback.isNullOrBlank() && fallback != "application/octet-stream") return fallback
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return explicitMime(ext)
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: "application/octet-stream"
    }

    private fun renameDirectoryItem(relativePath: String, newName: String): JSONObject {
        return runCatching {
            val parts = splitRelativePath(relativePath)
                ?: return errorJson("INVALID_PATH", "Choose a file or folder inside the selected directory.")
            if (!validDisplayName(newName)) return errorJson("INVALID_NAME", "Enter a valid file or folder name.")
            val parent = resolveDocument(parts.first)
                ?: return errorJson("NOT_FOUND", "The parent folder could not be found.")
            if (!parent.isDirectory || !parent.canWrite()) return errorJson("NOT_WRITABLE", "Android did not grant write access to this folder.")
            if (parent.findFile(newName) != null) return errorJson("NAME_EXISTS", "An item with that name already exists.")
            val source = parent.findFile(parts.second)
                ?: return errorJson("NOT_FOUND", "The selected item no longer exists.")
            val flags = documentFlags(source.uri)
            if (flags and DocumentsContract.Document.FLAG_SUPPORTS_RENAME == 0) {
                return errorJson("UNSUPPORTED", "This storage provider does not support renaming this item.")
            }
            val renamed = DocumentsContract.renameDocument(contentResolver, source.uri, newName)
                ?: return errorJson("RENAME_FAILED", "Android's storage provider could not rename this item.")
            val nextPath = listOf(parts.first, newName).filter { it.isNotEmpty() }.joinToString("/")
            JSONObject().put("ok", true).put("path", nextPath).put("name", newName).put("uri", renamed.toString())
        }.getOrElse { errorJson("RENAME_FAILED", it.message ?: "Rename failed.") }
    }

    private fun copyDocumentTo(source: DocumentFile, targetParent: DocumentFile, name: String, depth: Int, counter: IntArray): DocumentFile? {
        if (depth > 48 || ++counter[0] > 10000 || !targetParent.canWrite() || targetParent.findFile(name) != null) return null
        if (source.isDirectory) {
            val destination = targetParent.createDirectory(name) ?: return null
            for (child in source.listFiles()) {
                val childName = child.name ?: continue
                if (copyDocumentTo(child, destination, childName, depth + 1, counter) == null) {
                    runCatching { DocumentsContract.deleteDocument(contentResolver, destination.uri) }
                    return null
                }
            }
            return destination
        }
        if (!source.isFile || !source.canRead()) return null
        val destination = targetParent.createFile(mimeForName(source.name ?: name, source.type), name) ?: return null
        try {
            val input = contentResolver.openInputStream(source.uri) ?: throw IllegalStateException("Could not read the source file.")
            input.use { from ->
                val output = contentResolver.openOutputStream(destination.uri, "w")
                    ?: throw IllegalStateException("Could not create the destination file.")
                output.use { to -> from.copyTo(to, 128 * 1024) }
            }
        } catch (error: Exception) {
            runCatching { DocumentsContract.deleteDocument(contentResolver, destination.uri) }
            throw error
        }
        return destination
    }

    private fun copyDirectoryItem(relativePath: String, destinationPath: String, requestedName: String): JSONObject {
        return runCatching {
            val parts = splitRelativePath(relativePath)
                ?: return errorJson("INVALID_PATH", "Choose a file or folder inside the selected directory.")
            val sourceParent = resolveDocument(parts.first)
                ?: return errorJson("NOT_FOUND", "The source folder could not be found.")
            val source = sourceParent.findFile(parts.second)
                ?: return errorJson("NOT_FOUND", "The source item no longer exists.")
            val destination = resolveDocument(destinationPath)
                ?: return errorJson("DESTINATION_NOT_FOUND", "The destination folder could not be found.")
            if (!destination.isDirectory || !destination.canWrite()) return errorJson("NOT_WRITABLE", "The destination folder is not writable.")
            val sourcePath = relativePath.trim('/')
            val targetPath = destinationPath.trim('/')
            if (source.isDirectory && (targetPath == sourcePath || targetPath.startsWith("$sourcePath/"))) {
                return errorJson("INVALID_DESTINATION", "A folder cannot be copied into itself or one of its descendants.")
            }
            val name = requestedName.takeIf { it.isNotBlank() } ?: (source.name ?: parts.second)
            if (!validDisplayName(name)) return errorJson("INVALID_NAME", "The destination name is invalid.")
            if (destination.findFile(name) != null) return errorJson("NAME_EXISTS", "An item with that name already exists; choose another name.")
            val flags = documentFlags(source.uri)
            val copiedUri = if (flags and DocumentsContract.Document.FLAG_SUPPORTS_COPY != 0 &&
                source.uri.authority == destination.uri.authority) {
                DocumentsContract.copyDocument(contentResolver, source.uri, destination.uri)
            } else null
            val copied = copiedUri?.let { DocumentFile.fromSingleUri(this, it) }
                ?: copyDocumentTo(source, destination, name, 0, intArrayOf(0))
                ?: return errorJson("COPY_FAILED", "The storage provider could not copy this item.")
            val parentPath = destinationPath.trim('/')
            val resultPath = listOf(parentPath, copied.name ?: name).filter { it.isNotEmpty() }.joinToString("/")
            JSONObject().put("ok", true).put("path", resultPath).put("name", copied.name ?: name)
        }.getOrElse { errorJson("COPY_FAILED", it.message ?: "Copy failed.") }
    }

    private fun moveDirectoryItem(relativePath: String, destinationPath: String): JSONObject {
        return runCatching {
            val parts = splitRelativePath(relativePath)
                ?: return errorJson("INVALID_PATH", "Choose a file or folder inside the selected directory.")
            val sourceParent = resolveDocument(parts.first)
                ?: return errorJson("NOT_FOUND", "The source folder could not be found.")
            val source = sourceParent.findFile(parts.second)
                ?: return errorJson("NOT_FOUND", "The source item no longer exists.")
            val destination = resolveDocument(destinationPath)
                ?: return errorJson("DESTINATION_NOT_FOUND", "The destination folder could not be found.")
            if (!destination.isDirectory || !destination.canWrite()) return errorJson("NOT_WRITABLE", "The destination folder is not writable.")
            val sourcePath = relativePath.trim('/')
            val targetPath = destinationPath.trim('/')
            if (source.isDirectory && (targetPath == sourcePath || targetPath.startsWith("$sourcePath/"))) {
                return errorJson("INVALID_DESTINATION", "A folder cannot be moved into itself or one of its descendants.")
            }
            if (destination.uri == source.uri) return errorJson("INVALID_DESTINATION", "An item cannot be moved into itself.")
            val name = source.name ?: parts.second
            if (destination.findFile(name) != null) return errorJson("NAME_EXISTS", "An item with that name already exists in the destination.")
            val flags = documentFlags(source.uri)
            val movedUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                flags and DocumentsContract.Document.FLAG_SUPPORTS_MOVE != 0 &&
                source.uri.authority == destination.uri.authority) {
                DocumentsContract.moveDocument(contentResolver, source.uri, sourceParent.uri, destination.uri)
            } else null
            val movedName: String
            if (movedUri != null) {
                movedName = DocumentFile.fromSingleUri(this, movedUri)?.name ?: name
            } else {
                val canDeleteAsPartOfMove = flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE != 0
                val copied = if (canDeleteAsPartOfMove) copyDocumentTo(source, destination, name, 0, intArrayOf(0)) else null
                if (copied == null) return errorJson("UNSUPPORTED", "This provider does not support moving this item. Copy is available separately when supported.")
                val removed = runCatching { DocumentsContract.deleteDocument(contentResolver, source.uri) }.getOrDefault(false)
                if (!removed) {
                    runCatching { DocumentsContract.deleteDocument(contentResolver, copied.uri) }
                    return errorJson("MOVE_PARTIAL", "The provider would not remove the original. Replay attempted to roll back the destination copy; check both folders before retrying.")
                }
                movedName = copied.name ?: name
            }
            val resultPath = listOf(destinationPath.trim('/'), movedName).filter { it.isNotEmpty() }.joinToString("/")
            JSONObject().put("ok", true).put("path", resultPath).put("name", movedName)
        }.getOrElse { errorJson("MOVE_FAILED", it.message ?: "Move failed.") }
    }

    private fun openExternalFile(relativePath: String, share: Boolean): JSONObject {
        return runCatching {
            val file = resolveDocument(relativePath)
                ?: return errorJson("NOT_FOUND", "The selected file could not be found.")
            if (!file.isFile || !file.canRead()) return errorJson("NOT_READABLE", "The selected item cannot be opened.")
            val resolvedMime = mimeForName(file.name ?: "", file.type)
            val intentMime = if (resolvedMime == "application/octet-stream") "*/*" else resolvedMime
            val intent = if (share) {
                Intent(Intent.ACTION_SEND).apply {
                    type = intentMime
                    putExtra(Intent.EXTRA_STREAM, file.uri)
                }
            } else {
                Intent(Intent.ACTION_VIEW).apply { setDataAndType(file.uri, intentMime) }
            }
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            intent.clipData = ClipData.newUri(contentResolver, file.name ?: "Replay file", file.uri)
            startActivity(Intent.createChooser(intent, if (share) "Share file" else "Open with"))
            JSONObject().put("ok", true)
        }.getOrElse { errorJson("OPEN_EXTERNAL_FAILED", it.message ?: "No compatible external app was found.") }
    }

    private fun mediaPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_AUDIO,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
        )
        Build.VERSION.SDK_INT >= 33 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_AUDIO
        )
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    private fun hasMediaPermission(): Boolean {
        if (Build.VERSION.SDK_INT >= 34) {
            return listOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            ).any { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        }
        if (Build.VERSION.SDK_INT >= 33) {
            return listOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO
            ).any { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        }
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestMediaIndex(reply: JavaScriptReplyProxy, messageId: String) {
        if (hasMediaPermission()) {
            reply.postMessage(JSONObject().put("id", messageId).put("result", scanMediaStore()).toString())
            return
        }
        pendingMediaReply = reply
        pendingMediaMessageId = messageId
        requestPermissions(mediaPermissions(), REQUEST_MEDIA_ACCESS)
    }

    private fun scanMediaStore(): JSONObject {
        if (!hasMediaPermission()) return errorJson("MEDIA_PERMISSION_REQUIRED", "Allow access to shared media to scan the device media library.")
        if (Build.VERSION.SDK_INT < 29) return errorJson("MEDIA_INDEX_UNAVAILABLE", "The indexed shared-media browser requires Android 10 or later; use Open folder on this device.")
        return runCatching {
            val baseUri = MediaStore.Files.getContentUri("external")
            val projection = arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.RELATIVE_PATH,
                MediaStore.Files.FileColumns.MEDIA_TYPE,
                MediaStore.MediaColumns.DATE_MODIFIED
            )
            val types = "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (?, ?, ?)"
            val args = arrayOf(
                MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
                MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString(),
                MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO.toString()
            )
            val rows = JSONArray()
            contentResolver.query(baseUri, projection, types, args, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC")?.use { cursor ->
                var count = 0
                while (cursor.moveToNext() && count < 3000) {
                    val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID))
                    val name = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)) ?: continue
                    val mime = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)) ?: mimeForName(name)
                    val sizeIndex = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    val size = if (sizeIndex >= 0) cursor.getLong(sizeIndex) else 0L
                    val pathIndex = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                    val relative = if (pathIndex >= 0) cursor.getString(pathIndex).orEmpty() else ""
                    val mediaType = cursor.getInt(cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE))
                    val itemPath = relative.trimStart('/') + name
                    rows.put(JSONObject().put("id", id).put("name", name).put("mime", mime)
                        .put("size", size).put("path", itemPath).put("mediaType", mediaType))
                    count++
                }
            } ?: return errorJson("MEDIA_SCAN_FAILED", "Android could not query the shared media index.")
            JSONObject().put("ok", true).put("count", rows.length()).put("items", rows)
        }.getOrElse { errorJson("MEDIA_SCAN_FAILED", it.message ?: "Shared media scan failed.") }
    }

    private fun findMediaStoreItem(path: String): Pair<Uri, String>? {
        if (Build.VERSION.SDK_INT < 29 || path.contains('\\') || path.contains('\u0000')) return null
        val clean = path.trim('/')
        val split = clean.lastIndexOf('/')
        val name = if (split >= 0) clean.substring(split + 1) else clean
        val relative = if (split >= 0) clean.substring(0, split + 1) else ""
        if (name.isBlank() || name == "." || name == ".." || clean.split('/').any { it == "." || it == ".." }) return null
        val base = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.MIME_TYPE)
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
        return contentResolver.query(base, projection, selection, arrayOf(relative, name), null)?.use { cursor ->
            if (!cursor.moveToFirst()) null else {
                val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID))
                val mime = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)) ?: mimeForName(name)
                ContentUris.withAppendedId(base, id) to mime
            }
        }
    }

    private inner class MediaStorePathHandler : WebViewAssetLoader.PathHandler {
        override fun handle(path: String): WebResourceResponse {
            val decoded = Uri.decode(path)
            val found = runCatching { findMediaStoreItem(decoded) }.getOrNull()
                ?: return errorResponse(404, "Not Found", "The indexed media item was not found or is not accessible.")
            val stream = runCatching { contentResolver.openInputStream(found.first) }.getOrNull()
                ?: return errorResponse(404, "Not Found", "Android could not read this shared media item.")
            val mime = found.second
            val textMime = mime.startsWith("text/") || mime == "image/svg+xml"
            return WebResourceResponse(
                mime, if (textMime) "UTF-8" else null, 200, "OK",
                mapOf("Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff"), stream
            )
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_MEDIA_ACCESS) {
            val reply = pendingMediaReply
            val messageId = pendingMediaMessageId
            pendingMediaReply = null
            pendingMediaMessageId = null
            if (reply != null && messageId != null) runCatching {
                reply.postMessage(JSONObject().put("id", messageId).put("result", scanMediaStore()).toString())
            }
        }
    }

    private fun startLocalHttpServer(path: String): String {
        val port = ensureLocalHttpServer()
        val safePath = path.split('/').filter { it.isNotEmpty() }.joinToString("/") { Uri.encode(it) }
        return "http://127.0.0.1:$port/$safePath"
    }

    @Synchronized
    private fun ensureLocalHttpServer(): Int {
        localHttpServer?.takeIf { !it.isClosed }?.let { return it.localPort }
        val server = ServerSocket(0, 24, InetAddress.getByName("127.0.0.1"))
        localHttpServer = server
        localHttpThread = Thread({
            while (!server.isClosed) {
                try {
                    val client = server.accept()
                    Thread({ serveLocalHttpClient(client) }, "replay-http-client").apply { isDaemon = true; start() }
                } catch (_: Exception) {
                    if (!server.isClosed) continue
                }
            }
        }, "replay-local-http").apply { isDaemon = true; start() }
        return server.localPort
    }

    private fun serveLocalHttpClient(client: Socket) {
        client.use { socket ->
            try {
                socket.soTimeout = 20000
                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.ISO_8859_1))
                val requestLine = reader.readLine() ?: return
                val parts = requestLine.split(' ', limit = 3)
                if (parts.size < 2) return
                val method = parts[0].uppercase(Locale.ROOT)
                val headers = mutableMapOf<String, String>()
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) headers[line.substring(0, colon).trim().lowercase(Locale.ROOT)] = line.substring(colon + 1).trim()
                }
                if (method != "GET" && method != "HEAD") {
                    writeHttpError(socket, 405, "Method Not Allowed", "Only GET and HEAD are supported.")
                    return
                }
                val target = parts[1].substringBefore('?').substringBefore('#')
                val encodedPath = runCatching { URI("http://127.0.0.1$target").rawPath ?: "/" }.getOrDefault("/")
                val decodedPath = Uri.decode(encodedPath.trimStart('/')).ifBlank { "index.html" }
                val normalized = normalizePreviewPath(decodedPath)
                if (normalized == null) {
                    writeHttpError(socket, 400, "Bad Request", "Invalid local project path.")
                    return
                }
                val file = resolvePreviewDocument(normalized)
                if (file == null || !file.isFile || !file.canRead()) {
                    writeHttpError(socket, 404, "Not Found", "Local project asset not found: $normalized")
                    return
                }
                val extension = (file.name ?: normalized).substringAfterLast('.', "").lowercase(Locale.ROOT)
                val mime = explicitMime(extension)
                    ?: file.type?.takeUnless { it == "application/octet-stream" }
                    ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
                    ?: "application/octet-stream"
                val total = file.length().coerceAtLeast(0L)
                val rangeHeader = headers["range"]
                var start = 0L
                var end = if (total > 0) total - 1 else -1L
                var status = 200
                var reason = "OK"
                if (!rangeHeader.isNullOrBlank() && total > 0) {
                    val match = Regex("^bytes=(\\d*)-(\\d*)$").find(rangeHeader.trim())
                    if (match != null) {
                        start = match.groupValues[1].toLongOrNull() ?: 0L
                        end = match.groupValues[2].toLongOrNull() ?: (total - 1)
                        if (start >= total || end < start) {
                            writeHttpError(socket, 416, "Range Not Satisfiable", "Requested byte range is outside the file.")
                            return
                        }
                        end = end.coerceAtMost(total - 1)
                        status = 206; reason = "Partial Content"
                    }
                }
                val responseLength = if (total > 0) (end - start + 1).coerceAtLeast(0L) else -1L
                val output = socket.getOutputStream()
                val responseHeaders = linkedMapOf(
                    "Content-Type" to mime,
                    "Accept-Ranges" to "bytes",
                    "Cache-Control" to "no-store",
                    "Connection" to "close",
                    "X-Content-Type-Options" to "nosniff",
                    "Cross-Origin-Resource-Policy" to "same-origin"
                )
                if (responseLength >= 0) responseHeaders["Content-Length"] = responseLength.toString()
                if (status == 206) responseHeaders["Content-Range"] = "bytes $start-$end/$total"
                if (extension in setOf("html", "htm", "xhtml")) {
                    val remote = if (isOnlineMode()) " https: http:" else ""
                    val connect = if (isOnlineMode()) " https: http: wss: ws:" else ""
                    responseHeaders["Content-Security-Policy"] =
                        "default-src 'self' data: blob:$remote; img-src 'self' data: blob:$remote; media-src 'self' data: blob:$remote; " +
                        "style-src 'self' 'unsafe-inline' data: blob:$remote; script-src 'self' 'unsafe-inline' blob: 'wasm-unsafe-eval' 'unsafe-eval'$remote; " +
                        "font-src 'self' data: blob:$remote; connect-src 'self' data: blob:$connect; worker-src 'self' blob: data:$remote; " +
                        "frame-src 'self' data: blob:$remote; manifest-src 'self' data:$remote; object-src 'none'; base-uri 'self' https: http:; form-action 'self' https: http:"
                    responseHeaders["Referrer-Policy"] = "strict-origin-when-cross-origin"
                }
                val head = buildString {
                    append("HTTP/1.1 $status $reason\r\n")
                    responseHeaders.forEach { (name, value) -> append("$name: $value\r\n") }
                    append("\r\n")
                }
                output.write(head.toByteArray(Charsets.ISO_8859_1)); output.flush()
                if (method == "HEAD") return
                val input = contentResolver.openInputStream(file.uri) ?: return
                input.use { stream ->
                    if (start > 0) skipFully(stream, start)
                    val buffer = ByteArray(64 * 1024)
                    var remaining = responseLength
                    while (true) {
                        val wanted = if (remaining >= 0) minOf(buffer.size.toLong(), remaining).toInt() else buffer.size
                        if (wanted <= 0) break
                        val count = stream.read(buffer, 0, wanted)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        if (remaining >= 0) remaining -= count
                    }
                    output.flush()
                }
            } catch (_: Exception) {
                // Client navigation can cancel a resource request; the socket is closed by use{}.
            }
        }
    }

    private fun writeHttpError(socket: Socket, status: Int, reason: String, message: String) {
        val bytes = message.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $status $reason\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        val output = socket.getOutputStream()
        output.write(head.toByteArray(Charsets.ISO_8859_1)); output.write(bytes); output.flush()
    }

    private fun buildPreviewIndex(): Pair<Int, Boolean> {
        previewIndex.clear()
        val root = rootDocument()?.takeIf { it.canRead() && it.isDirectory } ?: return 0 to false
        val pending = java.util.ArrayDeque<Pair<DocumentFile, String>>()
        pending.add(root to "")
        var indexed = 0
        var truncated = false
        val maxFiles = 20000
        val maxDepth = 28
        while (pending.isNotEmpty() && indexed < maxFiles) {
            val (directory, parent) = pending.removeLast()
            val children = runCatching { directory.listFiles() }.getOrDefault(emptyArray())
            for (child in children) {
                val name = child.name ?: continue
                if (name.isBlank() || name == "." || name == ".." || name.contains('/') || name.contains('\\')) continue
                val relative = if (parent.isBlank()) name else "$parent/$name"
                previewIndex[relative.lowercase(Locale.ROOT)] = child
                indexed++
                val depth = relative.count { it == '/' } + 1
                if (child.isDirectory && depth < maxDepth) pending.add(child to relative)
                if (indexed >= maxFiles) { truncated = true; break }
            }
        }
        if (pending.isNotEmpty()) truncated = true
        return indexed to truncated
    }

    private fun normalizePreviewPath(path: String): String? {
        // WebViewAssetLoader passes Uri.getPath() to PathHandler; it is already percent-decoded.
        val value = path.trimStart('/')
        if (value.isBlank() || value.contains('\\') || value.contains('\u0000')) return null
        val segments = value.split('/')
        if (segments.any { it.isBlank() || it == "." || it == ".." }) return null
        return segments.joinToString("/")
    }

    private fun resolvePreviewDocument(path: String): DocumentFile? {
        val normalized = normalizePreviewPath(path) ?: return null
        return previewIndex[normalized.lowercase(Locale.ROOT)]
            ?.takeIf { it.isFile && it.canRead() }
            ?: resolveDocument(normalized)
    }

    private fun serveTreeAsset(path: String): WebResourceResponse {
        val normalized = normalizePreviewPath(path)
            ?: return errorResponse(400, "Bad Request", "Invalid local asset path.")
        val file = resolvePreviewDocument(normalized)
            ?: return errorResponse(404, "Not Found", "Local asset not found: $normalized")
        if (!file.isFile || !file.canRead()) {
            return errorResponse(403, "Forbidden", "This local item is not readable.")
        }
        val extension = (file.name ?: "").substringAfterLast('.', "").lowercase(Locale.ROOT)
        val mime = explicitMime(extension)
            ?: file.type?.takeUnless { it == "application/octet-stream" }
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
            ?: "application/octet-stream"
        val textMime = mime.startsWith("text/") || mime in setOf(
            "application/xhtml+xml", "application/javascript", "text/javascript",
            "application/json", "application/xml", "application/manifest+json", "image/svg+xml"
        )
        val headers = linkedMapOf(
            "Cache-Control" to "no-store",
            "X-Content-Type-Options" to "nosniff"
        )
        if (extension in setOf("html", "htm", "xhtml")) {
            val remoteSources = if (isOnlineMode()) " https: http:" else ""
            val remoteConnect = if (isOnlineMode()) " https: http: wss: ws:" else ""
            headers["Content-Security-Policy"] =
                "default-src 'self' data: blob:$remoteSources; " +
                "img-src 'self' data: blob:$remoteSources; media-src 'self' data: blob:$remoteSources; " +
                "style-src 'self' 'unsafe-inline' data: blob:$remoteSources; " +
                "script-src 'self' 'unsafe-inline' blob: 'wasm-unsafe-eval' 'unsafe-eval'$remoteSources; " +
                "font-src 'self' data: blob:$remoteSources; connect-src 'self' data: blob:$remoteConnect; " +
                "worker-src 'self' blob: data:$remoteSources; frame-src 'self' data: blob:$remoteSources; " +
                "manifest-src 'self' data:$remoteSources; object-src 'none'; base-uri 'self' https: http:; " +
                "form-action 'self' https: http:"
            headers["Referrer-Policy"] = "strict-origin-when-cross-origin"
        }
        val stream = runCatching { contentResolver.openInputStream(file.uri) }.getOrNull()
            ?: return errorResponse(404, "Not Found", "Android could not read this local asset.")
        return WebResourceResponse(mime, if (textMime) "UTF-8" else null, 200, "OK", headers, stream)
    }

    private inner class ReadOnlyTreePathHandler : WebViewAssetLoader.PathHandler {
        override fun handle(path: String): WebResourceResponse = serveTreeAsset(path)
    }

    private inner class RootTreePathHandler : WebViewAssetLoader.PathHandler {
        override fun handle(path: String): WebResourceResponse {
            val relative = path.ifBlank { "index.html" }
            return serveTreeAsset(relative)
        }
    }

    private fun explicitMime(extension: String): String? = when (extension) {
        "html", "htm" -> "text/html"
        "xhtml" -> "application/xhtml+xml"
        "css" -> "text/css"
        "js", "mjs", "cjs" -> "text/javascript"
        "json" -> "application/json"
        "map" -> "application/json"
        "webmanifest" -> "application/manifest+json"
        "wasm" -> "application/wasm"
        "xml" -> "application/xml"
        "svg" -> "image/svg+xml"
        "txt", "md", "glsl", "vert", "frag", "shader" -> "text/plain"
        "woff" -> "font/woff"
        "woff2" -> "font/woff2"
        "ttf" -> "font/ttf"
        "otf" -> "font/otf"
        "eot" -> "application/vnd.ms-fontobject"
        "pdf" -> "application/pdf"
        "avif" -> "image/avif"
        "webp" -> "image/webp"
        else -> null
    }

    private fun errorResponse(status: Int, reason: String, message: String): WebResourceResponse {
        return WebResourceResponse(
            "text/plain", "UTF-8", status, reason,
            mapOf("Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff"),
            ByteArrayInputStream(message.toByteArray(Charsets.UTF_8))
        )
    }

    private fun skipFully(input: InputStream, requested: Long) {
        var remaining = requested
        while (remaining > 0) {
            val skipped = input.skip(remaining)
            if (skipped > 0) remaining -= skipped
            else {
                if (input.read() < 0) return
                remaining -= 1
            }
        }
    }

    private fun finishFolderRequest(uri: Uri?, resultFlags: Int) {
        val readGranted = resultFlags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0
        val grantFlags = resultFlags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        if (uri != null && readGranted) {
            runCatching { contentResolver.takePersistableUriPermission(uri, grantFlags) }
                .onSuccess { preferences.edit().putString(DIRECTORY_KEY, uri.toString()).putInt(DIRECTORY_FLAGS_KEY, grantFlags).apply() }
                .onFailure { preferences.edit().remove(DIRECTORY_KEY).remove(DIRECTORY_FLAGS_KEY).apply() }
        } else {
            preferences.edit().remove(DIRECTORY_KEY).remove(DIRECTORY_FLAGS_KEY).apply()
        }
        val id = pendingFolderMessageId
        val reply = pendingFolderReply
        pendingFolderMessageId = null
        pendingFolderReply = null
        if (id != null && reply != null) {
            val granted = uri != null && readGranted && rootDocument()?.canRead() == true
            val flags = storedTreeFlags()
            val writable = granted && (flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0) && rootDocument()?.canWrite() == true
            val result = JSONObject().put("granted", granted).put("readOnly", !writable).put("writable", writable).put("name", rootDocument()?.name ?: uri?.lastPathSegment ?: "")
            runCatching { reply.postMessage(JSONObject().put("id", id).put("result", result).toString()) }
        }
    }

    @Deprecated("Deprecated in Android API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_FILES) {
            val callback = fileChooserCallback
            fileChooserCallback = null
            callback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data))
            return
        }
        if (requestCode == REQUEST_DIRECTORY) {
            val uri = if (resultCode == RESULT_OK) data?.data else null
            finishFolderRequest(uri, data?.flags ?: 0)
        }
    }

    @Deprecated("Deprecated in Android API")
    override fun onBackPressed() {
        navigateBack(true)
    }

    override fun onDestroy() {
        if (::webView.isInitialized) {
            fileChooserCallback?.onReceiveValue(null)
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.destroy()
        }
        runCatching { localHttpServer?.close() }; localHttpServer = null
        super.onDestroy()
    }
}
