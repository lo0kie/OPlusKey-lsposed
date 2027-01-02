package com.lookie.opluskey.core.intercept

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * ROM 原生「电源 + 音量」组合手势与模块的边界 —— 真值表钉死。
 *
 *  这张表来自真机踩过的回归：把 `romChordVerdict` 收成「只有组合成立才吞」之后，
 *  电源（普通接管键）＋ 音量减（只参与组合）又截了一张图；把 `keepRomConsumed` 去掉之后，
 *  截图不出了，可音量减的原生音量处理也被 ROM 的 `isKeyGestureTriggered` 跳过了。
 */
class ChordPolicyTest {
    private val power = ChordKeyRole(enabled = true, comboOnly = false, handedBack = false)
    private val volDown = ChordKeyRole(enabled = true, comboOnly = true, handedBack = false)
    private val volUp = ChordKeyRole(enabled = true, comboOnly = true, handedBack = false)

    // ---- romChordVerdict：ROM 判出的这一对，模块吞不吞 ----

    @Test
    fun comboFormedAlwaysSwallowsRomGesture() {
        assertEquals(RomChordVerdict.SWALLOW, romChordVerdict(comboFormed = true, roles = listOf(power, volDown)))
        assertEquals(RomChordVerdict.SWALLOW, romChordVerdict(comboFormed = true, roles = listOf(volUp, volDown)))
        assertEquals(RomChordVerdict.SWALLOW, romChordVerdict(comboFormed = true, roles = emptyList()))
    }

    @Test
    fun ownedKeyMakesRomGestureYield() {
        // 电源键是模块自己接管的普通键：模块要派发它的手势，ROM 的截图得让位
        assertEquals(RomChordVerdict.SWALLOW, romChordVerdict(comboFormed = false, roles = listOf(power, volDown)))
        assertEquals(RomChordVerdict.SWALLOW, romChordVerdict(comboFormed = false, roles = listOf(volDown, power)))
    }

    @Test
    fun allComboOnlyWithoutComboLeavesRomAlone() {
        // 全是「只参与组合」的键、且没有组合成立 ⇒ 模块不介入，系统截图照常
        assertEquals(RomChordVerdict.PASS, romChordVerdict(comboFormed = false, roles = listOf(volUp, volDown)))
    }

    @Test
    fun handedBackKeyLeavesRomAlone() {
        val handedBack = power.copy(handedBack = true)
        assertEquals(RomChordVerdict.PASS, romChordVerdict(comboFormed = false, roles = listOf(handedBack, volDown)))
    }

    @Test
    fun disabledOrEmptyRolesLeaveRomAlone() {
        val disabled = power.copy(enabled = false)
        assertEquals(RomChordVerdict.PASS, romChordVerdict(comboFormed = false, roles = listOf(disabled, volDown)))
        assertEquals(RomChordVerdict.PASS, romChordVerdict(comboFormed = false, roles = emptyList()))
    }

    // ---- keepRomConsumed：ROM 的「已消费」位要不要维持 ----

    @Test
    fun volumeWithoutModuleComboIsHandedBackToSystem() {
        // 关键一条：ROM 判过组合、但模块没接管这一对 ⇒ 不维持已消费，音量键走原生音量减
        assertEquals(false, keepRomConsumed(original = true, isVolumeKey = true, comboFormed = false))
    }

    @Test
    fun volumeInsideModuleComboStaysConsumed() {
        assertEquals(true, keepRomConsumed(original = true, isVolumeKey = true, comboFormed = true))
    }

    @Test
    fun untouchedOriginalStaysFalse() {
        assertEquals(false, keepRomConsumed(original = false, isVolumeKey = true, comboFormed = false))
        assertEquals(false, keepRomConsumed(original = false, isVolumeKey = false, comboFormed = true))
    }

    @Test
    fun nonVolumeKeyKeepsRomConsumed() {
        // 电源键由侧键判定器接住；ROM 的消费位不动它
        assertEquals(true, keepRomConsumed(original = true, isVolumeKey = false, comboFormed = false))
        assertEquals(true, keepRomConsumed(original = true, isVolumeKey = false, comboFormed = true))
    }
}
