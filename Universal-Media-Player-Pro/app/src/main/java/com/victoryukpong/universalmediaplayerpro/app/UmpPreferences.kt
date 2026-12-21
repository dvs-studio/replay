package com.victoryukpong.universalmediaplayerpro.app

import android.content.Context
import com.victoryukpong.universalmediaplayerpro.model.SortField
import com.victoryukpong.universalmediaplayerpro.model.SortOrder
import com.victoryukpong.universalmediaplayerpro.model.ViewMode
import com.victoryukpong.universalmediaplayerpro.ui.theme.ThemeMode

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

    fun favorites(): Set<String> = prefs.getStringSet("favorite_uris", emptySet()).orEmpty().toSet()

    fun toggleFavorite(uriString: String): Set<String> {
        val next = favorites().toMutableSet()
        if (!next.add(uriString)) next.remove(uriString)
        prefs.edit().putStringSet("favorite_uris", next).apply()
        return next
    }
}
