package com.iptvplayerrec

import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.app.PictureInPictureParams
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import com.iptvplayerrec.navigation.IptvAppNavigation
import com.iptvplayerrec.ui.platform.DeviceFormFactor
import com.iptvplayerrec.ui.platform.DeviceFormFactorDetector
import com.iptvplayerrec.ui.platform.LocalDeviceFormFactor
import com.iptvplayerrec.ui.platform.PlayerOrientationRequest
import com.iptvplayerrec.ui.platform.playerOrientationRequest
import com.iptvplayerrec.ui.platform.shouldSyncFullscreenFromDeviceOrientation
import com.iptvplayerrec.ui.theme.IptvPlayerTheme

class MainActivity : ComponentActivity() {
    private var isFullscreen by mutableStateOf(false)
    private var isInPictureInPicture by mutableStateOf(false)
    private var deviceFormFactor by mutableStateOf(DeviceFormFactor.PHONE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The UI is always dark, so the system bars always use light icons regardless of the system theme.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        deviceFormFactor = DeviceFormFactorDetector.fromConfiguration(resources.configuration)
        val container = (application as IptvPlayerApplication).appContainer
        handleReminderIntent(intent)
        setContent {
            CompositionLocalProvider(LocalDeviceFormFactor provides deviceFormFactor) {
                IptvPlayerTheme {
                    IptvAppNavigation(
                        container = container,
                        isFullscreen = isFullscreen,
                        onFullscreenChange = ::updateFullscreenMode,
                        supportsPictureInPicture = supportsPictureInPicture(),
                        isInPictureInPicture = isInPictureInPicture,
                        onEnterPictureInPicture = ::enterPlayerPictureInPicture,
                        onPlayerExited = ::resetPlayerOrientation,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleReminderIntent(intent)
    }

    /** A tapped reminder notification asks the UI to offer that channel. */
    private fun handleReminderIntent(intent: android.content.Intent?) {
        val key = intent?.getStringExtra(com.iptvplayerrec.core.reminders.ReminderScheduler.EXTRA_KEY) ?: return
        intent.removeExtra(com.iptvplayerrec.core.reminders.ReminderScheduler.EXTRA_KEY)
        val container = (application as IptvPlayerApplication).appContainer
        container.reminderStore.find(key)?.let(com.iptvplayerrec.core.reminders.ReminderBus::post)
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPictureInPicture = isInPictureInPictureMode
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        deviceFormFactor = DeviceFormFactorDetector.fromConfiguration(newConfig)
        if (
            shouldSyncFullscreenFromDeviceOrientation(deviceFormFactor) &&
            requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        ) {
            isFullscreen = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
            updateSystemBars(isFullscreen)
        }
    }

    private fun supportsPictureInPicture(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private fun enterPlayerPictureInPicture() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !supportsPictureInPicture()) return
        val entered = enterPictureInPictureMode(
            PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build(),
        )
        if (entered) isInPictureInPicture = true
    }

    private fun updateFullscreenMode(fullscreen: Boolean) {
        isFullscreen = fullscreen
        updateSystemBars(fullscreen)
        requestedOrientationFor(deviceFormFactor, fullscreen)?.let { requestedOrientation = it }
    }

    private fun requestedOrientationFor(
        formFactor: DeviceFormFactor,
        fullscreen: Boolean,
    ): Int? = when (playerOrientationRequest(formFactor, fullscreen)) {
        PlayerOrientationRequest.SENSOR_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        PlayerOrientationRequest.SENSOR_PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        null -> null
    }

    private fun resetPlayerOrientation() {
        isFullscreen = false
        updateSystemBars(false)
        if (deviceFormFactor == DeviceFormFactor.PHONE) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    private fun updateSystemBars(fullscreen: Boolean) {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            if (fullscreen) hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            else show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
    }
}
