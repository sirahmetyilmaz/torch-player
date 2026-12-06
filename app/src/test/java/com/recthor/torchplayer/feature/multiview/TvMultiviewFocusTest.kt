package com.recthor.torchplayer.feature.multiview

import com.recthor.torchplayer.playback.MultiviewLayoutMode
import org.junit.Assert.assertEquals
import org.junit.Test

class TvMultiviewFocusTest {
    @Test
    fun `two tile landscape navigation moves only left and right`() {
        assertEquals(1, tvMultiviewNeighbor(MultiviewLayoutMode.TWO, true, 0, TvGridDirection.RIGHT))
        assertEquals(0, tvMultiviewNeighbor(MultiviewLayoutMode.TWO, true, 1, TvGridDirection.LEFT))
        assertEquals(0, tvMultiviewNeighbor(MultiviewLayoutMode.TWO, true, 0, TvGridDirection.LEFT))
        assertEquals(1, tvMultiviewNeighbor(MultiviewLayoutMode.TWO, true, 1, TvGridDirection.DOWN))
    }

    @Test
    fun `two tile portrait navigation moves only up and down`() {
        assertEquals(1, tvMultiviewNeighbor(MultiviewLayoutMode.TWO, false, 0, TvGridDirection.DOWN))
        assertEquals(0, tvMultiviewNeighbor(MultiviewLayoutMode.TWO, false, 1, TvGridDirection.UP))
        assertEquals(0, tvMultiviewNeighbor(MultiviewLayoutMode.TWO, false, 0, TvGridDirection.RIGHT))
    }

    @Test
    fun `four tile navigation follows a deterministic two by two grid`() {
        assertEquals(1, tvMultiviewNeighbor(MultiviewLayoutMode.FOUR, true, 0, TvGridDirection.RIGHT))
        assertEquals(2, tvMultiviewNeighbor(MultiviewLayoutMode.FOUR, true, 0, TvGridDirection.DOWN))
        assertEquals(0, tvMultiviewNeighbor(MultiviewLayoutMode.FOUR, true, 1, TvGridDirection.LEFT))
        assertEquals(3, tvMultiviewNeighbor(MultiviewLayoutMode.FOUR, true, 1, TvGridDirection.DOWN))
        assertEquals(2, tvMultiviewNeighbor(MultiviewLayoutMode.FOUR, true, 3, TvGridDirection.LEFT))
        assertEquals(1, tvMultiviewNeighbor(MultiviewLayoutMode.FOUR, true, 3, TvGridDirection.UP))
    }

    @Test
    fun `grid edges retain the current focus and shrinking layout restores a safe slot`() {
        assertEquals(0, tvMultiviewNeighbor(MultiviewLayoutMode.FOUR, true, 0, TvGridDirection.LEFT))
        assertEquals(3, tvMultiviewNeighbor(MultiviewLayoutMode.FOUR, true, 3, TvGridDirection.DOWN))
        assertEquals(1, restoredMultiviewFocusTile(3, MultiviewLayoutMode.TWO))
        assertEquals(0, restoredMultiviewFocusTile(-1, MultiviewLayoutMode.TWO))
    }
}

