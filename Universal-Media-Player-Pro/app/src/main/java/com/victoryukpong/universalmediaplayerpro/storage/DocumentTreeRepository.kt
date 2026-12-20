package com.victoryukpong.universalmediaplayerpro.storage

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile

class DocumentTreeRepository(private val context: Context) {
    private val prefs = context.getSharedPreferences("ump_pro_storage", Context.MODE_PRIVATE)

    fun saveTree(uri: Uri) {
        prefs.edit().putString("tree_uri", uri.toString()).apply()
    }

    fun savedTreeUri(): Uri? = prefs.getString("tree_uri", null)?.let(Uri::parse)

    fun savedTreeLabel(): String? = savedTreeUri()?.let(::displayName)

    fun displayName(uri: Uri): String? =
        DocumentFile.fromTreeUri(context, uri)?.name ?: DocumentFile.fromSingleUri(context, uri)?.name

    fun root(): DocumentFile? = savedTreeUri()?.let { DocumentFile.fromTreeUri(context, it) }

    /**
     * Starter enumerator only. Replace with cursor-based DocumentsContract paging for very
     * large trees; never call this recursively across the entire device filesystem.
     */
    fun listImmediateChildren(): List<DocumentFile> = root()?.listFiles()?.toList().orEmpty()

    fun openRead(uri: Uri) = context.contentResolver.openInputStream(uri)
        ?: throw IllegalStateException("The selected document provider could not open this file.")
}
