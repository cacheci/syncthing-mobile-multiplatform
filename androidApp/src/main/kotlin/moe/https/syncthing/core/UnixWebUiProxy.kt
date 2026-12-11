package moe.https.syncthing.core

import android.net.LocalSocket
import android.net.Uri
import fi.iki.elonen.NanoHTTPD
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

internal class UnixWebUiProxy(
    private val socketPath: String,
    private val webUiLoginPath: () -> String,
) : NanoHTTPD("127.0.0.1", 0) {
    val origin: String get() = "http://127.0.0.1:$listeningPort"
    val bootstrapKey: String = UUID.randomUUID().toString()
    private val cookieName = "syncthing_proxy_${UUID.randomUUID().toString().replace("-", "")}"
    private val sessionKey = UUID.randomUUID().toString()
    private val bootstrapped = AtomicBoolean()
    private val sockets = mutableSetOf<LocalSocket>()
    private var stopped = false

    override fun useGzipWhenAccepted(r: Response): Boolean = false

    override fun stop() {
        synchronized(sockets) {
            stopped = true
            sockets.forEach { runCatching { it.close() } }
            sockets.clear()
        }
        super.stop()
    }

    override fun serve(session: IHTTPSession): Response {
        val headers = session.headers
        val method = session.method.name
        if (headers["host"] != "127.0.0.1:$listeningPort" ||
            headers["origin"]?.let { it != origin } == true ||
            headers["sec-fetch-site"]?.let { it == "cross-site" || it == "same-site" } == true ||
            (method !in setOf("GET", "HEAD") && headers["origin"] != origin)
        ) return error(Response.Status.FORBIDDEN)

        if (session.uri == BOOTSTRAP_PATH) {
            if (method != "GET" || headers[BOOTSTRAP_HEADER.lowercase()] != bootstrapKey ||
                !bootstrapped.compareAndSet(false, true)
            ) return error(Response.Status.FORBIDDEN)
            return try {
                newFixedLengthResponse(Response.Status.FOUND, MIME_PLAINTEXT, "").apply {
                    addHeader("Location", webUiLoginPath())
                    addHeader("Set-Cookie", "$cookieName=$sessionKey; Path=/; HttpOnly; SameSite=Strict")
                    addHeader("Cache-Control", "no-store")
                    closeConnection(true)
                }
            } catch (_: IOException) {
                error(Response.Status.INTERNAL_ERROR)
            }
        }
        val cookies = headers["cookie"].orEmpty().split(';').map(String::trim)
        if ("$cookieName=$sessionKey" !in cookies) return error(Response.Status.FORBIDDEN)
        if (headers.containsKey("transfer-encoding") || headers.containsKey("expect")) {
            return error(Response.Status.BAD_REQUEST)
        }
        val length = headers["content-length"]?.let { it.toLongOrNull() ?: -1 } ?: 0
        if (length < 0) return error(Response.Status.BAD_REQUEST)
        if (length > MAX_REQUEST_LENGTH) return error(Response.Status.PAYLOAD_TOO_LARGE)
        return try {
            forward(session, cookies.filter { it.startsWith("sessionid-") || it.startsWith("CSRF-Token-") }, length)
        } catch (_: IOException) {
            error(Response.Status.INTERNAL_ERROR)
        }
    }

    private fun forward(session: IHTTPSession, cookies: List<String>, length: Long): Response {
        val path = Uri.encode(session.uri, "/")
        val query = session.queryParameterString.orEmpty()
        if (!path.startsWith('/') || path.startsWith("//") || query.any { it <= ' ' || it == '\u007f' }) {
            throw IOException("Invalid WebUI request target")
        }
        val target = if (query.isEmpty()) path else "$path?$query"
        val requestHeaders = buildMap {
            put("Host", "127.0.0.1:$listeningPort")
            for ((name, value) in session.headers) {
                if (name in REQUEST_HEADERS || name.startsWith("x-csrf-token-")) put(name, value)
            }
            if (cookies.isNotEmpty()) put("Cookie", cookies.joinToString("; "))
        }
        val upstream = UnixGuiHttp.execute(
            socketPath = socketPath,
            method = session.method.name,
            path = target,
            headers = requestHeaders,
            contentLength = length,
            timeoutMillis = 90_000,
            writeBody = { output ->
                var remaining = length
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (remaining > 0) {
                    val count = session.inputStream.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                    if (count < 0) throw IOException("Incomplete WebUI request")
                    output.write(buffer, 0, count)
                    remaining -= count
                }
            },
            onConnected = { socket -> synchronized(sockets) { if (stopped) throw IOException("WebUI proxy is closed") else sockets.add(socket) } },
            onClosed = ::closeSocket,
        )
        val status = object : Response.IStatus {
            override fun getRequestStatus() = upstream.code
            override fun getDescription() = "${upstream.code} ${upstream.message.orEmpty()}"
        }
        val body = upstream.body
        val size = if (session.method == Method.HEAD || upstream.code == 204 || upstream.code == 304) 0L
            else upstream.headers["content-length"]?.toLongOrNull()
        return (if (size == null) newChunkedResponse(status, upstream.headers["content-type"], body)
            else newFixedLengthResponse(status, upstream.headers["content-type"], body, size)).apply {
            upstream.headers.filterKeys { it in RESPONSE_HEADERS }.forEach(::addHeader)
            addHeader("Referrer-Policy", "no-referrer")
            closeConnection(true)
        }
    }

    private fun closeSocket(socket: LocalSocket) {
        synchronized(sockets) { sockets.remove(socket) }
        runCatching { socket.close() }
    }

    private fun error(status: Response.Status): Response =
        newFixedLengthResponse(status, MIME_PLAINTEXT, status.description).apply { closeConnection(true) }

    companion object {
        const val BOOTSTRAP_PATH = "/.android-webui-session"
        const val BOOTSTRAP_HEADER = "X-Syncthing-Android-Session"
        private const val MAX_REQUEST_LENGTH = 16L * 1024 * 1024
        private val REQUEST_HEADERS = setOf("accept", "accept-language", "authorization", "content-type", "if-none-match", "if-modified-since", "origin", "range")
        private val RESPONSE_HEADERS = setOf("cache-control", "content-disposition", "content-encoding", "content-range", "content-security-policy", "etag", "last-modified", "location", "set-cookie", "www-authenticate", "x-content-type-options", "x-frame-options")
    }
}
