package com.lookie.opluskey.core.model

import com.lookie.opluskey.core.model.ConfigFields.MAX_JUDGE_CLICKS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** 档位 id 的解析边界 —— 落盘与广播都按这些字面量认，认宽了会多出一档永远不执行的配置。 */
class GestureTriggerTest {
    @Test
    fun `后长按只认到三击`() {
        assertNotNull(GestureTrigger.ofId("click2_then_long"))
        assertNotNull(GestureTrigger.ofId("click3_then_long"))
        assertNotNull(GestureTrigger.ofId("click2_then_long_release"))
        assertNotNull(GestureTrigger.ofId("click3_then_long_release"))

        assertNull(GestureTrigger.ofId("click4_then_long"))
        assertNull(GestureTrigger.ofId("click9_then_long"))
        assertNull(GestureTrigger.ofId("click4_then_long_release"))
    }

    @Test
    fun `每一档都能按 id 往返`() {
        val triggers =
            listOf(
                GestureTrigger.Click(3),
                GestureTrigger.Click(4),
                GestureTrigger.Click(MAX_JUDGE_CLICKS),
                GestureTrigger.LongPress,
                GestureTrigger.Release,
                GestureTrigger.ClickThenLong(1),
                GestureTrigger.ClickThenLong(2),
                GestureTrigger.ClickThenLong(3),
                GestureTrigger.ClickThenLongRelease(1),
                GestureTrigger.ClickThenLongRelease(2),
                GestureTrigger.ClickThenLongRelease(3),
            )
        triggers.forEach { trigger ->
            val id = trigger.id
            assertEquals(trigger, GestureTrigger.ofId(id))
        }
    }
}
