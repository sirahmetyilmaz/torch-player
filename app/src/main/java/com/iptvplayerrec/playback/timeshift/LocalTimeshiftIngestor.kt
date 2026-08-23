package com.iptvplayerrec.playback.timeshift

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

    private var worker: Job? = null
    private var activeCall: Call? = null
    private var activeSink: OutputStream? = null
    private var released = false

    override fun start(request: TimeshiftUpstreamRequest, sink: OutputStream): Boolean = synchronized(lock) {
        if (released || worker != null) return false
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
        for ((index, retryDelayMs) in retryPolicy.retryDelaysMs.withIndex()) {
            if (retryDelayMs > 0L) delay(retryDelayMs)
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val attempt = index + 1
            mutableState.value = TimeshiftIngestState.Connecting(attempt, retryPolicy.maximumAttempts)
            attemptCounter.incrementAndGet()
            val outcome = runAttempt(request, sink)
            when (outcome) {
                AttemptOutcome.Completed -> {
                    mutableState.value = TimeshiftIngestState.Completed
                    return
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
                    if (attempt == retryPolicy.maximumAttempts) {
                        mutableState.value = TimeshiftIngestState.Failed(
                            outcome.error,
                            outcome.stage,
                            outcome.safeCode,
                        )
                        return
                    }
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
                        mutableState.value = TimeshiftIngestState.Streaming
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
                        AttemptOutcome.Completed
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

    private sealed interface AttemptOutcome {
        data object Completed : AttemptOutcome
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
    }
}
