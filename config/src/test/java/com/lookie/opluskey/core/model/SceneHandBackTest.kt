package com.lookie.opluskey.core.model

import com.lookie.opluskey.core.config.SceneRuleDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 场景块「整键交还系统」那颗开关的判据。
 *
 *  它和档位动作走的是两条路：这一档不看 `actions`、不看是哪一档手势，只看场景条件与那颗开关。
 *  写反一处（比如忘了看 `enabled`、或者把 `Action.Follow` 当成条件）就会在真机上表现为
 *  「停用着的场景把整颗键交了出去」或「交还块没配动作就不生效」。
 */
class SceneHandBackTest {
    private val condition = BranchCondition("wifi", "on")

    private fun scene(
        handBack: Boolean = true,
        enabled: Boolean = true,
        conditions: List<BranchCondition> = listOf(condition),
    ): SceneRule =
        SceneRule(
            conditions = conditions,
            actions = mapOf(GestureTrigger.Click(1) to Action.None),
            handBack = handBack,
            enabled = enabled,
        )

    @Test
    fun onlyAnEnabledConfiguredHandBackBlockTakesTheKey() {
        assertTrue(scene().handsBack { true })
        assertFalse(scene().handsBack { false })
        assertFalse(scene(handBack = false).handsBack { true })
        assertFalse(scene(enabled = false).handsBack { true })
        //  填了一半的块不生效 —— 与 `SceneRule.matches` 同一口径
        assertFalse(scene(conditions = emptyList()).handsBack { true })
    }

    @Test
    fun noGestureActionIsNeededForHandBack() {
        //  整键交还时不看档位：一块只写了条件、什么动作都没配，照样把整颗键交出去。
        val block =
            SceneRule(
                conditions = listOf(condition),
                actions = emptyMap(),
                handBack = true,
            )
        assertTrue(block.handsBack { true })
    }

    @Test
    fun handBackSurvivesTheConfigRoundTrip() {
        val block = scene()
        val reloaded = SceneRuleDto.of(block).toScene()
        assertEquals(block, reloaded)
        assertTrue(reloaded?.handBack == true)
    }
}
