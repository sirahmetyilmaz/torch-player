package com.recthor.torchplayer.playback.cast

import com.recthor.torchplayer.playback.timeshift.OkHttpLocalTimeshiftIngestor
import com.recthor.torchplayer.playback.timeshift.RollingTimeshiftStore
import com.recthor.torchplayer.playback.timeshift.TimeshiftUpstreamRequest
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.URL
import java.nio.file.Files
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Assume.assumeTrue
import org.junit.Test

class CastLiveRelayIntegrationTest {
    @Test
    fun `LAN server binds selected interface and serves only session HLS resources`() = runBlocking {
        val address = hostPrivateAddress()
        assumeNotNull(address)
        val token = "d".repeat(48)
        val directory = Files.createTempDirectory("cast-relay-server").resolve(token).toFile()
        val store = RollingTimeshiftStore(directory, token)
        assertTrue(store.prepare())
        val segment = ByteArray(2_048) { (it % 251).toByte() }
        directory.resolve("index.m3u8").writeText("#EXTM3U\n#EXTINF:2.0,\nsegment_00001.ts\n")
        directory.resolve("segment_00001.ts").writeBytes(segment)
        store.refreshAndEvict()
        val server = CastLiveRelayServer(store, token, requireNotNull(address))
        val endpoint = requireNotNull(server.start())

        assertEquals(address, server.boundAddress)
        assertFalse(server.boundAddress?.isLoopbackAddress == true)
        assertTrue(URL(endpoint).readText().startsWith("#EXTM3U"))
        assertArrayEquals(segment, URL(endpoint.replace("index.m3u8", "segment_00001.ts")).readBytes())

        server.stop()
    }

    @Test
    fun `synthetic progressive TS uses one ingest and produces relay playlist and segment`() = runBlocking {
        assumeTrue(System.getenv(POC_ENABLED_ENV) == "true")
        val address = hostPrivateAddress()
        assumeNotNull(address)
        val fixture = requireNotNull(javaClass.getResourceAsStream("/timeshift/synthetic.ts")).use { it.readBytes() }
        val upstream = MockWebServer()
        upstream.enqueue(MockResponse().setBody(Buffer().write(fixture)))
        upstream.start()
        val root = Files.createTempDirectory("cast-live-relay").toFile()
        val session = CastLiveRelaySession(
            sessionToken = "e".repeat(48),
            mediaId = "torch:xtream:1:LIVE:10",
            relayRoot = root,
            lanAddress = requireNotNull(address),
            ingestor = OkHttpLocalTimeshiftIngestor(OkHttpClient()),
        )
        assertTrue(session.start(TimeshiftUpstreamRequest(upstream.url("/channel.ts").toString())))
        val endpoint = awaitReady(session)
        val playlist = URL(endpoint).readText()
        val segmentName = playlist.lineSequence().first { it.endsWith(".ts") }

        assertTrue(playlist.startsWith("#EXTM3U"))
        assertTrue(URL(endpoint.replace("index.m3u8", segmentName)).readBytes().isNotEmpty())
        assertEquals(1, upstream.requestCount)
        assertEquals(1, session.upstreamConnectionAttempts)
        session.stop()
        upstream.shutdown()
    }

    private suspend fun awaitReady(session: CastLiveRelaySession): String = withTimeout(30_000L) {
        while (true) {
            when (val state = session.state.value) {
                is CastLiveRelayState.Ready -> return@withTimeout state.endpoint
                is CastLiveRelayState.Failed -> error("Relay failed safely: ${state.error}")
                else -> delay(50L)
            }
        }
        error("unreachable")
    }

    private fun hostPrivateAddress(): InetAddress? = NetworkInterface.getNetworkInterfaces().toList()
        .asSequence()
        .filter { it.isUp && !it.isLoopback && !it.isVirtual }
        .flatMap { it.inetAddresses.toList().asSequence() }
        .filterIsInstance<Inet4Address>()
        .firstOrNull(::isSafeCastRelayAddress)

    private companion object {
        const val POC_ENABLED_ENV = "TORCH_TIMESHIFT_POC_ENABLED"
    }
}
