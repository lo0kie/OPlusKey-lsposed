package com.lookie.opluskey.ui.screen.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.model.Config
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.feedback.LocalTick
import com.lookie.opluskey.ui.kit.ConfirmDialog
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.screen.EditFloatingToolbar
import com.lookie.opluskey.ui.screen.EditToolbarAction
import com.lookie.opluskey.ui.state.command.CommandsSave
import com.lookie.opluskey.ui.state.common.CommonCommandsEditState
import com.lookie.opluskey.ui.write.write

// 「常用命令」页的编辑态那一层 —— 底部 FloatingToolbar、确认窗。
//
//  编辑按钮已收进底部工具栏右侧（与按键页、命令列表同一套）；这里不再有顶栏编辑按钮。

/**
 * 「常用命令」页的底部悬浮编辑工具栏 —— 全选 / 固定 / 删除，单组居中；未勾选时后两颗禁用。
 *
 *  材质取样层由调用点（`PageEntry`）提供：工具栏必须画在页面记录层之外，否则模糊会采到自己。
 */
@Composable
internal fun SettingsPage.CommonCommandsEditFloatingToolbar(
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    val cfg = configState.config.value
    val list = cfg.global.commonCommands
    val tick = LocalTick.current
    val all = list.mapTo(HashSet()) { it.token }
    val allPicked = all.isNotEmpty() && CommonCommandsEditState.picked == all
    val unpinning = pickedAllPinned(cfg)
    val pinLabel =
        I18n.get(
            if (unpinning) {
                "common_commands_unpin"
            } else {
                "common_commands_pinned"
            },
        )
    val hasSelection = CommonCommandsEditState.count > 0
    val actions =
        listOf(
            EditToolbarAction(
                icon = if (unpinning) PageIcons.PinnedOff else PageIcons.Pinned,
                label = pinLabel,
                enabled = hasSelection,
                onClick = {
                    tick()
                    togglePickedPinned()
                },
            ),
            EditToolbarAction(
                icon = PageIcons.CommandDelete,
                label = I18n.get("common_delete"),
                enabled = hasSelection,
                danger = true,
                onClick = {
                    tick()
                    CommonCommandsEditState.confirmDeletePicked = true
                },
            ),
        )
    EditFloatingToolbar(
        actions = actions,
        visible = visible,
        allSelected = allPicked,
        onToggleAll = {
            tick()
            CommonCommandsEditState.toggleAll(all)
        },
        onDone = {
            tick()
            CommonCommandsEditState.toggleEditing()
        },
        modifier = modifier,
        defaultWindowInsetsPadding = true,
    )
}

/**
 * 勾中的那几条是不是**全都固定着**（`showInBinding`）。
 *
 *  这一条同时决定两件事：工具栏显示「固定」还是「取消固定」、以及按下去之后全部置成哪一档。
 *  收成一处是因为两边各算一次就会出现「图标写着取消固定、按下去却全固定了」这种自相矛盾。
 *
 *  **判「全都」而不是「还有没有」**（用户口径）：勾里混杂了固定与未固定时，这一下按**固定**走
 *  —— 只有一条都没固定、或者混杂，结果都是「全部固定」；只有整批本来就固定着，才轮到取消固定。
 *  这样连按两下必定来回翻转，而「取反一次还剩一半固定」那种像什么都没发生的结果不会出现。
 */
internal fun pickedAllPinned(cfg: Config): Boolean {
    val pickedRows = cfg.global.commonCommands.filter { it.token in CommonCommandsEditState.picked }
    return pickedRows.isNotEmpty() && pickedRows.all { it.showInBinding }
}

/**
 * 把勾中的那几条**统一**改成固定 / 取消固定 —— 底部工具栏那颗图钉按钮调的。
 *
 *  **不是逐条取反**：勾了「一固定一未固定」两条，取反之后还是一固定一未固定 —— 按下去像什么都
 *  没发生。判据是 [pickedAllPinned]：全都固定着才整批取消固定，否则（含混杂）一律固定
 *  （与「按键功能」页那颗「停用 / 启用」同一条口径）。
 *
 *  **一次落盘**：勾了几条就写一遍。写成功之后退出编辑态 —— 这一趟的活干完了，留着一排勾没有下一步。
 *
 * @return `true` = 已落盘
 */
internal fun SettingsPage.togglePickedPinned(): Boolean {
    val picked = CommonCommandsEditState.picked
    if (picked.isEmpty()) return false
    val cfg = configState.config.value
    val pin = !pickedAllPinned(cfg)
    val next = cfg.global.commonCommands.map { if (it.token in picked) it.copy(showInBinding = pin) else it }
    if (write(cfg.copy(global = cfg.global.copy(commonCommands = next)), "common_commands=pin") == CommandsSave.Failed) {
        return false
    }
    //  **勾一条时说「已固定」，勾多条才报个数**：`已固定 1 项` 是句报数的话，而这一下就动了
    //  一条 —— 与行菜单里那一支（`onToggleShow`）同一个说法，两处对得上。
    CommonCommandsEditState.toggleEditing()
    return true
}

/**
 * 批量删除的确认窗 —— 勾了几条就报几条，删了不可撤销。
 *
 *  与单条那个（`removeDialog`）分开：那一个只说要紧的那一句（不删源命令），这一条先报个数
 *  （勾十条时把十个名字铺满一屏没有意义），第二句才说「不会删除源命令」。
 *  真删仍不在这一层：确认之后交给调用点先播退场、再落盘。
 *
 *  **正文不再借「按键功能」页那一句**（`keys.delete_confirm`）：那页删的是按键本身，这里删的只是
 *  一张快捷方式清单，同一句话在两处意思不同 —— 借来用会漏掉「源命令还在」这半句（用户报的）。
 */
@Composable
internal fun SettingsPage.CommonCommandsDeleteConfirm(
    show: Boolean,
    count: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    ConfirmDialog(
        show = show,
        title = I18n.get("common_commands_remove_title"),
        summary = I18n.format("common_commands_delete_picked_body", count),
        action = I18n.get("common_commands_remove"),
        onDismiss = onDismiss,
        onConfirm = onConfirm,
    )
}

/**
 * 编辑态里按返回那一问 —— 「退出编辑？」。
 *
 *  置位在 `SettingsPage.goBack`（它同时**拦住了这一退**），窗画在这里：判据留在页面那一层，
 *  长什么样归这一页。确认之后**只退出编辑态**、人留在这页 —— 这一退本来就不该把人带走。
 *
 *  不危险动作：退出编辑只是丢掉勾选，不动配置，所以动作项**不是**红的那一档。
 *  文案与「按键功能」页那一问共用（同一句话，同一件事）。
 */
@Composable
internal fun SettingsPage.CommonCommandsLeaveEditConfirm() {
    ConfirmDialog(
        show = CommonCommandsEditState.confirmLeaveEdit,
        title = I18n.get("keys_leave_edit_title"),
        //  正文报个数：这一问只在勾了东西时出现，写清丢的是哪几项，比一句「会被清空」有用
        summary = I18n.format("keys_leave_edit_desc", CommonCommandsEditState.count),
        action = I18n.get("keys_leave_edit_ok"),
        positiveDanger = false,
        onDismiss = { CommonCommandsEditState.confirmLeaveEdit = false },
        onConfirm = {
            CommonCommandsEditState.confirmLeaveEdit = false
            CommonCommandsEditState.resetForLeave()
        },
    )
}
