package com.iptvplayerrec.core.di

import android.content.Context
import com.iptvplayerrec.core.security.AndroidCredentialCipher
import com.iptvplayerrec.core.security.CredentialCipher
import com.iptvplayerrec.core.settings.ActiveProfileStore
import com.iptvplayerrec.core.settings.ContentFilterStore
import com.iptvplayerrec.core.settings.DisplayPreferencesStore
import com.iptvplayerrec.data.local.IptvDatabase
import com.iptvplayerrec.data.repository.PlaylistRepository
import com.iptvplayerrec.data.repository.XtreamRepository
import com.iptvplayerrec.data.xtream.XtreamApiClient
import com.iptvplayerrec.playback.Media3PlayerController
import com.iptvplayerrec.playback.PlayerController
import com.iptvplayerrec.playback.timeshift.LocalTimeshiftSessionManager
import com.iptvplayerrec.playback.cast.CastPlaybackManager
import com.iptvplayerrec.playback.cast.AndroidCastLanAddressProvider
import com.iptvplayerrec.playback.cast.AndroidCastRelayForegroundController
import com.iptvplayerrec.playback.cast.CastLiveRelaySessionManager
import com.iptvplayerrec.ui.platform.DeviceFormFactor
import com.iptvplayerrec.ui.platform.DeviceFormFactorDetector
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

interface AppContainer {
    val playlistRepository: PlaylistRepository
    val xtreamRepository: XtreamRepository
    val activeProfileStore: ActiveProfileStore
    val contentFilterStore: ContentFilterStore
    val displayPreferencesStore: DisplayPreferencesStore
    val categoryPreferencesStore: com.iptvplayerrec.core.settings.CategoryPreferencesStore
    val parentalLockStore: com.iptvplayerrec.core.settings.ParentalLockStore
    fun createPlayerController(): PlayerController
    fun createDirectPlayerController(): PlayerController
}

class DefaultAppContainer(
    private val applicationContext: Context,
) : AppContainer {
    override val activeProfileStore: ActiveProfileStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ActiveProfileStore(applicationContext)
    }
    override val contentFilterStore: ContentFilterStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ContentFilterStore(applicationContext)
    }
    override val displayPreferencesStore: DisplayPreferencesStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        DisplayPreferencesStore(applicationContext)
    }
    override val parentalLockStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        com.iptvplayerrec.core.settings.ParentalLockStore(applicationContext)
    }
    override val categoryPreferencesStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        com.iptvplayerrec.core.settings.CategoryPreferencesStore(applicationContext)
    }
    private val database by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        IptvDatabase.create(applicationContext)
    }

    private val playlistHttpClient by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    override val playlistRepository: PlaylistRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        PlaylistRepository(
            database,
            playlistHttpClient,
            hideAdultContent = contentFilterStore.hideAdultContent,
            channelSort = displayPreferencesStore.channelSort,
            userHiddenCategories = categoryPreferencesStore::hiddenCategories,
        )
    }

    private val credentialCipher: CredentialCipher by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AndroidCredentialCipher()
    }

    override val xtreamRepository: XtreamRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        XtreamRepository(
            database,
            XtreamApiClient(playlistHttpClient),
            credentialCipher,
            hideAdultContent = contentFilterStore.hideAdultContent,
            channelSort = displayPreferencesStore.channelSort,
            userHiddenCategories = categoryPreferencesStore::hiddenCategories,
        )
    }

    private val castPlaybackManager: CastPlaybackManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        CastPlaybackManager(
            context = applicationContext,
            liveRelayManager = CastLiveRelaySessionManager(
                cacheDirectory = applicationContext.cacheDir,
                httpClient = playlistHttpClient,
                lanAddressProvider = AndroidCastLanAddressProvider(applicationContext),
                foregroundController = AndroidCastRelayForegroundController(applicationContext),
            ),
        )
    }

    private val isTelevision: Boolean
        get() = DeviceFormFactorDetector.fromConfiguration(applicationContext.resources.configuration) ==
            DeviceFormFactor.TELEVISION

    override fun createPlayerController(): PlayerController {
        val local = Media3PlayerController(
            context = applicationContext,
            localTimeshiftManager = LocalTimeshiftSessionManager(
                cacheDirectory = applicationContext.cacheDir,
                httpClient = playlistHttpClient,
            ),
        )
        // Cast is not initialized on TV (see IptvPlayerApplication), so no cast wrapper there.
        return if (isTelevision) local else castPlaybackManager.wrap(local)
    }

    override fun createDirectPlayerController(): PlayerController =
        Media3PlayerController(context = applicationContext)
}
