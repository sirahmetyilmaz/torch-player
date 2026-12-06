package com.recthor.torchplayer.playback.timeshift

import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopbackHlsServerTest {
    @Test fun serverBindsOnlyToLoopbackAndServesOnlyRegisteredPlaylistAndSegments() = runBlocking {
        val sessionId = "0123456789abcdef01234567"
        val directory = Files.createTempDirectory("loopback-hls").resolve(sessionId).toFile()
        val store = RollingTimeshiftStore(directory, sessionId)
        assertTrue(store.prepare())
        val playlist = "#EXTM3U\n#EXTINF:2.0,\nsegment_00001.ts\n".toByteArray()
        val segment = ByteArray(1_024) { (it % 251).toByte() }
        directory.resolve("index.m3u8").writeBytes(playlist)
        directory.resolve("segment_00001.ts").writeBytes(segment)
        store.refreshAndEvict()
        val server = LoopbackHlsServer(store, sessionId)
        val endpoint = requireNotNull(server.start())
        assertTrue(server.boundAddress?.isLoopbackAddress == true)
        assertEquals("127.0.0.1", server.boundAddress?.hostAddress)

        val servedPlaylist = URL(endpoint).readText()
        assertTrue(servedPlaylist.startsWith("#EXTM3U"))
        assertTrue(servedPlaylist.contains("segment_00001.ts"))
        assertArrayEquals(segment, URL(endpoint.replace("index.m3u8", "segment_00001.ts")).readBytes())
        assertEquals(404, responseCode(endpoint.replace(sessionId, "ffffffffffffffffffffffff")))
        assertEquals(404, rawResponseCode(URL(endpoint).port, "/$sessionId/%2e%2e/index.m3u8"))

        server.stop()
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

    private fun rawResponseCode(port: Int, path: String): Int = Socket("127.0.0.1", port).use { socket ->
        socket.getOutputStream().write(
            "GET $path HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n"
                .toByteArray(StandardCharsets.US_ASCII),
        )
        socket.getOutputStream().flush()
        val status = socket.getInputStream().bufferedReader(StandardCharsets.US_ASCII).readLine()
        status.split(' ')[1].toInt()
    }
}
