package com.recthor.torchplayer.playback

import androidx.media3.common.PlaybackException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.UnknownServiceException
import javax.net.ssl.SSLException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackErrorCauseClassifierTest {
    @Test
    fun detectsCleartextPolicyFailure() {
        val error = classify(
            UnknownServiceException(
                "CLEARTEXT communication to http://user:password@example.com/live.ts not permitted by network security policy",
            ),
        )

        assertEquals(PlaybackErrorType.CLEARTEXT_NOT_PERMITTED, error.type)
        assertTrue(error.safeCauseMessages.none { it.contains("password") })
        assertTrue(error.safeCauseMessages.none { it.contains("example.com") })
    }

    @Test
    fun detectsDnsFailure() {
        assertEquals(
            PlaybackErrorType.DNS_LOOKUP_FAILED,
            classify(UnknownHostException("iptv.example.invalid")).type,
        )
    }

    @Test
    fun detectsConnectionRefusal() {
        assertEquals(
            PlaybackErrorType.CONNECTION_REFUSED,
            classify(ConnectException("Connection refused")).type,
        )
    }

    @Test
    fun doesNotAssumeEveryConnectExceptionWasRefused() {
        assertEquals(
            PlaybackErrorType.NETWORK_CONNECTION,
            classify(ConnectException("Network is unreachable")).type,
        )
    }

    @Test
    fun detectsTimeout() {
        assertEquals(
            PlaybackErrorType.NETWORK_TIMEOUT,
            classify(SocketTimeoutException("Read timed out")).type,
        )
    }

    @Test
    fun detectsConnectionReset() {
        assertEquals(
            PlaybackErrorType.CONNECTION_RESET,
            classify(SocketException("Connection reset")).type,
        )
    }

    @Test
    fun detectsTlsFailure() {
        assertEquals(
            PlaybackErrorType.TLS_CONNECTION,
            classify(SSLException("Handshake failed")).type,
        )
    }

    @Test
    fun fallsBackToHttpResponseErrorCode() {
        val error = PlaybackErrorClassifier.classify(
            errorCode = PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            throwable = null,
        )

        assertEquals(PlaybackErrorType.HTTP_RESPONSE, error.type)
    }

    @Test
    fun keepsOnlySanitizedMessagesAndSafeClassNames() {
        val cause = UnknownHostException("token=topsecret host çözülmedi")
        val root = IllegalStateException(
            "http://user:pass@example.com/live.ts?key=value açılamadı",
            cause,
        )

        val error = classify(root)
        val details = error.safeCauseMessages.joinToString(" ")

        assertFalse(details.contains("topsecret"))
        assertFalse(details.contains("example.com"))
        assertFalse(details.contains("user:pass"))
        assertTrue(error.causeChain.contains("IllegalStateException"))
        assertTrue(error.causeChain.contains("UnknownHostException"))
    }

    private fun classify(cause: Throwable): PlaybackError = PlaybackErrorClassifier.classify(
        errorCode = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        throwable = cause,
    )
}
