package com.lookie.opluskey.ui.screen.combo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.ComboKey
import com.lookie.opluskey.core.model.Config
import com.lookie.opluskey.core.model.Gesture
import com.lookie.opluskey.core.present.comboKeyNames
import com.lookie.opluskey.core.present.comboMemberSeparator
import com.lookie.opluskey.core.present.comboOrderedAgain
import com.lookie.opluskey.ui.Screen
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.kit.ChipSentence
import com.lookie.opluskey.ui.kit.ConfirmDialog
import com.lookie.opluskey.ui.kit.MenuEntry
import com.lookie.opluskey.ui.kit.NameFlow
import com.lookie.opluskey.ui.kit.PageMenu
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.model.text.BRANCHES_TITLE
import com.lookie.opluskey.ui.screen.binding.openKeySettings
import com.lookie.opluskey.ui.screen.command.scenarioMenuSummary
import com.lookie.opluskey.ui.state.binding.ComboEditState
import com.lookie.opluskey.ui.state.page.SettingsTarget
import io.github.suqi8.coui.kmp.basic.PreciseClickState
import io.github.suqi8.coui.kmp.basic.Text

/**
 * 「组合按键编辑」页的浮层菜单 —— 现在四行：系统场景 / 独立设置 / 停用启用 / 删除。
 *
 *  触发按钮已经不在顶栏：它是底栏右侧那颗附件（与首页底栏的 ⋮ 同一个摆法，
 *  见 [BindingPagerScreen] 的 `bindingBottomBar`），这里只接「开着没有 + 锚点」并摆菜单与确认窗。
 *
 *  为什么删在这个页而不在列表那一行：列表一行只有「进这一页」一件事，行尾再挂一颗删除图标
 *  会挤掉「进下一页」那枚箭头（`CardRow.Item` 的 `trailing` 与 `arrow` 互斥）——
 *  而删除本来就不是高频动作，放菜单里、再加一道确认，误触代价最小。
 *
 *  「系统场景」与「独立设置」都是**进下一页**（同一组，压在上面；场景在前、独立设置在后，
 *  与「按键绑定」页那份菜单同一口径）；「停用 / 启用」与
 *  「按键绑定」页那三行**同一套**（见 `BindingKeyMenu` 的 `keyActionEntries`）：
 *  停用在前、删除压最下面；它写的是这一档自己的 `ComboKey.enabled`，与模块总闸是两层。
 *
 *  删完**退回列表**：这一页的内容已经不存在了，留在原地只剩一个空壳。
 */
@Composable
internal fun SettingsPage.ComboEditMenu(
    preciseClick: PreciseClickState,
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
) {
    val cfg = configState.config.value
    val id = ComboEditState.editingId
    val combo = id?.let { cid -> cfg.combos.firstOrNull { it.id == cid } }

    //  三个浮层的开合位（删除 / 停用 / 触发方式）—— 同一时刻至多一个，见 [ComboMenuDialogs]
    val dialogs = remember { ComboMenuDialogs() }

    Box {
        PageMenu(
            show = open && id != null,
            entries =
                comboMenuEntries(
                    id = id,
                    cfg = cfg,
                    actions =
                        ComboMenuActions(
                            //  与顶栏那颗设置键同一个落点（同一条 `openKeySettings`）
                            onOpenSettings = {
                                onOpenChange(false)
                                id?.let { openKeySettings(SettingsTarget.Combo(it)) }
                            },
                            onOpenBranches = {
                                onOpenChange(false)
                                id?.let(::openBranchesForCombo)
                            },
                            //  启用不必确认（那是把它开回来，没有可失去的东西）；停用先弹窗 ——
                            //  这一行与下面「删除组合按键」只差两个字，后果却是两种。
                            onToggleEnabled = {
                                onOpenChange(false)
                                if (id != null) {
                                    if (combo?.enabled == false) {
                                        comboWriteGuard("启用组合按键") { setComboEnabled(id, true) }
                                    } else {
                                        dialogs.toggle = true
                                    }
                                }
                            },
                            onAskDelete = {
                                onOpenChange(false)
                                dialogs.delete = true
                            },
                        ),
                ),
            preciseClick = preciseClick,
            onDismiss = { onOpenChange(false) },
        )
    }

    ComboMenuDialogHost(id = id, dialogs = dialogs)
}

