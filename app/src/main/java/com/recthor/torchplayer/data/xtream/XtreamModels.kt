package com.recthor.torchplayer.data.xtream

data class XtreamCredentials(val username: String, val password: String)

data class XtreamAccount(
    val authenticated: Boolean,
    val status: String?,
    val expiresAt: Long?,
    val createdAt: Long?,
    val activeConnections: Int?,
    val maxConnections: Int?,
    val serverTimezone: String?,
    val allowedOutputFormats: List<String>,
)

data class XtreamCategory(val providerCategoryId: String, val name: String)

data class XtreamLiveStream(
    val providerStreamId: Long,
    val name: String,
    val providerCategoryId: String?,
    val streamIcon: String?,
    val epgChannelId: String?,
    val channelNumber: Int?,
    val addedAt: Long?,
    val tvArchive: Boolean,
    val tvArchiveDuration: Int?,
    val customSid: String?,
    val directSource: String?,
    val containerExtension: String?,
)

data class XtreamMovie(
    val providerStreamId: Long,
    val name: String,
    val providerCategoryId: String?,
    val streamIcon: String?,
    val containerExtension: String?,
    val addedAt: Long?,
    val rating: Double?,
    val rating5Based: Double?,
    val directSource: String?,
)

data class XtreamMovieDetail(
    val plot: String?,
    val cast: String?,
    val director: String?,
    val genre: String?,
    val releaseDate: String?,
    val duration: String?,
    val durationSeconds: Long?,
    val youtubeTrailer: String?,
    val backdrop: String?,
    val tmdbId: String?,
)

data class XtreamSeries(
    val providerSeriesId: Long,
    val name: String,
    val providerCategoryId: String?,
    val cover: String?,
    val plot: String?,
    val cast: String?,
    val director: String?,
    val genre: String?,
    val releaseDate: String?,
    val rating: Double?,
    val backdrop: String?,
    val lastModified: Long?,
    val tmdbId: String?,
    val youtubeTrailer: String?,
)

data class XtreamSeriesInfo(
    val seasons: List<XtreamSeason>,
    val episodes: List<XtreamEpisode>,
)

data class XtreamSeason(
    val seasonNumber: Int,
    val name: String?,
    val episodeCount: Int,
    val sortOrder: Int,
)

data class XtreamEpisode(
    val providerEpisodeId: Long,
    val seasonNumber: Int,
    val episodeNumber: Int?,
    val title: String,
    val containerExtension: String?,
    val duration: String?,
    val durationSeconds: Long?,
    val directSource: String?,
    val image: String?,
    val rating: Double?,
    val releaseDate: String?,
    val plot: String?,
    val sortOrder: Int,
)

data class XtreamCatalog(
    val account: XtreamAccount,
    val liveCategories: List<XtreamCategory>,
    val liveStreams: List<XtreamLiveStream>,
    val movieCategories: List<XtreamCategory>,
    val movies: List<XtreamMovie>,
    val seriesCategories: List<XtreamCategory>,
    val series: List<XtreamSeries>,
)
