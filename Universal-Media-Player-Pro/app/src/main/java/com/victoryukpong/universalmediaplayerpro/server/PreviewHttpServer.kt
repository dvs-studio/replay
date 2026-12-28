package com.victoryukpong.universalmediaplayerpro.server

import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * Small read-only server for previewing one local page in another browser. It is not Apache.
 * Loopback only, GET/HEAD only. A browser must first present the session key (in the address the
 * app hands out); it then holds it as a cookie, so the page's own relative and absolute links work.
 */
class PreviewHttpServer(
    private val entryName: String,
    /** Returns the content of a path relative to the page folder, or null when it does not exist. */
    private val open: (String) -> InputStream?,
    private val mimeOf: (String) -> String,
    preferredPort: Int = 8080
) {
    private val key = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    private val loopback = InetAddress.getByName("127.0.0.1")
    // Android apps may not listen below port 1024, so port 80 is not possible.
    private val socket: ServerSocket =
        runCatching { ServerSocket(preferredPort, 16, loopback) }.getOrElse { ServerSocket(0, 16, loopback) }
    private val workers = Executors.newFixedThreadPool(6)

    val port: Int get() = socket.localPort
    val url: String get() = "http://localhost:$port/${encodePath(entryName)}?key=$key"

    init {
        thread(name = "ump-preview-server", isDaemon = true) {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: continue
                runCatching { workers.execute { serve(client) } }.onFailure { client.close() }
            }
        }
    }

    fun stop() {
        runCatching { socket.close() }
        workers.shutdownNow()
    }

    private fun serve(client: Socket) {
        runCatching {
            client.use {
                it.soTimeout = 10_000
                val input = it.getInputStream().buffered()
                val request = readLine(input)?.split(' ') ?: return
                val headers = HashMap<String, String>()
                while (true) {
                    val line = readLine(input) ?: return
                    if (line.isEmpty()) break
                    if (headers.size >= 100) return
                    val colon = line.indexOf(':')
                    if (colon > 0) headers[line.substring(0, colon).lowercase()] = line.substring(colon + 1).trim()
                }
                if (request.size < 3) return reply(it, "400 Bad Request")
                val (method, target) = request
                if (method != "GET" && method != "HEAD") return reply(it, "405 Method Not Allowed")
                // Refuse other host names, so a website cannot reach this server by rebinding its DNS.
                val host = headers["host"].orEmpty().substringBefore(':').lowercase()
                if (host != "localhost" && host != "127.0.0.1") return reply(it, "403 Forbidden")

                val rawPath = target.substringBefore('?')
                if (target.substringAfter('?', "").split('&').contains("key=$key")) {
                    // Drop the key from the address so the page never sees it.
                    return reply(
                        it, "302 Found",
                        "Location: /${rawPath.trimStart('/')}\r\n" +
                            "Set-Cookie: $COOKIE$port=$key; Path=/; HttpOnly; SameSite=Lax\r\n"
                    )
                }
                val cookies = headers["cookie"].orEmpty().split(';').map { c -> c.trim() }
                if ("$COOKIE$port=$key" !in cookies) return reply(it, "403 Forbidden")

                var path = URLDecoder.decode(rawPath.replace("+", "%2B"), "UTF-8").trimStart('/')
                if (path.isEmpty()) path = entryName else if (path.endsWith('/')) path += "index.html"
                if (path.split('/', '\\').any { part -> part == ".." }) return reply(it, "404 Not Found")
                val content = runCatching { open(path) }.getOrNull() ?: return reply(it, "404 Not Found")
                content.use { stream ->
                    val type = mimeOf(path)
                    val charset = if (type.startsWith("text/")) "; charset=utf-8" else ""
                    val output = it.getOutputStream()
                    output.write(
                        ("HTTP/1.1 200 OK\r\nContent-Type: $type$charset\r\nCache-Control: no-store\r\n" +
                            "Connection: close\r\n\r\n").toByteArray()
                    )
                    if (method == "GET") stream.copyTo(output)
                    output.flush()
                }
            }
        }
    }

    private fun readLine(input: InputStream): String? {
        val line = StringBuilder()
        while (line.length <= 8192) {
            val byte = input.read()
            if (byte < 0) return null
            if (byte == '\n'.code) return line.toString().trimEnd('\r')
            line.append(byte.toChar())
        }
        return null
    }

    private fun reply(client: Socket, status: String, extra: String = "") {
        client.getOutputStream().apply {
            write("HTTP/1.1 $status\r\n${extra}Content-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            flush()
        }
    }

    private fun encodePath(path: String): String =
        path.toByteArray(Charsets.UTF_8).joinToString("") {
            val c = it.toInt().toChar()
            if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-._~/") c.toString()
            else "%%%02X".format(it.toInt() and 0xFF)
        }

    private companion object {
        const val COOKIE = "ump_preview_"
    }
}
