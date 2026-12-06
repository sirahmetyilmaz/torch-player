package com.recthor.torchplayer.ui.platform

import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

data class TvFocusVisualState(
    val scale: Float,
    val borderWidthDp: Int,
    val borderAlpha: Float,
)

fun tvFocusVisualState(
    formFactor: DeviceFormFactor,
    isFocused: Boolean,
): TvFocusVisualState = when {
    formFactor != DeviceFormFactor.TELEVISION -> TvFocusVisualState(
        scale = 1f,
        borderWidthDp = 0,
        borderAlpha = 0f,
    )
    // Viewed from a couch: the focused item must be obvious at a glance.
    isFocused -> TvFocusVisualState(
        scale = 1.06f,
        borderWidthDp = 3,
        borderAlpha = 1f,
    )
    else -> TvFocusVisualState(
        scale = 1f,
        borderWidthDp = 0,
        borderAlpha = 0f,
    )
}

/**
 * Applies only the visual part of the TV focus treatment.  Interactive Material
 * components already own a focus target, so adding [tvFocusable] to them would
 * create a second target.  Use this before their clickable/button modifier.
 */
@Composable
fun Modifier.tvFocusVisual(
    formFactor: DeviceFormFactor = LocalDeviceFormFactor.current,
): Modifier {
    if (formFactor != DeviceFormFactor.TELEVISION) return this
    var isFocused by remember { mutableStateOf(false) }
    val visualState = tvFocusVisualState(formFactor, isFocused)
    return this
        .onFocusChanged { isFocused = it.isFocused }
        .graphicsLayer {
            scaleX = visualState.scale
            scaleY = visualState.scale
        }
        .zIndex(if (isFocused) 1f else 0f)
        .border(
            width = visualState.borderWidthDp.dp,
            color = Color.White.copy(alpha = visualState.borderAlpha),
            shape = RoundedCornerShape(14.dp),
        )
}

/** Keeps restoration decisions identity based, never index based. */
fun resolveTvFocusKey(
    formFactor: DeviceFormFactor,
    rememberedKey: String?,
    visibleKeys: List<String>,
): String? = when {
    formFactor != DeviceFormFactor.TELEVISION -> null
    rememberedKey != null && rememberedKey in visibleKeys -> rememberedKey
    else -> visibleKeys.firstOrNull()
}

@Composable
fun Modifier.tvFocusable(
    enabled: Boolean = true,
    formFactor: DeviceFormFactor = LocalDeviceFormFactor.current,
): Modifier {
    if (formFactor != DeviceFormFactor.TELEVISION) return this
    return this.tvFocusVisual(formFactor)
        .focusable(enabled = enabled)
}
