package com.lookie.opluskey.core.model

/**
 * 电量阈值条件（[ConditionKind.BATTERY]）的取值 —— 「低于 20%」「高于 80%」「等于 50%」。
 *
 *  取值写法是 `<方向>:<百分比>`（`below:20` / `above:80` / `equal:50`）：方向与数值一起落在
 *  一条条件里，判定、条件行与 `${sys.battery.text}` 都只解析这一处。方向不单独拆成一种条件 ——
 *  块内同种类是「或」、不同种类是「且」，拆开就写不出「低于 20 或 高于 80」。
 *
 *  [percent] 允许 `0..100`；低于 / 高于按**严格不等**（设 20 时正好 20% 不算「低于」），
 *  等于按精确相等。这样 `above:100` 永远不成立、`equal:0` 只在电量真的到 0 时成立 ——
 *  那是用户配了一个罕见的端点，不是读取失败。
 */
data class BatteryThreshold(
    val comparison: BatteryComparison,
    val percent: Int,
) {
    /** 写回配置的那一串。 */
    val wire: String
        get() = "${comparison.id}:$percent"

    companion object {
        /** 解析 `below:20` / `above:80` / `equal:50`；方向认不出、数值不是 `0..100` 都返回 `null`。 */
        fun parse(value: String): BatteryThreshold? {
            val separator = value.indexOf(':')
            if (separator < 0) return null
            val percent = value.substring(separator + 1).trim().toIntOrNull() ?: return null
            return of(value.substring(0, separator).trim(), percent)
        }

        /** 由界面上选好的方向与滑杆数值拼一条；越界 / 方向认不出一律 `null`。 */
        fun of(
            direction: String,
            percent: Int,
        ): BatteryThreshold? {
            if (percent !in BATTERY_PERCENT_MIN..BATTERY_PERCENT_MAX) return null
            val comparison = BatteryComparison.fromId(direction) ?: return null
            return BatteryThreshold(comparison, percent)
        }
    }
}

/**
 * 电量阈值的比较方向 —— 界面二级菜单的三行、判定与 [BatteryThreshold.wire] 共用这一份。
 *
 *  顺序就是菜单里自上而下：先两种常用阈值，最后是与某个具体电量相等的「等于」。
 */
enum class BatteryComparison(
    /** 写进配置的方向标识，与 [BatteryThreshold.wire] 里 `:` 前那一段相同。 */
    val id: String,
) {
    /** 电量**低于**阈值。 */
    BELOW(BATTERY_BELOW),

    /** 电量**高于**阈值。 */
    ABOVE(BATTERY_ABOVE),

    /** 电量**正好等于**阈值（电量按整数百分比比较，所以是精确命中）。 */
    EQUAL(BATTERY_EQUAL),
    ;

    companion object {
        fun fromId(id: String): BatteryComparison? = entries.firstOrNull { it.id == id }
    }
}

/** 阈值方向「低于」—— 与 [ConditionKind.BATTERY] 的候选取值、[BatteryThreshold.wire] 是同一份字面量。 */
const val BATTERY_BELOW = "below"

/** 阈值方向「高于」。 */
const val BATTERY_ABOVE = "above"

/** 阈值方向「等于」。 */
const val BATTERY_EQUAL = "equal"

/** 阈值允许的最小值；`0` 只在手写配置里出现（滑杆从 1 起，避免「低于 0」这种永远不会成立的格）。 */
const val BATTERY_PERCENT_MIN = 0

/**
 * 阈值允许的最大值，滑杆同样到 100 —— 满电可以表达成 `equal:100` / `below:100`；
 * `above:100` 仍然永远不会成立，那是方向本身决定的，不拦着配。
 */
const val BATTERY_PERCENT_MAX = 100
