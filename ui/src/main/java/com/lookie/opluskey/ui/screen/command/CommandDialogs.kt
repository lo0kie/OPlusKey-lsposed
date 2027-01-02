package com.lookie.opluskey.ui.screen.command

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.Command
import com.lookie.opluskey.core.model.CommandKind
import com.lookie.opluskey.ui.RootTab
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.chrome.addCommand
import com.lookie.opluskey.ui.kit.ConfirmDialog
import com.lookie.opluskey.ui.kit.rememberLastShown
import com.lookie.opluskey.ui.model.text.COMMAND_DISCLAIMER_TEXT
import com.lookie.opluskey.ui.model.text.COMMAND_DISCLAIMER_TITLE
import com.lookie.opluskey.ui.state.command.CommandListEditState
import com.lookie.opluskey.ui.state.command.CommandUiState
import com.lookie.opluskey.ui.style.escapeEmphasis
import com.lookie.opluskey.ui.write.write
import kotlinx.coroutines.delay

// 「自定义命令」页那六个确认窗 —— 从 `CommandScreen.kt` 拆出来。
//
//  它们共同的特点：**状态不在本页手里也算数**。
//   · 三个的触发点在别处（`goBack` / `loadDraft` 置的位），这里只负责画；
//   · 三个是页内自己的（风险提示、删命令、填前缀、保存前那一问）。
//  混在页面骨架里时，「这一句是谁弹的」得往上翻一百行才知道。

/**
 * 这一页所有确认窗的挂载点 —— 一次画六个，各自看自己那一位。
 *
 * @param onLoaded 换命令的确认窗点「放弃」之后要**切到那一条所属的页**（由调用点给：
 *   它就是「点列表里一张卡」那条路用的同一支 —— 滚回顶部再滑进去）。放在这里而不是
 *   调用点里，是因为切页必须等确认：先切再问的话，窗背后已经是另一页了。
 */
@Composable
internal fun SettingsPage.CommandDialogs(
    ui: CommandUiState,
    onLoaded: (Command) -> Unit,
) {
    DisclaimerDialog(ui)
    LeaveDiscardDialog()
    SwitchDraftDiscardDialog(onLoaded)
    DeleteCommandDialog(ui)
    ShellSaveConfirmDialog(ui)
    //  这两支的状态在 `CommandListEditState` 里（页面级的编辑态），不读 `ui`
    DeletePickedDialog()
    LeaveListEditDialog()
    FillPrefixDialog(ui)
}

/**
 * 保存一条**注定不会执行**的 `shell:` 命令之前那一问 —— 判据见 [shellSaveNeedsConfirm]。
 *
 *  为什么值得拦一下：这台机器上「既没以 root 执行、也没走 Shizuku」的 `shell:` 起不了进程
 *  （宿主与模块两个域都 exec 不了 `/system/bin/sh`），而**新建命令的表单默认就是这两位都关**
 *  —— 也就是说最常见的那条路（写一条 shell 命令就存）得到的正是一条按下去毫无反应的命令，
 *  用户往往要到绑定之后按了没动静才发现。
 *
 *  存下去**不是破坏性动作**（没删东西、没改绑定），所以动作项不红：「仍然保存」是允许的，
 *  只是把后果说在前面。
 */
@Composable
private fun SettingsPage.ShellSaveConfirmDialog(ui: CommandUiState) {
    ConfirmDialog(
        show = ui.confirmShellSave,
        title = I18n.get("command_shell_warn_title"),
        summary = I18n.get("command_shell_warn_body"),
        action = I18n.get("command_shell_warn_save"),
        positiveDanger = false,
        onDismiss = { ui.confirmShellSave = false },
        onConfirm = {
            ui.confirmShellSave = false
            addCommand()
        },
    )
}

/**
 * 「命令列表」编辑态里删掉勾中的那几条 —— 删了不可撤销，而且**绑到按键上的会改成「无操作」**
 * （见 [removeCommand]），所以先问一句。
 *
 *  一条一条调 [removeCommand]：它自带「绑定跟着清」的账，逐条走同一条路比自己在这里再写一份
 *  批量清理稳。代价是 N 次落盘，命令库本来就只有个位数条，不值当为它再造一条批量通道。
 */
@Composable
private fun SettingsPage.DeletePickedDialog() {
    val picked = CommandListEditState.picked
    ConfirmDialog(
        show = CommandListEditState.confirmDeletePicked,
        title = I18n.get("command_delete_picked_title"),
        summary = I18n.format("command_delete_picked_body", picked.size),
        action = I18n.get("common_delete"),
        onDismiss = { CommandListEditState.confirmDeletePicked = false },
        onConfirm = {
            CommandListEditState.confirmDeletePicked = false
            val targets = configState.commands.value.filter { it.token in picked }
            targets.forEach { removeCommand(it) }
            CommandListEditState.clearPicked()
            CommandListEditState.editing = false
        },
    )
}

