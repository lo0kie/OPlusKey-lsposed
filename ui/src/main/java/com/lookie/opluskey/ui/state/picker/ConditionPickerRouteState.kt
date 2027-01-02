package com.lookie.opluskey.ui.state.picker

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lookie.opluskey.core.model.ConditionKind

/**
 * 「挑一条场景条件」路由页这一趟的状态。
 *
 *  这一页替代了场景条件行原先的整页浮层（`ActivityDialogPreference`）：浮层上再叠后续选择窗
 *  （时间区间 / 电量阈值）弹不出来，改成普通路由页后这些窗直接叠在页面上继续选。
 *
 *  [ruleAt] / [slot] 是点进来那一刻快照的落点（第几块、第几条），后面写回草稿不走弹窗里
 *  那份已经被关掉的条件菜单状态。
 */
internal class ConditionPickerRouteState {
    var active by mutableStateOf(false)

    var title by mutableStateOf("")

    var currentKind by mutableStateOf<ConditionKind?>(null)

    var ruleAt by mutableIntStateOf(-1)

    var slot by mutableIntStateOf(-1)

    /** 正在叠在列表上的后续选择窗：`TIME` = 时间区间，`BATTERY` = 电量阈值，其余带取值档 = 取值选择器；`null` = 没有。 */
    var subTile by mutableStateOf<ConditionKind?>(null)

    /** 电量阈值先选的方向；空串 = 还在方向选择器里。 */
    var batteryDirection by mutableStateOf("")

    fun open(
        title: String,
        ruleAt: Int,
        slot: Int,
        currentKind: ConditionKind?,
    ) {
        this.title = title
        this.ruleAt = ruleAt
        this.slot = slot
        this.currentKind = currentKind
        subTile = null
        batteryDirection = ""
        active = true
    }

    fun clear() {
        active = false
        title = ""
        currentKind = null
        ruleAt = -1
        slot = -1
        subTile = null
        batteryDirection = ""
    }
}
