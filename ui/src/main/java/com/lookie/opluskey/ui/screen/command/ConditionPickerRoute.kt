package com.lookie.opluskey.ui.screen.command

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.BATTERY_ABOVE
import com.lookie.opluskey.core.model.BATTERY_EQUAL
import com.lookie.opluskey.core.model.BatteryThreshold
import com.lookie.opluskey.core.model.BranchCondition
import com.lookie.opluskey.core.model.ConditionKind
import com.lookie.opluskey.core.present.conditionValueLabel
import com.lookie.opluskey.ui.Screen
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.chrome.PageScrollColumn
import com.lookie.opluskey.ui.chrome.currentHeaderHeight
import com.lookie.opluskey.ui.dialog.NumberDialog
import com.lookie.opluskey.ui.dialog.NumberPrompt
import com.lookie.opluskey.ui.dialog.PickerOption
import com.lookie.opluskey.ui.dialog.SinglePickerDialog
import com.lookie.opluskey.ui.feedback.hint
import com.lookie.opluskey.ui.feedback.rememberTick
import com.lookie.opluskey.ui.model.icon.conditionIcon
import com.lookie.opluskey.ui.model.page.CARD_CORNER
import com.lookie.opluskey.ui.model.text.conditionKindLabel
import com.lookie.opluskey.ui.style.rowStartIcon
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.ScrollBehavior
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.preference.RadioButtonLocation
import io.github.suqi8.coui.kmp.preference.RadioButtonPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.COUILayoutGrid

/**
 * 打开「挑一条场景条件」路由页 —— 把这一趟的落点与当前种类交给页面级状态。
 *
 *  条件行原先用整页浮层挑种类；现在改成普通路由页，时间区间 / 电量阈值这些后续窗直接
 *  叠在本页上继续选，取消回到列表、最终选定才收起。
 */
internal fun SettingsPage.openConditionPicker(
    title: String,
    ruleAt: Int,
    slot: Int,
    currentKind: ConditionKind?,
) {
    conditionPickerRoute.open(
        title = title,
        ruleAt = ruleAt,
        slot = slot,
        currentKind = currentKind,
    )
    navTo(Screen.CONDITION_PICKER)
}

/**
 * 「挑一条场景条件」路由页。
 *
 *  - 前台应用 / 前台应用以外：压入「选择应用」页（本页留在栈里，取消回来可改选；最终选定后两页一起收起）；
 *  - 时间区间 / 电量阈值：留在本页，后续选择窗叠在页面上；取消回到列表，确定才写回并收起；
 *  - 其余带取值档：先弹取值选择器，选完写回并收起。
 */
