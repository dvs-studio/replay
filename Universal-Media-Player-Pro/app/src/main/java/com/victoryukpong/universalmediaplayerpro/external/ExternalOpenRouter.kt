package com.victoryukpong.universalmediaplayerpro.external

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap

object ExternalOpenRouter {
    fun open(context: Context, uri: Uri, suppliedMime: String? = null): Result<Unit> = runCatching {
        val extension = uri.lastPathSegment?.substringAfterLast('.', "")?.lowercase().orEmpty()
        val mime = suppliedMime
            ?: context.contentResolver.getType(uri)
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
            ?: "*/*"
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try { context.startActivity(intent) }
        catch (e: ActivityNotFoundException) { throw IllegalStateException("No installed application can open this file type.", e) }
    }
}
