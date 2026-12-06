package com.recthor.torchplayer.playback.timeshift

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.charset.StandardCharsets
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

class LoopbackHlsServer(
    private val store: RollingTimeshiftStore,
    private val sessionId: String,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val started = AtomicBoolean(false)
    private val stopped = AtomicBoolean(false)
    private val connectionSlots = Semaphore(MAX_CONNECTIONS)
    private val clientSockets = Collections.synchronizedSet(mutableSetOf<Socket>())
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    @Volatile
    var endpoint: String? = null
        private set

    val boundAddress: InetAddress? get() = serverSocket?.inetAddress

    fun start(): String? {
        if (!started.compareAndSet(false, true)) return endpoint
        val socket = try {
            ServerSocket().apply {
                reuseAddress = false
                bind(InetSocketAddress(LOOPBACK_ADDRESS, 0), MAX_CONNECTIONS)
            }
        } catch (_: Exception) {
            stopped.set(true)
            return null
        }
        serverSocket = socket
        val localEndpoint = "http://127.0.0.1:${socket.localPort}/$sessionId/${RollingTimeshiftStore.PLAYLIST_NAME}"
        endpoint = localEndpoint
        acceptJob = scope.launch {
            while (!stopped.get()) {
                val client = try {
                    socket.accept()
                } catch (_: SocketException) {
                    break
                }
                clientSockets += client
                launch {
                    connectionSlots.withPermit {
                        try {
                            handle(client)
                        } finally {
                            clientSockets -= client
                            runCatching { client.close() }
                        }
                    }
                }
            }
        }
        return localEndpoint
    }

    suspend fun stop() {
        if (!stopped.compareAndSet(false, true)) return
        runCatching { serverSocket?.close() }
        synchronized(clientSockets) {
            clientSockets.toList().forEach { runCatching { it.close() } }
            clientSockets.clear()
        }
        acceptJob?.cancelAndJoin()
        endpoint = null
        scope.cancel()
    }

    private fun handle(socket: Socket) {
        socket.soTimeout = SOCKET_TIMEOUT_MS
        val input = BufferedInputStream(socket.getInputStream())
        val output = BufferedOutputStream(socket.getOutputStream())
        val requestLine = readAsciiLine(input, MAX_REQUEST_LINE_BYTES)
        if (requestLine == null) {
            writeStatus(output, 400, "Bad Request")
            return
        }
        var headerBytes = 0
        while (true) {
            val line = readAsciiLine(input, MAX_HEADER_LINE_BYTES) ?: run {
                writeStatus(output, 400, "Bad Request")
                return
            }
            headerBytes += line.length
            if (headerBytes > MAX_HEADER_BYTES) {
                writeStatus(output, 431, "Request Header Fields Too Large")
                return
            }
            if (line.isEmpty()) break
        }

        val parts = requestLine.split(' ')
        if (parts.size != 3 || parts[2] != "HTTP/1.1" && parts[2] != "HTTP/1.0") {
            writeStatus(output, 400, "Bad Request")
            return
        }
        val method = parts[0]
        if (method != "GET" && method != "HEAD") {
            writeStatus(output, 405, "Method Not Allowed", mapOf("Allow" to "GET, HEAD"))
            return
        }
        val rawPath = parts[1]
        if ('%' in rawPath || '\\' in rawPath || ".." in rawPath || '?' in rawPath || '#' in rawPath) {
            writeStatus(output, 404, "Not Found")
            return
        }
        val prefix = "/$sessionId/"
        if (!rawPath.startsWith(prefix) || rawPath.indexOf('/', prefix.length) >= 0) {
            writeStatus(output, 404, "Not Found")
            return
        }
        val resourceName = rawPath.removePrefix(prefix)
        when {
            resourceName == RollingTimeshiftStore.PLAYLIST_NAME -> {
                val content = store.playlistSnapshot()
                if (content == null) writeStatus(output, 404, "Not Found")
                else writeContent(output, method, "application/vnd.apple.mpegurl", content)
            }
            RollingTimeshiftStore.SEGMENT_NAME.matches(resourceName) -> {
                val lease = store.openSegment(resourceName)
                if (lease == null) {
                    writeStatus(output, 404, "Not Found")
                } else {
                    lease.use {
                        writeStream(
                            output = output,
                            method = method,
                            contentType = "video/mp2t",
                            contentLength = lease.contentLength,
                            input = lease,
                        )
                    }
                }
            }
            else -> writeStatus(output, 404, "Not Found")
        }
    }

    private fun writeContent(output: BufferedOutputStream, method: String, contentType: String, body: ByteArray) {
        writeHeaders(output, 200, "OK", contentType, body.size.toLong())
        if (method == "GET") output.write(body)
        output.flush()
    }

    private fun writeStream(
        output: BufferedOutputStream,
        method: String,
        contentType: String,
        contentLength: Long,
        input: InputStream,
    ) {
        writeHeaders(output, 200, "OK", contentType, contentLength)
        if (method == "GET") {
            val buffer = ByteArray(COPY_BUFFER_BYTES)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
            }
        }
        output.flush()
    }

    private fun writeStatus(
        output: BufferedOutputStream,
        code: Int,
        reason: String,
        headers: Map<String, String> = emptyMap(),
    ) {
        val text = "$code $reason\n".toByteArray(StandardCharsets.UTF_8)
        writeHeaders(output, code, reason, "text/plain; charset=utf-8", text.size.toLong(), headers)
        output.write(text)
        output.flush()
    }

    private fun writeHeaders(
        output: BufferedOutputStream,
        code: Int,
        reason: String,
        contentType: String,
        contentLength: Long,
        extraHeaders: Map<String, String> = emptyMap(),
    ) {
        val headers = buildString {
            append("HTTP/1.1 $code $reason\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: $contentLength\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n")
            extraHeaders.forEach { (name, value) -> append("$name: $value\r\n") }
            append("\r\n")
        }
        output.write(headers.toByteArray(StandardCharsets.US_ASCII))
    }

    private fun readAsciiLine(input: InputStream, maximumBytes: Int): String? {
        val bytes = ArrayList<Byte>(64)
        while (bytes.size <= maximumBytes) {
            val value = input.read()
            if (value < 0) return null
            if (value == '\n'.code) {
                if (bytes.lastOrNull() == '\r'.code.toByte()) bytes.removeAt(bytes.lastIndex)
                return bytes.toByteArray().toString(StandardCharsets.US_ASCII)
            }
            bytes += value.toByte()
        }
        return null
    }

    private companion object {
        val LOOPBACK_ADDRESS: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        const val MAX_CONNECTIONS = 8
        const val MAX_REQUEST_LINE_BYTES = 4 * 1024
        const val MAX_HEADER_LINE_BYTES = 8 * 1024
        const val MAX_HEADER_BYTES = 32 * 1024
        const val SOCKET_TIMEOUT_MS = 15_000
        const val COPY_BUFFER_BYTES = 64 * 1024
    }
}
