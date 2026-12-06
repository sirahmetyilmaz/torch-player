package com.recthor.torchplayer.feature.multiview

internal class MultiviewPlayerRegistry<T>(
    private val create: () -> T,
    private val release: (T) -> Unit,
    private val setVolume: (T, Float) -> Unit,
) {
    private val players = mutableMapOf<Int, T>()

    val size: Int get() = players.size

    fun get(tileId: Int): T? = players[tileId]

    fun replace(tileId: Int): T {
        require(tileId in 0 until MAX_PLAYERS)
        players.remove(tileId)?.let(release)
        return create().also { players[tileId] = it }
    }

    fun release(tileId: Int) {
        players.remove(tileId)?.let(release)
    }

    fun releaseOutside(retainedTileIds: Set<Int>) {
        players.keys.filterNot(retainedTileIds::contains).toList().forEach(::release)
    }

    fun setActiveAudio(tileId: Int) {
        players.forEach { (id, player) -> setVolume(player, if (id == tileId) 1f else 0f) }
    }

    fun forEach(action: (T) -> Unit) = players.values.toList().forEach(action)

    fun releaseAll() {
        players.values.toList().forEach(release)
        players.clear()
    }

    private companion object {
        const val MAX_PLAYERS = 4
    }
}
