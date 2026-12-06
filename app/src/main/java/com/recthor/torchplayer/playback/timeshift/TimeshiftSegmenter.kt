package com.recthor.torchplayer.playback.timeshift

import java.io.File
import java.io.InputStream
import kotlinx.coroutines.flow.StateFlow

interface TimeshiftSegmenter {
    val state: StateFlow<TimeshiftSegmenterState>

    fun start(request: TimeshiftSegmenterRequest): Boolean
    suspend fun stop()
    suspend fun release()
}

data class TimeshiftSegmenterRequest(
    val input: TimeshiftSegmenterInput,
    val outputDirectory: File,
    val segmentDurationSeconds: Int = 2,
    val playlistSegmentCount: Int = 5,
) {
    constructor(
        inputFile: File,
        outputDirectory: File,
        segmentDurationSeconds: Int = 2,
        playlistSegmentCount: Int = 5,
    ) : this(
        input = TimeshiftSegmenterInput.LocalFile(inputFile),
        outputDirectory = outputDirectory,
        segmentDurationSeconds = segmentDurationSeconds,
        playlistSegmentCount = playlistSegmentCount,
    )
}

sealed interface TimeshiftSegmenterInput {
    data class LocalFile(val file: File) : TimeshiftSegmenterInput
    data class BoundedStream(val stream: InputStream) : TimeshiftSegmenterInput
}

sealed interface TimeshiftSegmenterState {
    data object Idle : TimeshiftSegmenterState
    data object Starting : TimeshiftSegmenterState
    data class Running(val playlistFile: File) : TimeshiftSegmenterState
    data class Completed(
        val playlistFile: File,
        val copiedStreamCount: Int,
        val transcodedStreamCount: Int = 0,
        val diagnostic: NativeTimeshiftDiagnostic = NativeTimeshiftDiagnostic(),
    ) : TimeshiftSegmenterState
    data class Failed(
        val error: TimeshiftSegmenterError,
        val nativeErrorCode: Int? = null,
        val diagnostic: NativeTimeshiftDiagnostic = NativeTimeshiftDiagnostic(),
    ) : TimeshiftSegmenterState
    data object Released : TimeshiftSegmenterState
}

enum class TimeshiftSegmenterError {
    UNSUPPORTED_INPUT,
    OPEN_FAILED,
    MUX_FAILED,
    TIMESTAMP_ERROR,
    STORAGE_ERROR,
    INTERNAL_ERROR,
}

enum class NativeTimeshiftStep(val nativeCode: Int) {
    NONE(0),
    INPUT_CONTEXT_ALLOC(101),
    CUSTOM_AVIO_ALLOC(102),
    INPUT_FORMAT_LOOKUP(103),
    OPEN_INPUT(104),
    FIND_STREAM_INFO(105),
    INPUT_STREAM_DISCOVERY(106),
    VIDEO_PARAMETERS_INVALID(107),
    AUDIO_PARAMETERS_INVALID(108),
    OUTPUT_CONTEXT_ALLOC(201),
    OUTPUT_STREAM_CREATE(202),
    CODEC_PARAMETERS_COPY(203),
    NO_MAPPABLE_STREAM(204),
    OUTPUT_IO_OPEN(205),
    WRITE_HEADER(206),
    PACKET_ALLOC(207),
    READ_PACKET(208),
    WRITE_PACKET(209),
    NO_TIMESTAMP(210),
    WRITE_TRAILER(211),
    UNKNOWN(-1),
    ;

    companion object {
        fun fromNativeCode(code: Int): NativeTimeshiftStep =
            entries.firstOrNull { it.nativeCode == code } ?: UNKNOWN
    }
}

data class NativeTimeshiftDiagnostic(
    val step: NativeTimeshiftStep = NativeTimeshiftStep.NONE,
    val avErrorCode: Int? = null,
    val inputStreamCount: Int = 0,
    val videoStreamCount: Int = 0,
    val audioStreamCount: Int = 0,
    val mappedStreamCount: Int = 0,
    val inputFormatDetected: Boolean = false,
    val firstPacketSeen: Boolean = false,
    val firstKeyframeSeen: Boolean = false,
    val packetsRead: Long = 0L,
    val packetsWritten: Long = 0L,
    val videoCodecId: Int = 0,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val audioCodecId: Int = 0,
    val audioSampleRate: Int = 0,
    val timestampAdjustmentCount: Long = 0L,
) {
    companion object {
        private const val FIELD_COUNT = 17

        fun fromNative(values: LongArray): NativeTimeshiftDiagnostic {
            if (values.size < FIELD_COUNT) return NativeTimeshiftDiagnostic()
            return NativeTimeshiftDiagnostic(
                step = NativeTimeshiftStep.fromNativeCode(values[0].toInt()),
                avErrorCode = values[1].toInt().takeUnless { it == 0 },
                inputStreamCount = values[2].toInt().coerceAtLeast(0),
                videoStreamCount = values[3].toInt().coerceAtLeast(0),
                audioStreamCount = values[4].toInt().coerceAtLeast(0),
                mappedStreamCount = values[5].toInt().coerceAtLeast(0),
                inputFormatDetected = values[6] != 0L,
                firstPacketSeen = values[7] != 0L,
                firstKeyframeSeen = values[8] != 0L,
                packetsRead = values[9].coerceAtLeast(0L),
                packetsWritten = values[10].coerceAtLeast(0L),
                videoCodecId = values[11].toInt(),
                videoWidth = values[12].toInt().coerceAtLeast(0),
                videoHeight = values[13].toInt().coerceAtLeast(0),
                audioCodecId = values[14].toInt(),
                audioSampleRate = values[15].toInt().coerceAtLeast(0),
                timestampAdjustmentCount = values[16].coerceAtLeast(0L),
            )
        }
    }
}
