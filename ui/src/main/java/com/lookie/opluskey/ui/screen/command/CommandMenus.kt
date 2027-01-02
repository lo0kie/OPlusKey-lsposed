package com.lookie.opluskey.ui.screen.command

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.Action
import com.lookie.opluskey.core.model.Command
import com.lookie.opluskey.core.model.CommandKind
import com.lookie.opluskey.core.present.ActionCatalog
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.feedback.rememberTick
import com.lookie.opluskey.ui.kit.MenuEntry
import com.lookie.opluskey.ui.kit.PageMenu
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.state.command.CommandUiState
import io.github.suqi8.coui.kmp.basic.BasicComponentColors
import io.github.suqi8.coui.kmp.basic.BasicComponentDefaults
import io.github.suqi8.coui.kmp.basic.PreciseClickState
import io.github.suqi8.coui.kmp.preference.ArrowPreference

// 各处下拉/浮层选择菜单（添加命令、响铃状态、命令卡菜单）。
//
// `CommandMenuPopup` 是**命令卡的唯一菜单**：从卡片右上角那颗「更多」进，
// 四行固定是「预览 / 测试 / 编辑 / 删除」—— 菜单本身不关心从哪儿来（落点由调用点给的锚点决定）。
// 三项动作走 `CommandMenuActions` 一个对象：这一支连同 `onDismiss` 原来是七格。

/**
 * 命令卡菜单里三行各自「点了往哪儿去」—— 合成一个对象，也让调用点一处看清这几行都通到哪里。
 *
 *  三项都**不给默认值**：唯一调用点三样全给，默认值只会让「漏传」静默通过。
 *
 *  @param onEdit 进编辑态之后调 —— 调用方借此把页面滚回顶部（表单在页面最上面）
 *  @param onPreview 「预览」：与轻点卡片同一个去处（整屏那一层从卡片长出来）
 *  @param onDelete 「删除」：交给调用点弹确认窗（真删在确认之后）
 */
internal class CommandMenuActions(
    val onEdit: () -> Unit,
    val onPreview: () -> Unit,
    val onDelete: () -> Unit,
)

/** 命令卡那张四行菜单 —— 行内容与去向在 [CommandMenuActions] 那边。 */
@Composable
internal fun SettingsPage.CommandMenuPopup(
    cmd: Command,
    show: Boolean,
    preciseClick: PreciseClickState,
    /** 点了哪一行之后往哪儿去（见 [CommandMenuActions]）。 */
    actions: CommandMenuActions,
    onDismiss: () -> Unit,
) {
    // 页面离开时由 MenuPopup 自己登记收走
    PageMenu(
        show = show,
        entries =
            listOf(
                // 「预览」排第一：与轻点卡片同一件事，菜单里再留一处入口 ——
                //  手指停在卡片上时不必先挪开再点一下，直接从这儿进。
                MenuEntry.Row(
                    title = I18n.get("command_detail_title"),
                    icon = PageIcons.ZoomIn,
                ) {
                    onDismiss()
                    actions.onPreview()
                },
                // 「测试」—— 把这条命令当场跑一遍（不写配置、不改绑定）。原先它是卡片右上角单独一颗，
                //  收进菜单之后那颗位置让给了「更多」。
                MenuEntry.Row(
                    title = I18n.get("command_test_button"),
                    icon = PageIcons.TestCommand,
                ) {
                    onDismiss()
                    testCommand(cmd)
                },
                MenuEntry.Row(
                    title = I18n.get("common_edit"),
                    icon = PageIcons.CommandEdit,
                ) {
                    onDismiss()
                    //  已经在编这一条、而草稿又**没动过** ⇒ 这一下是「重置」：清掉表单、退出编辑态。
                    //  草稿有改动时不在这里重置 —— 交给 [SettingsPage.loadDraft] 先问一句「放弃未保存的
                    //  命令」（窗见 `CommandDialogs.SwitchDraftDiscardDialog`），确认后才动草稿。
                    //
                    //  三个判据都按**这条命令所属那一类**的表单取（`formOf`）：在「命令列表」页点时，
                    //  分页器停在列表那格，`draft.*` 指的是上次离开时那一页 —— 两页是两个独立会话，
                    //  拿另一页的编辑态 / 改动去判这一条，会清错页、或者白问一句。
                    val target = commandDraft.draft.formOf(cmd.kind)
                    if (target.editingName == cmd.name && !target.dirty) {
                        XLog.w("已保存命令菜单：再次点「编辑」且草稿无改动 ⇒ 重置表单（${cmd.name}）")
                        target.reset()
                        actions.onEdit()
                    } else if (loadDraft(cmd)) {
                        // 走 [SettingsPage.loadDraft] 而**不是** `draft.load`：表单里可能还有没保存的改动，
                        //  直接灌进去会把它整份覆盖掉。它返回 false 表示只挂起了确认窗 —— 那样
                        //  这一下就**不切页**，等窗确认之后由窗自己发起（见 `CommandDialogs`）。
                        actions.onEdit()
                    }
                },
                MenuEntry.Row(
                    title = I18n.get("common_delete"),
                    icon = PageIcons.CommandDelete,
                    danger = true,
                ) {
                    onDismiss()
                    actions.onDelete()
                },
            ),
        preciseClick = preciseClick,
        onDismiss = onDismiss,
    )
}

