package com.lookie.opluskey.ui.state.picker

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lookie.opluskey.core.model.Action
import com.lookie.opluskey.core.present.ActionCatalog
import com.lookie.opluskey.ui.screen.command.ActionPickerFilter
import com.lookie.opluskey.ui.screen.command.StepPickerPage

/**
 * 「挑一个动作」路由页这一趟的状态。
 *
 *  这一页替代了原先的整页浮层（`ActivityDialogPreference`）：浮层上再叠 COUI 选择器弹窗时
 *  弹不出来，改成普通路由页后后续选择器直接叠在页面上。
 *
 *  回调与参数都在进页前写入，页面只读不写；[subTile] 是页面上正在展开的那一层选择器。
 */
internal class ActionPickerRouteState {
    var active by mutableStateOf(false)

    var title by mutableStateOf("")

    var current by mutableStateOf<Action?>(null)

    var filter by mutableStateOf(ActionPickerFilter())

    var added by mutableStateOf<Set<String>>(emptySet())

    var subTile by mutableStateOf<ActionCatalog.Spec?>(null)

    var onPick: (String) -> Unit = {}

    var onOpenPicker: (StepPickerPage) -> Unit = {}

    var onDelete: (() -> Unit)? = null

    fun open(
        title: String,
        current: Action?,
        filter: ActionPickerFilter,
        added: Set<String>,
        onPick: (String) -> Unit,
        onOpenPicker: (StepPickerPage) -> Unit,
        onDelete: (() -> Unit)?,
    ) {
        this.title = title
        this.current = current
        this.filter = filter
        this.added = added
        this.onPick = onPick
        this.onOpenPicker = onOpenPicker
        this.onDelete = onDelete
        subTile = null
        active = true
    }

    fun clear() {
        active = false
        title = ""
        current = null
        filter = ActionPickerFilter()
        added = emptySet()
        onPick = {}
        onOpenPicker = {}
        onDelete = null
        subTile = null
    }
}
