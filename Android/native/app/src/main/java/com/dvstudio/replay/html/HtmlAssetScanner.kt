package com.dvstudio.replay.html

import com.dvstudio.replay.model.FileEntry
import com.dvstudio.replay.model.HtmlAssetGraph
import com.dvstudio.replay.model.StorageBackendType
import com.dvstudio.replay.storage.MimeSupport
import com.dvstudio.replay.storage.StorageRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.ArrayDeque
import java.util.Locale

/**
 * Serverless recursive local dependency scanner and offline manifest builder for HTML projects.
 *
 * Parses `<script>`, `<link>`, `<img>`, `<video>`, `<audio>`, `<source>`, `<iframe>`, `<a>` local pages,
 * CSS `url(...)` / `@import`, ESM `import ... from '...'` / dynamic `import(...)`, `fetch(...)`, and
 * `.gltf` external `.bin`/texture/KTX2 URIs cleanly without starting any local HTTP server.
 */
class HtmlAssetScanner(private val repository: StorageRepository) {

    companion object {
        private const val MAX_SCANNED_TEXT_BYTES = 1024 * 1024
        private const val MAX_GRAPH_FILES = 160
        private const val MAX_HTML_DEPTH = 5
    }

    private val attrRegex = Regex(
        """(?is)\b(?:src|href|poster|data)\s*=\s*(?:"([^"]+)"|'([^']+)'|([^\s>"']+))"""
    )
    private val srcsetRegex = Regex("""(?is)\bsrcset\s*=\s*(?:"([^"]+)"|'([^']+)')""")
    private val cssUrlRegex = Regex("""(?is)url\(\s*(?:"([^"]+)"|'([^']+)'|([^)"'\s]+))\s*\)""")
    private val cssImportRegex = Regex("""(?is)@import\s+(?:"([^"]+)"|'([^']+)')""")
    private val jsImportRegex = Regex(
        """(?m)(?:\bimport\s+(?:[^'"]+?\s+from\s+)?|\bexport\s+[^'"]+?\s+from\s+|\bimport\s*\(|\bfetch\s*\(|\bWorker\s*\(\s*new\s+URL\s*\()\s*["']([^"']+)["']"""
    )
    private val assetStringRegex = Regex(
        """["']([A-Za-z0-9_./-]+\.(?:wasm|json|bin|glb|gltf|ktx2|fbx|obj|mtl|png|jpe?g|webp|avif|svg|mp3|ogg|wav|mp4|webm|woff2?|ttf|otf))["']""",
        RegexOption.IGNORE_CASE
    )
    private val gltfUriRegex = Regex(""""uri"\s*:\s*"([^"]+)"""")

    suspend fun scan(entry: FileEntry): HtmlAssetGraph = withContext(Dispatchers.IO) {
        val entryRel = MimeSupport.sanitizeRelativePath(entry.relativePath) ?: entry.relativePath.trim('/')
        val projectRootDir = entryRel.substringBeforeLast('/', "")

        val visited = linkedSetOf<String>()
        val pages = linkedSetOf<String>()
        val scripts = linkedSetOf<String>()
        val modules = linkedSetOf<String>()
        val styles = linkedSetOf<String>()
        val media = linkedSetOf<String>()
        val wasmAndData = linkedSetOf<String>()
        val missingRefs = linkedSetOf<String>()
        val externalRefs = linkedSetOf<String>()
        val warnings = linkedSetOf<String>()

        val queue = ArrayDeque<ScanNode>()
        queue.add(ScanNode(entryRel, "html", 0))

        while (queue.isNotEmpty() && visited.size < MAX_GRAPH_FILES) {
            val current = queue.removeFirst()
            if (!visited.add(current.relPath)) continue

            val text = readTextBounded(entry.backend, entry.volumeId, current.relPath)
            if (text == null) {
                if (current.relPath == entryRel) {
                    warnings += "Entry HTML file could not be read from storage."
                }
                continue
            }

            when (current.kind) {
                "html" -> {
                    pages += current.relPath
                    val refs = extractHtmlReferences(text)
                    refs.forEach { (ref, hint) ->
                        classifyAndEnqueue(
                            ref = ref,
                            hint = hint,
                            fromFileRel = current.relPath,
                            projectRootDir = projectRootDir,
                            backend = entry.backend,
                            volumeId = entry.volumeId,
                            depth = current.depth,
                            queue = queue,
                            visited = visited,
                            scripts = scripts,
                            modules = modules,
                            styles = styles,
                            media = media,
                            wasmAndData = wasmAndData,
                            missingRefs = missingRefs,
                            externalRefs = externalRefs
                        )
                    }
                    // Scan inline <style> blocks
                    extractInlineBlocks(text, "style").forEach { cssText ->
                        extractCssReferences(cssText).forEach { ref ->
                            classifyAndEnqueue(
                                ref = ref,
                                hint = "asset",
                                fromFileRel = current.relPath,
                                projectRootDir = projectRootDir,
                                backend = entry.backend,
                                volumeId = entry.volumeId,
                                depth = current.depth,
                                queue = queue,
                                visited = visited,
                                scripts = scripts,
                                modules = modules,
                                styles = styles,
                                media = media,
                                wasmAndData = wasmAndData,
                                missingRefs = missingRefs,
                                externalRefs = externalRefs
                            )
                        }
                    }
                    // Scan inline <script> blocks for module/wasm/fetch/glb local paths
                    extractInlineBlocks(text, "script").forEach { jsText ->
                        extractJsReferences(jsText).forEach { ref ->
                            classifyAndEnqueue(
                                ref = ref,
                                hint = "script-ref",
                                fromFileRel = current.relPath,
                                projectRootDir = projectRootDir,
                                backend = entry.backend,
                                volumeId = entry.volumeId,
                                depth = current.depth,
                                queue = queue,
                                visited = visited,
                                scripts = scripts,
                                modules = modules,
                                styles = styles,
                                media = media,
                                wasmAndData = wasmAndData,
                                missingRefs = missingRefs,
                                externalRefs = externalRefs
                            )
                        }
                    }
                }

                "css" -> {
                    styles += current.relPath
                    extractCssReferences(text).forEach { ref ->
                        classifyAndEnqueue(
                            ref = ref,
                            hint = if (ref.lowercase(Locale.ROOT).endsWith(".css")) "css" else "asset",
                            fromFileRel = current.relPath,
                            projectRootDir = projectRootDir,
                            backend = entry.backend,
                            volumeId = entry.volumeId,
                            depth = current.depth,
                            queue = queue,
                            visited = visited,
                            scripts = scripts,
                            modules = modules,
                            styles = styles,
                            media = media,
                            wasmAndData = wasmAndData,
                            missingRefs = missingRefs,
                            externalRefs = externalRefs
                        )
                    }
                }

                "js", "module" -> {
                    if (current.kind == "module") modules += current.relPath else scripts += current.relPath
                    extractJsReferences(text).forEach { ref ->
                        classifyAndEnqueue(
                            ref = ref,
                            hint = if (current.kind == "module") "module" else "script-ref",
                            fromFileRel = current.relPath,
                            projectRootDir = projectRootDir,
                            backend = entry.backend,
                            volumeId = entry.volumeId,
                            depth = current.depth,
                            queue = queue,
                            visited = visited,
                            scripts = scripts,
                            modules = modules,
                            styles = styles,
                            media = media,
                            wasmAndData = wasmAndData,
                            missingRefs = missingRefs,
                            externalRefs = externalRefs
                        )
                    }
                }

                "gltf" -> {
                    wasmAndData += current.relPath
                    gltfUriRegex.findAll(text).forEach { m ->
                        val ref = m.groupValues[1]
                        classifyAndEnqueue(
                            ref = ref,
                            hint = "asset",
                            fromFileRel = current.relPath,
                            projectRootDir = projectRootDir,
                            backend = entry.backend,
                            volumeId = entry.volumeId,
                            depth = current.depth,
                            queue = queue,
                            visited = visited,
                            scripts = scripts,
                            modules = modules,
                            styles = styles,
                            media = media,
                            wasmAndData = wasmAndData,
                            missingRefs = missingRefs,
                            externalRefs = externalRefs
                        )
                    }
                }
            }
        }

        if (visited.size >= MAX_GRAPH_FILES) {
            warnings += "Project dependency scan reached the $MAX_GRAPH_FILES-file safety cap."
        }
        if (externalRefs.isNotEmpty()) {
            warnings += "${externalRefs.size} external network URL(s) detected; blocked offline by local sandbox CSP."
        }
        if (missingRefs.isNotEmpty()) {
            warnings += "${missingRefs.size} referenced local asset(s) were not found in storage."
        }
        if (entry.backend == StorageBackendType.SAF_TREE && projectRootDir.isNotEmpty()) {
            warnings += "Tip: If you granted only this file via picker instead of All Files Access, companion subfolder scripts require selecting the parent folder or granting All Files Access."
        }

        HtmlAssetGraph(
            entryPath = entryRel,
            rootDirectoryPath = projectRootDir,
            backend = entry.backend,
            volumeId = entry.volumeId,
            pages = pages.toList(),
            scripts = scripts.toList(),
            modules = modules.toList(),
            styles = styles.toList(),
            media = media.toList(),
            wasmAndData = wasmAndData.toList(),
            missingRefs = missingRefs.toList(),
            externalRefs = externalRefs.toList(),
            warnings = warnings.toList()
        )
    }

    private suspend fun classifyAndEnqueue(
        ref: String,
        hint: String,
        fromFileRel: String,
        projectRootDir: String,
        backend: StorageBackendType,
        volumeId: String,
        depth: Int,
        queue: ArrayDeque<ScanNode>,
        visited: Set<String>,
        scripts: MutableSet<String>,
        modules: MutableSet<String>,
        styles: MutableSet<String>,
        media: MutableSet<String>,
        wasmAndData: MutableSet<String>,
        missingRefs: MutableSet<String>,
        externalRefs: MutableSet<String>
    ) {
        val clean = ref.trim()
        if (clean.isEmpty() ||
            clean.startsWith("#") ||
            clean.startsWith("data:", ignoreCase = true) ||
            clean.startsWith("blob:", ignoreCase = true) ||
            clean.startsWith("javascript:", ignoreCase = true) ||
            clean.startsWith("mailto:", ignoreCase = true) ||
            clean.startsWith("tel:", ignoreCase = true) ||
            clean.startsWith("about:", ignoreCase = true)
        ) return

        if (clean.startsWith("http://", ignoreCase = true) ||
            clean.startsWith("https://", ignoreCase = true) ||
            clean.startsWith("//")
        ) {
            externalRefs += clean
            return
        }

        val resolved = resolveLocalRelativePath(fromFileRel, projectRootDir, clean)
        if (resolved == null) {
            missingRefs += clean
            return
        }

        val resolvedEntry = repository.backendFor(backend).resolve(resolved, volumeId)
        if (!resolvedEntry.ok || resolvedEntry.data == null || resolvedEntry.data.isDirectory) {
            missingRefs += clean
            return
        }

        val ext = MimeSupport.extensionOf(resolved)
        when {
            ext in setOf("html", "htm", "xhtml") -> {
                if (depth < MAX_HTML_DEPTH && resolved !in visited) {
                    queue.add(ScanNode(resolved, "html", depth + 1))
                }
            }
            ext == "css" -> {
                styles += resolved
                if (resolved !in visited) {
                    queue.add(ScanNode(resolved, "css", depth + 1))
                }
            }
            ext in setOf("js", "mjs", "cjs") -> {
                val kind = if (hint == "module" || ext == "mjs") "module" else "js"
                if (kind == "module") modules += resolved else scripts += resolved
                if (resolved !in visited) {
                    queue.add(ScanNode(resolved, kind, depth + 1))
                }
            }
            ext == "gltf" -> {
                wasmAndData += resolved
                if (resolved !in visited) {
                    queue.add(ScanNode(resolved, "gltf", depth + 1))
                }
            }
            ext in setOf("wasm", "json", "bin", "glb", "ktx2", "fbx", "obj", "mtl", "stl", "ply", "3ds", "lwo", "lwo2", "bvh") -> {
                wasmAndData += resolved
            }
            else -> {
                media += resolved
            }
        }
    }

    private data class ScanNode(val relPath: String, val kind: String, val depth: Int)

    private suspend fun readTextBounded(
        backend: StorageBackendType,
        volumeId: String,
        relativePath: String
    ): String? {
        val resolved = repository.backendFor(backend).resolve(relativePath, volumeId)
        val entry = resolved.data ?: return null
        if (entry.isDirectory || entry.sizeBytes > MAX_SCANNED_TEXT_BYTES * 2L) return null
        val stream = repository.backendFor(backend).openInputStream(entry) ?: return null
        return stream.use { input ->
            val buf = ByteArray(MAX_SCANNED_TEXT_BYTES)
            var total = 0
            while (total < buf.size) {
                val read = input.read(buf, total, buf.size - total)
                if (read < 0) break
                total += read
            }
            String(buf, 0, total, Charsets.UTF_8)
        }
    }

    fun resolveLocalRelativePath(fromFileRel: String, projectRootDir: String, rawRef: String): String? {
        val noHash = rawRef.substringBefore('#').substringBefore('?').trim()
        if (noHash.isEmpty() || noHash.contains('\\') || noHash.contains('\u0000')) return null
        val baseParts = if (noHash.startsWith("/")) {
            projectRootDir.split('/').filter { it.isNotEmpty() }.toMutableList()
        } else {
            val dir = fromFileRel.substringBeforeLast('/', "")
            dir.split('/').filter { it.isNotEmpty() }.toMutableList()
        }
        val relSegments = noHash.trimStart('/').split('/')
        for (seg in relSegments) {
            when (seg) {
                "", "." -> Unit
                ".." -> {
                    if (baseParts.isEmpty()) return null
                    baseParts.removeAt(baseParts.lastIndex)
                }
                else -> baseParts.add(seg)
            }
        }
        return baseParts.joinToString("/")
    }

    private fun extractHtmlReferences(html: String): List<Pair<String, String>> {
        val results = mutableListOf<Pair<String, String>>()
        attrRegex.findAll(html).forEach { match ->
            val raw = match.groupValues[1].ifEmpty { match.groupValues[2].ifEmpty { match.groupValues[3] } }
            val fullTag = html.substring(maxOf(0, match.range.first - 80), match.range.first).lowercase(Locale.ROOT)
            val hint = when {
                "type=\"module\"" in fullTag || "type='module'" in fullTag -> "module"
                "<script" in fullTag -> "js"
                "stylesheet" in fullTag -> "css"
                else -> "asset"
            }
            if (raw.isNotBlank()) results += raw to hint
        }
        srcsetRegex.findAll(html).forEach { match ->
            val srcset = match.groupValues[1].ifEmpty { match.groupValues[2] }
            srcset.split(',').forEach { candidate ->
                val url = candidate.trim().substringBefore(' ').trim()
                if (url.isNotBlank()) results += url to "asset"
            }
        }
        return results
    }

    private fun extractInlineBlocks(html: String, tagName: String): List<String> {
        val pattern = Regex("""(?is)<$tagName\b(?![^>]*\bsrc\s*=)[^>]*>(.*?)</$tagName>""")
        return pattern.findAll(html).map { it.groupValues[1] }.toList()
    }

    private fun extractCssReferences(css: String): List<String> {
        val out = mutableListOf<String>()
        cssImportRegex.findAll(css).forEach { m ->
            val v = m.groupValues[1].ifEmpty { m.groupValues[2] }
            if (v.isNotBlank()) out += v
        }
        cssUrlRegex.findAll(css).forEach { m ->
            val v = m.groupValues[1].ifEmpty { m.groupValues[2].ifEmpty { m.groupValues[3] } }
            if (v.isNotBlank()) out += v
        }
        return out
    }

    private fun extractJsReferences(js: String): List<String> {
        val out = mutableListOf<String>()
        jsImportRegex.findAll(js).forEach { m ->
            val v = m.groupValues[1]
            if (v.isNotBlank()) out += v
        }
        assetStringRegex.findAll(js).forEach { m ->
            val v = m.groupValues[1]
            if (v.isNotBlank()) out += v
        }
        return out
    }
}
