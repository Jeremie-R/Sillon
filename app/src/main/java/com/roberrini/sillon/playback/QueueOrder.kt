package com.roberrini.sillon.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.ShuffleOrder

/**
 * The order songs play in with shuffle on. Media3's own order drops new songs in at random and can put the current one last,
 * so "Play next" wouldn't be next and a freshly shuffled queue could already be over.
 */
@OptIn(UnstableApi::class)
class QueueOrder(private val order: List<Int> = emptyList()) : ShuffleOrder {
    private val place = IntArray(order.size).also { order.forEachIndexed { at, index -> it[index] = at } }

    override fun getLength() = order.size
    override fun getNextIndex(index: Int) = order.getOrElse(place[index] + 1) { C.INDEX_UNSET }
    override fun getPreviousIndex(index: Int) = order.getOrElse(place[index] - 1) { C.INDEX_UNSET }
    override fun getFirstIndex() = order.firstOrNull() ?: C.INDEX_UNSET
    override fun getLastIndex() = order.lastOrNull() ?: C.INDEX_UNSET

    /** New songs play right after the one they were put behind. */
    override fun cloneAndInsert(insertionIndex: Int, insertionCount: Int): ShuffleOrder {
        val added = List(insertionCount) { insertionIndex + it }
        if (order.isEmpty()) return QueueOrder(added.shuffled())
        val at = if (insertionIndex == 0) 0 else place[insertionIndex - 1] + 1
        val shifted = order.map { if (it >= insertionIndex) it + insertionCount else it }
        return QueueOrder(shifted.take(at) + added + shifted.drop(at))
    }

    override fun cloneAndRemove(indexFrom: Int, indexToExclusive: Int): ShuffleOrder = QueueOrder(
        order.filter { it !in indexFrom until indexToExclusive }.map { if (it >= indexToExclusive) it - (indexToExclusive - indexFrom) else it },
    )

    override fun cloneAndClear(): ShuffleOrder = QueueOrder()

    companion object {
        /** Everything else in random order, after the song that is playing. */
        fun startingAt(current: Int, count: Int) = QueueOrder(listOf(current) + (0 until count).filter { it != current }.shuffled())
    }
}
