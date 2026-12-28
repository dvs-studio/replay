package com.victoryukpong.universalmediaplayerpro.app

import android.content.Context
import com.victoryukpong.universalmediaplayerpro.media.ClipPlan
import com.victoryukpong.universalmediaplayerpro.model.SortField
import com.victoryukpong.universalmediaplayerpro.model.SortOrder
import com.victoryukpong.universalmediaplayerpro.model.ViewMode
import com.victoryukpong.universalmediaplayerpro.ui.theme.ThemeMode

data class FolderView(val mode: ViewMode, val tileSize: Int, val sortField: SortField, val sortOrder: SortOrder)

class UmpPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("ump_pro_settings", Context.MODE_PRIVATE)

    var themeMode: ThemeMode
        get() = runCatching { ThemeMode.valueOf(prefs.getString("theme_mode", ThemeMode.DARK.name)!!) }.getOrDefault(ThemeMode.DARK)
        set(value) { prefs.edit().putString("theme_mode", value.name).apply() }

    var dynamicColor: Boolean
        get() = prefs.getBoolean("dynamic_color", false)
        set(value) { prefs.edit().putBoolean("dynamic_color", value).apply() }

    var animatedThumbnails: Boolean
        get() = prefs.getBoolean("animated_thumbnails", true)
        set(value) { prefs.edit().putBoolean("animated_thumbnails", value).apply() }

    var viewMode: ViewMode
        get() = runCatching { ViewMode.valueOf(prefs.getString("view_mode", ViewMode.GRID.name)!!) }.getOrDefault(ViewMode.GRID)
        set(value) { prefs.edit().putString("view_mode", value.name).apply() }

    var sortField: SortField
        get() = runCatching { SortField.valueOf(prefs.getString("sort_field", SortField.NAME.name)!!) }.getOrDefault(SortField.NAME)
        set(value) { prefs.edit().putString("sort_field", value.name).apply() }

    var sortOrder: SortOrder
        get() = runCatching { SortOrder.valueOf(prefs.getString("sort_order", SortOrder.ASC.name)!!) }.getOrDefault(SortOrder.ASC)
        set(value) { prefs.edit().putString("sort_order", value.name).apply() }

    /** Length and smoothness of the moving video tiles. */
    var previewSeconds: Int
        get() = prefs.getInt("preview_seconds", 3).coerceIn(ClipPlan.MIN_SECONDS, ClipPlan.MAX_SECONDS)
        set(value) { prefs.edit().putInt("preview_seconds", value).apply() }

    var previewFps: Int
        get() = prefs.getInt("preview_fps", 8).coerceIn(ClipPlan.MIN_FPS, ClipPlan.MAX_FPS)
        set(value) { prefs.edit().putInt("preview_fps", value).apply() }

    /** What the user last chose in [folder]; folders never visited follow the general settings. */
    fun folderView(folder: String): FolderView {
        val saved = prefs.getString("folder_view:$folder", null)?.split('|')
        return runCatching {
            FolderView(
                ViewMode.valueOf(saved!![0]), saved[1].toInt(),
                SortField.valueOf(saved[2]), SortOrder.valueOf(saved[3])
            )
        }.getOrElse { FolderView(viewMode, tileSize, sortField, sortOrder) }
    }

    fun saveFolderView(folder: String, view: FolderView) {
        viewMode = view.mode
        tileSize = view.tileSize
        sortField = view.sortField
        sortOrder = view.sortOrder
        prefs.edit().putString(
            "folder_view:$folder", "${view.mode}|${view.tileSize}|${view.sortField}|${view.sortOrder}"
        ).apply()
    }

    var tileSize: Int
        get() = prefs.getInt("tile_size", 132)
        set(value) { prefs.edit().putInt("tile_size", value).apply() }

    /** Files that were given an extension on trial and still await Keep or Undo. */
    var extensionTrials: Set<String>
        get() = prefs.getStringSet("extension_trials", emptySet()).orEmpty().toSet()
        set(value) { prefs.edit().putStringSet("extension_trials", value).apply() }

    fun favorites(): Set<String> = prefs.getStringSet("favorite_uris", emptySet()).orEmpty().toSet()

    fun toggleFavorite(uriString: String): Set<String> {
        val next = favorites().toMutableSet()
        if (!next.add(uriString)) next.remove(uriString)
        prefs.edit().putStringSet("favorite_uris", next).apply()
        return next
    }
}