@Composable
internal fun SettingsPage.ConditionPickerPage(scrollBehavior: ScrollBehavior) {
    val state = conditionPickerRoute
    if (!state.active) {
        LaunchedEffect(Unit) {
            XLog.w("ConditionPickerPage：状态丢失，栈=$navStack → 退回上一页")
            if (navStack.lastOrNull() == Screen.CONDITION_PICKER) goBack()
        }
        return
    }
    val tick = rememberTick()
    val ruleAt = state.ruleAt
    val slot = state.slot
    val conditions =
        branchDraftNow()
            .scenes
            .getOrNull(ruleAt)
            ?.conditions
            .orEmpty()
    val currentCondition = conditions.getOrNull(slot)
    val currentSummary = conditionSummaryOf(currentCondition)

    PageScrollColumn(scrollBehavior = scrollBehavior) {
        Spacer(Modifier.height(currentHeaderHeight(scrollBehavior)))
        Card(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = COUILayoutGrid.CardMarginHorizontal),
            cornerRadius = CARD_CORNER,
        ) {
            CardListGroup {
                ConditionKind.entries.forEachIndexed { index, kind ->
                    item(key = index) {
                        RadioButtonPreference(
                            title = conditionKindLabel(kind),
                            selected = kind == state.currentKind,
                            onClick = {
                                tick()
                                when {
                                    kind.isAppFamily -> {
                                        openAppPickerForBranch(ruleAt, conditionIndex = slot, kind = kind)
                                    }

                                    kind == ConditionKind.TIME || kind.choices.isNotEmpty() -> {
                                        state.subTile = kind
                                        if (kind == ConditionKind.BATTERY) {
                                            state.batteryDirection = ""
                                        }
                                    }

                                    else -> {
                                        val value = kind.defaultChoice.ifEmpty { kind.choices.firstOrNull().orEmpty() }
                                        popBackStack()
                                        applyBranchCondition(
                                            branchDraftNow(),
                                            ruleAt,
                                            slot,
                                            BranchCondition.of(kind, value),
                                        )
                                    }
                                }
                            },
                            radioButtonLocation = RadioButtonLocation.End,
                            startAction = rowStartIcon(conditionIcon(kind)),
                            endActions =
                                if (kind == state.currentKind && currentSummary != null) {
                                    {
                                        Text(
                                            text = currentSummary,
                                            style = COUITheme.textStyles.bodyS,
                                            color = COUITheme.colorScheme.labelSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                } else {
                                    null
                                },
                        )
                    }
                }
            }
        }
    }

    // 退场期间照样按最后那一档画，等 COUI 弹窗收完动画再写回并收起本页。
    val lastChoice = remember { LastChoiceKind() }
    var pendingChoice by remember { mutableStateOf<Pair<ConditionKind, String>?>(null) }
    val subTile = state.subTile
    val choiceKind =
        subTile?.takeIf {
            it.choices.isNotEmpty() && (it != ConditionKind.BATTERY || state.batteryDirection.isEmpty())
        }
    choiceKind?.let { lastChoice.value = it }
    val shownChoiceKind = choiceKind ?: lastChoice.value
    val rows =
        shownChoiceKind
            ?.let { kind ->
                conditionChoiceRows(
                    kind = kind,
                    currentValue =
                        currentCondition
                            ?.takeIf { it.kind == kind }
                            ?.let(::choiceKeyOf)
                            .orEmpty(),
                    usedValues = usedValuesOf(conditions, slot, kind),
                ) { value -> pendingChoice = kind to value }
            }.orEmpty()
    if (shownChoiceKind != null) {
        SinglePickerDialog(
            show = choiceKind != null,
            title = conditionKindLabel(shownChoiceKind),
            options = rows.map { row -> PickerOption(label = row.title, enabled = row.enabled) },
            selectedIndex = rows.indexOfFirst { it.selected },
            onDismiss = { state.subTile = null },
            onPick = { index -> rows.getOrNull(index)?.onPick?.invoke() },
            onDismissFinished = {
                val pending = pendingChoice
                pendingChoice = null
                if (pending != null) {
                    val (kind, value) = pending
                    if (kind == ConditionKind.BATTERY) {
                        state.batteryDirection = value
                        state.subTile = kind
                    } else {
                        tick()
                        popBackStack()
                        applyBranchCondition(
                            branchDraftNow(),
                            ruleAt,
                            slot,
                            BranchCondition.of(kind, value),
                        )
                    }
                }
            },
        )
    }

    BranchTimeRangeDialog(
        show = subTile == ConditionKind.TIME,
        initial =
            currentCondition
                ?.takeIf { it.kind == ConditionKind.TIME }
                ?.effectiveValue
                .orEmpty(),
        onDismiss = { state.subTile = null },
        onConfirm = { range ->
            tick()
            state.subTile = null
            if (!branchTimeOverlaps(range, ruleAt, slot)) {
                popBackStack()
                applyBranchCondition(
                    branchDraftNow(),
                    ruleAt,
                    slot,
                    BranchCondition.of(ConditionKind.TIME, range),
                )
            } else {
                hint(I18n.get("command_cond_time_overlap"))
            }
        },
    )

    val batteryDirection = state.batteryDirection
    val batteryLabelDirection =
        batteryDirection.ifEmpty {
            ConditionKind.BATTERY.choices
                .firstOrNull()
                .orEmpty()
        }
    NumberDialog(
        show = subTile == ConditionKind.BATTERY && batteryDirection.isNotEmpty(),
        prompt =
            NumberPrompt(
                title = conditionKindLabel(ConditionKind.BATTERY),
                min = 1,
                max = 100,
                step = 1,
                labelOf = { percent ->
                    conditionValueLabel(
                        ConditionKind.BATTERY,
                        BatteryThreshold.of(batteryLabelDirection, percent)?.wire.orEmpty(),
                    )
                },
            ),
        initial =
            currentCondition
                ?.takeIf { it.kind == ConditionKind.BATTERY }
                ?.let { BatteryThreshold.parse(it.effectiveValue)?.percent }
                ?: when (batteryLabelDirection) {
                    BATTERY_ABOVE -> BATTERY_HIGH_START
                    BATTERY_EQUAL -> BATTERY_EQUAL_START
                    else -> BATTERY_LOW_START
                },
        onDismiss = {
            state.subTile = null
            state.batteryDirection = ""
        },
        onConfirm = { percent ->
            state.subTile = null
            state.batteryDirection = ""
            val value = BatteryThreshold.of(batteryDirection, percent)?.wire
            if (value != null) {
                tick()
                popBackStack()
                applyBranchCondition(
                    branchDraftNow(),
                    ruleAt,
                    slot,
                    BranchCondition.of(ConditionKind.BATTERY, value),
                )
            }
        },
    )
}

private class LastChoiceKind {
    var value: ConditionKind? = null
}
