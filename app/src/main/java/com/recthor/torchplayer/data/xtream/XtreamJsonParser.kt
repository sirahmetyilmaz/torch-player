package com.recthor.torchplayer.data.xtream

import org.json.JSONArray
import org.json.JSONObject

class XtreamJsonParser {
    fun parseAccount(json: String): XtreamAccount {
        val root = JSONObject(json)
        val user = root.optJSONObject("user_info")
            ?: throw XtreamProtocolException()
        val server = root.optJSONObject("server_info")
        val status = user.flexibleString("status")
        return XtreamAccount(
            authenticated = user.flexibleBoolean("auth") ?: status.equals("active", ignoreCase = true),
            status = status,
            expiresAt = user.flexibleLong("exp_date")?.asEpochMillis(),
            createdAt = user.flexibleLong("created_at")?.asEpochMillis(),
            activeConnections = user.flexibleInt("active_cons"),
            maxConnections = user.flexibleInt("max_connections"),
            serverTimezone = server?.flexibleString("timezone"),
            allowedOutputFormats = user.stringList("allowed_output_formats"),
        )
    }

    fun parseCategories(json: String): List<XtreamCategory> = parseArray(json) { item ->
        val id = item.flexibleString("category_id") ?: return@parseArray null
        val name = item.flexibleString("category_name") ?: return@parseArray null
        XtreamCategory(id, name)
    }

    fun parseLiveStreams(json: String): List<XtreamLiveStream> = parseArray(json) { item ->
        val id = item.flexibleLong("stream_id") ?: return@parseArray null
        val name = item.flexibleString("name") ?: return@parseArray null
        XtreamLiveStream(
            providerStreamId = id,
            name = name,
            providerCategoryId = item.flexibleString("category_id"),
            streamIcon = item.flexibleString("stream_icon"),
            epgChannelId = item.flexibleString("epg_channel_id"),
            channelNumber = item.flexibleInt("num"),
            addedAt = item.flexibleLong("added")?.asEpochMillis(),
            tvArchive = item.flexibleBoolean("tv_archive") ?: false,
            tvArchiveDuration = item.flexibleInt("tv_archive_duration"),
            customSid = item.flexibleString("custom_sid"),
            directSource = sanitizeDirectSource(item.flexibleString("direct_source")),
            containerExtension = item.flexibleString("container_extension"),
        )
    }

    fun parseMovies(json: String): List<XtreamMovie> = parseArray(json) { item ->
        val id = item.flexibleLong("stream_id") ?: return@parseArray null
        val name = item.flexibleString("name") ?: return@parseArray null
        XtreamMovie(
            providerStreamId = id,
            name = name,
            providerCategoryId = item.flexibleString("category_id"),
            streamIcon = item.flexibleString("stream_icon"),
            containerExtension = item.flexibleString("container_extension"),
            addedAt = item.flexibleLong("added")?.asEpochMillis(),
            rating = item.flexibleDouble("rating"),
            rating5Based = item.flexibleDouble("rating_5based"),
            directSource = sanitizeDirectSource(item.flexibleString("direct_source")),
        )
    }

    fun parseMovieDetail(json: String): XtreamMovieDetail {
        val root = JSONObject(json)
        val info = root.optJSONObject("info") ?: root
        val movieData = root.optJSONObject("movie_data")
        val duration = info.flexibleString("duration")
        val durationSeconds = DurationNormalizer.normalizeSeconds(
            info.flexibleLong("duration_secs") ?: info.flexibleLong("duration_seconds"),
            duration,
        )
        return XtreamMovieDetail(
            plot = info.flexibleString("plot"),
            cast = info.flexibleString("cast"),
            director = info.flexibleString("director"),
            genre = info.flexibleString("genre"),
            releaseDate = info.flexibleString("release_date") ?: info.flexibleString("releasedate"),
            duration = duration,
            durationSeconds = durationSeconds,
            youtubeTrailer = info.flexibleString("youtube_trailer"),
            backdrop = info.firstString("backdrop_path", "movie_image", "cover_big"),
            tmdbId = info.flexibleString("tmdb_id") ?: movieData?.flexibleString("tmdb_id"),
        )
    }

