package com.recthor.torchplayer.playback

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackErrorClassifierTest {
    @Test
    fun classifiesNetworkTimeout() {
        assertEquals(
            PlaybackErrorType.NETWORK_TIMEOUT,
            PlaybackErrorClassifier.classify(
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            ),
        )
    }

    @Test
    fun classifiesDecoderFailure() {
        assertEquals(
            PlaybackErrorType.DECODER,
            PlaybackErrorClassifier.classify(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED),
        )
    }

    @Test
    fun keepsUnknownErrorsGeneric() {
        assertEquals(
            PlaybackErrorType.UNKNOWN,
            PlaybackErrorClassifier.classify(Int.MAX_VALUE),
        )
    }
}

