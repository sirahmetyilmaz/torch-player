package com.recthor.torchplayer.playback.cast

import android.util.Log
import com.recthor.torchplayer.BuildConfig
import com.recthor.torchplayer.playback.timeshift.RollingTimeshiftStore
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.InputStream
import java.net.Inet4Address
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

internal class CastLiveRelayServer(
    private val store: RollingTimeshiftStore,
    private val sessionToken: String,
    private val lanAddress: InetAddress,
    private val upstreamGenerationProvider: () -> Int? = { null },
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val started = AtomicBoolean(false)
    private val stopped = AtomicBoolean(false)
    private val connectionSlots = Semaphore(MAX_CONNECTIONS)
    private val clients = Collections.synchronizedSet(mutableSetOf<Socket>())
    private var socket: ServerSocket? = null
    private var acceptJob: Job? = null

    @Volatile
    var endpoint: String? = null
        private set

    val boundAddress: InetAddress? get() = socket?.inetAddress

    fun start(): String? {
        if (!started.compareAndSet(false, true)) return endpoint
        if (!isSafeCastRelayAddress(lanAddress) || !isSafeRelayToken(sessionToken)) return null
        val server = try {
            ServerSocket().apply {
                reuseAddress = false
                bind(InetSocketAddress(lanAddress, 0), MAX_CONNECTIONS)
            }
        } catch (_: Exception) {
            stopped.set(true)
            return null
        }
        socket = server
        endpoint = "http://${lanAddress.hostAddress}:${server.localPort}/$sessionToken/${RollingTimeshiftStore.PLAYLIST_NAME}"
        acceptJob = scope.launch {
            while (!stopped.get()) {
                val client = try {
                    server.accept()
                } catch (_: SocketException) {
                    break
                }
                clients += client
                launch {
                    connectionSlots.withPermit {
                        try {
                            handle(client)
                        } finally {
                            clients -= client
                            runCatching { client.close() }
                        }
                    }
                }
            }
        }
        return endpoint
    }

    suspend fun stop() {
        if (!stopped.compareAndSet(false, true)) return
        runCatching { socket?.close() }
        synchronized(clients) {
            clients.toList().forEach { runCatching { it.close() } }
            clients.clear()
        }
        acceptJob?.cancelAndJoin()
        endpoint = null
        scope.cancel()
    }

    private fun handle(client: Socket) {
        val startedAtMs = elapsedRealtimeMs()
        var methodLabel = "INVALID"
        var resourceLabel = CastRelayHttpResource.INVALID
        var segmentIndex: Int? = null
        var segmentGeneration: Int? = null
        var playlistMetadata: RollingTimeshiftStore.RollingPlaylistMetadata? = null
        var response = RelayHttpResponse(status = 400, bytesServed = 0L)
        client.soTimeout = SOCKET_TIMEOUT_MS
        try {
            val input = BufferedInputStream(client.getInputStream())
            val output = BufferedOutputStream(client.getOutputStream())
            val requestLine = readAsciiLine(input, MAX_REQUEST_LINE_BYTES)
            if (requestLine == null) {
                response = writeStatus(output, 400, "Bad Request")
                return
            }
            var headerBytes = 0
            while (true) {
                val line = readAsciiLine(input, MAX_HEADER_LINE_BYTES) ?: run {
                    response = writeStatus(output, 400, "Bad Request")
                    return
                }
                headerBytes += line.length
                if (headerBytes > MAX_HEADER_BYTES) {
                    response = writeStatus(output, 431, "Request Header Fields Too Large")
                    return
                }
                if (line.isEmpty()) break
            }
            val parts = requestLine.split(' ')
            if (parts.size != 3 || parts[2] != "HTTP/1.1" && parts[2] != "HTTP/1.0") {
                response = writeStatus(output, 400, "Bad Request")
                return
            }
            val method = parts[0].takeIf(::isSupportedCastRelayMethod) ?: "INVALID"
            methodLabel = method
            val resource = resolveCastRelayResource(parts[1], sessionToken)
            resourceLabel = resource.toDiagnosticResource()
            segmentIndex = (resource as? CastRelayResource.Segment)?.name?.segmentIndex()
            if (resource == null) {
                response = writeStatus(output, 404, "Not Found")
                return
            }
            if (method == "OPTIONS") {
                response = writeOptions(output)
                return
            }
            if (method == "INVALID") {
                response = writeStatus(output, 405, "Method Not Allowed", mapOf("Allow" to CAST_RELAY_ALLOW_METHODS))
                return
            }
            response = when (resource) {
                CastRelayResource.Playlist -> {
                    val snapshot = store.playlistSnapshotWithMetadata()
                    if (snapshot == null) writeStatus(output, 404, "Not Found")
                    else {
                        playlistMetadata = snapshot.metadata
                        writeContent(output, method, HLS_MIME_TYPE, snapshot.content)
                    }
                }
                is CastRelayResource.Segment -> {
                    segmentGeneration = store.segmentGeneration(resource.name)
                    val lease = store.openSegment(resource.name)
                    if (lease == null) {
                        writeStatus(output, 404, "Not Found")
                    } else {
                        lease.use {
                            writeStream(output, method, TS_MIME_TYPE, lease.contentLength, lease)
                        }
                    }
                }
            }
        } finally {
            if (BuildConfig.DEBUG) {
                Log.d(
                    HTTP_LOG_TAG,
                    castRelayHttpDiagnosticLine(
                        method = methodLabel,
                        resource = resourceLabel,
                        status = response.status,
                        segmentIndex = segmentIndex,
                        bytesServed = response.bytesServed,
                        elapsedMs = (elapsedRealtimeMs() - startedAtMs).coerceAtLeast(0L),
                        playlistMetadata = playlistMetadata,
                        upstreamGeneration = upstreamGenerationProvider(),
                        segmentGeneration = segmentGeneration,
                    ),
                )
            }
        }
    }

    private fun writeContent(
        output: BufferedOutputStream,
        method: String,
        type: String,
        body: ByteArray,
    ): RelayHttpResponse {
        writeHeaders(output, 200, "OK", type, body.size.toLong())
        if (method == "GET") output.write(body)
        output.flush()
        return RelayHttpResponse(200, if (method == "GET") body.size.toLong() else 0L)
    }

    private fun writeStream(
        output: BufferedOutputStream,
        method: String,
        type: String,
        length: Long,
        input: InputStream,
    ): RelayHttpResponse {
        writeHeaders(output, 200, "OK", type, length)
        var bytesServed = 0L
        if (method == "GET") {
            val buffer = ByteArray(COPY_BUFFER_BYTES)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
                bytesServed += read
            }
        }
        output.flush()
        return RelayHttpResponse(200, bytesServed)
    }

    private fun writeStatus(
        output: BufferedOutputStream,
        code: Int,
        reason: String,
        headers: Map<String, String> = emptyMap(),
    ): RelayHttpResponse {
        val body = "$code $reason\n".toByteArray(StandardCharsets.UTF_8)
        writeHeaders(output, code, reason, "text/plain; charset=utf-8", body.size.toLong(), headers)
        output.write(body)
        output.flush()
        return RelayHttpResponse(code, body.size.toLong())
    }

    private fun writeOptions(output: BufferedOutputStream): RelayHttpResponse {
        writeHeaders(
            output,
            204,
            "No Content",
            "text/plain; charset=utf-8",
            0L,
            mapOf("Allow" to CAST_RELAY_ALLOW_METHODS),
        )
        output.flush()
        return RelayHttpResponse(204, 0L)
    }

    private fun writeHeaders(
        output: BufferedOutputStream,
        code: Int,
        reason: String,
        type: String,
        length: Long,
        extra: Map<String, String> = emptyMap(),
    ) {
        val headers = buildString {
            append("HTTP/1.1 $code $reason\r\n")
            castRelayResponseHeaders(type, length, extra).forEach { (name, value) ->
                append("$name: $value\r\n")
            }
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

    private fun CastRelayResource?.toDiagnosticResource(): CastRelayHttpResource = when (this) {
        CastRelayResource.Playlist -> CastRelayHttpResource.PLAYLIST
        is CastRelayResource.Segment -> CastRelayHttpResource.SEGMENT
        null -> CastRelayHttpResource.INVALID
    }

    private fun String.segmentIndex(): Int? = removePrefix("segment_")
        .removeSuffix(".ts")
        .toIntOrNull()

    private fun elapsedRealtimeMs(): Long = System.nanoTime() / NANOS_PER_MILLISECOND

    private companion object {
        const val MAX_CONNECTIONS = 8
        const val MAX_REQUEST_LINE_BYTES = 4 * 1024
        const val MAX_HEADER_LINE_BYTES = 8 * 1024
        const val MAX_HEADER_BYTES = 32 * 1024
        const val SOCKET_TIMEOUT_MS = 15_000
        const val COPY_BUFFER_BYTES = 64 * 1024
        const val NANOS_PER_MILLISECOND = 1_000_000L
        const val HTTP_LOG_TAG = "TorchCastRelayHttp"
    }
}

private data class RelayHttpResponse(
    val status: Int,
    val bytesServed: Long,
)

internal sealed interface CastRelayResource {
    data object Playlist : CastRelayResource
    data class Segment(val name: String) : CastRelayResource
}

internal fun resolveCastRelayResource(rawPath: String, sessionToken: String): CastRelayResource? {
    if ('%' in rawPath || '\\' in rawPath || ".." in rawPath || '?' in rawPath || '#' in rawPath) return null
    val prefix = "/$sessionToken/"
    if (!rawPath.startsWith(prefix) || rawPath.indexOf('/', prefix.length) >= 0) return null
    return when (val name = rawPath.removePrefix(prefix)) {
        RollingTimeshiftStore.PLAYLIST_NAME -> CastRelayResource.Playlist
        else -> name.takeIf(RollingTimeshiftStore.SEGMENT_NAME::matches)?.let(CastRelayResource::Segment)
    }
}

internal fun isSafeRelayToken(token: String): Boolean = token.matches(Regex("^[a-f0-9]{48}$"))

internal fun isSafeCastRelayAddress(address: InetAddress): Boolean =
    address is Inet4Address && address.isSiteLocalAddress &&
        !address.isLoopbackAddress && !address.isAnyLocalAddress && !address.isLinkLocalAddress

internal const val HLS_MIME_TYPE = "application/x-mpegURL"
internal const val TS_MIME_TYPE = "video/mp2t"
internal const val CAST_RELAY_ALLOW_METHODS = "GET, HEAD, OPTIONS"

internal fun isSupportedCastRelayMethod(method: String): Boolean =
    method == "GET" || method == "HEAD" || method == "OPTIONS"

internal fun castRelayResponseHeaders(
    contentType: String,
    contentLength: Long,
    extra: Map<String, String> = emptyMap(),
): Map<String, String> = linkedMapOf(
    "Content-Type" to contentType,
    "Content-Length" to contentLength.toString(),
    "Cache-Control" to "no-store",
    "Connection" to "close",
    "Access-Control-Allow-Origin" to "*",
    "Access-Control-Allow-Methods" to CAST_RELAY_ALLOW_METHODS,
    "Access-Control-Allow-Headers" to "Content-Type, Accept-Encoding, Range",
    "Access-Control-Expose-Headers" to "Content-Length, Content-Type",
).apply { putAll(extra) }