/**
 * 编辑态里按返回、且勾着东西时那一问 —— 退出编辑只丢勾选，不删东西，所以动作项不是红的。
 *
 *  与「按键功能」页那一问同一个口径（见 `KeysScreen` 的 `KeysLeaveEditDialog`）：
 *  确认之后**只退出编辑态**，人留在这页。
 */
@Composable
private fun SettingsPage.LeaveListEditDialog() {
    ConfirmDialog(
        show = CommandListEditState.confirmLeaveEdit,
        title = I18n.get("command_leave_edit_title"),
        summary = I18n.format("command_leave_edit_body", CommandListEditState.count),
        action = I18n.get("dialog_confirm"),
        positiveDanger = false,
        onDismiss = { CommandListEditState.confirmLeaveEdit = false },
        onConfirm = {
            CommandListEditState.confirmLeaveEdit = false
            CommandListEditState.toggleEditing()
        },
    )
}

/**
 * 首次进这一页那一次风险提示：**不接受就退出去**（`goBack()`），接受则记下这一笔。
 * 与首页那份是两个独立的记录，互不影响。
 *  给红（`positiveDanger`）：这一份说的不是「注入有风险」，而是「你写什么就跑什么」，
 *  比首页那份更该让人停一下。
 */
@Composable
private fun SettingsPage.DisclaimerDialog(ui: CommandUiState) {
    ConfirmDialog(
        show = ui.disclaimerPending,
        title = COMMAND_DISCLAIMER_TITLE,
        summary = COMMAND_DISCLAIMER_TEXT,
        action = I18n.get("dialog_disclaimer_acknowledge"),
        positiveDanger = true,
        onDismiss = {
            XLog.w("自定义命令：没确认风险提示 ⇒ 退出这一页")
            ui.disclaimerPending = false
            if (!goBack()) switchRootTab(RootTab.HOME)
        },
        onConfirm = {
            XLog.w("自定义命令：已确认风险提示")
            ui.disclaimerPending = false
            acceptCommandDisclaimer()
        },
    )
}

private fun SettingsPage.acceptCommandDisclaimer() {
    write(
        configState.config.value.copy(commandDisclaimerAccepted = true),
        "command_disclaimer_accepted=true",
    )
}

/**
 * 退出这一页时的「放弃未保存的命令 / 场景」（触发点在 `SettingsPage.goBack`，这里只负责画）。
 *  确认 ⇒ 丢掉草稿并**真退**（切到刚点的底栏 tab / 弹栈 / 关页，绕开 goBack 的拦截）；
 *  取消 ⇒ 关掉窗，留在页里继续编。
 *
 * @param onDiscard 点「放弃」之后、弹栈之前要做的收尾 —— `null` = 什么都不用做，直接弹栈。
 *
 *   「场景动作」页要传一支：那一页改的是**共享草稿的其中一块**，草稿不在离栈时整份清
 *   （它属于还留在栈里的「系统场景」页）。只弹栈的话，改动仍躺在草稿里，退回上一页后
 *   那颗「确认」照样能把它写下去 —— 真机上就是「点了放弃、选的命令还是生效了」。
 */
@Composable
internal fun SettingsPage.LeaveDiscardDialog(
    /** 标题由调用页给：这一页的草稿里是命令还是条件，只有调用点知道。 */
    title: String = I18n.get("dialog_discard_command_title"),
    onDiscard: (() -> Unit)? = null,
) {
    ConfirmDialog(
        show = overlays.confirmLeaveCommands,
        title = title,
        action = I18n.get("common_discard"),
        onDismiss = { cancelLeaveDiscard() },
        onConfirm = {
            //  当前页那一份草稿由离栈收尾（`discardPageStateOf`）按 leaving 页清。
            //  两页的草稿是两份，这个窗说的「放弃未保存的命令」只指当前页那份 ——
            //  在这里把另一份也 reset 会无提示吞掉另一页的输入。
            //  要「只丢这一趟」的页由 `onDiscard` 自己回滚那一小块（见参数说明）。
            onDiscard?.invoke()
            confirmDiscardAndLeave()
        },
    )
}

/**
 * 「换成另一条命令」撞上未保存的改动（触发点在 `SettingsPage.loadDraft`，这里只负责画）。
 *  确认 ⇒ 丢掉当前草稿、载入那一条、**再切到它所属那一页**（顺序不能反：先切后问的话，
 *  窗背后已经换了页）；取消 ⇒ 关掉窗，表单原样留着继续编、页面也不动。
 *
 *  这里直接 `draft.load`（刚确认过，再走 `loadDraft` 会因为它此刻仍是脏的而**再问一遍**）。
 */
