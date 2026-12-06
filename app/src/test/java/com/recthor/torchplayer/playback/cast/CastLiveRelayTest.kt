package com.recthor.torchplayer.playback.cast

import com.recthor.torchplayer.playback.timeshift.RollingTimeshiftStore
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CastLiveRelayTest {
    @Test
    fun `relay remote load waits for three published completed segments exactly once`() {
        val gate = CastRelayStartupLoadGate(requiredPublishedSegmentCount = 3)

        assertNull(gate.onPublishedSegmentCount(1))
        assertNull(gate.onPublishedSegmentCount(2))
        assertEquals(3, gate.onPublishedSegmentCount(3))
        assertNull(gate.onPublishedSegmentCount(4))
    }

    @Test
    fun `stopping relay preparation prevents a pending remote load`() {
        val gate = CastRelayStartupLoadGate(requiredPublishedSegmentCount = 3)

        assertNull(gate.onPublishedSegmentCount(2))
        gate.stop()
        assertNull(gate.onPublishedSegmentCount(3))
        assertNull(gate.onPublishedSegmentCount(4))
    }

    @Test
    fun `live Cast relay is disabled for every live stream format`() {
        assertFalse(shouldUseLiveCastRelay(CastContentType.LIVE, "video/mp2t"))
        assertFalse(shouldUseLiveCastRelay(CastContentType.LIVE, "video/mp2t; charset=binary"))
        assertFalse(shouldUseLiveCastRelay(CastContentType.LIVE, HLS_MIME_TYPE))
        assertFalse(shouldUseLiveCastRelay(CastContentType.MOVIE, "video/mp2t"))
        assertFalse(shouldUseLiveCastRelay(CastContentType.EPISODE, "video/mp2t"))
    }

    @Test
    fun `LAN selection rejects loopback link local and public interfaces`() {
        val privateLan = InetAddress.getByName("192.168.20.14")
        assertEquals(
            privateLan,
            selectSafeCastLanAddress(
                listOf(
                    InetAddress.getByName("127.0.0.1"),
                    InetAddress.getByName("169.254.10.2"),
                    InetAddress.getByName("8.8.8.8"),
                    privateLan,
                ),
            ),
        )
        assertNull(selectSafeCastLanAddress(listOf(InetAddress.getByName("0.0.0.0"))))
    }

    @Test
    fun `relay path only serves active playlist and known segments`() {
        val token = "a".repeat(48)
        assertTrue(isSafeRelayToken(token))
        assertEquals(CastRelayResource.Playlist, resolveCastRelayResource("/$token/index.m3u8", token))
        assertEquals(
            CastRelayResource.Segment("segment_00001.ts"),
            resolveCastRelayResource("/$token/segment_00001.ts", token),
        )
        assertNull(resolveCastRelayResource("/$token/../secret", token))
        assertNull(resolveCastRelayResource("/$token/segment_00001.ts?token=x", token))
        assertNull(resolveCastRelayResource("/${"b".repeat(48)}/index.m3u8", token))
        assertNull(resolveCastRelayResource("/$token/arbitrary.txt", token))
    }

    @Test
    fun `relay Cast request uses HLS and contains no provider credential`() {
        val provider = CastMediaRequest(
            mediaId = "torch:xtream:7:LIVE:42",
            playbackUrl = "http://provider.example/live/user/password/42.ts?token=secret",
            mimeType = TS_MIME_TYPE,
            contentType = CastContentType.LIVE,
            metadata = CastMediaMetadata("Kanal"),
        )
        val relayUrl = "http://192.168.1.9:32100/${"c".repeat(48)}/index.m3u8"
        val relay = provider.withPlaybackSource(relayUrl, HLS_MIME_TYPE)

        assertEquals(relayUrl, relay.playbackUrl)
        assertEquals(HLS_MIME_TYPE, relay.mimeType)
        assertFalse(relay.playbackUrl.contains("provider.example"))
        assertFalse(relay.playbackUrl.contains("password"))
        assertFalse(relay.toString().contains(relayUrl))
    }

    @Test
    fun `handoff order releases local and timeshift before relay and remote load`() {
        val events = mutableListOf<String>()
        val success = performCastHandoff(
            stopLocal = {
                events += "local_stopped"
                events += "timeshift_released"
            },
            loadRemote = {
                events += "relay_ingest_started"
                events += "cast_remote_load"
            },
            restoreLocal = { events += "local_restored" },
        )

        assertTrue(success)
        assertEquals(
            listOf("local_stopped", "timeshift_released", "relay_ingest_started", "cast_remote_load"),
            events,
        )
    }

    @Test
    fun `relay diagnostics contain only safe request and load fields`() {
        val requestLine = castRelayHttpDiagnosticLine(
            method = "GET",
            resource = CastRelayHttpResource.SEGMENT,
            status = 200,
            segmentIndex = 12,
            bytesServed = 2_048L,
            elapsedMs = 31L,
        )
        val loadLine = castRelayLoadDiagnosticLine(
            relayState = "Ready",
            remoteLoadRequested = true,
            remotePlayerState = 1,
            mediaItemTransitionOccurred = false,
            playbackState = 2,
            playerErrorCode = -7,
            elapsedMs = 123L,
            startupSegmentCount = 3,
        )

        assertTrue(requestLine.contains("method=GET"))
        assertTrue(requestLine.contains("resource=SEGMENT"))
        assertTrue(requestLine.contains("segmentIndex=12"))
        assertTrue(requestLine.contains("bytesServed=2048"))
        assertTrue(loadLine.contains("remoteLoadRequested=true"))
        assertTrue(loadLine.contains("playerErrorCode=-7"))
        assertTrue(loadLine.contains("startupSegmentCount=3"))
        listOf(requestLine, loadLine).forEach { line ->
            assertFalse(line.contains("provider.example"))
            assertFalse(line.contains("password"))
            assertFalse(line.contains("token="))
        }
    }

    @Test
    fun `playlist diagnostics expose publication progress without endpoint data`() {
        val line = castRelayHttpDiagnosticLine(
            method = "GET",
            resource = CastRelayHttpResource.PLAYLIST,
            status = 200,
            segmentIndex = null,
            bytesServed = 256L,
            elapsedMs = 4L,
            playlistMetadata = RollingTimeshiftStore.RollingPlaylistMetadata(
                revision = 8L,
                mediaSequence = 4,
                segmentCount = 4,
                firstSegmentIndex = 4,
                lastSegmentIndex = 7,
                producerLastSegmentIndex = 7,
            ),
        )

        assertTrue(line.contains("mediaSequence=4"))
        assertTrue(line.contains("playlistSegmentCount=4"))
        assertTrue(line.contains("firstSegmentIndex=4"))
        assertTrue(line.contains("lastSegmentIndex=7"))
        assertTrue(line.contains("producerLastSegmentIndex=7"))
        assertFalse(line.contains("http://"))
        assertFalse(line.contains("token="))
    }

    @Test
    fun `relay HTTP contract supports HLS CORS GET HEAD and OPTIONS`() {
        val playlistHeaders = castRelayResponseHeaders(HLS_MIME_TYPE, 128L)
        val segmentHeaders = castRelayResponseHeaders(TS_MIME_TYPE, 2_048L)
        val optionsHeaders = castRelayResponseHeaders(
            contentType = "text/plain; charset=utf-8",
            contentLength = 0L,
            extra = mapOf("Allow" to CAST_RELAY_ALLOW_METHODS),
        )

        assertEquals(HLS_MIME_TYPE, playlistHeaders["Content-Type"])
        assertEquals("128", playlistHeaders["Content-Length"])
        assertEquals(TS_MIME_TYPE, segmentHeaders["Content-Type"])
        assertEquals("2048", segmentHeaders["Content-Length"])
        assertEquals("*", playlistHeaders["Access-Control-Allow-Origin"])
        assertEquals(CAST_RELAY_ALLOW_METHODS, playlistHeaders["Access-Control-Allow-Methods"])
        assertTrue(playlistHeaders.getValue("Access-Control-Allow-Headers").contains("Range"))
        assertEquals("close", playlistHeaders["Connection"])
        assertEquals(CAST_RELAY_ALLOW_METHODS, optionsHeaders["Allow"])
        assertTrue(isSupportedCastRelayMethod("GET"))
        assertTrue(isSupportedCastRelayMethod("HEAD"))
        assertTrue(isSupportedCastRelayMethod("OPTIONS"))
        assertFalse(isSupportedCastRelayMethod("POST"))
    }
}
