package com.recthor.torchplayer

import android.app.Application
import androidx.media3.cast.Cast
import androidx.media3.common.util.UnstableApi
import com.recthor.torchplayer.core.di.AppContainer
import com.recthor.torchplayer.core.di.DefaultAppContainer
import com.recthor.torchplayer.core.settings.AppLanguage
import com.recthor.torchplayer.playback.timeshift.TimeshiftSessionCleaner
import com.recthor.torchplayer.ui.platform.DeviceFormFactor
import com.recthor.torchplayer.ui.platform.DeviceFormFactorDetector
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class TorchPlayerApplication : Application() {
    val appContainer: AppContainer by lazy { DefaultAppContainer(applicationContext) }

    override fun onCreate() {
        super.onCreate()
        AppLanguage.applyDefaultLocale(this)
        // Cast sender init loads the Play Services Cast framework on the main thread, which costs
        // seconds of cold start on low-end TV boxes. A TV is a cast receiver, so skip it there.
        if (DeviceFormFactorDetector.fromConfiguration(resources.configuration) != DeviceFormFactor.TELEVISION) {
            Cast.getSingletonInstance(this).initialize()
        }
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            TimeshiftSessionCleaner(File(cacheDir, "timeshift")).cleanup(emptySet())
        }
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            // Alarms are lost on reboot and on app updates.
            runCatching {
                appContainer.reminderScheduler.rescheduleAll(appContainer.appSettingsStore.reminderLeadMinutes.value)
            }
            // Make sure the live tables hold the active viewer's rows (e.g. after a crash mid-switch).
            runCatching { appContainer.userStateSwapper.switchTo(appContainer.userProfileStore.activeId.value) }
        }
    }
}
