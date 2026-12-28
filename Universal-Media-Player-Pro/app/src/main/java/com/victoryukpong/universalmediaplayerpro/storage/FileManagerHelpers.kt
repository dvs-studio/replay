package com.victoryukpong.universalmediaplayerpro.storage

import com.victoryukpong.universalmediaplayerpro.model.BrowserFilter
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import com.victoryukpong.universalmediaplayerpro.model.MediaKind
import com.victoryukpong.universalmediaplayerpro.model.SidecarMatchResult
import com.victoryukpong.universalmediaplayerpro.model.SortField
import com.victoryukpong.universalmediaplayerpro.model.SortOrder
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow

/**
 * Pure JVM helpers for file sorting, filtering, safe naming, sidecar matching and formatting.
 */
object FileManagerHelpers {
    fun filterAndSort(
        items: List<FileEntry>,
        query: String,
        filter: BrowserFilter,
        sortField: SortField,
        sortOrder: SortOrder,
        hideMaterialSidecars: Boolean = true
    ): List<FileEntry> {
        val needle = query.trim().lowercase(Locale.ROOT)
        val filtered = items.filter { entry ->
            if (hideMaterialSidecars && entry.kind == MediaKind.MATERIAL_SIDECAR) return@filter false
            val matchesFilter = when (filter) {
                BrowserFilter.ALL -> true
                BrowserFilter.IMAGES -> entry.isDirectory || entry.kind == MediaKind.IMAGE || entry.kind == MediaKind.ANIMATED_IMAGE
                BrowserFilter.VIDEO -> entry.isDirectory || entry.kind == MediaKind.VIDEO
                BrowserFilter.AUDIO -> entry.isDirectory || entry.kind == MediaKind.AUDIO
                BrowserFilter.MODELS -> entry.isDirectory || entry.kind == MediaKind.MODEL_3D
                BrowserFilter.DOCUMENTS -> entry.isDirectory || entry.kind == MediaKind.HTML || entry.kind == MediaKind.TEXT
            }
            val matchesQuery = needle.isEmpty() || entry.displayName.lowercase(Locale.ROOT).contains(needle)
            matchesFilter && matchesQuery
        }
        val comparator = Comparator<FileEntry> { a, b ->
            // Always keep folders grouped ahead of files.
            if (a.isDirectory != b.isDirectory) return@Comparator if (a.isDirectory) -1 else 1
            val raw = when (sortField) {
                SortField.NAME -> a.displayName.lowercase(Locale.ROOT).compareTo(b.displayName.lowercase(Locale.ROOT))
                SortField.DATE -> a.lastModifiedMs.compareTo(b.lastModifiedMs)
                SortField.CREATED -> a.createdMs.takeIf { it > 0 }.let { it ?: a.lastModifiedMs }
                    .compareTo(b.createdMs.takeIf { it > 0 } ?: b.lastModifiedMs)
                SortField.SIZE -> a.sizeBytes.compareTo(b.sizeBytes)
                SortField.TYPE -> a.extension.compareTo(b.extension).takeIf { it != 0 }
                    ?: a.displayName.lowercase(Locale.ROOT).compareTo(b.displayName.lowercase(Locale.ROOT))
            }
            if (sortOrder == SortOrder.DESC) -raw else raw
        }
        return filtered.sortedWith(comparator)
    }

    fun isSafeFileName(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed == "." || trimmed == "..") return false
        if (trimmed.contains('/') || trimmed.contains('\\') || trimmed.contains('\u0000')) return false
        return true
    }

    /**
     * Strict sidecar matcher for OBJ/MTL/3D textures:
     * 1) Explicit normalized relative reference / exact filename match first.
     * 2) Basename match ignoring extension only when unambiguous.
     * 3) Reports ambiguity instead of silently picking an arbitrary texture.
     */
    fun matchSidecar(reference: String, candidates: List<FileEntry>): SidecarMatchResult {
        val nameMatch = matchSidecarName(reference, candidates.map { it.displayName })
        if (nameMatch.exactMatches.size == 1) {
            val hit = candidates.first { it.displayName == nameMatch.exactMatches[0] }
            return SidecarMatchResult(hit.uri, hit.displayName, "Exact filename match")
        }
        if (nameMatch.exactMatches.size > 1) {
            val hits = candidates.filter { it.displayName in nameMatch.exactMatches }
            return SidecarMatchResult(matchReason = "Multiple exact matches found", ambiguousCandidates = hits)
        }
        if (nameMatch.baseMatches.size == 1) {
            val hit = candidates.first { it.displayName == nameMatch.baseMatches[0] }
            return SidecarMatchResult(hit.uri, hit.displayName, "Basename match")
        }
        if (nameMatch.baseMatches.size > 1) {
            val hits = candidates.filter { it.displayName in nameMatch.baseMatches }
            return SidecarMatchResult(matchReason = "Ambiguous basename match", ambiguousCandidates = hits)
        }
        return SidecarMatchResult(matchReason = nameMatch.reason)
    }

    data class SidecarNameMatch(
        val exactMatches: List<String> = emptyList(),
        val baseMatches: List<String> = emptyList(),
        val reason: String = ""
    )

    fun matchSidecarName(reference: String, candidateNames: List<String>): SidecarNameMatch {
        val normalizedRef = reference.trim()
            .replace('\\', '/')
            .trimStart('/')
            .substringAfterLast('/')
            .lowercase(Locale.ROOT)
        if (normalizedRef.isEmpty()) return SidecarNameMatch(reason = "Empty reference")

        val exact = candidateNames.filter { it.lowercase(Locale.ROOT) == normalizedRef }
        if (exact.isNotEmpty()) return SidecarNameMatch(exactMatches = exact, reason = "Exact filename match")

        val refBase = normalizedRef.substringBeforeLast('.')
        if (refBase.isNotEmpty()) {
            val byBase = candidateNames.filter {
                it.substringBeforeLast('.').lowercase(Locale.ROOT) == refBase
            }
            if (byBase.isNotEmpty()) return SidecarNameMatch(baseMatches = byBase, reason = "Basename match")
        }
        return SidecarNameMatch(reason = "No matching file in selection")
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "Unknown"
        if (bytes < 1024L) return "$bytes B"
        val unit = 1024.0
        val exp = (ln(bytes.toDouble()) / ln(unit)).toInt().coerceAtMost(4)
        val suffix = "KMGT"[exp - 1]
        return String.format(Locale.US, "%.1f %sB", bytes / unit.pow(exp.toDouble()), suffix)
    }

    fun formatDuration(durationMs: Long): String {
        if (durationMs <= 0L) return "0:00"
        val totalSeconds = durationMs / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }
}
