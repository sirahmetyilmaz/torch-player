package com.recthor.torchplayer.feature.multiview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiviewPlayerRegistryTest {
    private data class FakePlayer(
        val id: Int,
        var volume: Float = -1f,
        var released: Boolean = false,
    )

    private var nextId = 0
    private fun registry() = MultiviewPlayerRegistry(
        create = { FakePlayer(nextId++) },
        release = { it.released = true },
        setVolume = { player, volume -> player.volume = volume },
    )

    @Test
    fun `two and four tiles create at most the requested players`() {
        val registry = registry()
        repeat(2) { registry.replace(it) }
        assertEquals(2, registry.size)
        repeat(2) { registry.replace(it + 2) }
        assertEquals(4, registry.size)
        assertThrows(IllegalArgumentException::class.java) { registry.replace(4) }
        assertEquals(4, registry.size)
    }

    @Test
    fun `only selected audio tile is unmuted`() {
        val registry = registry()
        val first = registry.replace(0)
        val second = registry.replace(1)

        registry.setActiveAudio(0)
        assertEquals(1f, first.volume)
        assertEquals(0f, second.volume)
        registry.setActiveAudio(1)
        assertEquals(0f, first.volume)
        assertEquals(1f, second.volume)
    }

    @Test
    fun `replacing one tile keeps the other and releases only replaced player`() {
        val registry = registry()
        val first = registry.replace(0)
        val other = registry.replace(1)

        val replacement = registry.replace(0)

        assertTrue(first.released)
        assertFalse(other.released)
        assertSame(other, registry.get(1))
        assertSame(replacement, registry.get(0))
    }

    @Test
    fun `four to two and exit release exact player resources`() {
        val registry = registry()
        val players = List(4) { registry.replace(it) }

        registry.releaseOutside(setOf(0, 1))
        assertFalse(players[0].released)
        assertFalse(players[1].released)
        assertTrue(players[2].released)
        assertTrue(players[3].released)
        assertEquals(2, registry.size)

        registry.releaseAll()
        assertTrue(players[0].released)
        assertTrue(players[1].released)
        assertEquals(0, registry.size)
    }

    @Test
    fun `reading registry during recomposition equivalent does not recreate players`() {
        val registry = registry()
        val original = registry.replace(0)

        repeat(20) { assertSame(original, registry.get(0)) }

        assertEquals(1, nextId)
    }
}
