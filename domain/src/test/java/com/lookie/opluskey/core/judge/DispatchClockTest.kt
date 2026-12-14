package com.lookie.opluskey.core.judge

import org.junit.Assert.assertEquals
import org.junit.Test

class DispatchClockTest {
    @Test
    fun `same millisecond advances`() {
        assertEquals(101, nextDispatchTime(100, 100))
        assertEquals(102, nextDispatchTime(100, 101))
    }

    @Test
    fun `later millisecond uses now`() {
        assertEquals(200, nextDispatchTime(200, 101))
    }
}
