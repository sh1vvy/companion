package com.sh1vvy.companion.cards

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class ShelfTest {
    private fun song(id: String, version: Int) =
        PlaybackCard(id, "Track $version", "", 180, 10, 100_000L, true)

    @Test fun repeatedIdsKeepTheirFirstSlotAndLastValueEvenOnFirstStock() {
        val shelf = Shelf()
        val batch = listOf(song("a", 1), song("b", 2), song("a", 3))
        repeat(2) {
            shelf.restock({ true }, batch)
            assertEquals(listOf(batch.last(), batch[1]), shelf.cards.value)
        }
        shelf.remove("a")
        assertEquals(listOf(batch[1]), shelf.cards.value)
        assertNull(shelf.arrival.value)
    }

    @Test fun delayedTapCannotRestoreAnOlderTrackAfterReplacement() {
        val shelf = Shelf()
        val old = song("player", 1)
        val next = song("player", 2)
        shelf.put(old)
        shelf.put(next)
        shelf.act(old, CardAction.PlayPause, 200_000L)
        assertEquals(listOf(next), shelf.cards.value)
    }

    @Test fun mixedShelfChangesMatchInsertionOrderAfterEveryStep() {
        val random = Random(314159)
        val shelf = Shelf()
        val expected = linkedMapOf<String, Card>()
        var arrival: Shelf.Arrival? = null
        var number = 0L
        repeat(2000) { step ->
            val id = random.nextInt(8).toString()
            val card = song(id, step)
            when (random.nextInt(16)) {
                0 -> {
                    shelf.clear()
                    expected.clear()
                }
                in 1..4 -> {
                    shelf.remove(id)
                    expected.remove(id)
                }
                5 -> {
                    shelf.bringForward(id)
                    if (id in expected) arrival = Shelf.Arrival(id, ++number)
                }
                6, 7 -> {
                    val batch = (0..3).filter { random.nextBoolean() }.map { song(it.toString(), step) }
                    shelf.restock({ it.id.toInt() < 4 }, batch)
                    expected.keys.removeAll { key -> key.toInt() < 4 && batch.none { it.id == key } }
                    for (item in batch) expected[item.id] = item
                }
                else -> {
                    val quiet = random.nextBoolean()
                    shelf.put(card, quiet)
                    if (expected.put(id, card) == null && !quiet) arrival = Shelf.Arrival(id, ++number)
                }
            }
            assertEquals("step $step", expected.values.toList(), shelf.cards.value)
            assertEquals("step $step", arrival, shelf.arrival.value)
        }
    }

    @Test fun playbackActionsClampPositionAcrossClockJumps() {
        val shelf = Shelf()
        val card = song("player", 1)
        for ((now, position) in listOf(86_400_000L to 180, 0L to 10, 101_000L to 11)) {
            shelf.put(card)
            shelf.act(card, CardAction.PlayPause, now)
            assertEquals(card.copy(playing = false, positionS = position, sinceMs = now), shelf.cards.value.single())
        }
    }

    @Test fun lateExpiryCannotRemoveAnIdenticalReissue() {
        val card = song("player", 1)
        try {
            val timers = List(100) { index ->
                Cards.show(card)
                Cards.pushed.value!!.also { if (index % 3 == 0) Cards.clear() }
            }
            Cards.show(card)
            val current = Cards.pushed.value!!
            for (timer in timers.asReversed()) {
                Cards.expire(timer)
                assertSame(current, Cards.pushed.value)
            }
            Cards.expire(current)
            assertNull(Cards.pushed.value)
        } finally {
            Cards.clear()
        }
    }
}