/**
 * 「已保存的命令」那张卡右上角的浮层菜单 —— [CommandMenuPopup] 的宿主。
 *
 *  这几行说的正是「菜单里点哪一行往哪儿去」，本来就属于命令卡菜单这一支。
 *
 *  @param scope 卡外层那个 `Box` 的作用域 —— 浮层要贴右上角（`align`），落点仍由触点决定。
 *  @param tileAnchor 整张卡那一份锚点：菜单自己那次没记到落点时兜一下。
 *  @param onOpen 点「编辑」之后去哪（灌草稿在 `CommandTile` 里做，跳页由调用方做）。
 */
@Composable
internal fun SettingsPage.CommandTileMenu(
    scope: BoxScope,
    cmd: Command,
    ui: CommandUiState,
    tileAnchor: PreciseClickState,
    onOpen: (Command) -> Unit,
) {
    with(scope) {
        Box(Modifier.align(Alignment.TopEnd).fillMaxHeight().width(0.dp)) {
            CommandMenuPopup(
                cmd = cmd,
                show = ui.menu?.name == cmd.name,
                //  开着的时候这里拿到的必然是**这一次**的锚点（名字对得上才画）
                preciseClick = ui.menu?.anchor ?: tileAnchor,
                actions =
                    CommandMenuActions(
                        // 与「轻点这一张」同一个去处：灌进表单后滚回顶部。
                        onEdit = { onOpen(cmd) },
                        // 与轻点卡片同一个去处：整屏预览（从这张卡长出来）
                        onPreview = {
                            ui.menu = null
                            XLog.w("命令预览：${cmd.name}（菜单）")
                            ui.detail = cmd
                        },
                        onDelete = {
                            ui.menu = null
                            ui.deleting = cmd
                        },
                    ),
                onDismiss = { ui.menu = null },
            )
        }
    }
}

// 行尾菜单那几张浮层同样用 `ListPopupDefaults.DropdownPositionProvider` + 触点锚点。

// ------------------------------------------------------- 挑动作（路由页）

/**
 * 「挑一个动作」候选表的几个开关 —— 要不要列「无操作」、要不要只列单条命令。
 *
 *  只要「列什么」的差别在：内置那几组来自 `ActionCatalog.STEP_GROUPS`（或者多一档「无操作」的
 *  `ActionCatalog.GROUPS`），再加「已保存的命令」那一组动态候选。
 */
internal class ActionPickerFilter(
    /** 候选表里**要不要列「无操作」**（只有「松手额外动作」传 `true`）。 */
    val includeNone: Boolean = false,
    /** 「已保存的命令」那一组里**只列单条命令**（`true` = 只列单条）。 */
    val singleCommandsOnly: Boolean = false,
    /** 用场景块那一张候选表（[ActionCatalog.BRANCH_GROUPS]，比 [ActionCatalog.GROUPS] 多一档「跟随默认」）。 */
    val branchGroups: Boolean = false,
)

