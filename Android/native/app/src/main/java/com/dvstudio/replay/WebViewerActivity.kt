package com.dvstudio.replay

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.dvstudio.replay.html.HtmlAssetScanner
import com.dvstudio.replay.html.ReplayOriginHandler
import com.dvstudio.replay.model.FileCapabilities
import com.dvstudio.replay.model.FileEntry
import com.dvstudio.replay.model.HtmlAssetGraph
import com.dvstudio.replay.model.StorageBackendType
import com.dvstudio.replay.storage.MimeSupport
import com.dvstudio.replay.storage.StorageBackend
import com.dvstudio.replay.storage.StorageRepository
import com.dvstudio.replay.util.ReplayLaunchExtras
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Locale

/**
 * Isolated WebView Activity hosting:
 * - Full 3D Model Viewer (GLB/GLTF + Draco + KTX2/Basis + Meshopt + RoomEnvironment + FBX/BVH/OBJ/STL/PLY/3DS/LWO)
 * - Opt-in 360° Sphere Photo & Video Player
 * - Serverless Offline HTML Runner & Reinterpreter backed by `https://replay-files.invalid`
 */
class WebViewerActivity : AppCompatActivity() {

    companion object {
        private const val START_URL = "https://appassets.androidplatform.net/assets/index.html"
        private const val BRIDGE_ORIGIN = "https://appassets.androidplatform.net"
        private const val PREVIEW_HOST = "replay-files.invalid"
        private const val PREVIEW_ORIGIN = "https://replay-files.invalid"
    }

    private lateinit var repository: StorageRepository
    private lateinit var scanner: HtmlAssetScanner
    private lateinit var originHandler: ReplayOriginHandler
    private lateinit var webView: WebView
    private lateinit var scanButton: MaterialButton
    private lateinit var rootContainer: LinearLayout
    private lateinit var fullscreenContainer: FrameLayout

