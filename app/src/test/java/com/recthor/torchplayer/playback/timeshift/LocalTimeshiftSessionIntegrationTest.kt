package com.recthor.torchplayer.playback.timeshift

import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class LocalTimeshiftSessionIntegrationTest {
    @Test fun syntheticUpstreamFlowsThroughSingleIngestNativeRemuxStoreAndLoopbackHttp() = runBlocking {
        assumeTrue(System.getenv(POC_ENABLED_ENV) == "true")
        val fixture = requireNotNull(javaClass.getResourceAsStream("/timeshift/synthetic.ts")).use { it.readBytes() }
        val upstream = MockWebServer()
        repeat(2) { upstream.enqueue(MockResponse().setBody(Buffer().write(fixture))) }
        upstream.start()
        val cache = Files.createTempDirectory("local-timeshift-session").toFile()
        val manager = LocalTimeshiftSessionManager(cache, OkHttpClient())
        manager.initialize()
        val firstRequest = LocalTimeshiftSessionRequest(
            identity = TimeshiftChannelIdentity(profileId = 7L, channelId = "channel-101"),
            upstream = TimeshiftUpstreamRequest(upstream.url("/first.ts").toString()),
        )
        val first = (manager.start(firstRequest) as LocalTimeshiftStartResult.Started).session
        val firstEndpoint = awaitReady(first)

        val playlist = URL(firstEndpoint).readText()
        assertTrue(playlist.startsWith("#EXTM3U"))
        val segmentName = playlist.lineSequence().first { it.endsWith(".ts") }
        val segmentBytes = URL(firstEndpoint.replace("index.m3u8", segmentName)).readBytes()
        assertTrue(segmentBytes.isNotEmpty())
        assertEquals(1, upstream.requestCount)
        assertEquals(1, first.upstreamConnectionAttempts)

        val duplicate = manager.start(firstRequest)
        assertTrue(duplicate is LocalTimeshiftStartResult.Active)
        assertEquals(1, upstream.requestCount)

        val secondRequest = LocalTimeshiftSessionRequest(
            identity = TimeshiftChannelIdentity(profileId = 7L, channelId = "channel-102"),
            upstream = TimeshiftUpstreamRequest(upstream.url("/second.ts").toString()),
        )
        val second = (manager.start(secondRequest) as LocalTimeshiftStartResult.Started).session
        val secondEndpoint = awaitReady(second)

        assertNotEquals(first.sessionId, second.sessionId)
        assertEquals(LocalTimeshiftSessionState.Released, first.state.value)
        assertFalse(first.sessionDirectory.exists())
        assertEquals(2, upstream.requestCount)
        assertEquals(1, second.upstreamConnectionAttempts)
        assertEquals(200, responseCode(secondEndpoint))

        manager.stopActive()
        assertEquals(LocalTimeshiftSessionState.Released, second.state.value)
        assertFalse(second.sessionDirectory.exists())
        upstream.shutdown()
    }

    private suspend fun awaitReady(session: LocalTimeshiftSession): String = withTimeout(30_000L) {
        while (true) {
            when (val state = session.state.value) {
                is LocalTimeshiftSessionState.Ready -> return@withTimeout state.endpoint
                is LocalTimeshiftSessionState.Failed -> error("Session failed safely: ${state.error}")
                else -> delay(50L)
            }
        }
        error("unreachable")
    }

    private fun responseCode(url: String): Int = (URL(url).openConnection() as HttpURLConnection).run {
        connectTimeout = 2_000
        readTimeout = 2_000
        try {
            responseCode
        } finally {
            disconnect()
        }
    }

    private companion object {
        const val POC_ENABLED_ENV = "TORCH_TIMESHIFT_POC_ENABLED"
    }
}
