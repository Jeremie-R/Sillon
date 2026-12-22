package com.roberrini.sillon

import androidx.media3.common.C
import androidx.media3.exoplayer.source.ShuffleOrder
import com.roberrini.sillon.playback.QueueOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class QueueOrderTest {
    private fun ShuffleOrder.all() = generateSequence(firstIndex.takeIf { it != C.INDEX_UNSET }) { i -> getNextIndex(i).takeIf { it != C.INDEX_UNSET } }.toList()

    @Test fun `every song still plays after shuffle is turned on`() {
        for (current in 0 until 12) {
            val order = QueueOrder.startingAt(current, 12)
            assertEquals(current, order.firstIndex)
            assertEquals((0 until 12).toList(), order.all().sorted())
        }
    }

    @Test fun `play next is next, and add to queue is last`() {
        val order = QueueOrder(listOf(3, 0, 2, 1))
        assertEquals(listOf(3, 4, 5, 0, 2, 1), order.cloneAndInsert(4, 2).all())
        assertEquals(listOf(4, 0, 3, 1, 2), order.cloneAndInsert(order.lastIndex + 1, 1).all())
    }

    @Test fun `removing songs keeps the rest in order`() {
        val order = QueueOrder(listOf(3, 0, 2, 1)).cloneAndRemove(0, 2)
        assertEquals(listOf(1, 0), order.all())
        assertEquals(0, order.getNextIndex(1))
        assertEquals(1, order.getPreviousIndex(0))
        assertEquals(C.INDEX_UNSET, order.getPreviousIndex(1))
    }
}