/**
 * 这一页那颗 ⋮ 点出来的三个浮层的开合位 —— 同一时刻至多一个。
 *
 *  单独一个对象：`ComboEditMenu` 已经把菜单本身、两处动作说明都扛着了。
 */
private class ComboMenuDialogs {
    var delete by mutableStateOf(false)
    var toggle by mutableStateOf(false)
}

/**
 * 两个确认窗的落点 —— 抽成一支同样只为长度上限；各自「确认之后干什么」写在这里。
 *
 *  @param id 正在编辑的那一档（`null` = 已经退场那一帧，什么都不做）
 */
@Composable
private fun SettingsPage.ComboMenuDialogHost(
    id: String?,
    dialogs: ComboMenuDialogs,
) {
    //  启用这一档时若成员键还有停用的，`setComboEnabled` 会先问一句 —— 窗挂在这里
    //  （与菜单、两个确认窗同一处），三个弹窗共用一份 `KeysAsk` 状态。
    KeysAskDialog()
    ComboDisableDialog(
        show = dialogs.toggle,
        onDismiss = { dialogs.toggle = false },
        onConfirm = {
            dialogs.toggle = false
            id?.let { target -> comboWriteGuard("停用组合按键") { setComboEnabled(target, false) } }
        },
    )
    ComboDeleteDialog(
        show = dialogs.delete,
        onDismiss = { dialogs.delete = false },
        onConfirm = {
            dialogs.delete = false
            id?.let { target ->
                XLog.w("组合键：从编辑页删除 $target")
                //  **写成了才收场**：写失败时这一档还在配置里，页面却退走、编辑目标被清空，
                //  回来只剩一个「找不到」的空壳。
                comboWriteGuard("删除组合按键") {
                    if (removeCombo(target)) {
                        ComboEditState.clear()
                        goBack()
                    }
                }
            }
        },
    )
}

/**
 * 删掉这一档之前的确认窗 —— 抽成一支（它与停用那道窗并排挂）。
 *
 *  **标题不带组合名**：这个窗只在这一档自己的编辑页上弹，点开菜单那一刻已经知道删的是哪一档；
 *  而组合名是一整句（`A 后 B 再 C` 那种），抄进标题只是把它再读一遍。
 */
@Composable
private fun SettingsPage.ComboDeleteDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    ConfirmDialog(
        show = show,
        title = I18n.get("combo_delete_confirm"),
        action = I18n.get("combo_delete"),
        onDismiss = onDismiss,
        onConfirm = onConfirm,
    )
}

/**
 * 停用这一档组合之前问一句 —— 与「按键绑定」页、场景那两处**同一句规矩**：
 * 停用只是让它不成立，两档动作都还在；而它下面那一行就是「删除组合按键」，
 * 两者只差两个字，不确认很容易点错。
 *
 */
@Composable
private fun SettingsPage.ComboDisableDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    ConfirmDialog(
        show = show,
        title = I18n.get("combo_disable"),
        action = I18n.get("common_disable"),
        onDismiss = onDismiss,
        onConfirm = onConfirm,
    )
}

/**
 * 这一页 ⋮ 上那四行要干的事 —— 合成一个对象（与 `BindingKeyMenu` 的 `KeyMenuActions` 同一个写法）。
 *
 * @param onOpenSettings 「独立设置」那一行（进另一页；与顶栏那颗设置键同一个落点）
 * @param onOpenBranches 「条件执行」那一行（进另一页）
 * @param onToggleEnabled 「停用 / 启用」那一行（文案与图标跟着当前状态换）
 * @param onAskDelete 「删除组合按键」那一行
 */
