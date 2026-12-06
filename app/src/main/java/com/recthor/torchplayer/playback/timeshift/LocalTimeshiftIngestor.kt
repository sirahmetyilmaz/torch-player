package com.recthor.torchplayer.playback.timeshift

import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request

class TimeshiftUpstreamRequest(
    val url: String,
    headers: Map<String, String> = emptyMap(),
) {
    val headers: Map<String, String> = headers.toMap()

    override fun toString(): String = "TimeshiftUpstreamRequest(gizlendi)"
}

interface LocalTimeshiftIngestor {
    val state: StateFlow<TimeshiftIngestState>
    val connectionAttempts: Int
    val bytesReceived: Long get() = 0L

    fun start(request: TimeshiftUpstreamRequest, sink: OutputStream): Boolean
    fun requestStop()
    suspend fun stop()
    suspend fun release()
}

enum class TimeshiftUpstreamDiagnosticEvent(val logValue: String) {
    CONNECTED("connected"),
    EOF("eof"),
    RECONNECT_SCHEDULED("reconnect_scheduled"),
    RECONNECTED("reconnected"),
}

data class TimeshiftUpstreamDiagnostic(
    val event: TimeshiftUpstreamDiagnosticEvent,
    val generation: Int,
    val elapsedMs: Long,
)

fun interface TimeshiftUpstreamDiagnosticObserver {
    fun onEvent(diagnostic: TimeshiftUpstreamDiagnostic)
}

sealed interface TimeshiftIngestState {
    data object Idle : TimeshiftIngestState
    data class Connecting(val attempt: Int, val maximumAttempts: Int) : TimeshiftIngestState
    data object Streaming : TimeshiftIngestState
    data object Completed : TimeshiftIngestState
    data class Failed(
        val error: TimeshiftIngestError,
        val stage: LocalTimeshiftFailureStage = LocalTimeshiftFailureStage.UNKNOWN,
        val safeCode: String? = null,
    ) : TimeshiftIngestState
    data object Stopped : TimeshiftIngestState
    data object Released : TimeshiftIngestState
}

enum class TimeshiftIngestError {
    INVALID_SOURCE,
    AUTHORIZATION,
    TLS,
    CONNECTION,
    UPSTREAM,
    CANCELLED,
}

data class TimeshiftIngestRetryPolicy(
    val retryDelaysMs: List<Long> = listOf(0L, 500L, 1_500L),
) {
    init {
        require(retryDelaysMs.isNotEmpty())
        require(retryDelaysMs.all { it >= 0L })
    }

    val maximumAttempts: Int get() = retryDelaysMs.size
}

