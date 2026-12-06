package com.recthor.torchplayer.playback.timeshift

import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.atomic.AtomicBoolean

internal class BoundedTimeshiftStreamBridge(
    capacityBytes: Int = DEFAULT_CAPACITY_BYTES,
) : Closeable {
    private val closed = AtomicBoolean(false)
    private val pipeInput = PipedInputStream(capacityBytes)
    private val pipeOutput = PipedOutputStream(pipeInput)

    val input: InputStream get() = pipeInput
    val output: OutputStream get() = pipeOutput

    fun closeWriter() {
        runCatching { pipeOutput.close() }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { pipeOutput.close() }
        runCatching { pipeInput.close() }
    }

    private companion object {
        const val DEFAULT_CAPACITY_BYTES = 256 * 1024
    }
}
