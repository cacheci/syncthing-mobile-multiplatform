package moe.https.syncthing.core

import android.net.LocalSocket
import android.net.LocalSocketAddress
import java.io.Closeable
import java.io.IOException
import java.io.FilterInputStream
import java.io.InputStream
import java.io.OutputStream

internal object UnixGuiHttp {
    class Response(
        val code: Int,
        val message: String?,
        val headers: Map<String, String>,
        val body: InputStream,
        private val socket: LocalSocket,
    ) : Closeable {
        override fun close() {
            runCatching { body.close() }
            runCatching { socket.close() }
        }
    }

    fun execute(
        socketPath: String,
        method: String,
        path: String,
        headers: Map<String, String>,
        contentLength: Long,
        timeoutMillis: Int,
        writeBody: (OutputStream) -> Unit = {},
        onConnected: (LocalSocket) -> Unit = {},
        onClosed: (LocalSocket) -> Unit = {},
    ): Response {
        require(path.startsWith('/') && path.none { it.isWhitespace() })
        val socket = LocalSocket()
        try {
            socket.connect(LocalSocketAddress(socketPath, LocalSocketAddress.Namespace.FILESYSTEM))
            socket.soTimeout = timeoutMillis
            onConnected(socket)
            val output = socket.outputStream
            buildString {
                append("$method $path HTTP/1.0\r\n")
                append("Connection: close\r\n")
                for ((name, value) in headers) {
                    require(name.none { it == '\r' || it == '\n' })
                    require(value.none { it == '\r' || it == '\n' })
                    append("$name: $value\r\n")
                }
                append("Content-Length: $contentLength\r\n\r\n")
            }.toByteArray(Charsets.UTF_8).let(output::write)
            writeBody(output)
            output.flush()

            val input = socket.inputStream.buffered()
            val status = input.readHeaderLine().split(' ', limit = 3)
            val code = status.getOrNull(1)?.toIntOrNull()
            if (!status[0].startsWith("HTTP/") || code == null) {
                throw IOException("Invalid Core HTTP response")
            }
            val responseHeaders = linkedMapOf<String, String>()
            for (index in 0 until MAX_RESPONSE_HEADERS) {
                val line = input.readHeaderLine()
                if (line.isEmpty()) break
                val separator = line.indexOf(':')
                if (separator <= 0) throw IOException("Invalid Core HTTP header")
                responseHeaders[line.substring(0, separator).lowercase()] = line.substring(separator + 1).trim()
                if (index == MAX_RESPONSE_HEADERS - 1) throw IOException("Too many Core response headers")
            }
            return Response(
                code = code,
                message = status.getOrNull(2),
                headers = responseHeaders,
                body = object : FilterInputStream(input) {
                    override fun close() {
                        runCatching { super.close() }
                        onClosed(socket)
                        runCatching { socket.close() }
                    }
                },
                socket = socket,
            )
        } catch (error: Exception) {
            onClosed(socket)
            runCatching { socket.close() }
            throw error
        }
    }

    internal fun InputStream.readHeaderLine(): String = buildString {
        repeat(MAX_HEADER_LENGTH) {
            val byte = read()
            if (byte == -1) throw IOException("Incomplete Core HTTP response")
            if (byte == '\n'.code) return@buildString
            if (byte != '\r'.code) append(byte.toChar())
        }
        throw IOException("Core HTTP header exceeds the size limit")
    }

    private const val MAX_HEADER_LENGTH = 8192
    private const val MAX_RESPONSE_HEADERS = 100
}