/**
 * 「挑动作」里那两行**关卡** —— 点它们不是「落一步」，而是「换一页去挑」。
 *
 *  `onOpenPicker` 只收一个回调 —— 「去哪一页」本来就是调用点一个 `when` 里的事。
 */
internal enum class StepPickerPage {
    /** 「打开应用」→ 挑应用页（落 `app:` / `window:` 的一步）。 */
    App,

    /** 「结束应用」→ **同一张**挑应用页，只是落 `proc:stop:包名`（见 `AppPickerState.stopApp`）。 */
    AppStop,
}

/**
 * 「挑动作」那一套接线 —— 当前值 + 两条落点 + 过滤。
 *
 *  长按卡的「松手额外动作」那一行（`LongPressSpec.releasePicker`）也要这一套，
 *  打成一个对象好原样递过去。
 */
internal class ActionPickerSpec(
    val current: Action?,
    val onPick: (String) -> Unit,
    val onOpenPicker: (StepPickerPage) -> Unit,
    val dialogTitle: String,
    val filter: ActionPickerFilter = ActionPickerFilter(),
)

/** 「挑动作」页里的一组候选（小标题 + 该组动作）。 */
internal data class ActionPickerGroup(
    val title: String,
    val specs: List<ActionCatalog.Spec>,
)

/**
 * 这一次要列的那些候选 —— 内置那几组（保留分组与小标题）+「已保存的命令」那一组（动态，来自命令库）。
 *
 *  组名走 [ActionCatalog.groupTitleLabel]（与网格同一份译文）；空组不画，已保存的命令为空时也不画那一节。
 */
internal fun actionPickerGroups(
    filter: ActionPickerFilter,
    commands: List<Command>,
): List<ActionPickerGroup> {
    val groups =
        when {
            filter.branchGroups -> ActionCatalog.BRANCH_GROUPS
            filter.includeNone -> ActionCatalog.GROUPS
            else -> ActionCatalog.STEP_GROUPS
        }
    val saved =
        commands
            .filter { !filter.singleCommandsOnly || it.kind == CommandKind.SINGLE }
            .map { ActionCatalog.commandSpec(it) }
    return buildList {
        groups.forEach { (title, group) ->
            if (group.isNotEmpty()) {
                add(ActionPickerGroup(ActionCatalog.groupTitleLabel(title), group))
            }
        }
        if (saved.isNotEmpty()) {
            add(ActionPickerGroup(I18n.get("command_saved_commands"), saved))
        }
    }
}

/**
 * 一档动作的选择入口行 —— 点它进 [Screen.ACTION_PICKER] 路由页挑一个动作。
 *
 *  原先这一行打开 `ActivityDialogPreference` 整页浮层；浮层上再叠后续选择器弹不出来，
 *  改成路由页后由页面里的后续选择器接着选（与网格同一份 `clickKind` 判据）。
 *
 *  行尾不画当前值（`showValue = false` 的原样保留）：这一行的标题已经是这一步做什么了，
 *  再写一遍同一句没有信息量；当前选中项由选择页里的单选框标出。
 */
@Composable
internal fun SettingsPage.ActionPickerPreference(
    title: String,
    current: Action?,
    onPick: (String) -> Unit,
    onOpenPicker: (StepPickerPage) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    titleColor: BasicComponentColors = BasicComponentDefaults.titleColor(),
    summary: String? = null,
    startAction: @Composable (() -> Unit)? = null,
    dialogTitle: String = title,
    filter: ActionPickerFilter = ActionPickerFilter(),
    added: Set<String> = emptySet(),
    onDelete: (() -> Unit)? = null,
) {
    val tick = rememberTick()
    ArrowPreference(
        title = title,
        modifier = modifier,
        titleColor = titleColor,
        summary = summary,
        startAction = startAction,
        enabled = enabled,
        onClick = {
            tick()
            openActionPicker(
                title = dialogTitle,
                current = current,
                filter = filter,
                added = added,
                onDelete = onDelete,
                onPick = onPick,
                onOpenPicker = onOpenPicker,
            )
        },
    )
}