private class ComboMenuActions(
    val onOpenSettings: () -> Unit,
    val onOpenBranches: () -> Unit,
    val onToggleEnabled: () -> Unit,
    val onAskDelete: () -> Unit,
)

/**
 * 这一页 ⋮ 的条目。
 *
 *  四行：最上面两行是**进下一页**（独立设置 / 条件执行），一条分隔线隔开，下面是
 *  对这一档动手（停用 / 启用、删除），删除压最下面。
 *
 *  「独立设置」**跟着这一档的启停走**：停用的组合不接管按键，这一页改的全是它的覆盖项，
 *  进去改也没有去处（与「按键绑定」页那一行、两页顶栏那颗设置键同一份判据）。
 *  上面「系统场景」不跟 —— 停用期间先把场景表配好、再回去启用，是常见顺序。
 *
 * @param id 正在编辑的那一档（`null` = 刚删完、退场那一帧）
 */
private fun SettingsPage.comboMenuEntries(
    id: String?,
    cfg: Config,
    actions: ComboMenuActions,
): List<MenuEntry> =
    if (id == null) {
        //  一档都没了（刚删完、退场那一帧）就没有内容可画；显示开关由调用方的 `open && id != null` 管。
        emptyList()
    } else {
        val combo = cfg.combos.firstOrNull { it.id == id }
        val enabled = combo?.enabled ?: true
        //  「独立设置」跟着这一档的启停走：停用的组合不接管按键，这一页改的全是它的覆盖项，
        //  进去改也没有去处（用户口径：按键 / 组合键禁用时，设置入口也禁用）。判据与那句提示
        //  都出自 `SettingsTarget.disabledReason`，与「按键绑定」页那一行、两页顶栏那颗设置键
        //  同一份实现。上面「系统场景」不跟：停用期间先把场景表配好，是常见顺序。
        val settingsBlocked = SettingsTarget.Combo(id).disabledReason(cfg)
        listOf(
            //  「系统场景」与下一行同属「进下一页」，与下面那两行不是一类事，用分隔线隔开。
            //  顺序（用户口径）：**场景在前、独立设置其次** —— 场景说的是这一档「怎么分流」，
            //  优先级高于「这一档的显示 / 触发怎么调」。
            //  这一行**跟着这一档的启停走**（用户口径：按键 / 组合键禁用时，场景入口也禁用）——
            //  与下一行同一份判据、同一句提示。停用的组合不接管按键，表进去也改不出效果。
            MenuEntry.Row(
                title = BRANCHES_TITLE,
                //  子标题报这一档手势的条数（只数启用的），与编辑页里那条横幅同一份判据
                summary = scenarioMenuSummary(combo?.scenes.orEmpty()),
                icon = PageIcons.Scene,
                submenu = true,
                enabled = settingsBlocked == null,
                disabledHint = settingsBlocked?.template,
                disabledChips = settingsBlocked?.chips.orEmpty(),
                onPick = actions.onOpenBranches,
            ),
            MenuEntry.Row(
                title = I18n.get("key_settings_title"),
                icon = PageIcons.SettingsCog,
                submenu = true,
                enabled = settingsBlocked == null,
                disabledHint = settingsBlocked?.template,
                disabledChips = settingsBlocked?.chips.orEmpty(),
                onPick = actions.onOpenSettings,
            ),
            MenuEntry.Row(
                title =
                    if (enabled) {
                        I18n.get("combo_disable")
                    } else {
                        I18n.get("combo_enable")
                    },
                //  停用 / 启用各一颗（锁 / 开锁）：这一行本来就随状态换文案，图标跟着换才一致
                icon = if (enabled) PageIcons.KeyLocked else PageIcons.KeyUnlocked,
                onPick = actions.onToggleEnabled,
            ),
            MenuEntry.Row(
                title = I18n.get("combo_delete"),
                icon = PageIcons.CommandDelete,
                danger = true,
                onPick = actions.onAskDelete,
            ),
        )
    }