class OkHttpLocalTimeshiftIngestor(
    private val httpClient: OkHttpClient,
    private val retryPolicy: TimeshiftIngestRetryPolicy = TimeshiftIngestRetryPolicy(),
    private val reconnectOnEndOfStream: Boolean = false,
    private val diagnosticObserver: TimeshiftUpstreamDiagnosticObserver? = null,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : LocalTimeshiftIngestor {
    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val mutableState = MutableStateFlow<TimeshiftIngestState>(TimeshiftIngestState.Idle)
    override val state: StateFlow<TimeshiftIngestState> = mutableState.asStateFlow()
    private val attemptCounter = AtomicInteger(0)
    override val connectionAttempts: Int get() = attemptCounter.get()
    private val receivedByteCounter = AtomicLong(0L)
    override val bytesReceived: Long get() = receivedByteCounter.get()
    private val upstreamGeneration = AtomicInteger(-1)
    private var startedAtElapsedMs = 0L

    private var worker: Job? = null
    private var activeCall: Call? = null
    private var activeSink: OutputStream? = null
    private var released = false

    override fun start(request: TimeshiftUpstreamRequest, sink: OutputStream): Boolean = synchronized(lock) {
        if (released || worker != null) return false
        startedAtElapsedMs = elapsedRealtimeMs()
        activeSink = sink
        worker = scope.launch {
            try {
                streamWithRetry(request, sink)
            } finally {
                runCatching { sink.close() }
                synchronized(lock) {
                    activeCall = null
                    if (activeSink === sink) activeSink = null
                }
            }
        }
        true
    }

    private suspend fun streamWithRetry(request: TimeshiftUpstreamRequest, sink: OutputStream) {
        var transientFailureCount = 0
        while (true) {
            val retryDelayMs = retryPolicy.retryDelaysMs[transientFailureCount]
            if (retryDelayMs > 0L) delay(retryDelayMs)
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val attempt = attemptCounter.get() + 1
            mutableState.value = TimeshiftIngestState.Connecting(attempt, retryPolicy.maximumAttempts)
            attemptCounter.incrementAndGet()
            val outcome = runAttempt(request, sink)
            when (outcome) {
                AttemptOutcome.Completed -> {
                    mutableState.value = TimeshiftIngestState.Completed
                    return
                }
                is AttemptOutcome.ReconnectableEndOfStream -> {
                    transientFailureCount = 0
                    notifyDiagnostic(
                        TimeshiftUpstreamDiagnosticEvent.RECONNECT_SCHEDULED,
                        outcome.generation,
                    )
                    delay(END_OF_STREAM_RECONNECT_DELAY_MS)
                }
                is AttemptOutcome.PermanentFailure -> {
                    mutableState.value = TimeshiftIngestState.Failed(
                        outcome.error,
                        outcome.stage,
                        outcome.safeCode,
                    )
                    return
                }
                is AttemptOutcome.TransientFailure -> {
                    if (transientFailureCount >= retryPolicy.maximumAttempts - 1) {
                        mutableState.value = TimeshiftIngestState.Failed(
                            outcome.error,
                            outcome.stage,
                            outcome.safeCode,
                        )
                        return
                    }
                    transientFailureCount++
                }
            }
        }
    }

    private fun runAttempt(request: TimeshiftUpstreamRequest, sink: OutputStream): AttemptOutcome {
        val httpRequest = try {
            Request.Builder().url(request.url).apply {
                request.headers.forEach { (name, value) -> header(name, value) }
            }.build()
        } catch (_: IllegalArgumentException) {
            return AttemptOutcome.PermanentFailure(
                TimeshiftIngestError.INVALID_SOURCE,
                LocalTimeshiftFailureStage.UPSTREAM_OPEN,
                "INVALID_SOURCE",
            )
        }
        val call = httpClient.newCall(httpRequest)
        synchronized(lock) {
            if (released) {
                call.cancel()
                return AttemptOutcome.PermanentFailure(
                    TimeshiftIngestError.CANCELLED,
                    LocalTimeshiftFailureStage.CANCELLED,
                    "CANCELLED",
                )
            }
            activeCall = call
        }
        return try {
            call.execute().use { response ->
                when {
                    response.code == 401 || response.code == 403 ->
                        AttemptOutcome.PermanentFailure(
                            TimeshiftIngestError.AUTHORIZATION,
                            LocalTimeshiftFailureStage.UPSTREAM_OPEN,
                            "HTTP_${response.code}",
                        )
                    !response.isSuccessful && response.code in 400..499 ->
                        AttemptOutcome.PermanentFailure(
                            TimeshiftIngestError.UPSTREAM,
                            LocalTimeshiftFailureStage.UPSTREAM_OPEN,
                            "HTTP_${response.code}",
                        )
                    !response.isSuccessful -> AttemptOutcome.TransientFailure(
                        TimeshiftIngestError.UPSTREAM,
                        LocalTimeshiftFailureStage.UPSTREAM_OPEN,
                        "HTTP_${response.code}",
                    )
                    else -> {
                        val generation = upstreamGeneration.incrementAndGet()
                        notifyDiagnostic(
                            if (generation == 0) {
                                TimeshiftUpstreamDiagnosticEvent.CONNECTED
                            } else {
                                TimeshiftUpstreamDiagnosticEvent.RECONNECTED
                            },
                            generation,
                        )
                        mutableState.value = TimeshiftIngestState.Streaming
                        var bytesReceivedThisAttempt = 0L
                        response.body.byteStream().use { input ->
                            val buffer = ByteArray(COPY_BUFFER_BYTES)
                            while (true) {
                                val read = try {
                                    input.read(buffer)
                                } catch (error: IOException) {
                                    return AttemptOutcome.TransientFailure(
                                        TimeshiftIngestError.CONNECTION,
                                        LocalTimeshiftFailureStage.UPSTREAM_READ,
                                        error.javaClass.simpleName,
                                    )
                                }
                                if (read < 0) break
                                bytesReceivedThisAttempt += read.toLong()
                                receivedByteCounter.addAndGet(read.toLong())
                                try {
                                    sink.write(buffer, 0, read)
                                } catch (error: IOException) {
                                    return AttemptOutcome.PermanentFailure(
                                        TimeshiftIngestError.UPSTREAM,
                                        LocalTimeshiftFailureStage.PIPE_WRITE,
                                        error.javaClass.simpleName,
                                    )
                                }
                            }
                            try {
                                sink.flush()
                            } catch (error: IOException) {
                                return AttemptOutcome.PermanentFailure(
                                    TimeshiftIngestError.UPSTREAM,
                                    LocalTimeshiftFailureStage.PIPE_WRITE,
                                    error.javaClass.simpleName,
                                )
                            }
                        }
                        if (reconnectOnEndOfStream && bytesReceivedThisAttempt > 0L) {
                            notifyDiagnostic(TimeshiftUpstreamDiagnosticEvent.EOF, generation)
                            AttemptOutcome.ReconnectableEndOfStream(generation)
                        } else {
                            AttemptOutcome.Completed
                        }
                    }
                }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: SSLException) {
            AttemptOutcome.PermanentFailure(
                TimeshiftIngestError.TLS,
                LocalTimeshiftFailureStage.UPSTREAM_OPEN,
                error.javaClass.simpleName,
            )
        } catch (error: IOException) {
            if (call.isCanceled()) {
                AttemptOutcome.PermanentFailure(
                    TimeshiftIngestError.CANCELLED,
                    LocalTimeshiftFailureStage.CANCELLED,
                    "CANCELLED",
                )
            } else {
                AttemptOutcome.TransientFailure(
                    TimeshiftIngestError.CONNECTION,
                    LocalTimeshiftFailureStage.UPSTREAM_OPEN,
                    error.javaClass.simpleName,
                )
            }
        } finally {
            synchronized(lock) {
                if (activeCall === call) activeCall = null
            }
        }
    }

    override suspend fun stop() {
        requestStop()
        val activeWorker = synchronized(lock) {
            worker
        }
        activeWorker?.cancelAndJoin()
        if (!released) mutableState.value = TimeshiftIngestState.Stopped
    }

    override fun requestStop() {
        synchronized(lock) {
            activeCall?.cancel()
            worker?.cancel()
            runCatching { activeSink?.close() }
        }
    }

    override suspend fun release() {
        synchronized(lock) {
            if (released) return
            released = true
            requestStop()
        }
        worker?.cancelAndJoin()
        worker = null
        mutableState.value = TimeshiftIngestState.Released
        scope.cancel()
    }

    private fun notifyDiagnostic(event: TimeshiftUpstreamDiagnosticEvent, generation: Int) {
        diagnosticObserver?.onEvent(
            TimeshiftUpstreamDiagnostic(
                event = event,
                generation = generation,
                elapsedMs = (elapsedRealtimeMs() - startedAtElapsedMs).coerceAtLeast(0L),
            ),
        )
    }

    private fun elapsedRealtimeMs(): Long = System.nanoTime() / NANOS_PER_MILLISECOND

    private sealed interface AttemptOutcome {
        data object Completed : AttemptOutcome
        data class ReconnectableEndOfStream(val generation: Int) : AttemptOutcome
        data class TransientFailure(
            val error: TimeshiftIngestError,
            val stage: LocalTimeshiftFailureStage,
            val safeCode: String? = null,
        ) : AttemptOutcome
        data class PermanentFailure(
            val error: TimeshiftIngestError,
            val stage: LocalTimeshiftFailureStage,
            val safeCode: String? = null,
        ) : AttemptOutcome
    }

    private companion object {
        const val COPY_BUFFER_BYTES = 64 * 1024
        const val END_OF_STREAM_RECONNECT_DELAY_MS = 250L
        const val NANOS_PER_MILLISECOND = 1_000_000L
    }
}
