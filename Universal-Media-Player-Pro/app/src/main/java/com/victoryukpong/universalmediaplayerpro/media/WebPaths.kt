package com.victoryukpong.universalmediaplayerpro.media

import java.io.File

/** Pure path and address rules for the built-in web viewer. */
object WebPaths {
    /** Resolves a page-relative path inside [root]; null when it escapes the folder or is not a file. */
    fun resolveInside(root: File, relative: String): File? {
        val base = root.canonicalFile
        val target = File(base, relative.trimStart('/')).canonicalFile
        val prefix = base.path.trimEnd(File.separatorChar) + File.separator
        return target.takeIf { it.path.startsWith(prefix) && it.isFile }
    }

    /** Turns what the user typed into a web address, or null when it cannot be one. */
    fun toWebAddress(typed: String): String? {
        val text = typed.trim()
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        val lower = text.lowercase()
        if (lower.startsWith("https://") || lower.startsWith("http://")) return text
        if ("://" in text || lower.startsWith("javascript:") || lower.startsWith("data:")) return null
        if (lower.startsWith("localhost") || lower.startsWith("127.0.0.1")) return "http://$text"
        return if ('.' in text) "https://$text" else null
    }

    /** A saved address may contain {q}; the text in the address bar replaces it. */
    fun fillTemplate(template: String, text: String, encode: (String) -> String): String =
        template.replace("{q}", encode(text))
}
