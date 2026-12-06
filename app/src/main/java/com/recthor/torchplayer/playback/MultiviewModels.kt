package com.recthor.torchplayer.playback

enum class MultiviewLayoutMode(val tileCount: Int) {
    TWO(2),
    FOUR(4),
}

data class MultiviewChannelIdentity(
    val profileId: Long,
    val sourceType: LiveSourceType,
    val contentId: Long,
)

data class MultiviewChannel(
    val identity: MultiviewChannelIdentity,
    val name: String,
    val imageUrl: String? = null,
    val currentProgramTitle: String? = null,
)

enum class MultiviewTilePlaybackState {
    EMPTY,
    LOADING,
    PLAYING,
    PAUSED,
    ERROR,
}

data class MultiviewTileState(
    val tileId: Int,
    val channel: MultiviewChannel? = null,
    val playbackState: MultiviewTilePlaybackState = MultiviewTilePlaybackState.EMPTY,
    val playerAttached: Boolean = false,
)

data class MultiviewUiState(
    val layoutMode: MultiviewLayoutMode = MultiviewLayoutMode.TWO,
    val tiles: List<MultiviewTileState> = initialMultiviewTiles(),
    val activeAudioTileId: Int = 0,
    val pickerTileId: Int? = null,
    val message: String? = null,
) {
    val visibleTiles: List<MultiviewTileState>
        get() = tiles.take(layoutMode.tileCount)
}

fun initialMultiviewTiles(): List<MultiviewTileState> =
    List(MultiviewLayoutMode.FOUR.tileCount) { MultiviewTileState(tileId = it) }

sealed interface MultiviewChannelAssignment {
    data class Accepted(val state: MultiviewUiState) : MultiviewChannelAssignment
    data object Duplicate : MultiviewChannelAssignment
    data object InvalidTile : MultiviewChannelAssignment
}

fun assignMultiviewChannel(
    state: MultiviewUiState,
    tileId: Int,
    channel: MultiviewChannel,
): MultiviewChannelAssignment {
    if (tileId !in 0 until state.layoutMode.tileCount) return MultiviewChannelAssignment.InvalidTile
    if (state.tiles.any { it.tileId != tileId && it.channel?.identity == channel.identity }) {
        return MultiviewChannelAssignment.Duplicate
    }
    return MultiviewChannelAssignment.Accepted(
        state.copy(
            tiles = state.tiles.map { tile ->
                if (tile.tileId == tileId) {
                    tile.copy(
                        channel = channel,
                        playbackState = MultiviewTilePlaybackState.LOADING,
                        playerAttached = false,
                    )
                } else {
                    tile
                }
            },
            activeAudioTileId = tileId,
            pickerTileId = null,
            message = null,
        ),
    )
}

/** TV replacement may keep a different tile audible while focus/picker move independently. */
fun preserveMultiviewActiveAudioTile(
    previousState: MultiviewUiState,
    assignedState: MultiviewUiState,
    preserveActiveAudio: Boolean,
): MultiviewUiState = if (preserveActiveAudio) {
    assignedState.copy(activeAudioTileId = previousState.activeAudioTileId)
} else {
    assignedState
}

fun updateMultiviewTilePlayback(
    state: MultiviewUiState,
    tileId: Int,
    playbackState: MultiviewTilePlaybackState,
    playerAttached: Boolean,
): MultiviewUiState = state.copy(
    tiles = state.tiles.map { tile ->
        if (tile.tileId == tileId) {
            tile.copy(playbackState = playbackState, playerAttached = playerAttached)
        } else {
            tile
        }
    },
)

fun changeMultiviewLayout(
    state: MultiviewUiState,
    layoutMode: MultiviewLayoutMode,
): MultiviewUiState {
    val retainedTileIds = 0 until layoutMode.tileCount
    val retainedTiles = state.tiles.map { tile ->
        if (tile.tileId in retainedTileIds) tile else MultiviewTileState(tile.tileId)
    }
    val activeAudioTileId = state.activeAudioTileId.takeIf { activeId ->
        activeId in retainedTileIds && retainedTiles.getOrNull(activeId)?.channel != null
    } ?: retainedTiles.firstOrNull { it.tileId in retainedTileIds && it.channel != null }?.tileId ?: 0
    return state.copy(
        layoutMode = layoutMode,
        tiles = retainedTiles,
        activeAudioTileId = activeAudioTileId,
        pickerTileId = state.pickerTileId?.takeIf { it in retainedTileIds },
    )
}

fun shouldKeepMultiviewSession(initialProfileId: Long, activeProfileId: Long?): Boolean =
    activeProfileId == initialProfileId

fun shouldRecordMultiviewRecent(
    lastRecorded: MultiviewChannelIdentity?,
    selected: MultiviewChannelIdentity,
): Boolean = lastRecorded != selected
