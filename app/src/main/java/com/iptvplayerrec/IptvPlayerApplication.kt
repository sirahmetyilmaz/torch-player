package com.iptvplayerrec

import android.app.Application
import androidx.media3.cast.Cast
import androidx.media3.common.util.UnstableApi
import com.iptvplayerrec.core.di.AppContainer
import com.iptvplayerrec.core.di.DefaultAppContainer
import com.iptvplayerrec.playback.timeshift.TimeshiftSessionCleaner
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class IptvPlayerApplication : Application() {
    val appContainer: AppContainer by lazy { DefaultAppContainer(applicationContext) }

    override fun onCreate() {
        super.onCreate()
        Cast.getSingletonInstance(this).initialize()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            TimeshiftSessionCleaner(File(cacheDir, "timeshift")).cleanup(emptySet())
        }
    }
}
