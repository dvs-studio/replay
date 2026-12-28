package com.victoryukpong.universalmediaplayerpro.server

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import java.io.InputStream

/** The one running browser-preview session. Started by the user, ended when the page is closed. */
object PreviewSession {
    private var server: PreviewHttpServer? = null

    /** Address to open while a session is running, otherwise null. Observable by Compose. */
    var url by mutableStateOf<String?>(null)
        private set

    fun start(
        context: Context,
        entryName: String,
        open: (String) -> InputStream?,
        mimeOf: (String) -> String
    ): String {
        url?.let { return it }
        val started = PreviewHttpServer(entryName, open, mimeOf)
        server = started
        url = started.url
        // The foreground service keeps the app alive while the other browser is in front.
        runCatching {
            ContextCompat.startForegroundService(context, Intent(context, PreviewServerService::class.java))
        }
        return started.url
    }

    fun stop(context: Context) {
        if (server == null) return
        server?.stop()
        server = null
        url = null
        context.stopService(Intent(context, PreviewServerService::class.java))
    }
}
