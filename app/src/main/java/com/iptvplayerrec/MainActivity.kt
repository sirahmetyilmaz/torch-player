package com.iptvplayerrec

import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import com.iptvplayerrec.navigation.IptvAppNavigation
import com.iptvplayerrec.ui.theme.IptvPlayerTheme

class MainActivity : ComponentActivity() {
    private var isFullscreen by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as IptvPlayerApplication).appContainer
        setContent {
            IptvPlayerTheme {
                IptvAppNavigation(
                    container = container,
                    isFullscreen = isFullscreen,
                    onFullscreenChange = ::updateFullscreenMode,
                )
            }
        }
    }

    private fun updateFullscreenMode(fullscreen: Boolean) {
        isFullscreen = fullscreen
        WindowCompat.getInsetsController(window, window.decorView).apply {
            if (fullscreen) hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            else show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
        requestedOrientation = if (fullscreen) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
}
