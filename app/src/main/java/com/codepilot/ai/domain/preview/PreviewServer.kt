package com.codepilot.ai.domain.preview

import com.codepilot.ai.core.PathSafety
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Loopback-only static file server for project preview (Phase 3).
 *
 * Deliberately pure Kotlin sockets: no Node/dev-server binary is assumed or
 * packaged, so this genuinely works on stock ARM32 Android for static web
 * projects (index.html + siblings). It serves files confined to the project
 * root via [PathSafety], binds only 127.0.0.1 on an ephemeral port, and is
 * stoppable. It is NOT a general web server: no POST handling, no ranges.
 */
class PreviewServer {

    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var rootDir: File? = null

    val isRunning: Boolean get() = running.get()
    var port: Int = 0
        private set
    val baseUrl: String get() = "http://127.0.0.1:$port/"

    /**
     * Start serving [root] (must contain index.html). Returns the base URL.
     * @throws IOException with a user-readable message on startup failure.
     */
    @Synchronized
    fun start(root: File): String {
        stopLocked()
        val index = File(root, "index.html")
        require(index.isFile) {
            "This project has no index.html at its root, so it cannot be previewed locally. " +
                "Static HTML/CSS/JS projects are supported; framework dev servers (Vite/React/etc.) " +
                "need the Remote (SSH) mode instead."
        }
        rootDir = root.canonicalFile
        val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        serverSocket = socket
        port = socket.localPort
        running.set(true)
        Thread({ acceptLoop(socket) }, "codepilot-preview").apply { isDaemon = true }.start()
        return baseUrl
    }

    @Synchronized
    fun stop() = stopLocked()

    private fun stopLocked() {
        running.set(false)
        try {
            serverSocket?.close()
        } catch (_: IOException) {
        }
        serverSocket = null
        rootDir = null
        port = 0
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (running.get()) {
            try {
                val client = socket.accept()
                Thread({ handle(client) }, "codepilot-preview-client").apply { isDaemon = true }.start()
            } catch (e: IOException) {
                if (!running.get()) break // closed by stop()
                // transient accept error: keep serving
            }
        }
    }

    private fun handle(client: Socket) {
        try {
            client.use { sock ->
                val input = sock.getInputStream()
                val output = sock.getOutputStream()
                val requestLine = readLine(input) ?: return
                val parts = requestLine.split(" ").filter { it.isNotEmpty() }
                // Drain headers (we only support GET).
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                }
                if (parts.size < 2 || parts[0] != "GET") {
                    writeResponse(output, 405, "text/plain", "Method not allowed: preview server is read-only (GET).".toByteArray())
                    return
                }
                val rawPath = parts[1].substringBefore('?')
                val decoded = try {
                    URLDecoder.decode(rawPath.removePrefix("/"), "UTF-8")
                } catch (e: Exception) {
                    writeResponse(output, 400, "text/plain", "Bad path.".toByteArray())
                    return
                }
                val root = rootDir ?: run {
                    writeResponse(output, 503, "text/plain", "Preview server is stopped.".toByteArray())
                    return
                }
                val relative = decoded.ifBlank { "index.html" }
                val target = try {
                    PathSafety.resolveWithin(root, relative)
                } catch (e: IOException) {
                    writeResponse(output, 403, "text/plain", "Forbidden: paths outside the project are not served.".toByteArray())
                    return
                }
                val file = when {
                    target.isDirectory -> File(target, "index.html")
                    else -> target
                }
                if (!file.isFile) {
                    writeResponse(
                        output, 404, "text/html",
                        ("<html><body style='font-family:sans-serif'><h2>Not found</h2>" +
                            "<p>${escapeHtml(relative)} does not exist in this project.</p></body></html>").toByteArray()
                    )
                    return
                }
                val mime = mimeType(file.name)
                val header = "HTTP/1.1 200 OK\r\nContent-Type: $mime\r\nContent-Length: ${file.length()}\r\n" +
                    "Cache-Control: no-store\r\nConnection: close\r\n\r\n"
                output.write(header.toByteArray(Charsets.US_ASCII))
                file.inputStream().use { it.copyTo(output) }
                output.flush()
            }
        } catch (_: Exception) {
            // Client went away mid-request; nothing to surface.
        }
    }

    private fun writeResponse(output: OutputStream, code: Int, mime: String, body: ByteArray) {
        val reason = when (code) {
            200 -> "OK"; 400 -> "Bad Request"; 403 -> "Forbidden"; 404 -> "Not Found"
            405 -> "Method Not Allowed"; else -> "Service Unavailable"
        }
        val header = "HTTP/1.1 $code $reason\r\nContent-Type: $mime\r\nContent-Length: ${body.size}\r\n" +
            "Cache-Control: no-store\r\nConnection: close\r\n\r\n"
        output.write(header.toByteArray(Charsets.US_ASCII))
        output.write(body)
        output.flush()
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            if (sb.length > 8192) return sb.toString() // guard absurd lines
            sb.append(b.toChar())
        }
    }

    private fun escapeHtml(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun mimeType(name: String): String = when (PathSafety.extensionOf(name)) {
        "html", "htm" -> "text/html; charset=utf-8"
        "css" -> "text/css; charset=utf-8"
        "js", "mjs" -> "text/javascript; charset=utf-8"
        "json" -> "application/json"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "svg" -> "image/svg+xml"
        "ico" -> "image/x-icon"
        "webp" -> "image/webp"
        "woff" -> "font/woff"
        "woff2" -> "font/woff2"
        "txt", "md" -> "text/plain; charset=utf-8"
        "mp3" -> "audio/mpeg"
        "mp4" -> "video/mp4"
        "wasm" -> "application/wasm"
        else -> "application/octet-stream"
    }
}
