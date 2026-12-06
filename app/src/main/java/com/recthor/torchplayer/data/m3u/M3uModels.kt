package com.recthor.torchplayer.data.m3u

data class M3uChannelDraft(
    val name: String,
    val streamUrl: String,
    val groupName: String? = null,
    val logoUrl: String? = null,
    val tvgId: String? = null,
    val tvgName: String? = null,
    val channelNumber: String? = null,
    val catchupType: String? = null,
    val catchupSource: String? = null,
    val catchupDays: Int? = null,
    val contentTypeHint: String? = null,
)

data class M3uParseResult(
    val channelCount: Int,
    val malformedEntryCount: Int,
    val xmltvUrl: String? = null,
)
