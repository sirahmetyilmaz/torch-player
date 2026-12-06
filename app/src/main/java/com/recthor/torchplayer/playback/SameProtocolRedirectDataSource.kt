package com.recthor.torchplayer.playback

import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource

/**
 * IPTV oynatıcısının başlangıç protokolünü redirect boyunca korur. Bu katman,
 * DataSource davranışı değişse bile beklenmeyen HTTP↔HTTPS protokol geçişlerinde
 * veri okunmadan bağlantıyı kapatır.
 */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
internal class SameProtocolRedirectDataSource(
    private val upstream: HttpDataSource,
) : HttpDataSource by upstream {
    override fun open(dataSpec: DataSpec): Long {
        val length = upstream.open(dataSpec)
        val initialScheme = dataSpec.uri.scheme?.lowercase()
        val finalScheme = upstream.uri?.scheme?.lowercase()
        if (initialScheme != null && finalScheme != null && initialScheme != finalScheme) {
            upstream.close()
            throw HttpDataSource.HttpDataSourceException(
                "Protokoller arası HTTP yönlendirmesi engellendi.",
                dataSpec,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN,
            )
        }
        return length
    }

    class Factory(
        private val upstream: HttpDataSource.Factory,
    ) : HttpDataSource.Factory {
        override fun createDataSource(): HttpDataSource =
            SameProtocolRedirectDataSource(upstream.createDataSource())

        override fun setDefaultRequestProperties(
            defaultRequestProperties: Map<String, String>,
        ): Factory {
            upstream.setDefaultRequestProperties(defaultRequestProperties)
            return this
        }
    }
}
