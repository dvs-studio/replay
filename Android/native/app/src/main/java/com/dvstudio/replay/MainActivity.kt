package com.dvstudio.replay

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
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
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var webView: WebView
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private var pendingFolderReply: JavaScriptReplyProxy? = null
    private var pendingFolderMessageId: String? = null
    private val preferences by lazy { getSharedPreferences("replay-directory", MODE_PRIVATE) }

    companion object {
        private const val REQUEST_FILES = 7101
        private const val REQUEST_DIRECTORY = 7102
        private const val DIRECTORY_KEY = "tree_uri"
        private const val START_URL = "https://appassets.androidplatform.net/assets/index.html"
        private const val BRIDGE_ORIGIN = "https://appassets.androidplatform.net"
        private const val PREVIEW_HOST = "replay-files.invalid"
        private const val PREVIEW_ORIGIN = "https://replay-files.invalid"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(9, 12, 19)
        window.navigationBarColor = Color.rgb(9, 12, 19)
        webView = WebView(this)
        webView.setBackgroundColor(Color.rgb(7, 8, 12))
        setContentView(webView)
        configureWebView()
    }

    private fun configureWebView() {
        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
        val previewAssetLoader = WebViewAssetLoader.Builder()
            .setDomain(PREVIEW_HOST)
            .addPathHandler("/files/", ReadOnlyTreePathHandler())
            .build()

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = true
            allowFileAccess = false
            allowContentAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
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
                return assetLoader.shouldInterceptRequest(request.url)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                if (uri.host == "appassets.androidplatform.net" && uri.path?.startsWith("/assets/") == true) return false
                if (uri.host == PREVIEW_HOST && uri.path?.startsWith("/files/") == true) return false
                if (view.url?.startsWith(PREVIEW_ORIGIN) == true) return true
                if (uri.scheme == "http" || uri.scheme == "https" || uri.scheme == "mailto" || uri.scheme == "tel") {
                    return runCatching {
                        startActivity(Intent(Intent.ACTION_VIEW, uri))
                        true
                    }.getOrDefault(true)
                }
                return true
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                view: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                fileChooserCallback?.onReceiveValue(null)
                fileChooserCallback = filePathCallback
                return try {
                    val request = fileChooserParams.createIntent()
                    startActivityForResult(Intent.createChooser(request, "Choose media files"), REQUEST_FILES)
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
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                    }
                    startActivityForResult(picker, REQUEST_DIRECTORY)
                }.onFailure {
                    finishFolderRequest(null, 0)
                }
            }
            return
        }
        val result = when (method) {
            "directoryInfo" -> directoryInfo()
            "listDirectory" -> listDirectory(args.optString("path"))
            "readDirectoryFile" -> readDirectoryFile(args.optString("path"), args.optLong("offset", 0), args.optInt("length", 196608))
            "releaseDirectory" -> releaseDirectory()
            else -> errorJson("UNKNOWN_METHOD", "Unsupported folder operation.")
        }
        replyProxy.postMessage(JSONObject().put("id", id).put("result", result).toString())
    }

    private fun storedTreeUri(): Uri? {
        val value = preferences.getString(DIRECTORY_KEY, null) ?: return null
        return runCatching { Uri.parse(value) }.getOrNull()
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
        return JSONObject().put("ok", true).put("granted", root != null && root.canRead())
            .put("readOnly", true).put("name", root?.name ?: "")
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
                    .put("mime", item.type ?: ""))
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
            runCatching {
                contentResolver.releasePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
        preferences.edit().remove(DIRECTORY_KEY).apply()
        return JSONObject().put("ok", true).put("released", true)
    }


    private inner class ReadOnlyTreePathHandler : WebViewAssetLoader.PathHandler {
        override fun handle(path: String): WebResourceResponse {
            val decoded = Uri.decode(path)
            if (decoded.contains('\\') || decoded.contains('\u0000')) {
                return errorResponse(400, "Bad Request", "Invalid local path.")
            }
            val segments = decoded.split('/').filter { it.isNotEmpty() }
            if (segments.isEmpty() || segments.any { it == "." || it == ".." }) {
                return errorResponse(400, "Bad Request", "Invalid local path.")
            }
            val file = resolveDocument(segments.joinToString("/"))
                ?: return errorResponse(404, "Not Found", "The selected local file was not found.")
            if (!file.isFile || !file.canRead()) {
                return errorResponse(403, "Forbidden", "This local item is not readable.")
            }
            val extension = (file.name ?: "").substringAfterLast('.', "").lowercase(Locale.ROOT)
            val mime = file.type?.takeUnless { it == "application/octet-stream" }
                ?: explicitMime(extension)
                ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
                ?: "application/octet-stream"
            val textMime = mime.startsWith("text/") || mime in setOf(
                "application/xhtml+xml", "application/javascript", "text/javascript",
                "application/json", "application/xml", "image/svg+xml"
            )
            val headers = linkedMapOf(
                "Cache-Control" to "no-store",
                "X-Content-Type-Options" to "nosniff"
            )
            if (extension in setOf("html", "htm", "xhtml")) {
                headers["Content-Security-Policy"] =
                    "default-src 'self' data: blob:; img-src 'self' data: blob:; media-src 'self' data: blob:; " +
                    "style-src 'self' 'unsafe-inline' data: blob:; script-src 'self' 'unsafe-inline' blob: 'wasm-unsafe-eval'; " +
                    "font-src 'self' data: blob:; connect-src 'self'; worker-src 'self' blob:; frame-src 'self'; " +
                    "object-src 'none'; base-uri 'self'; form-action 'none'"
                headers["Referrer-Policy"] = "no-referrer"
            }
            val stream = runCatching { contentResolver.openInputStream(file.uri) }.getOrNull()
                ?: return errorResponse(404, "Not Found", "Android could not read this local file.")
            return WebResourceResponse(mime, if (textMime) "UTF-8" else null, 200, "OK", headers, stream)
        }
    }

    private fun explicitMime(extension: String): String? = when (extension) {
        "html", "htm" -> "text/html"
        "xhtml" -> "application/xhtml+xml"
        "css" -> "text/css"
        "js", "mjs", "cjs" -> "text/javascript"
        "json", "map" -> "application/json"
        "wasm" -> "application/wasm"
        "xml" -> "application/xml"
        "svg" -> "image/svg+xml"
        "txt", "md" -> "text/plain"
        "woff" -> "font/woff"
        "woff2" -> "font/woff2"
        "ttf" -> "font/ttf"
        "otf" -> "font/otf"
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
        if (uri != null && readGranted) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                .onSuccess { preferences.edit().putString(DIRECTORY_KEY, uri.toString()).apply() }
                .onFailure { preferences.edit().remove(DIRECTORY_KEY).apply() }
        } else {
            preferences.edit().remove(DIRECTORY_KEY).apply()
        }
        val id = pendingFolderMessageId
        val reply = pendingFolderReply
        pendingFolderMessageId = null
        pendingFolderReply = null
        if (id != null && reply != null) {
            val granted = uri != null && readGranted && rootDocument()?.canRead() == true
            val result = JSONObject().put("granted", granted).put("readOnly", true).put("name", uri?.lastPathSegment ?: "")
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
        if (::webView.isInitialized && webView.canGoBack()) webView.goBack()
        else super.onBackPressed()
    }

    override fun onDestroy() {
        if (::webView.isInitialized) {
            fileChooserCallback?.onReceiveValue(null)
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.destroy()
        }
        super.onDestroy()
    }
}
