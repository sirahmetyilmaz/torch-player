package com.recthor.torchplayer.data.xtream

import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

interface XtreamService {
    suspend fun authenticate(serverUrl: String, credentials: XtreamCredentials): XtreamAccount
    suspend fun fetchCatalog(serverUrl: String, credentials: XtreamCredentials, account: XtreamAccount): XtreamCatalog
    suspend fun fetchMovieDetail(serverUrl: String, credentials: XtreamCredentials, streamId: Long): XtreamMovieDetail
    suspend fun fetchSeriesInfo(serverUrl: String, credentials: XtreamCredentials, seriesId: Long): XtreamSeriesInfo
    suspend fun withXmltvStream(serverUrl: String, credentials: XtreamCredentials, consume: suspend (InputStream) -> Unit) { throw UnsupportedOperationException() }
    suspend fun fetchShortEpg(serverUrl: String, credentials: XtreamCredentials, streamId: Long, limit: Int): List<XtreamEpgListing> =
        throw UnsupportedOperationException()
}

class XtreamApiClient(
    private val httpClient: OkHttpClient,
    private val parser: XtreamJsonParser = XtreamJsonParser(),
) : XtreamService {
    override suspend fun withXmltvStream(serverUrl: String, credentials: XtreamCredentials, consume: suspend (InputStream) -> Unit) = withContext(Dispatchers.IO) {
        val base = normalizeServerUrl(serverUrl).toHttpUrlOrNull() ?: throw XtreamApiException(XtreamFailure.INVALID_SERVER)
        val url = base.newBuilder().addPathSegment("xmltv.php").addQueryParameter("username", credentials.username).addQueryParameter("password", credentials.password).build()
        try { httpClient.newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT).build()).execute().use { response ->
            if (!response.isSuccessful) throw XtreamApiException(XtreamFailure.UNREACHABLE)
            consume(requireNotNull(response.body).byteStream())
        } } catch (e: XtreamApiException) { throw e } catch (e: IOException) { throw XtreamApiException(XtreamFailure.UNREACHABLE, e) }
    }
    override suspend fun authenticate(serverUrl: String, credentials: XtreamCredentials): XtreamAccount =
        withContext(Dispatchers.IO) {
            val account = parser.parseAccount(execute(serverUrl, credentials, null, null))
            if (!account.authenticated) throw XtreamApiException(XtreamFailure.AUTH_REJECTED)
            account
        }

    override suspend fun fetchCatalog(
        serverUrl: String,
        credentials: XtreamCredentials,
        account: XtreamAccount,
    ): XtreamCatalog = coroutineScope {
        val live = async(Dispatchers.IO) {
            parser.parseCategories(execute(serverUrl, credentials, "get_live_categories", null)) to
                parser.parseLiveStreams(execute(serverUrl, credentials, "get_live_streams", null))
        }
        val movies = async(Dispatchers.IO) {
            parser.parseCategories(execute(serverUrl, credentials, "get_vod_categories", null)) to
                parser.parseMovies(execute(serverUrl, credentials, "get_vod_streams", null))
        }
        val series = async(Dispatchers.IO) {
            parser.parseCategories(execute(serverUrl, credentials, "get_series_categories", null)) to
                parser.parseSeries(execute(serverUrl, credentials, "get_series", null))
        }
        val liveResult = live.await()
        val movieResult = movies.await()
        val seriesResult = series.await()
        XtreamCatalog(
            account = account,
            liveCategories = liveResult.first,
            liveStreams = liveResult.second,
            movieCategories = movieResult.first,
            movies = movieResult.second,
            seriesCategories = seriesResult.first,
            series = seriesResult.second,
        )
    }

    override suspend fun fetchShortEpg(
        serverUrl: String,
        credentials: XtreamCredentials,
        streamId: Long,
        limit: Int,
    ): List<XtreamEpgListing> = withContext(Dispatchers.IO) {
        parser.parseShortEpg(
            execute(serverUrl, credentials, "get_short_epg", "stream_id" to streamId.toString(), "limit" to limit.toString()),
        )
    }

    override suspend fun fetchMovieDetail(
        serverUrl: String,
        credentials: XtreamCredentials,
        streamId: Long,
    ): XtreamMovieDetail = withContext(Dispatchers.IO) {
        parser.parseMovieDetail(execute(serverUrl, credentials, "get_vod_info", "vod_id" to streamId.toString()))
    }

    override suspend fun fetchSeriesInfo(
        serverUrl: String,
        credentials: XtreamCredentials,
        seriesId: Long,
    ): XtreamSeriesInfo = withContext(Dispatchers.IO) {
        parser.parseSeriesInfo(execute(serverUrl, credentials, "get_series_info", "series_id" to seriesId.toString()))
    }

    private fun execute(
        serverUrl: String,
        credentials: XtreamCredentials,
        action: String?,
        extra: Pair<String, String>?,
        vararg more: Pair<String, String>,
    ): String {
        val url = buildApiUrl(serverUrl, credentials, action, listOfNotNull(extra) + more)
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        try {
            httpClient.newCall(request).execute().use { response ->
                if (response.code == 401 || response.code == 403) {
                    throw XtreamApiException(XtreamFailure.AUTH_REJECTED)
                }
                if (!response.isSuccessful) throw XtreamApiException(XtreamFailure.UNREACHABLE)
                return response.body.string()
            }
        } catch (error: XtreamApiException) {
            throw error
        } catch (error: SocketTimeoutException) {
            throw XtreamApiException(XtreamFailure.TIMEOUT, error)
        } catch (error: XtreamProtocolException) {
            throw XtreamApiException(XtreamFailure.INVALID_RESPONSE, error)
        } catch (error: IOException) {
            throw XtreamApiException(XtreamFailure.UNREACHABLE, error)
        } catch (error: Exception) {
            throw XtreamApiException(XtreamFailure.INVALID_RESPONSE, error)
        }
    }

    private fun buildApiUrl(
        serverUrl: String,
        credentials: XtreamCredentials,
        action: String?,
        extras: List<Pair<String, String>>,
    ): HttpUrl {
        val base = normalizeServerUrl(serverUrl).toHttpUrlOrNull()
            ?: throw XtreamApiException(XtreamFailure.INVALID_SERVER)
        return base.newBuilder()
            .addPathSegment("player_api.php")
            .addQueryParameter("username", credentials.username)
            .addQueryParameter("password", credentials.password)
            .apply {
                action?.let { addQueryParameter("action", it) }
                extras.forEach { addQueryParameter(it.first, it.second) }
            }
            .build()
    }

    companion object {
        private const val USER_AGENT = "TorchPlayer/1.0"

        fun normalizeServerUrl(value: String): String {
            val trimmed = value.trim()
            val url = trimmed.toHttpUrlOrNull()
                ?: throw XtreamApiException(XtreamFailure.INVALID_SERVER)
            if (url.scheme !in setOf("http", "https")) {
                throw XtreamApiException(XtreamFailure.INVALID_SERVER)
            }
            val normalizedPath = url.encodedPath.trimEnd('/')
            return url.newBuilder().encodedPath(if (normalizedPath.isEmpty()) "/" else normalizedPath).query(null).fragment(null).build().toString().trimEnd('/')
        }
    }
}

enum class XtreamFailure {
    INVALID_SERVER,
    AUTH_REJECTED,
    UNREACHABLE,
    INVALID_RESPONSE,
    TIMEOUT,
}

class XtreamApiException(val failure: XtreamFailure, cause: Throwable? = null) : Exception(failure.name, cause)
