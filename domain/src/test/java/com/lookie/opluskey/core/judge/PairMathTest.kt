package com.lookie.opluskey.core.judge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PairMathTest {
    private data class Combo(
        val id: String,
        val isWait: Boolean,
        val matches: Boolean = true,
    )

    @Test
    fun waitPairNeedsBothWindows() {
        assertTrue(pairWaitMatches(span = 200L, scanWindow = 300L, ownSpanMs = 250L))
        assertFalse(pairWaitMatches(span = 280L, scanWindow = 300L, ownSpanMs = 250L))
        assertFalse(pairWaitMatches(span = 320L, scanWindow = 300L, ownSpanMs = 400L))
        assertTrue(pairWaitMatches(span = 300L, scanWindow = 300L, ownSpanMs = 300L))
    }

    @Test
    fun holdPairNeedsAllFourConditions() {
        assertTrue(pairHoldMatches(span = 150L, stillDown = true, holdMinMs = 100L, isStarter = true, starterLongPassed = false))
        assertFalse(pairHoldMatches(span = 150L, stillDown = false, holdMinMs = 100L, isStarter = true, starterLongPassed = false))
        assertFalse(pairHoldMatches(span = 99L, stillDown = true, holdMinMs = 100L, isStarter = true, starterLongPassed = false))
        assertFalse(pairHoldMatches(span = 150L, stillDown = true, holdMinMs = 100L, isStarter = false, starterLongPassed = false))
        assertFalse(pairHoldMatches(span = 150L, stillDown = true, holdMinMs = 100L, isStarter = true, starterLongPassed = true))
        assertTrue(pairHoldMatches(span = 100L, stillDown = true, holdMinMs = 100L, isStarter = true, starterLongPassed = false))
    }

    @Test
    fun pickPairHitPrefersHoldAndStopsThere() {
        val wait = Combo("wait", isWait = true)
        val hold = Combo("hold", isWait = false)
        val laterWait = Combo("later", isWait = true)
        assertSame(hold, pickPairHit(listOf(wait, hold, laterWait), isWait = { it.isWait }, matches = { it.matches }))
        assertSame(wait, pickPairHit(listOf(wait), isWait = { it.isWait }, matches = { it.matches }))
        assertNull(pickPairHit(emptyList<Combo>(), isWait = { it.isWait }, matches = { it.matches }))
    }

    @Test
    fun pickPairHitKeepsTheLastMatchingWait() {
        val first = Combo("first", isWait = true)
        val second = Combo("second", isWait = true)
        assertSame(second, pickPairHit(listOf(first, second), isWait = { it.isWait }, matches = { it.matches }))
    }

    @Test
    fun upgradeNeedsMoreMembersAndStillInsideSpan() {
        assertTrue(isUpgrade(candidateSize = 3, currentSize = 2, elapsedMs = 250L, ownSpanMs = 250L))
        assertFalse(isUpgrade(candidateSize = 3, currentSize = 2, elapsedMs = 251L, ownSpanMs = 250L))
        assertFalse(isUpgrade(candidateSize = 2, currentSize = 2, elapsedMs = 250L, ownSpanMs = 250L))
        assertFalse(isUpgrade(candidateSize = 4, currentSize = 3, elapsedMs = 251L, ownSpanMs = 250L))
    }
}
