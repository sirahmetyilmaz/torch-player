package com.recthor.torchplayer.data.m3u

object SyntheticM3uFactory {
    fun create(channelCount: Int, malformedEvery: Int? = null): String = buildString(channelCount * 150) {
        appendLine("#EXTM3U")
        repeat(channelCount) { index ->
            if (malformedEvery != null && index > 0 && index % malformedEvery == 0) {
                appendLine("#EXTINF:bozuk")
                appendLine("geçersiz-adres")
            }
            append("#EXTINF:-1 tvg-id=\"id-")
            append(index)
            append("\" tvg-name=\"Kanal ")
            append(index)
            append("\" tvg-logo=\"https://logo.example/")
            append(index)
            append(".png\" group-title=\"Grup ")
            append(index % 25)
            append("\" tvg-chno=\"")
            append(index + 1)
            appendLine("\",Kanal $index")
            append("http://stream.example/user/password/")
            append(index)
            appendLine(".ts?token=gizli")
        }
    }
}
