package com.lookie.opluskey.ui.screen.command

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.model.Command
import com.lookie.opluskey.core.present.ActionCatalog
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.kit.SwipeActionKind
import com.lookie.opluskey.ui.kit.color
import com.lookie.opluskey.ui.kit.trackSwipeRow
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.model.page.CARD_CORNER
import com.lookie.opluskey.ui.model.page.ROW_ICON_SIZE
import com.lookie.opluskey.ui.model.text.stepIcon
import com.lookie.opluskey.ui.model.text.stepTitle
import com.lookie.opluskey.ui.style.AppDivider
import com.lookie.opluskey.ui.style.rowStartIcon
import com.lookie.opluskey.ui.wire.GestureProbe
import com.lookie.opluskey.ui.wire.appNameOf
import com.lookie.opluskey.ui.wire.gestureProbe
import com.lookie.opluskey.ui.wire.rememberGestureProbe
import com.lookie.opluskey.ui.write.addStep
import com.lookie.opluskey.ui.write.openAppPickerForStep
import com.lookie.opluskey.ui.write.replaceStep
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.DividerDefaults
import io.github.suqi8.coui.kmp.basic.PreciseClickState
import io.github.suqi8.coui.kmp.basic.SwipeAction
import io.github.suqi8.coui.kmp.basic.SwipeActionItem
import io.github.suqi8.coui.kmp.basic.preciseClickAnchor
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.COUILayoutGrid
import kotlinx.coroutines.launch

/**
 * 多条命令的步骤列表（「步骤」那张卡的内容）。
 */
@Composable
internal fun SettingsPage.SerialSteps(
    /** 菜单里点了「添加命令」—— 一次性请求位，由本函数消费并复位。 */
    addRequest: Boolean,
    onAddRequestHandled: () -> Unit,
) {
    //  **这一页只认「多条」那一份表单**，不走 `draft.steps`。
    //
    //  `draft.steps` 是「`draft.kind` 那一份」的快捷方式，而 `draft.kind` 由分页器**单向同步** ——
    //  翻页动画期间它晚一帧：从「单条」翻过来的那一帧 `kind` 还是单条，于是这里读到的是单条那份
    //  **空表** ⇒ `sync([])` 把展示行全标退场、`rows` 被清空 ⇒ 下一帧读到真的步骤时只能整表新建
    //  ⇒ 整张表从头展开一遍（用户口径「每次从单条切到多条，列表都重新展开了」）。
    //  从「命令列表」过来不会有这一帧（那时 `kind` 已经是多条），所以那条路看着正常。
    val form = commandDraft.draft.serialForm
    val steps = form.steps
    //  「命令列表」菜单里的「添加命令」：与列表末尾那行同一条路，直接跳页挑命令，选完才加一步。
    LaunchedEffect(addRequest) {
        if (addRequest) {
            onAddRequestHandled()
            openActionPicker(
                title = I18n.get("command_add"),
                current = null,
                filter = ActionPickerFilter(singleCommandsOnly = true),
                added = emptySet(),
                onDelete = null,
                onPick = { token -> addStep(token) },
                onOpenPicker = { page ->
                    when (page) {
                        StepPickerPage.App -> openAppPickerForStep(-1)
                        StepPickerPage.AppStop -> openAppPickerForStep(-1, stop = true)
                    }
                },
            )
        }
    }
    // 这张卡的手势账本：抓「滑动时行上的点击照样派发」那种偶发现场（见 [GestureProbe]）。
    //  挂整张卡而不是每一行 —— 卡里的行都在这条手势范围里，且它比行的 `clickable` 更早拿到事件。
    val probe = rememberGestureProbe("步骤卡")

    // 行级展示层：`serialForm.steps` 的镜像，每行一个稳定 id（差分规则见 [StepRowDisplay]）。
    //  它住在页面级状态（`commandDraft.stepRows`）而不是这里的 `remember`：切 tab 时这一页的
    //  组合会被注销，展示层跟着没了 —— 切回来重新建一遍会丢掉稳定 id 与退场窗口内的行。
    val display = commandDraft.stepRows.rows

    //  `toList()` **只算一次**：它既是下面那个 effect 的 key，也是差分要用的那份快照。
    //  原来 key 与函数体各算一遍 —— 每遍都要读完整张 `SnapshotStateList` 再新建一个 List。
    val stepsNow = steps.toList()
    LaunchedEffect(stepsNow) {
        commandDraft.stepRows.sync(stepsNow)
    }

    //  卡片、分隔线与行位置交给 COUI `Card` + `CardListGroup`，每一行是一个 `item`；
    //  行首图标由 `ActionPickerPreference` 的 `startAction` 画。
    //  步骤行与「添加命令」同在一张卡里，共用一组圆角与位置分配。
    val stepRows = display.filterNot { it.exiting }
    Column(Modifier.fillMaxWidth()) {
        Card(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = COUILayoutGrid.CardMarginHorizontal),
            cornerRadius = CARD_CORNER,
        ) {
            //  分隔线画在滑动层之外：库在 `SwipeActionItem` 展开时会隐藏行间线。
            CardListGroup(showDividers = false) {
                stepRows.forEach { row ->
                    // 这一行在 steps 里的下标：展示层里排在它前面的未退场行数 ——
                    // 退场行还在展示层里占位，但已经不在 steps 里了。
                    val displayIndex = display.indexOf(row)
                    val stepsIndex = display.take(displayIndex).count { !it.exiting }
                    // 每一行各自一份 `PreciseClickState`（按行 id 做 key）：`anchorCoordinates` 只有一格，
                    // 共用一份会把触点换算到别的行上去。
                    item(key = row.id) {
                        val swipeId = "step:${row.id}"
                        val rowPreciseClick = remember(row.id) { PreciseClickState() }
                        val swipeState = chrome.swipe.stateFor(swipeId)
                        val scope = rememberCoroutineScope()
                        val rowPos = stepRows.indexOf(row)
                        val moveUpColor = SwipeActionKind.MoveUp.color()
                        val moveDownColor = SwipeActionKind.MoveDown.color()
                        val swipeItems =
                            buildList<Triple<String, Color, () -> Unit>> {
                                if (rowPos > 0) {
                                    add(Triple(I18n.get("common_move_up"), moveUpColor) { moveStep(stepsIndex, -1) })
                                }
                                if (rowPos < stepRows.lastIndex) {
                                    add(Triple(I18n.get("common_move_down"), moveDownColor) { moveStep(stepsIndex, 1) })
                                }
                            }
                        Box(Modifier.trackSwipeRow(chrome.swipe, swipeId)) {
                            SwipeActionItem(
                                actions =
                                    swipeItems.map { (label, color, _) -> SwipeAction(label = label, color = color) },
                                onActionClick = { index ->
                                    scope.launch { swipeState.close() }
                                    swipeItems[index].third()
                                },
                                state = swipeState,
                                //  同步摘掉展示层这一行，与库的 `snapClose()` 同帧生效，不闪回一帧。
                                onDelete = {
                                    display.removeAll { it.id == row.id }
                                    deleteStep(stepsIndex)
                                },
                            ) {
                                ActionPickerPreference(
                                    title = stepTitle(row.token, ::appNameOf),
                                    current = runCatching { ActionCatalog.actionOf(row.token) }.getOrNull(),
                                    startAction = rowStartIcon(stepIcon(row.token, configState.commands.value)),
                                    dialogTitle = I18n.get("command_step_replace_title"),
                                    filter = ActionPickerFilter(singleCommandsOnly = true),
                                    onPick = { token -> replaceStep(stepsIndex, token) },
                                    onOpenPicker = { page ->
                                        when (page) {
                                            StepPickerPage.App -> openAppPickerForStep(stepsIndex)
                                            StepPickerPage.AppStop -> openAppPickerForStep(stepsIndex, stop = true)
                                        }
                                    },
                                    onDelete = { deleteStep(stepsIndex) },
                                    modifier =
                                        Modifier
                                            .background(COUITheme.colorScheme.cardBackground)
                                            .preciseClickAnchor(rowPreciseClick)
                                            .gestureProbe(probe),
                                )
                            }
                            AppDivider(
                                Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(
                                        start = 16.dp + ROW_ICON_SIZE + 16.dp,
                                        end = DividerDefaults.CardInset,
                                    ),
                            )
                        }
                    }
                }
                item(key = "step-add") {
                    stepAddRow(steps = steps, probe = probe)
                }
            }
        }
    }
}