    fun parseSeries(json: String): List<XtreamSeries> = parseArray(json) { item ->
        val id = item.flexibleLong("series_id") ?: return@parseArray null
        val name = item.flexibleString("name") ?: return@parseArray null
        XtreamSeries(
            providerSeriesId = id,
            name = name,
            providerCategoryId = item.flexibleString("category_id"),
            cover = item.flexibleString("cover"),
            plot = item.flexibleString("plot"),
            cast = item.flexibleString("cast"),
            director = item.flexibleString("director"),
            genre = item.flexibleString("genre"),
            releaseDate = item.flexibleString("releaseDate") ?: item.flexibleString("release_date"),
            rating = item.flexibleDouble("rating"),
            backdrop = item.firstString("backdrop_path"),
            lastModified = item.flexibleLong("last_modified")?.asEpochMillis(),
            tmdbId = item.flexibleString("tmdb_id"),
            youtubeTrailer = item.flexibleString("youtube_trailer"),
        )
    }

    fun parseSeriesInfo(json: String): XtreamSeriesInfo {
        val root = JSONObject(json)
        val seasonNames = mutableMapOf<Int, String?>()
        val seasonOrder = mutableListOf<Int>()
        root.optJSONArray("seasons")?.forEachObject { item ->
            item.flexibleInt("season_number")?.let {
                seasonNames[it] = item.flexibleString("name")
                seasonOrder += it
            }
        }
        val episodes = mutableListOf<XtreamEpisode>()
        val episodeSortOrders = mutableMapOf<Int, Int>()
        root.optJSONObject("episodes")?.let { episodesObject ->
            episodesObject.keys().forEach { key ->
                val seasonNumber = key.toIntOrNull() ?: return@forEach
                val values = episodesObject.optJSONArray(key) ?: return@forEach
                if (seasonNumber !in seasonOrder) seasonOrder += seasonNumber
                values.forEachObject { item ->
                    val sortOrder = episodeSortOrders[seasonNumber] ?: 0
                    episodeSortOrders[seasonNumber] = sortOrder + 1
                    runCatching { item.toEpisode(seasonNumber, sortOrder) }
                        .getOrNull()?.let(episodes::add)
                }
            }
        }
        root.optJSONArray("episodes")?.forEachObject { item ->
            val seasonNumber = item.flexibleInt("season") ?: item.flexibleInt("season_number") ?: 1
            if (seasonNumber !in seasonOrder) seasonOrder += seasonNumber
            val sortOrder = episodeSortOrders[seasonNumber] ?: 0
            episodeSortOrders[seasonNumber] = sortOrder + 1
            runCatching { item.toEpisode(seasonNumber, sortOrder) }
                .getOrNull()?.let(episodes::add)
        }
        val seasons = seasonOrder.distinct().mapIndexed { index, seasonNumber ->
            XtreamSeason(
                seasonNumber = seasonNumber,
                name = seasonNames[seasonNumber],
                episodeCount = episodes.count { it.seasonNumber == seasonNumber },
                sortOrder = index,
            )
        }
        return XtreamSeriesInfo(seasons, episodes)
    }

    private fun JSONObject.toEpisode(seasonNumber: Int, index: Int): XtreamEpisode? {
        val id = flexibleLong("id") ?: flexibleLong("stream_id") ?: return null
        val info = optJSONObject("info")
        val duration = info?.flexibleString("duration") ?: flexibleString("duration")
        val durationSeconds = DurationNormalizer.normalizeSeconds(
            info?.flexibleLong("duration_secs") ?: flexibleLong("duration_secs"),
            duration,
        )
        return XtreamEpisode(
            providerEpisodeId = id,
            seasonNumber = flexibleInt("season") ?: seasonNumber,
            episodeNumber = flexibleInt("episode_num") ?: flexibleInt("episode_number"),
            title = flexibleString("title") ?: flexibleString("name") ?: "Episode ${index + 1}",
            containerExtension = flexibleString("container_extension"),
            duration = duration,
            durationSeconds = durationSeconds,
            directSource = sanitizeDirectSource(flexibleString("direct_source")),
            image = info?.firstString("movie_image", "cover_big") ?: flexibleString("stream_icon"),
            rating = info?.flexibleDouble("rating") ?: flexibleDouble("rating"),
            releaseDate = info?.flexibleString("release_date") ?: flexibleString("release_date"),
            plot = info?.flexibleString("plot") ?: flexibleString("plot"),
            sortOrder = index,
        )
    }

