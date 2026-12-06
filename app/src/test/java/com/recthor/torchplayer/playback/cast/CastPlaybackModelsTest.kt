package com.recthor.torchplayer.playback.cast

import com.recthor.torchplayer.playback.LiveStreamFormat
import com.recthor.torchplayer.playback.PlayerContentType
import com.recthor.torchplayer.playback.WatchProgressPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CastPlaybackModelsTest {
    @Test
    fun `only VOD content is eligible to start Cast`() {
        assertFalse(isCastSupported(CastContentType.LIVE))
        assertTrue(isCastSupported(CastContentType.MOVIE))
        assertTrue(isCastSupported(CastContentType.EPISODE))
        assertFalse(shouldUseLiveCastRelay(CastContentType.LIVE, TS_MIME_TYPE))
    }

    @Test
    fun `cast session availability and suspension reduce to safe states`() {
        assertEquals(
            CastConnectionState.CONNECTING,
            reduceCastSessionState(CastSessionEvent.CONNECTING).connectionState,
        )
        assertEquals(
            CastConnectionState.REMOTE,
            reduceCastSessionState(CastSessionEvent.CONNECTED, "Salon TV").connectionState,
        )
        assertEquals(
            "Salon TV",
            reduceCastSessionState(CastSessionEvent.CONNECTED, "Salon TV").deviceName,
        )
        assertEquals(
            CastConnectionState.CONNECTING,
            reduceCastSessionState(CastSessionEvent.SUSPENDED).connectionState,
        )
        assertEquals(
            CastConnectionState.LOCAL,
            reduceCastSessionState(CastSessionEvent.DISCONNECTED).connectionState,
        )
    }

    @Test
    fun `device discovery or framework initialization never activates remote playback`() {
        assertFalse(shouldRestoreTorchRemotePlayback(false, null))
        assertFalse(shouldRestoreTorchRemotePlayback(false, "torch:xtream:1:LIVE:22"))
        assertFalse(shouldRestoreTorchRemotePlayback(true, null))
        assertFalse(shouldRestoreTorchRemotePlayback(true, "other-app:movie:42"))
        assertEquals(CastConnectionState.LOCAL, CastPlaybackState().connectionState)
    }

    @Test
    fun `only a ready Torch Player remote load activates remote playback`() {
        val mediaId = "torch:xtream:1:MOVIE:42"
        assertFalse(shouldActivateRemotePlayback(mediaId, mediaId, remoteReady = false))
        assertFalse(shouldActivateRemotePlayback(mediaId, "torch:xtream:1:MOVIE:43", remoteReady = true))
        assertTrue(shouldActivateRemotePlayback(mediaId, mediaId, remoteReady = true))
        assertTrue(shouldRestoreTorchRemotePlayback(true, mediaId))
    }

    @Test
    fun `movie and episode preserve position while live starts at live edge`() {
        assertEquals(42_000L, castStartPosition(CastContentType.MOVIE, 42_000L))
        assertEquals(42_000L, castStartPosition(CastContentType.EPISODE, 42_000L))
        assertNull(castStartPosition(CastContentType.LIVE, 42_000L))
    }

    @Test
    fun `player navigation does not imply stopping genuine remote playback`() {
        assertTrue(CastPlaybackState(CastConnectionState.REMOTE).isRemote)
        assertFalse(CastPlaybackState(CastConnectionState.CONNECTING).isRemote)
        assertFalse(CastPlaybackState(CastConnectionState.LOCAL).isRemote)
    }

    @Test
    fun `localhost timeshift urls are never eligible for cast`() {
        assertFalse(isRemoteCastUrlAllowed("http://127.0.0.1:18421/session/index.m3u8"))
        assertFalse(isRemoteCastUrlAllowed("http://localhost/session/index.m3u8"))
        assertTrue(isRemoteCastUrlAllowed("http://192.168.1.20/live/channel.ts"))
        assertTrue(isRemoteCastUrlAllowed("https://provider.example/live/channel.m3u8"))
    }

    @Test
    fun `mime mapping preserves common remote formats`() {
        assertEquals(
            "application/x-mpegURL",
            castMimeType(CastContentType.LIVE, liveFormat = LiveStreamFormat.HLS),
        )
        assertEquals(
            "video/mp2t",
            castMimeType(CastContentType.LIVE, liveFormat = LiveStreamFormat.PROGRESSIVE_MPEG_TS),
        )
        assertEquals("video/mp4", castMimeType(CastContentType.MOVIE, "mp4"))
    }

    @Test
    fun `credential-like artwork urls are rejected`() {
        assertNull(sanitizedArtworkUrl("https://user:pass@example.com/poster.jpg"))
        assertNull(sanitizedArtworkUrl("https://example.com/poster.jpg?token=secret"))
        assertEquals(
            "https://cdn.example.com/poster.jpg",
            sanitizedArtworkUrl("https://cdn.example.com/poster.jpg"),
        )
    }

    @Test
    fun `handoff stops local before remote load and restores after failure`() {
        val successfulOrder = mutableListOf<String>()
        val success = performCastHandoff(
            stopLocal = { successfulOrder += "local-stop" },
            loadRemote = { successfulOrder += "remote-load" },
            restoreLocal = { successfulOrder += "local-restore" },
        )
        assertTrue(success)
        assertEquals(listOf("local-stop", "remote-load"), successfulOrder)

        val failedOrder = mutableListOf<String>()
        val failed = performCastHandoff(
            stopLocal = { failedOrder += "local-stop" },
            loadRemote = {
                failedOrder += "remote-load"
                error("yüklenemedi")
            },
            restoreLocal = { failedOrder += "local-restore" },
        )
        assertFalse(failed)
        assertEquals(listOf("local-stop", "remote-load", "local-restore"), failedOrder)
    }

    @Test
    fun `same media does not create duplicate remote load`() {
        assertFalse(shouldLoadCastMedia("torch:xtream:1:MOVIE:10", "torch:xtream:1:MOVIE:10"))
        assertTrue(shouldLoadCastMedia("torch:xtream:1:MOVIE:10", "torch:xtream:1:MOVIE:11"))
    }

    @Test
    fun `remote progress reuses watch progress throttling and completion`() {
        assertFalse(
            WatchProgressPolicy.shouldPersist(
                PlayerContentType.MOVIE,
                45_000L,
                600_000L,
                100_000L,
                110_000L,
            ),
        )
        assertTrue(
            WatchProgressPolicy.shouldPersist(
                PlayerContentType.EPISODE,
                60_000L,
                600_000L,
                100_000L,
                115_000L,
            ),
        )
        assertTrue(WatchProgressPolicy.isCompleted(560_000L, 600_000L))
    }

    @Test
    fun `cast request text never exposes provider url or credentials`() {
        val request = CastMediaRequest(
            mediaId = "xtream:4:LIVE:22",
            playbackUrl = "http://provider.example/live/user/password/22.ts?token=secret",
            mimeType = "video/mp2t",
            contentType = CastContentType.LIVE,
            metadata = CastMediaMetadata("Kanal"),
        )

        val text = request.toString()
        assertFalse(text.contains("provider.example"))
        assertFalse(text.contains("password"))
        assertFalse(text.contains("token"))
        assertTrue(text.contains("source=gizlendi"))
    }
}