@Composable
private fun SettingsPage.SwitchDraftDiscardDialog(onLoaded: (Command) -> Unit) {
    val shown = rememberLastShown(overlays.pendingDraftLoad != null) { overlays.pendingDraftLoad }
    ConfirmDialog(
        show = overlays.pendingDraftLoad != null,
        title = I18n.get("dialog_discard_command_title"),
        summary =
            I18n.format(
                "dialog_discard_command_edit_message",
                escapeEmphasis(shown?.name ?: ""),
            ),
        action = I18n.get("common_discard"),
        onDismiss = { overlays.pendingDraftLoad = null },
        onConfirm = {
            val next = overlays.pendingDraftLoad
            overlays.pendingDraftLoad = null
            next?.let {
                commandDraft.draft.load(it)
                onLoaded(it)
            }
        },
    )
}

/** 删除确认：与「重置配置」同一套控件（取消中性色 + 动作项红）。 */
@Composable
private fun SettingsPage.DeleteCommandDialog(ui: CommandUiState) {
    val target = ui.deleting
    val shown = rememberLastShown(target != null) { target }
    ConfirmDialog(
        show = target != null,
        title = I18n.get("dialog_delete_command_title"),
        // 文案分两种：多条命令不会被别的命令引用（浮层里只能挑单条），只提按键绑定那一条路。
        summary =
            when {
                shown == null -> {
                    ""
                }

                shown.kind == CommandKind.SERIAL -> {
                    I18n.format(
                        "dialog_delete_command_serial_message",
                        escapeEmphasis(shown.name),
                    )
                }

                else -> {
                    I18n.format(
                        "dialog_delete_command_single_message",
                        escapeEmphasis(shown.name),
                    )
                }
            },
        action = I18n.get("common_delete"),
        onDismiss = { ui.deleting = null },
        onConfirm = {
            ui.deleting?.let { removeCommand(it) }
            ui.deleting = null
        },
    )
}

/**
 * 点「支持的命令格式」那一行要**整段替换**输入框（输入框里不带格式、却有别的内容）⇒ 先确认
 *（不是插入，没有撤销）。已经带格式的那种走「只换前缀」，不经过这里（见 `CommandFormats.fillPrefix`）。
 *
 * ## 为什么「滚回顶部」要等窗收场
 *
 *  字在确认那一下就换掉（用户在窗后面看得见），但**让输入框那一侧把页面滚回顶部**必须挪到
 *  [ConfirmDialog] 的 `onDismissFinished`：窗还盖在那儿的时候滚，用户看不到那一趟，等窗收起
 *  时页面已经莫名换了位置。与「收集按键 → 添加按键」那两个窗交替时同一个道理。
 *
 *  **不聚焦**（用户口径：点命令格式不再聚焦）：这一窗问的是「要不要换」，抢焦点只会把键盘
 *  顶上来，而用户下一步未必是要打字。
 *
 *  只有**真替换过**才举手：点「取消」关掉的窗不该让页面滚走。
 */
@Composable
private fun SettingsPage.FillPrefixDialog(ui: CommandUiState) {
    val prefix = ui.pendingFormatPrefix
    val shown = rememberLastShown(prefix != null) { prefix }
    // 这一下确认里到底换没换 —— 「取消」与「替换」走的是同一个收场回调，得分开
    var replaced by remember { mutableStateOf(false) }
    // 收场回调**不保证来**（`CollectKeyDialog` 那处也为此留了兜底）：到点还没等到就照样举手。
    //  只是把「滚动」推迟一档，比「字填了却停在半屏外」好；正常路径 250ms 左右回调就到，不等这一档。
    LaunchedEffect(replaced) {
        if (!replaced) return@LaunchedEffect
        delay(PREFIX_FOCUS_FALLBACK_MS)
        if (replaced) {
            replaced = false
            XLog.w("命令格式：收场回调没来，按兜底时长举手滚回顶部")
            ui.singleScrollRequest++
        }
    }
    ConfirmDialog(
        show = prefix != null,
        title = I18n.get("dialog_fill_prefix_title"),
        summary =
            I18n.format(
                "dialog_fill_prefix_message",
                escapeEmphasis(shown ?: ""),
            ),
        action = I18n.get("common_replace"),
        onDismiss = { ui.pendingFormatPrefix = null },
        onConfirm = {
            ui.pendingFormatPrefix = null
            if (prefix != null) {
                XLog.w("命令格式：已确认整段替换")
                setFormatPrefix(prefix)
                replaced = true
            }
        },
        onDismissFinished = {
            if (replaced) {
                replaced = false
                // 窗彻底没了，这时候滚用户才看得见
                ui.singleScrollRequest++
            }
        },
    )
}

/**
 * 等「替换」确认窗收场的最长时间（毫秒）。
 *
 *  比库的退场动画（250ms）留一倍余量，与 `CollectKeyDialog` 的 `COLLECT_CLOSE_TIMEOUT_MS`
 *  同一档。只在 `onDismissFinished` 没来时起作用。
 */
private const val PREFIX_FOCUS_FALLBACK_MS = 600L
