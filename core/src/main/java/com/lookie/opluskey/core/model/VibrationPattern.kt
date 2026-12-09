package com.lookie.opluskey.core.model

/**
 * **振动方式** —— 一段「短脉冲 × [before] → 长脉冲 → 短脉冲 × [after]」。
 *
 *  它不是手势：按键触发之后，执行侧按这一份节奏振动一次，代替默认那一下短振。
 *  公共设置与每一档的独立设置都能存一份；没开「使用独立设置」的档位读公共那一份。
 *  它与振动强度 / 无操作时振动同一组，振动关着时一起收起。
 *
 *  只允许**一次长脉冲**：两下长脉冲在听感上分不出边界，也没有预设会用到。
 *  [id] 是落盘 / 广播里的字面量，认不出时调用方按「默认短振」处理 —— 不猜。
 */
data class VibrationPattern(
    val before: Int,
    val after: Int,
) {
    /** 落盘 / 广播用的 id（`vib_2_0` …）。 */
    val id: String get() = ID_PREFIX + before + "_" + after

    /** 模型层的人话（`短短长` / `长短` …）；界面按字典翻译，这里只做兜底。 */
    val label: String get() = "短".repeat(before) + "长" + "短".repeat(after)

    /**
     * 振动波形的时间轴（毫秒）—— 下标 0 是「开始前等多久」，之后**振 / 停交替**。
     *
     *  短脉冲 / 长脉冲 / 间隔三个数与选择器里的试听同源（见 `PageHaptics`），
     *  执行侧与预览听感才一致。
     */
    fun timings(): LongArray {
        val out = ArrayList<Long>(1 + (before + after + 1) * 2)
        out += 0L
        repeat(before.coerceAtLeast(0)) {
            out += SHORT_MS
            out += GAP_MS
        }
        out += LONG_MS
        out += GAP_MS
        repeat(after.coerceAtLeast(0)) {
            out += SHORT_MS
            out += GAP_MS
        }
        return out.toLongArray()
    }

    /**
     * 与 [timings] 等长的振幅表 —— 振的那几格是 [amplitude]，停的那几格必须是 0。
     *
     *  `VibrationEffect.createWaveform` 要求两张表等长；停的那一格给非零会被当成「连续振」。
     */
    fun amplitudes(amplitude: Int): IntArray {
        val timings = timings()
        return IntArray(timings.size) { index -> if (index % 2 == 1) amplitude else 0 }
    }

    companion object {
        /** 落盘 id 的前缀（`vib_2_0`）—— 与其它文本设置不冲突。 */
        const val ID_PREFIX = "vib_"

        /**
         * 短脉冲 / 长脉冲 / 间隔（毫秒）—— 预览与执行共用这一份。
         *
         *  [SHORT_MS] 与默认那一下短振同档（执行侧 `createOneShot` 也读它），
         *  这样「默认」与自定义节奏里的「短」听起来是同一颗脉冲。
         */
        const val SHORT_MS = 30L
        const val LONG_MS = 220L
        const val GAP_MS = 110L

        /** 长脉冲前后各最多几次短脉冲（总按压数 ≤ 4）。 */
        const val MAX_SHORTS = 3

        /**
         * 界面那列预设 —— 简单节奏在前，复合节奏在后。
         *
         *  这只是**菜单**：手改配置写进来的 `vib_1_2`（短长短短）照样认。
         */
        val PRESETS: List<VibrationPattern> =
            listOf(
                VibrationPattern(1, 0),
                VibrationPattern(0, 1),
                VibrationPattern(1, 1),
                VibrationPattern(2, 0),
                VibrationPattern(0, 2),
                VibrationPattern(2, 1),
            )

        /** 按 id 解析；空串 / 认不出返回 `null`（调用方按「默认短振」处理）。 */
        fun ofId(id: String?): VibrationPattern? {
            val text =
                id?.takeIf { it.startsWith(ID_PREFIX) }?.removePrefix(ID_PREFIX) ?: return null
            val parts = text.split('_')
            if (parts.size != 2) return null
            val before = parts[0].toIntOrNull() ?: return null
            val after = parts[1].toIntOrNull() ?: return null
            //  只认规范写法（`vib_02_0` 这类不认）。
            if (parts[0] != before.toString() || parts[1] != after.toString()) return null
            if (before !in 0..MAX_SHORTS || after !in 0..MAX_SHORTS) return null
            if (before + after > MAX_SHORTS) return null
            return VibrationPattern(before, after)
        }
    }
}
