package com.iptvplayerrec.data.xtream

import okhttp3.HttpUrl.Companion.toHttpUrl

object XtreamStreamUrlFactory {
    fun live(
        serverUrl: String,
        credentials: XtreamCredentials,
        streamId: Long,
        allowedOutputFormats: List<String>,
        directSource: String? = null,
    ): String = directSource ?: build(
        serverUrl,
        "live",
        credentials,
        streamId,
        selectLiveExtension(allowedOutputFormats),
    )

    fun movie(
        serverUrl: String,
        credentials: XtreamCredentials,
        streamId: Long,
        containerExtension: String?,
        directSource: String? = null,
    ): String = directSource ?: build(serverUrl, "movie", credentials, streamId, extension(containerExtension, "mp4"))

    fun episode(
        serverUrl: String,
        credentials: XtreamCredentials,
        episodeId: Long,
        containerExtension: String?,
        directSource: String? = null,
    ): String = directSource ?: build(serverUrl, "series", credentials, episodeId, extension(containerExtension, "mp4"))

    private fun build(
        serverUrl: String,
        kind: String,
        credentials: XtreamCredentials,
        id: Long,
        extension: String,
    ): String = XtreamApiClient.normalizeServerUrl(serverUrl).toHttpUrl().newBuilder()
        .addPathSegment(kind)
        .addPathSegment(credentials.username)
        .addPathSegment(credentials.password)
        .addPathSegment("$id.$extension")
        .build()
        .toString()

    private fun selectLiveExtension(formats: List<String>): String {
        val normalized = formats.map { extension(it, "") }
        return when {
            "ts" in normalized -> "ts"
            "m3u8" in normalized -> "m3u8"
            else -> normalized.firstOrNull(String::isNotEmpty) ?: "ts"
        }
    }

    private fun extension(value: String?, fallback: String): String = value.orEmpty()
        .trim().trimStart('.').lowercase()
        .filter { it.isLetterOrDigit() }
        .takeIf(String::isNotEmpty) ?: fallback
}
