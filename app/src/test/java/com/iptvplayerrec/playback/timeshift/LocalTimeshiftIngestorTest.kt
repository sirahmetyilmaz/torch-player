package com.iptvplayerrec.playback.timeshift

import java.io.ByteArrayOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalTimeshiftIngestorTest {
    @Test fun authorizationFailureReportsSafeHttpStageAndCode() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(403))
        server.start()
        val ingestor = OkHttpLocalTimeshiftIngestor(OkHttpClient())

        assertTrue(ingestor.start(
            TimeshiftUpstreamRequest(server.url("/live/user/password/1.ts?token=secret").toString()),
            ByteArrayOutputStream(),
        ))
        val failure = withTimeout(10_000L) {
            ingestor.state.first { it is TimeshiftIngestState.Failed } as TimeshiftIngestState.Failed
        }

        assertEquals(TimeshiftIngestError.AUTHORIZATION, failure.error)
        assertEquals(LocalTimeshiftFailureStage.UPSTREAM_OPEN, failure.stage)
        assertEquals("HTTP_403", failure.safeCode)
        ingestor.release()
        server.shutdown()
    }

    @Test fun duplicateStartUsesOnlyOneUpstreamConnectionAndRequestStringIsRedacted() = runBlocking {
        val fixture = requireNotNull(javaClass.getResourceAsStream("/timeshift/synthetic.ts")).use { it.readBytes() }
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody(Buffer().write(fixture)))
        server.start()
        val ingestor = OkHttpLocalTimeshiftIngestor(OkHttpClient())
        val request = TimeshiftUpstreamRequest(
            url = server.url("/live/user/password/1.ts").toString(),
            headers = mapOf("Authorization" to "Bearer secret"),
        )

        assertTrue(ingestor.start(request, ByteArrayOutputStream()))
        assertFalse(ingestor.start(request, ByteArrayOutputStream()))
        withTimeout(10_000L) { ingestor.state.first { it is TimeshiftIngestState.Completed } }

        assertEquals(1, server.requestCount)
        assertEquals(1, ingestor.connectionAttempts)
        assertFalse(request.toString().contains("user"))
        assertFalse(request.toString().contains("password"))
        assertFalse(request.toString().contains("secret"))
        ingestor.release()
        server.shutdown()
    }
}
