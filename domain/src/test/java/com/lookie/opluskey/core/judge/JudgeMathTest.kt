package com.lookie.opluskey.core.judge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JudgeMathTest {
    private val a = "A"
    private val b = "B"
    private val c = "C"

    private data class Combo(
        val id: String,
        val keys: List<String>,
        val ordered: Boolean,
    ) {
        fun matchesOrdered(sequence: List<String>): Boolean = matchesOrderedTail(keys, sequence)
    }

    @Test
    fun poolTakesWindowedAndStillHeld() {
        val presses = mapOf(a to 1_000L, b to 500L, c to 100L)
        val pool = poolWithinWindow(now = 1_100L, window = 200L, presses = presses, held = setOf(c), self = a)
        assertEquals(listOf(c), pool.filter { it != a })
    }

    @Test
    fun poolIgnoresKeysNeitherInWindowNorHeld() {
        val presses = mapOf(b to 500L)
        val pool = poolWithinWindow(now = 1_100L, window = 200L, presses = presses, held = emptySet(), self = a)
        assertEquals(listOf(a), pool)
    }

    @Test
    fun poolStartsWithSelfAndKeepsItOnce() {
        val presses = mapOf(a to 1_050L, b to 1_040L)
        val pool = poolWithinWindow(now = 1_100L, window = 200L, presses = presses, held = emptySet(), self = a)
        assertEquals(2, pool.size)
        assertEquals(a, pool.first())
        assertEquals(listOf(a, b), pool)
    }

    @Test
    fun followersFreshCountsWholeWindowFromFirstMember() {
        assertTrue(
            followersFresh(
                now = 1_200L,
                followerPressAt = listOf(1_100L, 1_200L),
                fixedStart = true,
                wholeWindowMs = 300L,
                perFollowerWindowMs = 150L,
            ),
        )
        assertFalse(
            followersFresh(
                now = 1_450L,
                followerPressAt = listOf(1_100L, 1_350L),
                fixedStart = true,
                wholeWindowMs = 300L,
                perFollowerWindowMs = 150L,
            ),
        )
        assertTrue(
            followersFresh(
                now = 1_250L,
                followerPressAt = listOf(1_100L, 1_250L),
                fixedStart = false,
                wholeWindowMs = 300L,
                perFollowerWindowMs = 150L,
            ),
        )
        assertFalse(
            followersFresh(
                now = 1_260L,
                followerPressAt = listOf(1_100L, 1_260L),
                fixedStart = false,
                wholeWindowMs = 300L,
                perFollowerWindowMs = 150L,
            ),
        )
    }

    @Test
    fun spanIsMeasuredFromEarliestMemberToNow() {
        assertEquals(300L, spanFrom(now = 1_300L, memberPressAt = listOf(1_100L, 1_000L)))
        assertEquals(0L, spanFrom(now = 1_300L, memberPressAt = emptyList()))
    }

    @Test
    fun fireCountIsClampedToUsefulRange() {
        assertEquals(3, fireCount(clicks = 6, cap = 3))
        assertEquals(1, fireCount(clicks = 0, cap = 2))
    }

    @Test
    fun orderedMatchTailAllowsPrefixNoise() {
        assertTrue(matchesOrderedTail(listOf(a, b), listOf(b, a, b)))
        assertFalse(matchesOrderedTail(listOf(a, b), listOf(b, b, a)))
    }

    @Test
    fun orderMatchKeepsUnorderedAndMatchingOrdered() {
        val forward = Combo("forward", listOf(a, b), ordered = true)
        val backward = Combo("backward", listOf(b, a), ordered = true)
        val anyOrder = Combo("any", listOf(a, b), ordered = false)
        assertEquals(
            listOf(anyOrder, forward),
            orderMatch(listOf(anyOrder, backward, forward), listOf(a, b), ordered = { it.ordered }) { k, s -> k.matchesOrdered(s) },
        )
        assertEquals(
            listOf(anyOrder, backward),
            orderMatch(listOf(anyOrder, backward, forward), listOf(b, a), ordered = { it.ordered }) { k, s -> k.matchesOrdered(s) },
        )
    }

    @Test
    fun orderMatchDropsOrderedWhenSequenceMisses() {
        val ordered = Combo("ordered", listOf(a, b), ordered = true)
        val anyOrder = Combo("any", listOf(a, b), ordered = false)
        assertEquals(
            listOf(anyOrder),
            orderMatch(listOf(ordered, anyOrder), listOf(b, a), ordered = { it.ordered }) { k, s -> k.matchesOrdered(s) },
        )
        assertTrue(
            orderMatch(listOf(ordered), listOf(b, a), ordered = { it.ordered }) { k, s -> k.matchesOrdered(s) }.isEmpty(),
        )
    }

    @Test
    fun comboStuckTimeoutWins() {
        assertEquals(ComboStuck.TIMEOUT, comboStuck(formedAt = 0L, now = 40_000L, anyDown = false, waiting = true, maxMs = 30_000L))
    }
}
