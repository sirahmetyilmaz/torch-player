package com.recthor.torchplayer.data.xtream

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class XtreamApiClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: XtreamApiClient
    private val credentials = XtreamCredentials("sentetik-kullanici", "sentetik-sifre")

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        client = XtreamApiClient(OkHttpClient())
    }

    @After fun tearDown() = server.shutdown()

    @Test
    fun `successful auth is mapped without changing server protocol or port`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"user_info":{"auth":1,"status":"Active"},"server_info":{}}"""))
        val result = client.authenticate(server.url("/panel/").toString(), credentials)
        val request = server.takeRequest()

        assertTrue(result.authenticated)
        assertEquals("/panel/player_api.php", request.requestUrl?.encodedPath)
        assertEquals(server.port, request.requestUrl?.port)
        assertEquals("http", request.requestUrl?.scheme)
    }

    @Test
    fun `rejected auth maps to auth failure`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"user_info":{"auth":"0","status":"Disabled"}}"""))
        val failure = runCatching { client.authenticate(server.url("/").toString(), credentials) }
            .exceptionOrNull() as XtreamApiException

        assertEquals(XtreamFailure.AUTH_REJECTED, failure.failure)
        assertFalse(failure.message.orEmpty().contains(credentials.password))
    }

    @Test
    fun `XMLTV is consumed as stream from standard endpoint`() = runBlocking {
        server.enqueue(MockResponse().setBody("<tv><channel id=\"one\"/></tv>"))
        var received = ""

        client.withXmltvStream(server.url("/panel/").toString(), credentials) { input ->
            received = input.bufferedReader().readText()
        }
        val request = server.takeRequest()

        assertEquals("/panel/xmltv.php", request.requestUrl?.encodedPath)
        assertEquals("<tv><channel id=\"one\"/></tv>", received)
        assertEquals(server.port, request.requestUrl?.port)
    }

    @Test
    fun `stream URL factory encodes credentials and preserves explicit scheme port and path`() {
        val url = XtreamStreamUrlFactory.movie(
            "http://192.0.2.1:8080/panel/",
            XtreamCredentials("user name", "p@ss/word"),
            42,
            "mkv",
        )

        assertTrue(url.startsWith("http://192.0.2.1:8080/panel/movie/"))
        assertTrue(url.endsWith("/42.mkv"))
        assertFalse(url.contains("user name"))
    }
}
