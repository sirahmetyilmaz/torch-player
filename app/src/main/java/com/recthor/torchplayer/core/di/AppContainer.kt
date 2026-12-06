package com.recthor.torchplayer.core.di

import android.content.Context
import com.recthor.torchplayer.core.security.AndroidCredentialCipher
import com.recthor.torchplayer.core.security.CredentialCipher
import com.recthor.torchplayer.core.settings.ActiveProfileStore
import com.recthor.torchplayer.core.settings.ContentFilterStore
import com.recthor.torchplayer.core.settings.DisplayPreferencesStore
import com.recthor.torchplayer.data.local.IptvDatabase
import com.recthor.torchplayer.data.repository.PlaylistRepository
import com.recthor.torchplayer.data.repository.XtreamRepository
import com.recthor.torchplayer.data.xtream.XtreamApiClient
import com.recthor.torchplayer.playback.Media3PlayerController
import com.recthor.torchplayer.playback.PlayerController
import com.recthor.torchplayer.playback.timeshift.LocalTimeshiftSessionManager
import com.recthor.torchplayer.playback.cast.CastPlaybackManager
import com.recthor.torchplayer.playback.cast.AndroidCastLanAddressProvider
import com.recthor.torchplayer.playback.cast.AndroidCastRelayForegroundController
import com.recthor.torchplayer.playback.cast.CastLiveRelaySessionManager
import com.recthor.torchplayer.ui.platform.DeviceFormFactor
import com.recthor.torchplayer.ui.platform.DeviceFormFactorDetector
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import kotlinx.coroutines.flow.stateIn

interface AppContainer {
    val playlistRepository: PlaylistRepository
    val xtreamRepository: XtreamRepository
    val activeProfileStore: ActiveProfileStore
    val contentFilterStore: ContentFilterStore
    val displayPreferencesStore: DisplayPreferencesStore
    val categoryPreferencesStore: com.recthor.torchplayer.core.settings.CategoryPreferencesStore
    val parentalLockStore: com.recthor.torchplayer.core.settings.ParentalLockStore
    val appSettingsStore: com.recthor.torchplayer.core.settings.AppSettingsStore
    val userProfileStore: com.recthor.torchplayer.core.settings.UserProfileStore
    val userStateSwapper: com.recthor.torchplayer.data.local.UserStateSwapper
    val reminderStore: com.recthor.torchplayer.core.reminders.ReminderStore
    val reminderScheduler: com.recthor.torchplayer.core.reminders.ReminderScheduler
    val sleepTimer: com.recthor.torchplayer.playback.SleepTimer
    val autoRefresher: com.recthor.torchplayer.core.refresh.AutoRefresher
    /** +18 filter as applied: the user switch, or always on for a kids profile. */
    val effectiveHideAdultContent: kotlinx.coroutines.flow.StateFlow<Boolean>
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
        com.recthor.torchplayer.core.settings.ParentalLockStore(applicationContext)
    }
    override val categoryPreferencesStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        com.recthor.torchplayer.core.settings.CategoryPreferencesStore(applicationContext, userProfileStore.activeId)
    }
    private val appScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
    override val appSettingsStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        com.recthor.torchplayer.core.settings.AppSettingsStore(applicationContext)
    }
    override val userProfileStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        com.recthor.torchplayer.core.settings.UserProfileStore(applicationContext, applicationContext.getString(com.recthor.torchplayer.R.string.main_user_name))
    }
    override val userStateSwapper by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        com.recthor.torchplayer.data.local.UserStateSwapper(database)
    }
    override val reminderStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        com.recthor.torchplayer.core.reminders.ReminderStore(applicationContext)
    }
    override val reminderScheduler by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        com.recthor.torchplayer.core.reminders.ReminderScheduler(applicationContext, reminderStore)
    }
    override val autoRefresher by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        com.recthor.torchplayer.core.refresh.AutoRefresher(appSettingsStore, playlistRepository, xtreamRepository)
    }
    override val sleepTimer by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { com.recthor.torchplayer.playback.SleepTimer(appScope) }
    override val effectiveHideAdultContent: kotlinx.coroutines.flow.StateFlow<Boolean> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        kotlinx.coroutines.flow.combine(contentFilterStore.hideAdultContent, userProfileStore.activeIsKid) { hide, kid -> hide || kid }
            .stateIn(appScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, contentFilterStore.hideAdultContent.value || userProfileStore.activeIsKid.value)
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
            hideAdultContent = effectiveHideAdultContent,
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
            hideAdultContent = effectiveHideAdultContent,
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
        // Cast is not initialized on TV (see TorchPlayerApplication), so no cast wrapper there.
        return if (isTelevision) local else castPlaybackManager.wrap(local)
    }

    override fun createDirectPlayerController(): PlayerController =
        Media3PlayerController(context = applicationContext)
}
