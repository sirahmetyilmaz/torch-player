package com.iptvplayerrec

import android.app.Application
import com.iptvplayerrec.core.di.AppContainer
import com.iptvplayerrec.core.di.DefaultAppContainer

class IptvPlayerApplication : Application() {
    val appContainer: AppContainer by lazy { DefaultAppContainer(applicationContext) }
}

