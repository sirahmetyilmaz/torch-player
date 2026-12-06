package com.recthor.torchplayer.ui.platform

import android.content.res.Configuration

enum class DeviceFormFactor {
    PHONE,
    TELEVISION,
}

object DeviceFormFactorDetector {
    fun fromConfiguration(configuration: Configuration): DeviceFormFactor =
        fromUiMode(configuration.uiMode)

    fun fromUiMode(uiMode: Int): DeviceFormFactor =
        if ((uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION) {
            DeviceFormFactor.TELEVISION
        } else {
            DeviceFormFactor.PHONE
        }
}

enum class PlayerOrientationRequest {
    SENSOR_LANDSCAPE,
    SENSOR_PORTRAIT,
}

fun playerOrientationRequest(
    formFactor: DeviceFormFactor,
    fullscreen: Boolean,
): PlayerOrientationRequest? = when (formFactor) {
    DeviceFormFactor.PHONE -> if (fullscreen) {
        PlayerOrientationRequest.SENSOR_LANDSCAPE
    } else {
        PlayerOrientationRequest.SENSOR_PORTRAIT
    }
    DeviceFormFactor.TELEVISION -> null
}

fun shouldSyncFullscreenFromDeviceOrientation(formFactor: DeviceFormFactor): Boolean =
    formFactor == DeviceFormFactor.PHONE
