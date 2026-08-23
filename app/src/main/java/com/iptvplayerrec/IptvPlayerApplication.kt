package com.iptvplayerrec

import android.app.Application
import com.iptvplayerrec.core.di.AppContainer
import com.iptvplayerrec.core.di.DefaultAppContainer
import com.iptvplayerrec.playback.timeshift.TimeshiftSessionCleaner
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class IptvPlayerApplication : Application() {
    val appContainer: AppContainer by lazy { DefaultAppContainer(applicationContext) }

    override fun onCreate() {
        super.onCreate()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            TimeshiftSessionCleaner(File(cacheDir, "timeshift")).cleanup(emptySet())
        }
    }
}