    private var launchMode: String = ReplayLaunchExtras.WEB_MODE_WORKSPACE
    private var panoDefault: Boolean = false
    private var launchEntry: FileEntry? = null
    private var htmlGraph: HtmlAssetGraph? = null

    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private var pendingFolderReply: JavaScriptReplyProxy? = null
    private var pendingFolderMessageId: String? = null
    private var pendingMediaReply: JavaScriptReplyProxy? = null
    private var pendingMediaMessageId: String? = null
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val cb = fileChooserCallback
        fileChooserCallback = null
        cb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data))
    }

    private val folderPickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uri = if (result.resultCode == RESULT_OK) result.data?.data else null
        val flags = result.data?.flags ?: 0
        val ok = repository.saf.saveTreeGrant(uri, flags)
        val id = pendingFolderMessageId
        val reply = pendingFolderReply
        pendingFolderMessageId = null
        pendingFolderReply = null
        if (id != null && reply != null) {
            val payload = JSONObject()
                .put("granted", ok || repository.hasAllFilesAccess())
                .put("readOnly", !repository.saf.isWritable() && !repository.hasAllFilesAccess())
                .put("writable", repository.saf.isWritable() || repository.hasAllFilesAccess())
                .put("name", repository.saf.treeLabel().ifEmpty { "Internal Storage" })
            runCatching {
                reply.postMessage(JSONObject().put("id", id).put("result", payload).toString())
            }
        }
    }

    private val mediaPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        val reply = pendingMediaReply
        val id = pendingMediaMessageId
        pendingMediaReply = null
        pendingMediaMessageId = null
        if (reply != null && id != null) {
            lifecycleScope.launch(Dispatchers.IO) {
                val res = scanMediaJson()
                runCatching { reply.postMessage(JSONObject().put("id", id).put("result", res).toString()) }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = StorageRepository(this)
        scanner = HtmlAssetScanner(repository)
        originHandler = ReplayOriginHandler(repository).apply {
            resolverProvider = { uri -> runCatching { contentResolver.openInputStream(uri) }.getOrNull() }
        }

        launchMode = intent.getStringExtra(ReplayLaunchExtras.EXTRA_MODE) ?: ReplayLaunchExtras.WEB_MODE_WORKSPACE
        panoDefault = intent.getBooleanExtra(ReplayLaunchExtras.EXTRA_PANO_DEFAULT, false)

        val relPath = intent.getStringExtra(ReplayLaunchExtras.EXTRA_RELATIVE_PATH)
        val absOrUri = intent.getStringExtra(ReplayLaunchExtras.EXTRA_ABS_OR_URI)
        if (!relPath.isNullOrBlank() || !absOrUri.isNullOrBlank()) {
            val backend = ReplayLaunchExtras.backendFromIntent(intent)
            val volumeId = intent.getStringExtra(ReplayLaunchExtras.EXTRA_VOLUME_ID) ?: "primary"
            val name = intent.getStringExtra(ReplayLaunchExtras.EXTRA_NAME) ?: "Preview"
            val mime = intent.getStringExtra(ReplayLaunchExtras.EXTRA_MIME) ?: MimeSupport.resolveMime(name)
            val size = intent.getLongExtra(ReplayLaunchExtras.EXTRA_SIZE, 0L)
            val modified = intent.getLongExtra(ReplayLaunchExtras.EXTRA_MODIFIED, 0L)
            launchEntry = FileEntry(
                id = absOrUri.orEmpty(),
                backend = backend,
                relativePath = relPath.orEmpty(),
                absolutePathOrUri = absOrUri.orEmpty(),
                name = name,
                extension = MimeSupport.extensionOf(name),
                mimeType = mime,
                isDirectory = false,
                sizeBytes = size,
                lastModifiedMillis = modified,
                category = MimeSupport.classify(name, false, mime),
                capabilities = FileCapabilities(true, false, false, false, false),
                volumeId = volumeId
            )
            originHandler.activeProjectRootRelativeDir = relPath.orEmpty().substringBeforeLast('/', "")
            originHandler.activeProjectBackend = backend
            originHandler.activeProjectVolumeId = volumeId
        }

        buildUi()
        configureWebView()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (customView != null) {
                    customViewCallback?.onCustomViewHidden()
                    return
                }
                if (::webView.isInitialized && webView.canGoBack()) {
                    webView.goBack()
                } else {
                    finish()
                }
            }
        })

        val currentEntry = launchEntry
        if (currentEntry != null && launchMode == ReplayLaunchExtras.WEB_MODE_HTML) {
            lifecycleScope.launch {
                val scanned = scanner.scan(currentEntry)
                htmlGraph = scanned
                scanButton.text = "Scan (${scanned.totalLocalAssets})"
                scanButton.visibility = View.VISIBLE
                webView.loadUrl(START_URL)
            }
        } else {
            webView.loadUrl(START_URL)
        }
    }

    private fun buildUi() {
        val frameRoot = FrameLayout(this).apply {
            setBackgroundColor(ContextCompat.getColor(context, R.color.replay_bg))
        }

        rootContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.replay_surface))
            setPadding(dp(6), dp(4), dp(8), dp(4))
        }

        val backBtn = ImageButton(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setImageResource(R.drawable.ic_arrow_back)
            setColorFilter(ContextCompat.getColor(context, R.color.replay_text_primary))
            setBackgroundColor(0x00000000)
            contentDescription = "Back to file manager"
            setOnClickListener { finish() }
        }

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(4)
                marginEnd = dp(6)
            }
        }
        val modeLabel = when (launchMode) {
            ReplayLaunchExtras.WEB_MODE_MODEL -> "3D Studio"
            ReplayLaunchExtras.WEB_MODE_PANO_IMAGE -> "360° Photo"
            ReplayLaunchExtras.WEB_MODE_PANO_VIDEO -> "360° Video"
            ReplayLaunchExtras.WEB_MODE_HTML -> "Offline HTML"
            else -> "Replay Studio"
        }
        titleCol.addView(TextView(this).apply {
            text = launchEntry?.name ?: "Replay Web & 3D Workspace"
            textSize = 14.5f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.replay_text_primary))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        })
        titleCol.addView(TextView(this).apply {
            text = modeLabel + if (launchEntry != null) " · No HTTP server" else ""
            textSize = 11.5f
            setTextColor(ContextCompat.getColor(context, R.color.replay_text_secondary))
        })

        scanButton = MaterialButton(this).apply {
            text = "Scan"
            isAllCaps = false
            textSize = 12f
            visibility = if (launchMode == ReplayLaunchExtras.WEB_MODE_HTML) View.VISIBLE else View.GONE
            setTextColor(ContextCompat.getColor(context, R.color.replay_bg))
            setBackgroundColor(ContextCompat.getColor(context, R.color.replay_accent))
            setOnClickListener { showHtmlGraphSheet() }
        }

        val shareBtn = ImageButton(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setImageResource(R.drawable.ic_share)
            setColorFilter(ContextCompat.getColor(context, R.color.replay_text_primary))
            setBackgroundColor(0x00000000)
            visibility = if (launchEntry != null) View.VISIBLE else View.GONE
            contentDescription = "Share file"
            setOnClickListener {
                launchEntry?.let { entry ->
                    val shareIntent = repository.buildExternalIntent(entry, true)
                    if (shareIntent != null) startActivity(Intent.createChooser(shareIntent, "Share file"))
                }
            }
        }

        topBar.addView(backBtn)
        topBar.addView(titleCol)
        topBar.addView(scanButton)
        topBar.addView(shareBtn)
        rootContainer.addView(topBar)

        val divider = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
            setBackgroundColor(ContextCompat.getColor(context, R.color.replay_border))
        }
        rootContainer.addView(divider)

        webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            setBackgroundColor(Color.rgb(11, 14, 20))
        }
        rootContainer.addView(webView)

        fullscreenContainer = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
        }

        frameRoot.addView(rootContainer)
        frameRoot.addView(fullscreenContainer)
        setContentView(frameRoot)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
        val previewLoader = originHandler.buildPreviewLoader(PREVIEW_HOST)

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
                    return previewLoader.shouldInterceptRequest(request.url)
                        ?: originHandler.errorResponse(404, "Not Found", "The requested local asset was not found.")
                }
                return assetLoader.shouldInterceptRequest(request.url)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                if (uri.host == "appassets.androidplatform.net" && uri.path?.startsWith("/assets/") == true) return false
                if (uri.host == PREVIEW_HOST && (
                        uri.path?.startsWith("/root/") == true ||
                        uri.path?.startsWith("/files/") == true ||
                        uri.path?.startsWith("/media/") == true
                    )
                ) return false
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
                    val request = fileChooserParams.createIntent().apply {
                        type = "*/*"
                        removeExtra(Intent.EXTRA_MIME_TYPES)
                        addCategory(Intent.CATEGORY_OPENABLE)
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, fileChooserParams.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    fileChooserLauncher.launch(Intent.createChooser(request, "Choose files or 3D models"))
                    true
                } catch (_: Exception) {
                    fileChooserCallback = null
                    filePathCallback.onReceiveValue(null)
                    false
                }
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null) return
                if (customView != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                customView = view
                customViewCallback = callback
                fullscreenContainer.addView(view)
                fullscreenContainer.visibility = View.VISIBLE
                rootContainer.visibility = View.GONE
            }

            override fun onHideCustomView() {
                customView?.let { fullscreenContainer.removeView(it) }
                customView = null
                customViewCallback = null
                fullscreenContainer.visibility = View.GONE
                rootContainer.visibility = View.VISIBLE
            }
        }
    }

    private fun handleBridgeMessage(raw: String, replyProxy: JavaScriptReplyProxy) {
        val request = runCatching { JSONObject(raw) }.getOrNull() ?: return
        val id = request.optString("id")
        val method = request.optString("method")
        val args = request.optJSONObject("args") ?: JSONObject()
        if (id.isBlank()) return

        when (method) {
            "closeViewer" -> {
                runOnUiThread { finish() }
                replyProxy.postMessage(JSONObject().put("id", id).put("result", JSONObject().put("ok", true)).toString())
                return
            }

            "pickDirectory" -> {
                pendingFolderReply = replyProxy
                pendingFolderMessageId = id
                runOnUiThread {
                    runCatching {
                        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                            addFlags(
                                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                            )
                        }
                        folderPickerLauncher.launch(picker)
                    }.onFailure {
                        pendingFolderReply = null
                        pendingFolderMessageId = null
                        replyProxy.postMessage(
                            JSONObject().put("id", id).put("result", JSONObject().put("granted", false)).toString()
                        )
                    }
                }
                return
            }

            "requestMediaIndex" -> {
                if (repository.hasMediaPermission() || repository.hasAllFilesAccess()) {
                    lifecycleScope.launch(Dispatchers.IO) {
                        val res = scanMediaJson()
                        runCatching { replyProxy.postMessage(JSONObject().put("id", id).put("result", res).toString()) }
                    }
                } else {
                    pendingMediaReply = replyProxy
                    pendingMediaMessageId = id
                    runOnUiThread { mediaPermissionLauncher.launch(repository.requiredMediaPermissions()) }
                }
                return
            }
        }

        // Dispatch storage / scanner calls off the WebView binder thread cleanly.
        lifecycleScope.launch(Dispatchers.IO) {
            val result = when (method) {
                "getLaunchContext" -> buildLaunchContextJson()
                "scanHtmlDependencies" -> scanHtmlDependenciesJson(args)
                "directoryInfo" -> directoryInfoJson()
                "listDirectory" -> listDirectoryJson(args.optString("path"))
                "readDirectoryFile" -> readDirectoryFileJson(
                    args.optString("path"),
                    args.optLong("offset", 0L),
                    args.optInt("length", 196608)
                )
                "renameDirectoryItem" -> renameDirectoryItemJson(args.optString("path"), args.optString("newName"))
                "copyDirectoryItem" -> copyDirectoryItemJson(
                    args.optString("path"),
                    args.optString("destination"),
                    args.optString("newName")
                )
                "moveDirectoryItem" -> moveDirectoryItemJson(args.optString("path"), args.optString("destination"))
                "openExternalFile" -> openExternalJson(args.optString("path"), false)
                "shareDirectoryFile" -> openExternalJson(args.optString("path"), true)
                "releaseDirectory" -> {
                    repository.saf.releaseTree()
                    JSONObject().put("ok", true).put("released", true)
                }
                else -> errorJson("UNKNOWN_METHOD", "Unsupported operation ($method).")
            }
            runCatching {
                replyProxy.postMessage(JSONObject().put("id", id).put("result", result).toString())
            }
        }
    }

    private fun activeDirectoryBackend(): StorageBackendType {
        val current = launchEntry
        if (current != null && current.backend != StorageBackendType.MEDIA_STORE) return current.backend
        if (repository.hasAllFilesAccess()) return StorageBackendType.ALL_FILES
        if (repository.saf.isGranted()) return StorageBackendType.SAF_TREE
        return StorageBackendType.ALL_FILES
    }

    private fun activeDirectoryVolumeId(): String {
        val backend = activeDirectoryBackend()
        return if (backend == StorageBackendType.ALL_FILES) {
            launchEntry?.takeIf { it.backend == StorageBackendType.ALL_FILES }?.volumeId ?: "primary"
        } else {
            "saf"
        }
    }

    private fun buildLaunchContextJson(): JSONObject {
        val entry = launchEntry
        val json = JSONObject()
            .put("ok", true)
            .put("hasLaunch", entry != null)
            .put("mode", launchMode)
            .put("panoDefault", panoDefault)
            .put("deleteDisabled", !StorageBackend.DELETE_UI_ENABLED)
            .put("allFilesGranted", repository.hasAllFilesAccess())
        if (entry != null) {
            json.put(
                "entry",
                JSONObject()
                    .put("backend", entry.backend.wireName)
                    .put("volumeId", entry.volumeId)
                    .put("relativePath", entry.relativePath)
                    .put("name", entry.name)
                    .put("mime", entry.mimeType)
                    .put("size", entry.sizeBytes)
                    .put("virtualUrl", repository.virtualOriginUrlFor(entry, PREVIEW_ORIGIN))
            )
        }
        htmlGraph?.let { json.put("htmlGraph", it.toJson()) }
        return json
    }

    private suspend fun scanHtmlDependenciesJson(args: JSONObject): JSONObject {
        val relPath = args.optString("relativePath").ifBlank { return errorJson("INVALID_PATH", "Missing HTML path.") }
        val backendWire = args.optString("backend").ifBlank { activeDirectoryBackend().wireName }
        val backend = StorageBackendType.entries.firstOrNull { it.wireName == backendWire } ?: activeDirectoryBackend()
        val volumeId = args.optString("volumeId").ifBlank { activeDirectoryVolumeId() }
        val resolved = repository.backendFor(backend).resolve(relPath, volumeId)
        val entry = resolved.data ?: return errorJson(resolved.errorCode, resolved.message)
        val graph = scanner.scan(entry)
        return JSONObject().put("ok", true).put("graph", graph.toJson())
    }

    private fun directoryInfoJson(): JSONObject {
        val allGranted = repository.hasAllFilesAccess()
        val safGranted = repository.saf.isGranted()
        val safWritable = repository.saf.isWritable()
        val activeBackend = activeDirectoryBackend()
        val useSaf = activeBackend == StorageBackendType.SAF_TREE && safGranted
        val granted = if (useSaf) safGranted else (allGranted || safGranted)
        val writable = if (useSaf) safWritable else (allGranted || safWritable)
        val rootLabel = if (useSaf) {
            repository.saf.treeLabel().ifEmpty { "Selected Folder" }
        } else if (allGranted) {
            repository.availableRoots().firstOrNull { it.id == activeDirectoryVolumeId() }?.label ?: "Internal Storage"
        } else {
            ""
        }
        return JSONObject()
            .put("ok", true)
            .put("granted", granted)
            .put("readOnly", !writable)
            .put("writable", writable)
            .put("backend", if (useSaf) "saf" else "all_files")
            .put("deleteDisabled", !StorageBackend.DELETE_UI_ENABLED)
            .put("name", rootLabel)
    }

    private suspend fun listDirectoryJson(relativePath: String): JSONObject {
        val backendType = activeDirectoryBackend()
        if (backendType == StorageBackendType.ALL_FILES && !repository.hasAllFilesAccess()) {
            return errorJson("NO_DIRECTORY", "Grant All Files Access or choose a folder first.")
        }
        if (backendType == StorageBackendType.SAF_TREE && !repository.saf.isGranted()) {
            return errorJson("NO_DIRECTORY", "Choose a folder first.")
        }
        val res = repository.list(backendType, relativePath, activeDirectoryVolumeId())
        if (!res.ok) return errorJson(res.errorCode, res.message)
        val arr = JSONArray()
        res.data.orEmpty().take(2500).forEach { item ->
            arr.put(
                JSONObject()
                    .put("name", item.name)
                    .put("path", item.relativePath)
                    .put("directory", item.isDirectory)
                    .put("size", item.sizeBytes)
                    .put("mime", item.mimeType)
                    .put("writable", item.capabilities.canRename || item.capabilities.canMove)
            )
        }
        return JSONObject().put("ok", true).put("entries", arr).put("truncated", res.data.orEmpty().size > 2500)
    }

    private suspend fun readDirectoryFileJson(relativePath: String, offset: Long, length: Int): JSONObject {
        val backendType = activeDirectoryBackend()
        if (backendType == StorageBackendType.ALL_FILES && !repository.hasAllFilesAccess()) {
            return errorJson("NO_DIRECTORY", "No storage backend granted.")
        }
        if (backendType == StorageBackendType.SAF_TREE && !repository.saf.isGranted()) {
            return errorJson("NO_DIRECTORY", "No folder granted.")
        }
        val backend = repository.backendFor(backendType)
        val entryRes = backend.resolve(relativePath, activeDirectoryVolumeId())
        val entry = entryRes.data ?: return errorJson(entryRes.errorCode, entryRes.message)
        val stream = backend.openInputStream(entry) ?: return errorJson("OPEN_FAILED", "Could not open file stream.")
        val safeLength = length.coerceIn(1, 262144)
        val safeOffset = offset.coerceAtLeast(0L)
        return stream.use { input ->
            skipFully(input, safeOffset)
            val output = ByteArrayOutputStream(safeLength)
            val buffer = ByteArray(minOf(32768, safeLength))
            var total = 0
            while (total < safeLength) {
                val count = input.read(buffer, 0, minOf(buffer.size, safeLength - total))
                if (count < 0) break
                output.write(buffer, 0, count)
                total += count
            }
            val bytes = output.toByteArray()
            JSONObject()
                .put("ok", true)
                .put("size", entry.sizeBytes)
                .put("length", bytes.size)
                .put("eof", bytes.isEmpty() || (entry.sizeBytes > 0 && safeOffset + bytes.size >= entry.sizeBytes) || bytes.size < safeLength)
                .put("data", Base64.encodeToString(bytes, Base64.NO_WRAP))
        }
    }

    private suspend fun renameDirectoryItemJson(relativePath: String, newName: String): JSONObject {
        val backendType = activeDirectoryBackend()
        val entryRes = repository.backendFor(backendType).resolve(relativePath, activeDirectoryVolumeId())
        val entry = entryRes.data ?: return errorJson(entryRes.errorCode, entryRes.message)
        val renamed = repository.rename(entry, newName)
        if (!renamed.ok || renamed.data == null) return errorJson(renamed.errorCode, renamed.message)
        return JSONObject()
            .put("ok", true)
            .put("path", renamed.data.relativePath)
            .put("name", renamed.data.name)
            .put("uri", renamed.data.absolutePathOrUri)
    }

    private suspend fun copyDirectoryItemJson(relativePath: String, destination: String, newName: String): JSONObject {
        val backendType = activeDirectoryBackend()
        val volumeId = activeDirectoryVolumeId()
        val entryRes = repository.backendFor(backendType).resolve(relativePath, volumeId)
        val entry = entryRes.data ?: return errorJson(entryRes.errorCode, entryRes.message)
        val copied = repository.backendFor(backendType).copy(entry, destination, volumeId, newName.takeIf { it.isNotBlank() })
        if (!copied.ok || copied.data == null) return errorJson(copied.errorCode, copied.message)
        return JSONObject().put("ok", true).put("path", copied.data.relativePath).put("name", copied.data.name)
    }

    private suspend fun moveDirectoryItemJson(relativePath: String, destination: String): JSONObject {
        val backendType = activeDirectoryBackend()
        val volumeId = activeDirectoryVolumeId()
        val entryRes = repository.backendFor(backendType).resolve(relativePath, volumeId)
        val entry = entryRes.data ?: return errorJson(entryRes.errorCode, entryRes.message)
        val moved = repository.move(entry, backendType, destination, volumeId)
        if (!moved.ok || moved.data == null) return errorJson(moved.errorCode, moved.message)
        return JSONObject().put("ok", true).put("path", moved.data.relativePath).put("name", moved.data.name)
    }

    private suspend fun openExternalJson(relativePath: String, share: Boolean): JSONObject {
        val backendType = activeDirectoryBackend()
        val entryRes = repository.backendFor(backendType).resolve(relativePath, activeDirectoryVolumeId())
        val entry = entryRes.data ?: return errorJson(entryRes.errorCode, entryRes.message)
        val intent = repository.buildExternalIntent(entry, share)
            ?: return errorJson("OPEN_EXTERNAL_FAILED", "No shareable URI available.")
        withContext(Dispatchers.Main) {
            startActivity(Intent.createChooser(intent, if (share) "Share file" else "Open with"))
        }
        return JSONObject().put("ok", true)
    }

    private suspend fun scanMediaJson(): JSONObject {
        if (!repository.hasMediaPermission() && !repository.hasAllFilesAccess()) {
            return errorJson("MEDIA_PERMISSION_REQUIRED", "Allow media access to browse device media.")
        }
        val res = repository.mediaStore.list("", "media")
        if (!res.ok) return errorJson(res.errorCode, res.message)
        val rows = JSONArray()
        res.data.orEmpty().forEach { item ->
            rows.put(
                JSONObject()
                    .put("id", item.id)
                    .put("name", item.name)
                    .put("mime", item.mimeType)
                    .put("size", item.sizeBytes)
                    .put("path", item.relativePath)
                    .put("mediaType", item.mediaType)
            )
        }
        return JSONObject().put("ok", true).put("count", rows.length()).put("items", rows)
    }

    private fun showHtmlGraphSheet() {
        val graph = htmlGraph
        if (graph == null) {
            Toast.makeText(this, "Dependency scan is still finishing…", Toast.LENGTH_SHORT).show()
            return
        }
        val dialog = BottomSheetDialog(this)
        val scroll = ScrollView(this)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(24))
            setBackgroundColor(ContextCompat.getColor(context, R.color.replay_surface_elevated))
        }
        body.addView(TextView(this).apply {
            text = "Offline HTML Reinterpretation Report"
            textSize = 17f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.replay_text_primary))
        })
        body.addView(TextView(this).apply {
            text = "Served directly under https://replay-files.invalid with zero HTTP server."
            textSize = 12.5f
            setTextColor(ContextCompat.getColor(context, R.color.replay_accent))
            setPadding(0, dp(4), 0, dp(12))
        })

        fun section(title: String, items: List<String>, colorRes: Int = R.color.replay_text_secondary) {
            if (items.isEmpty()) return
            body.addView(TextView(this).apply {
                text = "$title (${items.size})"
                textSize = 13.5f
                setTypeface(Typeface.DEFAULT_BOLD)
                setTextColor(ContextCompat.getColor(context, R.color.replay_text_primary))
                setPadding(0, dp(10), 0, dp(4))
            })
            items.take(40).forEach { line ->
                body.addView(TextView(this).apply {
                    text = "• $line"
                    textSize = 12f
                    setTextColor(ContextCompat.getColor(context, colorRes))
                    setPadding(dp(4), dp(2), 0, dp(2))
                })
            }
            if (items.size > 40) {
                body.addView(TextView(this).apply {
                    text = "… and ${items.size - 40} more"
                    textSize = 12f
                    setTextColor(ContextCompat.getColor(context, R.color.replay_text_muted))
                })
            }
        }

        section("HTML Pages", graph.pages)
        section("ES Modules", graph.modules)
        section("Classic Scripts", graph.scripts)
        section("Stylesheets", graph.styles)
        section("WASM / Data / 3D Assets", graph.wasmAndData)
        section("Local Media & Fonts", graph.media)
        section("Missing Local References", graph.missingRefs, R.color.replay_warning)
        section("Blocked External URLs", graph.externalRefs, R.color.replay_danger)
        section("Scanner Notes", graph.warnings, R.color.replay_warning)

        scroll.addView(body)
        dialog.setContentView(scroll)
        dialog.show()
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

    private fun errorJson(code: String, message: String): JSONObject =
        JSONObject().put("ok", false).put("error", code).put("message", message)

    override fun onDestroy() {
        if (::webView.isInitialized) {
            fileChooserCallback?.onReceiveValue(null)
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.destroy()
        }
        super.onDestroy()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
