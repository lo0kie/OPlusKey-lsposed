package com.lookie.opluskey.core.model

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 振动方式的纯判据 —— id 往返、波形长度与「停的那几格振幅为 0」。
 *
 *  这三条都是执行侧直接依赖的：id 认错等于配置失效，波形长度对不上
 *  `VibrationEffect.createWaveform` 会直接抛，振幅表错了会把「停」振成「连续振」。
 */
class VibrationPatternTest {
    @Test
    fun `id round trips for presets`() {
        VibrationPattern.PRESETS.forEach { pattern ->
            assertEquals(pattern, VibrationPattern.ofId(pattern.id))
        }
    }

    @Test
    fun `unknown or malformed ids are rejected`() {
        listOf(null, "", "vib_", "vib_2", "vib_2_0_1", "vib_02_0", "vib_-1_0", "vib_4_0", "vib_2_2")
            .forEach { assertNull(it, VibrationPattern.ofId(it)) }
    }

    @Test
    fun `short-long and long-short are both selectable`() {
        assertTrue(VibrationPattern(1, 0) in VibrationPattern.PRESETS)
        assertTrue(VibrationPattern(0, 1) in VibrationPattern.PRESETS)
    }

    @Test
    fun `amplitude follows strength and clamps to the ends`() {
        assertEquals(60, GlobalConfig.vibrateAmplitude(-1))
        assertEquals(140, GlobalConfig.vibrateAmplitude(GlobalConfig.VIBRATE_MEDIUM))
        assertEquals(255, GlobalConfig.vibrateAmplitude(9))
    }

    @Test
    fun `waveform alternates vibrate and pause`() {
        val pattern = VibrationPattern(2, 1)
        val timings = pattern.timings()
        //  4 次振动 + 4 个间隔 + 开头那一格 = 9 格
        assertEquals(9, timings.size)
        assertEquals(0L, timings.first())

        val amplitudes = pattern.amplitudes(120)
        assertEquals(timings.size, amplitudes.size)
        assertArrayEquals(
            intArrayOf(0, 120, 0, 120, 0, 120, 0, 120, 0),
            amplitudes,
        )
    }
}
