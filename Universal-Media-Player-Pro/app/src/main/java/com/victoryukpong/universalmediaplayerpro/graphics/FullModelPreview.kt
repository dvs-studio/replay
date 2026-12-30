package com.victoryukpong.universalmediaplayerpro.graphics

import android.annotation.SuppressLint
import android.net.Uri
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import com.victoryukpong.universalmediaplayerpro.storage.DocumentTreeRepository
import java.io.ByteArrayInputStream

private const val MODEL_HOST = "model.ump.invalid"
private const val VIEWER_POLICY = "default-src 'none'; script-src 'self' 'wasm-unsafe-eval'; " +
    "style-src 'unsafe-inline'; img-src 'self' data: blob:; connect-src 'self' data: blob:; worker-src blob:"

/** Formats the bundled full-preview engine reads; anything else stays on the native renderer. */
internal val FULL_PREVIEW_EXTENSIONS =
    setOf("glb", "gltf", "fbx", "obj", "stl", "ply", "dae", "3ds", "lwo", "bvh")

/**
 * Full model preview: the bundled Three.js engine (assets/model-viewer, the engine family of the
 * Universal Media Player web app) with animation clips, skinning, morph targets and textures.
 * It is offline: only the engine, the opened model and files next to it can be requested,
 * and there is no JavaScript bridge into the app.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun FullModelPreview(
    uri: Uri,
    name: String,
    extension: String,
    entry: FileEntry?,
    documents: DocumentTreeRepository,
    onClose: () -> Unit
) {
    var failure by remember(uri) { mutableStateOf<String?>(null) }
    BackHandler(onBack = onClose)

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name, maxLines = 1, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = onClose) { Text("Fast preview") }
            }
            val message = failure
            if (message != null) {
                Text(message, Modifier.padding(16.dp))
            } else {
                AndroidView(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    factory = { context ->
                        WebView(context).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            settings.javaScriptEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            val sidecars = entry?.let { ModelSidecars(documents, it) }
                            val assets = context.applicationContext.assets
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest) = true

                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest
                                ): WebResourceResponse {
                                    val url = request.url
                                    val path = url.path.orEmpty()
                                    if (url.host != MODEL_HOST) return notFound()
                                    return runCatching {
                                        when {
                                            path == "/viewer/index.html" ->
                                                served("text/html", assets.open("model-viewer/index.html"))
                                            path == "/viewer/viewer.js" ->
                                                served("text/javascript", assets.open("model-viewer/viewer.js"))
                                            path.startsWith("/model/") -> {
                                                val relative = path.removePrefix("/model/")
                                                val source = if (relative == name) {
                                                    uri
                                                } else {
                                                    sidecars?.let {
                                                        synchronized(it) { it.find(Uri.encode(relative, "/")) }
                                                    }
                                                }
                                                if (source == null) notFound()
                                                else served(mimeForModelAsset(relative), documents.openRead(source))
                                            }
                                            else -> notFound()
                                        }
                                    }.getOrElse { notFound() }
                                }

                                // A very large model can kill the renderer; keep the app alive.
                                override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                                    failure = "The preview ran out of memory on this model. Use the fast preview."
                                    return true
                                }
                            }
                            loadUrl(
                                "https://$MODEL_HOST/viewer/index.html?file=${Uri.encode(name)}&ext=${Uri.encode(extension)}"
                            )
                        }
                    },
                    onRelease = { it.destroy() }
                )
            }
        }
    }
}

private fun served(mime: String, stream: java.io.InputStream) = WebResourceResponse(
    mime, "utf-8", 200, "OK", mapOf("Content-Security-Policy" to VIEWER_POLICY), stream
)

private fun notFound() =
    WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), ByteArrayInputStream(ByteArray(0)))

private fun mimeForModelAsset(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
    "glb" -> "model/gltf-binary"
    "gltf" -> "model/gltf+json"
    "png" -> "image/png"
    "jpg", "jpeg" -> "image/jpeg"
    "webp" -> "image/webp"
    "bmp" -> "image/bmp"
    "mtl", "obj", "ply", "bvh", "dae" -> "text/plain"
    "json" -> "application/json"
    "wasm" -> "application/wasm"
    else -> "application/octet-stream"
}
