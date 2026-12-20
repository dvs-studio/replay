package com.victoryukpong.universalmediaplayerpro.server

import android.content.Context
import java.security.SecureRandom

/**
 * Fail-closed controller. This starter does not ship an Apache Android binary yet.
 * Do not substitute another server and call it Apache. M6 must build and verify httpd,
 * APR and APR-util for Android before enabling this controller.
 */
class ApacheHttpdController(private val context: Context) {
    data class StartResult(val started: Boolean, val message: String, val url: String? = null)

    fun createSessionToken(): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun startSelectedProject(treeUri: String, relativeHtmlPath: String): StartResult {
        if (treeUri.isBlank() || relativeHtmlPath.isBlank()) {
            return StartResult(false, "Choose a site folder and an HTML entry file first.")
        }
        return StartResult(false, "Apache httpd for Android is not integrated yet. The server remains disabled rather than starting a substitute.")
    }

    fun stop(): StartResult = StartResult(true, "Local server stopped.")
}
