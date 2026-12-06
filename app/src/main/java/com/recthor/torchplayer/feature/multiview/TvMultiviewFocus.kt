package com.recthor.torchplayer.feature.multiview

import com.recthor.torchplayer.playback.MultiviewLayoutMode

internal enum class TvGridDirection { LEFT, RIGHT, UP, DOWN }

/** Returns the current slot on a grid edge so focus never escapes to system UI. */
internal fun tvMultiviewNeighbor(
    layoutMode: MultiviewLayoutMode,
    isLandscape: Boolean,
    tileId: Int,
    direction: TvGridDirection,
): Int = when (layoutMode) {
    MultiviewLayoutMode.TWO -> when {
        isLandscape && direction == TvGridDirection.LEFT && tileId == 1 -> 0
        isLandscape && direction == TvGridDirection.RIGHT && tileId == 0 -> 1
        !isLandscape && direction == TvGridDirection.UP && tileId == 1 -> 0
        !isLandscape && direction == TvGridDirection.DOWN && tileId == 0 -> 1
        else -> tileId
    }
    MultiviewLayoutMode.FOUR -> when (direction) {
        TvGridDirection.LEFT -> if (tileId % 2 == 1) tileId - 1 else tileId
        TvGridDirection.RIGHT -> if (tileId % 2 == 0) tileId + 1 else tileId
        TvGridDirection.UP -> if (tileId >= 2) tileId - 2 else tileId
        TvGridDirection.DOWN -> if (tileId <= 1) tileId + 2 else tileId
    }
}

internal fun restoredMultiviewFocusTile(
    focusedTileId: Int,
    layoutMode: MultiviewLayoutMode,
): Int = focusedTileId.coerceIn(0, layoutMode.tileCount - 1)