/**
 * 「添加命令」—— 步骤卡里最后一行，与步骤行同组。
 *
 *  满员时这一行置灰，点开的动作交给调用点。
 *
 * @param onAdd 点开「挑一步」抽屉（追加模式）
 */
@Composable
private fun SettingsPage.stepAddRow(
    steps: List<String>,
    probe: GestureProbe,
) {
    val stepsFull = steps.size >= Command.MAX_STEPS

    ActionPickerPreference(
        title = I18n.get("command_add"),
        summary = I18n.get("command_add_multi_summary"),
        current = null,
        startAction = rowStartIcon(PageIcons.StepAdd),
        enabled = !stepsFull,
        dialogTitle = I18n.get("command_add"),
        filter = ActionPickerFilter(singleCommandsOnly = true),
        onPick = { token -> addStep(token) },
        onOpenPicker = { page ->
            when (page) {
                StepPickerPage.App -> openAppPickerForStep(-1)
                StepPickerPage.AppStop -> openAppPickerForStep(-1, stop = true)
            }
        },
        modifier = Modifier.gestureProbe(probe),
    )
}

/** 删掉第 [index] 步；越界不动。 */
internal fun SettingsPage.deleteStep(index: Int) {
    val steps = commandDraft.draft.serialForm.steps
    if (index !in steps.indices) return
    steps.removeAt(index)
}

/** 把第 [index] 步与相邻一步交换位置；越界不动。 */
internal fun SettingsPage.moveStep(
    index: Int,
    delta: Int,
) {
    val steps = commandDraft.draft.serialForm.steps
    val target = index + delta
    if (index !in steps.indices || target !in steps.indices) return
    java.util.Collections.swap(steps, index, target)
}