/**
 * 「条件执行」：把这一档组合键指过去再切页。
 *
 *  这里**不** `load`：那一页的闸门是 `draft.owner`，提前写反而会让它判成「已经载入过」而跳过重灌。
 *  用户停在短按页还是长按页，就编哪一档 —— 组合键只有这两档；`Gesture.entries` 是
 *  单击(0) / 双击(1) / 长按(2)，长按不是页号 1，必须按枚举取。
 */
internal fun SettingsPage.openBranchesForCombo(id: String) {
    branchDraft.comboId = id
    branchGesture = if (ComboEditState.page == 0) Gesture.SINGLE.ordinal else Gesture.LONG.ordinal
    XLog.w("组合键：进「$BRANCHES_TITLE」页（$id）")
    navTo(Screen.BRANCHES)
}

// 「拦下这一下的是谁」—— 拦截窗正文里那一串要点名念出来的东西。
//
//  删不掉（挡路的是几档组合）、连带停用（跟着停的是几档组合）、开不了某个开关（挡路的是
//  几档组合）、组合开不起来（还关着的是几颗键）—— 这几张窗原先只在句子里报一个数，
//  用户读完仍不知道自己该去处理哪一条。现在由调用方把**具体那几项**交进来，这里只负责排。

/** 一档一行之间的间距 —— 比段间距小一档，读起来是「同一段里的几个例子」。 */
private val LINE_GAP = 6.dp

/**
 * 几档组合，一档一行、水平居中。
 *
 *  两类写法分开（与组合列表同一套）：等待组合是一串名字（`A 和 B`），按住组合是一句话
 *  （`按住 A 按 B`）—— 只摆一串名字读不出「谁先按住」，而那正是那一档的判据。
 *  有序档念「A 后 B 再 C」（先后），不分顺序是「A 和 B」（一起按下），与列表行同一个判据。
 *
 * @param cfg 取键名用（成员键被删掉的那种畸形配置由 `comboKeyNames` 兜底）
 */
@Composable
internal fun ComboNameLines(
    cfg: Config,
    combos: List<ComboKey>,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(LINE_GAP),
    ) {
        combos.forEach { combo ->
            val names = comboKeyNames(cfg, combo)
            val ordered = combo.ordered
            val holdSeparator = if (ordered) comboOrderedAgain else comboMemberSeparator
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (combo.isHold) {
                    ChipSentence(
                        template = holdSentenceTemplate(names.size - 1, holdSeparator),
                        names = names,
                        style = style,
                        color = color,
                        //  这一句自己撑满整行（它是 `BasicText`），外层那个 `Arrangement.Center`
                        //  只摆得动盒子、摆不动盒子里的字 —— 按住组合那几档得在这里点名居中
                        textAlign = TextAlign.Center,
                    )
                } else if (ordered) {
                    //  「A 后 B 再 C」：第一颗与第二颗之间「后」，之后每颗前面「再」——
                    //  与纯文字那几处（`comboLabel` / `comboTitleText`）同一个念法。
                    ChipSentence(
                        template = orderedWaitSentenceTemplate(names.size),
                        names = names,
                        style = style,
                        color = color,
                        textAlign = TextAlign.Center,
                    )
                } else {
                    NameFlow(names = names, style = style, color = color)
                }
            }
        }
    }
}

/**
 * 几颗键，一颗一行、水平居中。
 *
 *  与 [ComboNameLines] 并列：那一档报的是「哪几档组合」，这一档报的是「哪几颗键」
 *  （组合开不起来时挡路的是成员键有没有启用，不是哪一档组合）。
 */
@Composable
internal fun KeyNameLines(
    names: List<String>,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(LINE_GAP),
    ) {
        names.forEach { name ->
            Text(
                text = name,
                style = style.copy(textAlign = TextAlign.Center),
                color = color,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