    /** `get_short_epg` answer: titles and descriptions come base64 encoded, times as unix seconds. */
    fun parseShortEpg(json: String): List<XtreamEpgListing> {
        val listings = JSONObject(json).optJSONArray("epg_listings") ?: return emptyList()
        return buildList {
            listings.forEachObject { item ->
                runCatching {
                    val start = item.flexibleLong("start_timestamp") ?: return@runCatching null
                    val stop = item.flexibleLong("stop_timestamp") ?: return@runCatching null
                    val title = item.flexibleString("title")?.let(::decodeBase64Text) ?: return@runCatching null
                    if (stop <= start) null
                    else XtreamEpgListing(
                        title = title,
                        description = item.flexibleString("description")?.let(::decodeBase64Text),
                        startMs = start * 1_000L,
                        endMs = stop * 1_000L,
                    )
                }.getOrNull()?.let(::add)
            }
        }
    }

    private fun decodeBase64Text(value: String): String? = runCatching {
        String(android.util.Base64.decode(value, android.util.Base64.DEFAULT), Charsets.UTF_8)
    }.getOrDefault(value).trim().takeIf(String::isNotEmpty)

    private fun <T> parseArray(json: String, mapper: (JSONObject) -> T?): List<T> {
        val array = JSONArray(json)
        return buildList {
            array.forEachObject { item -> runCatching { mapper(item) }.getOrNull()?.let(::add) }
        }
    }
}

class XtreamProtocolException : Exception()

data class XtreamEpgListing(val title: String, val description: String?, val startMs: Long, val endMs: Long)

private fun JSONObject.flexibleString(key: String): String? {
    val value = opt(key)
    if (value == null || value === JSONObject.NULL) return null
    return value.toString().trim().takeIf(String::isNotEmpty)
}

private fun JSONObject.flexibleLong(key: String): Long? = flexibleString(key)?.toDoubleOrNull()?.toLong()
private fun JSONObject.flexibleInt(key: String): Int? = flexibleLong(key)?.toInt()
private fun JSONObject.flexibleDouble(key: String): Double? = flexibleString(key)?.toDoubleOrNull()
private fun JSONObject.flexibleBoolean(key: String): Boolean? = when (flexibleString(key)?.lowercase()) {
    "1", "true", "yes", "active" -> true
    "0", "false", "no", "disabled" -> false
    else -> null
}

private fun JSONObject.stringList(key: String): List<String> {
    val array = optJSONArray(key) ?: return flexibleString(key)
        ?.split(',')?.map(String::trim)?.filter(String::isNotEmpty).orEmpty()
    return buildList {
        for (index in 0 until array.length()) {
            array.opt(index)?.takeUnless { it === JSONObject.NULL }?.toString()?.trim()
                ?.takeIf(String::isNotEmpty)?.let(::add)
        }
    }
}

private fun JSONObject.firstString(vararg keys: String): String? {
    keys.forEach { key ->
        optJSONArray(key)?.let { array ->
            for (index in 0 until array.length()) {
                array.optString(index).trim().takeIf(String::isNotEmpty)?.let { return it }
            }
        }
        flexibleString(key)?.let { return it }
    }
    return null
}

private inline fun JSONArray.forEachObject(block: (JSONObject) -> Unit) {
    for (index in 0 until length()) optJSONObject(index)?.let(block)
}

private inline fun JSONArray.forEachObjectIndexed(block: (Int, JSONObject) -> Unit) {
    for (index in 0 until length()) optJSONObject(index)?.let { block(index, it) }
}

private fun Long.asEpochMillis(): Long = if (this in 1..9_999_999_999L) this * 1_000L else this

internal fun sanitizeDirectSource(value: String?): String? {
    val source = value?.trim()?.takeIf(String::isNotEmpty) ?: return null
    return runCatching {
        val uri = java.net.URI(source)
        source.takeIf {
            uri.scheme?.lowercase() in setOf("http", "https") &&
                uri.userInfo.isNullOrEmpty() && uri.rawQuery.isNullOrEmpty()
        }
    }.getOrNull()
}
