package com.recthor.torchplayer.playback

import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import com.recthor.torchplayer.core.security.SecretRedactor
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.UnknownServiceException
import java.util.Collections
import java.util.IdentityHashMap
import javax.net.ssl.SSLException

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
object PlaybackErrorClassifier {
    fun classify(error: PlaybackException): PlaybackError = classify(
        errorCode = error.errorCode,
        throwable = error,
    )

    fun classify(errorCode: Int): PlaybackErrorType = when (errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ->
            PlaybackErrorType.NETWORK_CONNECTION

        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
            PlaybackErrorType.NETWORK_TIMEOUT

        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
            PlaybackErrorType.HTTP_RESPONSE

        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        -> PlaybackErrorType.DECODER

        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
        -> PlaybackErrorType.FORMAT_UNSUPPORTED

        else -> PlaybackErrorType.UNKNOWN
    }

    internal fun classify(errorCode: Int, throwable: Throwable?): PlaybackError {
        val causes = collectCauseChain(throwable)
        val responseCode = causes
            .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
            .firstOrNull()
            ?.responseCode

        val type = when {
            causes.any(::isCleartextNotPermitted) ->
                PlaybackErrorType.CLEARTEXT_NOT_PERMITTED

            causes.any { it is UnknownHostException } ->
                PlaybackErrorType.DNS_LOOKUP_FAILED

            causes.any { it is HttpDataSource.InvalidResponseCodeException } ->
                PlaybackErrorType.HTTP_RESPONSE

            causes.any { it is SocketTimeoutException } ->
                PlaybackErrorType.NETWORK_TIMEOUT

            causes.any { it is ConnectException } && causes.any(::hasConnectionRefusedSignal) ->
                PlaybackErrorType.CONNECTION_REFUSED

            causes.any(::isConnectionReset) ->
                PlaybackErrorType.CONNECTION_RESET

            causes.any { it is SSLException } ->
                PlaybackErrorType.TLS_CONNECTION

            causes.any { it is ConnectException } ->
                PlaybackErrorType.NETWORK_CONNECTION

            causes.any { it is SocketException } ->
                PlaybackErrorType.SOCKET

            causes.any { it is HttpDataSource.HttpDataSourceException } ->
                PlaybackErrorType.HTTP_DATA_SOURCE

            else -> classify(errorCode)
        }

        return PlaybackError(
            type = type,
            technicalCode = errorCode,
            httpResponseCode = responseCode,
            causeChain = causes.mapNotNull(::safeClassName).distinct().take(MAX_CAUSE_DEPTH),
            safeCauseMessages = causes
                .mapNotNull(Throwable::message)
                .map(SecretRedactor::redact)
                .filter(String::isNotBlank)
                .distinct()
                .take(MAX_SAFE_MESSAGES),
        )
    }

    private fun collectCauseChain(root: Throwable?): List<Throwable> {
        val visited = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        val causes = mutableListOf<Throwable>()
        var current = root
        while (current != null && causes.size < MAX_CAUSE_DEPTH && visited.add(current)) {
            causes += current
            current = current.cause
        }
        return causes
    }

    private fun isCleartextNotPermitted(throwable: Throwable): Boolean {
        if (throwable is HttpDataSource.CleartextNotPermittedException) return true
        if (throwable !is UnknownServiceException && throwable !is SecurityException) return false
        val message = throwable.message.orEmpty()
        return message.contains("cleartext", ignoreCase = true) &&
            message.contains("not permitted", ignoreCase = true)
    }

    private fun isConnectionReset(throwable: Throwable): Boolean {
        if (throwable !is SocketException) return false
        val message = throwable.message.orEmpty()
        return message.contains("connection reset", ignoreCase = true) ||
            message.contains("ECONNRESET", ignoreCase = true)
    }

    private fun hasConnectionRefusedSignal(throwable: Throwable): Boolean {
        val message = throwable.message.orEmpty()
        return message.contains("refused", ignoreCase = true) ||
            message.contains("ECONNREFUSED", ignoreCase = true)
    }

    private fun safeClassName(throwable: Throwable): String? =
        throwable.javaClass.simpleName.takeIf(String::isNotBlank)

    private const val MAX_CAUSE_DEPTH = 12
    private const val MAX_SAFE_MESSAGES = 4
}
