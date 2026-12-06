package com.recthor.torchplayer.playback.timeshift

import java.io.File
import java.io.InputStream
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class NativeTimeshiftSegmenter(
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : TimeshiftSegmenter {
    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val mutableState = MutableStateFlow<TimeshiftSegmenterState>(TimeshiftSegmenterState.Idle)
    override val state: StateFlow<TimeshiftSegmenterState> = mutableState.asStateFlow()

    private var nativeHandle = 0L
    private var worker: Job? = null
    private var activeInputStream: InputStream? = null
    private var released = false

    override fun start(request: TimeshiftSegmenterRequest): Boolean = synchronized(lock) {
        if (released || nativeHandle != 0L || worker?.isActive == true) return false
        val validInput = when (val input = request.input) {
            is TimeshiftSegmenterInput.LocalFile -> input.file.isFile
            is TimeshiftSegmenterInput.BoundedStream -> true
        }
        if (!validInput || request.segmentDurationSeconds !in 1..30 ||
            request.playlistSegmentCount !in 2..10_000
        ) {
            mutableState.value = TimeshiftSegmenterState.Failed(TimeshiftSegmenterError.UNSUPPORTED_INPUT)
            return false
        }
        if (!request.outputDirectory.exists() && !request.outputDirectory.mkdirs()) {
            mutableState.value = TimeshiftSegmenterState.Failed(TimeshiftSegmenterError.STORAGE_ERROR)
            return false
        }
        val playlistFile = File(request.outputDirectory, PLAYLIST_NAME)
        mutableState.value = TimeshiftSegmenterState.Starting
        val outputDirectory = request.outputDirectory.absolutePath.normalizedNativePath()
        val handle = when (val input = request.input) {
            is TimeshiftSegmenterInput.LocalFile -> NativeTimeshiftBridge.createFile(
                inputPath = input.file.absolutePath.normalizedNativePath(),
                outputDirectory = outputDirectory,
                segmentDurationSeconds = request.segmentDurationSeconds,
                playlistSegmentCount = request.playlistSegmentCount,
            )
            is TimeshiftSegmenterInput.BoundedStream -> {
                activeInputStream = input.stream
                NativeTimeshiftBridge.createStream(
                    inputStream = input.stream,
                    outputDirectory = outputDirectory,
                    segmentDurationSeconds = request.segmentDurationSeconds,
                    playlistSegmentCount = request.playlistSegmentCount,
                )
            }
        }
        if (handle == 0L) {
            activeInputStream = null
            mutableState.value = TimeshiftSegmenterState.Failed(TimeshiftSegmenterError.INTERNAL_ERROR)
            return false
        }
        nativeHandle = handle
        mutableState.value = TimeshiftSegmenterState.Running(playlistFile)
        worker = scope.launch {
            val result = NativeTimeshiftBridge.run(handle)
            val diagnostic = NativeTimeshiftDiagnostic.fromNative(
                NativeTimeshiftBridge.diagnostic(handle),
            )
            val terminalState = when (result) {
                NativeResult.COMPLETED,
                NativeResult.STOPPED,
                -> TimeshiftSegmenterState.Completed(
                    playlistFile = playlistFile,
                    copiedStreamCount = NativeTimeshiftBridge.copiedStreamCount(handle),
                    diagnostic = diagnostic,
                )
                else -> TimeshiftSegmenterState.Failed(
                    error = diagnostic.toSegmenterError(),
                    nativeErrorCode = result,
                    diagnostic = diagnostic,
                )
            }
            synchronized(lock) {
                if (!released && nativeHandle == handle) mutableState.value = terminalState
            }
        }
        true
    }

    override suspend fun stop() {
        val (handle, activeWorker, inputStream) = synchronized(lock) {
            Triple(nativeHandle, worker, activeInputStream)
        }
        if (handle != 0L) NativeTimeshiftBridge.requestStop(handle)
        runCatching { inputStream?.close() }
        activeWorker?.join()
    }

    override suspend fun release() {
        val handle: Long
        synchronized(lock) {
            if (released) return
            released = true
            handle = nativeHandle
        }
        if (handle != 0L) NativeTimeshiftBridge.requestStop(handle)
        runCatching { activeInputStream?.close() }
        worker?.join()
        if (handle != 0L) NativeTimeshiftBridge.release(handle)
        synchronized(lock) {
            nativeHandle = 0L
            worker = null
            activeInputStream = null
            mutableState.value = TimeshiftSegmenterState.Released
        }
        scope.cancel()
    }

    private fun String.normalizedNativePath(): String = replace(File.separatorChar, '/')

    private fun NativeTimeshiftDiagnostic.toSegmenterError(): TimeshiftSegmenterError = when (step) {
        NativeTimeshiftStep.INPUT_CONTEXT_ALLOC,
        NativeTimeshiftStep.CUSTOM_AVIO_ALLOC,
        NativeTimeshiftStep.INPUT_FORMAT_LOOKUP,
        NativeTimeshiftStep.OPEN_INPUT,
        NativeTimeshiftStep.READ_PACKET,
        -> TimeshiftSegmenterError.OPEN_FAILED
        NativeTimeshiftStep.FIND_STREAM_INFO,
        NativeTimeshiftStep.INPUT_STREAM_DISCOVERY,
        NativeTimeshiftStep.VIDEO_PARAMETERS_INVALID,
        NativeTimeshiftStep.AUDIO_PARAMETERS_INVALID,
        NativeTimeshiftStep.NO_MAPPABLE_STREAM,
        -> TimeshiftSegmenterError.UNSUPPORTED_INPUT
        NativeTimeshiftStep.OUTPUT_IO_OPEN -> TimeshiftSegmenterError.STORAGE_ERROR
        NativeTimeshiftStep.NO_TIMESTAMP -> TimeshiftSegmenterError.TIMESTAMP_ERROR
        NativeTimeshiftStep.OUTPUT_CONTEXT_ALLOC,
        NativeTimeshiftStep.OUTPUT_STREAM_CREATE,
        NativeTimeshiftStep.CODEC_PARAMETERS_COPY,
        NativeTimeshiftStep.WRITE_HEADER,
        NativeTimeshiftStep.PACKET_ALLOC,
        NativeTimeshiftStep.WRITE_PACKET,
        NativeTimeshiftStep.WRITE_TRAILER,
        -> TimeshiftSegmenterError.MUX_FAILED
        NativeTimeshiftStep.NONE,
        NativeTimeshiftStep.UNKNOWN,
        -> TimeshiftSegmenterError.INTERNAL_ERROR
    }

    private companion object {
        const val PLAYLIST_NAME = "index.m3u8"
    }
}

private object NativeResult {
    const val COMPLETED = 0
    const val STOPPED = 1
}

private object NativeTimeshiftBridge {
    init {
        (System.getProperty("torch.timeshift.native.library")
            ?: System.getenv("TORCH_TIMESHIFT_NATIVE_LIBRARY"))
            .takeIf { !it.isNullOrBlank() }
            ?.let(System::load)
            ?: System.loadLibrary("torch_timeshift")
    }

    external fun createFile(
        inputPath: String,
        outputDirectory: String,
        segmentDurationSeconds: Int,
        playlistSegmentCount: Int,
    ): Long

    external fun createStream(
        inputStream: InputStream,
        outputDirectory: String,
        segmentDurationSeconds: Int,
        playlistSegmentCount: Int,
    ): Long

    external fun run(handle: Long): Int
    external fun diagnostic(handle: Long): LongArray
    external fun requestStop(handle: Long)
    external fun copiedStreamCount(handle: Long): Int
    external fun release(handle: Long)
}
