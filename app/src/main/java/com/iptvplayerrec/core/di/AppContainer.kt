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
import kotlinx.coroutines.flow.stateIn

interface AppContainer {
    val playlistRepository: PlaylistRepository
    val xtreamRepository: XtreamRepository
    val activeProfileStore: ActiveProfileStore
    val contentFilterStore: ContentFilterStore
    val displayPreferencesStore: DisplayPreferencesStore
    val categoryPreferencesStore: com.iptvplayerrec.core.settings.CategoryPreferencesStore
    val parentalLockStore: com.iptvplayerrec.core.settings.ParentalLockStore
    val appSettingsStore: com.iptvplayerrec.core.settings.AppSettingsStore
    val userProfileStore: com.iptvplayerrec.core.settings.UserProfileStore
    val userStateSwapper: com.iptvplayerrec.data.local.UserStateSwapper
    val reminderStore: com.iptvplayerrec.core.reminders.ReminderStore
    val reminderScheduler: com.iptvplayerrec.core.reminders.ReminderScheduler
    val sleepTimer: com.iptvplayerrec.playback.SleepTimer
    val autoRefresher: com.iptvplayerrec.core.refresh.AutoRefresher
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
        com.iptvplayerrec.core.settings.ParentalLockStore(applicationContext)
    }
    override val categoryPreferencesStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        com.iptvplayerrec.core.settings.CategoryPreferencesStore(applicationContext, userProfileStore.activeId)
    }
    private val appScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
    override val appSettingsStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        com.iptvplayerrec.core.settings.AppSettingsStore(applicationContext)
    }
    override val userProfileStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        com.iptvplayerrec.core.settings.UserProfileStore(applicationContext, applicationContext.getString(com.iptvplayerrec.R.string.main_user_name))
    }
    override val userStateSwapper by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        com.iptvplayerrec.data.local.UserStateSwapper(database)
    }
    override val reminderStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        com.iptvplayerrec.core.reminders.ReminderStore(applicationContext)
    }
    override val reminderScheduler by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        com.iptvplayerrec.core.reminders.ReminderScheduler(applicationContext, reminderStore)
    }
    override val autoRefresher by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        com.iptvplayerrec.core.refresh.AutoRefresher(appSettingsStore, playlistRepository, xtreamRepository)
    }
    override val sleepTimer by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { com.iptvplayerrec.playback.SleepTimer(appScope) }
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
        // Cast is not initialized on TV (see IptvPlayerApplication), so no cast wrapper there.
        return if (isTelevision) local else castPlaybackManager.wrap(local)
    }

    override fun createDirectPlayerController(): PlayerController =
        Media3PlayerController(context = applicationContext)
}
