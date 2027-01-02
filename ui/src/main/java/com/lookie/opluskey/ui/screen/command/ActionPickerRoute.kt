package com.lookie.opluskey.ui.screen.command

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.Action
import com.lookie.opluskey.core.present.ActionCatalog
import com.lookie.opluskey.ui.Screen
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.chrome.PageScrollColumn
import com.lookie.opluskey.ui.chrome.currentHeaderHeight
import com.lookie.opluskey.ui.dialog.ModeMenuPickerDialog
import com.lookie.opluskey.ui.feedback.rememberTick
import com.lookie.opluskey.ui.kit.SectionTitle
import com.lookie.opluskey.ui.kit.titleWithCount
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.model.icon.tileIcon
import com.lookie.opluskey.ui.model.page.CARD_CORNER
import com.lookie.opluskey.ui.model.text.actionRowView
import com.lookie.opluskey.ui.style.rowStartIcon
import com.lookie.opluskey.ui.wire.boundAppName
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.ScrollBehavior
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.preference.RadioButtonLocation
import io.github.suqi8.coui.kmp.preference.RadioButtonPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.COUILayoutGrid

/**
 * 打开「挑一个动作」路由页 —— 把这一趟的标题、当前值与两条落点交给页面级状态。
 *
 *  页面上还需要后续选择的动作（系统开关 / 录屏 / 亮度…）由 [ActionPickerPage] 内的
 *  [ModeMenuPickerDialog] 叠在当前页上继续选，不再退回上一页去弹。
 */
internal fun SettingsPage.openActionPicker(
    title: String,
    current: Action?,
    filter: ActionPickerFilter,
    added: Set<String>,
    onDelete: (() -> Unit)?,
    onPick: (String) -> Unit,
    onOpenPicker: (StepPickerPage) -> Unit,
) {
    actionPickerRoute.open(
        title = title,
        current = current,
        filter = filter,
        added = added,
        onPick = onPick,
        onOpenPicker = onOpenPicker,
        onDelete = onDelete,
    )
    navTo(Screen.ACTION_PICKER)
}

/**
 * 「挑一个动作」路由页 —— 原先 `ActivityDialogPreference` 整页浮层的替代。
 *
 *  普通页面组合：后续选择器直接叠在当前页上，整页本身的返回由路由栈处理。
 *  选中需要挑应用的动作时先弹掉本页再进「选择应用」页，最终选定后再弹本页。
 */
@Composable
internal fun SettingsPage.ActionPickerPage(scrollBehavior: ScrollBehavior) {
    val state = actionPickerRoute
    if (!state.active) {
        LaunchedEffect(Unit) {
            XLog.w("ActionPickerPage：状态丢失，栈=$navStack → 退回上一页")
            if (navStack.lastOrNull() == Screen.ACTION_PICKER) goBack()
        }
        return
    }
    val tick = rememberTick()
    val current = state.current
    val groups = actionPickerGroups(state.filter, configState.commands.value)
    val boundApp = current?.let { boundAppName(it, withDetail = false) }
    val views = groups.map { group -> group.specs.map { actionRowView(it, current, boundApp) } }

    PageScrollColumn(scrollBehavior = scrollBehavior) {
        Spacer(Modifier.height(currentHeaderHeight(scrollBehavior)))
        groups.forEachIndexed { groupIndex, group ->
            SectionTitle(titleWithCount(group.title, group.specs.size))
            Card(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = COUILayoutGrid.CardMarginHorizontal),
                cornerRadius = CARD_CORNER,
            ) {
                CardListGroup {
                    group.specs.forEachIndexed { index, spec ->
                        val view = views[groupIndex][index]
                        item(key = index) {
                            RadioButtonPreference(
                                title = view.title,
                                selected = view.selected,
                                onClick = {
                                    tick()
                                    when (ActionCatalog.clickKind(spec)) {
                                        ActionCatalog.ClickKind.PAGE_APP -> {
                                            val onOpenPicker = state.onOpenPicker
                                            popBackStack()
                                            onOpenPicker(StepPickerPage.App)
                                        }

                                        ActionCatalog.ClickKind.DIRECT -> {
                                            val onPick = state.onPick
                                            popBackStack()
                                            onPick(spec.token)
                                        }

                                        else -> {
                                            state.subTile = spec
                                        }
                                    }
                                },
                                radioButtonLocation = RadioButtonLocation.End,
                                startAction = rowStartIcon(tileIcon(spec)),
                                endActions =
                                    view.subtitle?.let { summary ->
                                        {
                                            Text(
                                                text = summary,
                                                style = COUITheme.textStyles.bodyS,
                                                color = COUITheme.colorScheme.labelSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    },
                                enabled = spec.token !in state.added,
                            )
                        }
                    }
                }
            }
        }
        val onDelete = state.onDelete
        if (onDelete != null) {
            Spacer(Modifier.height(COUILayoutGrid.CardMarginHorizontal))
            Card(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = COUILayoutGrid.CardMarginHorizontal),
                cornerRadius = CARD_CORNER,
            ) {
                CardListGroup {
                    item(key = "delete-step") {
                        RadioButtonPreference(
                            title = I18n.get("command_step_delete"),
                            selected = false,
                            onClick = {
                                tick()
                                popBackStack()
                                onDelete()
                            },
                            radioButtonLocation = RadioButtonLocation.End,
                            startAction = rowStartIcon(PageIcons.CommandDelete),
                            enabled = true,
                        )
                    }
                }
            }
        }
    }

    ModeMenuPickerDialog(
        spec = state.subTile,
        current = current,
        onDismiss = { state.subTile = null },
        onPick = { spec ->
            tick()
            state.subTile = null
            val onPick = state.onPick
            val onOpenPicker = state.onOpenPicker
            popBackStack()
            when (ActionCatalog.appPickOf(spec)) {
                ActionCatalog.AppPick.Open -> onOpenPicker(StepPickerPage.App)
                ActionCatalog.AppPick.Stop -> onOpenPicker(StepPickerPage.AppStop)
                null -> onPick(spec.token)
            }
        },
    )
}
