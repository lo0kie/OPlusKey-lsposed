package com.lookie.opluskey.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 电量阈值取值的解析与写回 —— 判定、条件行文案与 `${sys.battery.text}` 都靠这一处，
 * 所以「方向 + 数值」的往返与越界拒绝在这里定死。
 */
class BatteryThresholdTest {
    @Test
    fun parsesEveryDirection() {
        assertEquals(BatteryThreshold(BatteryComparison.BELOW, 20), BatteryThreshold.parse("below:20"))
        assertEquals(BatteryThreshold(BatteryComparison.ABOVE, 80), BatteryThreshold.parse("above:80"))
        assertEquals(BatteryThreshold(BatteryComparison.EQUAL, 50), BatteryThreshold.parse("equal:50"))
    }

    @Test
    fun wireRoundTrips() {
        assertEquals("below:20", BatteryThreshold(BatteryComparison.BELOW, 20).wire)
        assertEquals("above:80", BatteryThreshold(BatteryComparison.ABOVE, 80).wire)
        assertEquals("equal:50", BatteryThreshold(BatteryComparison.EQUAL, 50).wire)
        BatteryComparison.entries.forEach { comparison ->
            val threshold = BatteryThreshold(comparison, 42)
            assertEquals(threshold, BatteryThreshold.parse(threshold.wire))
        }
    }

    @Test
    fun rejectsUnknownDirection() {
        assertNull(BatteryThreshold.parse("over:20"))
        assertNull(BatteryThreshold.of("over", 20))
        assertNull(BatteryThreshold.parse("20"))
    }

    @Test
    fun rejectsOutOfRangeOrGarbage() {
        assertNull(BatteryThreshold.parse("below:101"))
        assertNull(BatteryThreshold.parse("below:-1"))
        assertNull(BatteryThreshold.parse("below:"))
        assertNull(BatteryThreshold.parse("below:abc"))
        assertNull(BatteryThreshold.of(BATTERY_EQUAL, 101))
    }

    @Test
    fun acceptsBoundaries() {
        assertEquals(0, BatteryThreshold.parse("below:0")?.percent)
        assertEquals(100, BatteryThreshold.parse("equal:100")?.percent)
    }
}
