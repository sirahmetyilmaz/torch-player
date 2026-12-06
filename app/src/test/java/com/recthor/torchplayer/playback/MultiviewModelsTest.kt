package com.recthor.torchplayer.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiviewModelsTest {
    private fun channel(id: Long) = MultiviewChannel(
        MultiviewChannelIdentity(7L, LiveSourceType.XTREAM, id),
        "Kanal $id",
    )

    @Test
    fun `duplicate channel is blocked across tiles`() {
        val assignment = assignMultiviewChannel(MultiviewUiState(), 0, channel(10))
        assertTrue(assignment is MultiviewChannelAssignment.Accepted)
        val first = (assignment as MultiviewChannelAssignment.Accepted).state

        assertTrue(assignMultiviewChannel(first, 1, channel(10)) is MultiviewChannelAssignment.Duplicate)
    }

    @Test
    fun `tile failure does not change another tile`() {
        var state = MultiviewUiState(layoutMode = MultiviewLayoutMode.FOUR)
        state = (assignMultiviewChannel(state, 0, channel(10)) as MultiviewChannelAssignment.Accepted).state
        state = (assignMultiviewChannel(state, 1, channel(11)) as MultiviewChannelAssignment.Accepted).state

        val failed = updateMultiviewTilePlayback(state, 1, MultiviewTilePlaybackState.ERROR, true)

        assertEquals(MultiviewTilePlaybackState.LOADING, failed.tiles[0].playbackState)
        assertEquals(MultiviewTilePlaybackState.ERROR, failed.tiles[1].playbackState)
        assertEquals(channel(10).identity, failed.tiles[0].channel?.identity)
    }

    @Test
    fun `four to two retains first tiles and clears removed tiles`() {
        var state = MultiviewUiState(layoutMode = MultiviewLayoutMode.FOUR)
        repeat(4) { tile ->
            state = (assignMultiviewChannel(
                state,
                tile,
                channel(tile.toLong()),
            ) as MultiviewChannelAssignment.Accepted).state
        }

        val reduced = changeMultiviewLayout(state, MultiviewLayoutMode.TWO)

        assertEquals(listOf(0, 1), reduced.visibleTiles.map { it.tileId })
        assertEquals(channel(0).identity, reduced.tiles[0].channel?.identity)
        assertEquals(channel(1).identity, reduced.tiles[1].channel?.identity)
        assertNull(reduced.tiles[2].channel)
        assertNull(reduced.tiles[3].channel)
    }

    @Test
    fun `profile mismatch closes session and recent writes are de-duplicated`() {
        val identity = channel(1).identity

        assertTrue(shouldKeepMultiviewSession(7L, 7L))
        assertFalse(shouldKeepMultiviewSession(7L, 8L))
        assertFalse(shouldKeepMultiviewSession(7L, null))
        assertTrue(shouldRecordMultiviewRecent(null, identity))
        assertFalse(shouldRecordMultiviewRecent(identity, identity))
    }

    @Test
    fun `television channel replacement can preserve a different active audio tile`() {
        var state = MultiviewUiState(layoutMode = MultiviewLayoutMode.TWO)
        state = (assignMultiviewChannel(state, 0, channel(10)) as MultiviewChannelAssignment.Accepted).state
        state = (assignMultiviewChannel(state, 1, channel(11)) as MultiviewChannelAssignment.Accepted).state
        state = state.copy(activeAudioTileId = 0)
        val replacement = (assignMultiviewChannel(state, 1, channel(12)) as MultiviewChannelAssignment.Accepted).state

        assertEquals(0, preserveMultiviewActiveAudioTile(state, replacement, true).activeAudioTileId)
        assertEquals(1, preserveMultiviewActiveAudioTile(state, replacement, false).activeAudioTileId)
    }
}
