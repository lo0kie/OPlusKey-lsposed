package com.lookie.opluskey.ui.screen.command

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.i18n.Strings
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.Command
import com.lookie.opluskey.core.present.ActionCatalog
import com.lookie.opluskey.ui.Screen
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.model.page.CARD_GAP
import com.lookie.opluskey.ui.model.text.stepIcon
import com.lookie.opluskey.ui.model.text.stepTitle
import com.lookie.opluskey.ui.model.theme.VISIBILITY_EXIT_MS
import com.lookie.opluskey.ui.row.CardList
import com.lookie.opluskey.ui.row.CardListReorder
import com.lookie.opluskey.ui.row.CardRow
import com.lookie.opluskey.ui.row.RowEndIcon
import com.lookie.opluskey.ui.screen.openVarOpsForStep
import com.lookie.opluskey.ui.state.picker.ResumeSheet
import com.lookie.opluskey.ui.wire.GestureProbe
import com.lookie.opluskey.ui.wire.appNameOf
import com.lookie.opluskey.ui.wire.gestureProbe
import com.lookie.opluskey.ui.wire.rememberGestureProbe
import com.lookie.opluskey.ui.write.addStep
import com.lookie.opluskey.ui.write.openAppPickerForStep
import com.lookie.opluskey.ui.write.replaceStep
import io.github.suqi8.coui.kmp.basic.PreciseClickState
import io.github.suqi8.coui.kmp.basic.preciseClickAnchor
import kotlinx.coroutines.delay

/** [SerialSteps] 里「开着的是添加命令那一行」的哨兵值（步骤下标从 0 起，撞不上）。 */
private const val STEP_PICK_APPEND = -1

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
    // 旧的「排序态」入口已删：换顺序改成在行上长按拖动（见下面 `CardList(reorder = …)`）。
    // 底部抽屉开着没有，以及它是**哪种来处**（见 `StepPickerSheet`）：
    //  `null` = 没开、[STEP_PICK_APPEND] = 追加一步、`>= 0` = 换掉那一步 ——
    //  「添加命令」与「点已添加的步骤」两条入口共用这一支。
    //  初值恒为 `null`，恢复靠下面那个 `LaunchedEffect(screen)` —— 见它上面那段说明。
    var stepSheet by remember { mutableStateOf<Int?>(null) }
    //  「命令列表」菜单里的「添加命令」：开一次追加抽屉，开完立刻把请求复位 ——
    //  切 tab 会让这一页重新组合，不复位的话那一次会把抽屉又弹出来。
    LaunchedEffect(addRequest) {
        if (addRequest) {
            stepSheet = STEP_PICK_APPEND
            onAddRequestHandled()
        }
    }
    //  **回到命令页那一刻**才把「回来要开哪一档」这笔账兑现。
    //
    //  · key 是 `screen` 而不是 `Unit`：压着「选择应用」时这一页的组合可能被重建，
    //    也可能不重建 —— 只认「当前页变回命令页」这一件事，两种情况都能兑现；
    //  · **只在命令页上消费**：压在别的页上就把它留着，否则先被那次重建吃掉，
    //    真回来时反而什么都不剩（真机口径「没点确认直接返回，抽屉应该出现，现在没有」）；
    //  · 设这笔账的那一刻 `screen` 还是命令页、随后立刻 push —— 这里不会误触发
    //    （effect 只在 `screen` 变化时重跑）。
    LaunchedEffect(screen) {
        val resume = picker.resumeSheetAt.value
        if (screen == Screen.COMMANDS && resume?.page == Screen.COMMANDS) {
            stepSheet = resume.index
            picker.resumeSheetAt.value = null
        }
    }
    // 这张卡的手势账本：抓「滑动时行上的点击照样派发」那种偶发现场（见 [GestureProbe]）。
    //  挂整张卡而不是每一行 —— 卡里的行都在这条手势范围里，且它比行的 `clickable` 更早拿到事件。
    val probe = rememberGestureProbe("步骤卡")

    // 行级动画的展示层：`serialForm.steps` 的镜像，每行一个稳定 id（差分规则见 [StepRowDisplay]）。
    //  它住在页面级状态（`commandDraft.stepRows`）而不是这里的 `remember`：切 tab 时这一页的
    //  组合会被注销，展示层跟着没了 —— 切回来重新建一遍就是**整张表重播进场动画**。
    val display = commandDraft.stepRows.rows

    //  `toList()` **只算一次**：它既是下面那个 effect 的 key，也是差分要用的那份快照。
    //  原来 key 与函数体各算一遍 —— 每遍都要读完整张 `SnapshotStateList` 再新建一个 List。
    val stepsNow = steps.toList()
    LaunchedEffect(stepsNow) {
        // 列表一变，行下标就不一定还落在原来那一行上（插入 / 删除 / 上移下移都挪位）——
        //  抽屉是按下标做事的，**那一步已经不在了**才收（用户口径「选中命令不关闭抽屉」：
        //  换一步本身就会改这个列表，一律收掉的话抽屉每选一次就没了）。
        stepSheet?.let { at -> if (at >= 0 && at !in stepsNow.indices) stepSheet = null }
        commandDraft.stepRows.sync(stepsNow)
    }

    //  **整张卡交给 [CardList]**（与页面上其它卡同一套：分隔线、首尾圆角、每行位置都由它算）。
    //
    //  `visible` 那一位只用来算行位置：退场行（`targetState` 已 false）立刻从「这一张卡的行数」里
    //  退出去 —— 否则它退场期间末行仍是 `Middle`，卡片末尾那两个圆角要等退场播完才回来。
    //  退场播完的行从展示层摘除（`currentState` 收到 false 之后再等一档退场时长）。
    //  按「正在退场的 id 集合」做 key：只在有新行开始退场时才重启这个 effect，
    //  比每行各挂一个 `LaunchedEffect` 少一层组合（行现在是通用的 `CardRow.Item`，
    //  没有可以挂 effect 的内容槽）。
    val exitingIds = display.filter { it.exiting }.map { it.id }
    LaunchedEffect(exitingIds) {
        if (exitingIds.isEmpty()) return@LaunchedEffect
        delay(VISIBILITY_EXIT_MS + STEP_EXIT_SETTLE_MS)
        display.removeAll { it.exiting && it.id in exitingIds && !it.state.currentState }
    }

    //  **步骤行交给 [CardList]**，每一行就是通用的 [CardRow.Item] —— 卡片、分隔线、行位置、
    //  图标与文字的间距都由它给，这里只填「这一行是什么」。
    //  行的进出场仍用这一页自己的状态（`item.state`，规格见 `STEP_ROW_ENTER` / `STEP_ROW_EXIT`）：
    //  以 `visibleState` 传进去，`CardList` 就按它播，不会再用布尔重播一遍。
    //
    //  「添加命令」**不在这一张卡里**（用户口径「所有的添加行都另起一个卡片」）：
    //  上面那张是「这一步一步做什么」，那一行是往末尾**添**一步 —— 同卡时读起来像
    //  「最后一步叫添加命令」，而它跟哪一步都不并列。
    Column(Modifier.fillMaxWidth()) {
        val stepRows =
            display.map { item ->
                // 这一行在 steps 里的下标：展示层里排在它前面的未退场行数 ——
                // 退场行还在展示层里占位（收缩中），但已经不在 steps 里了。
                val displayIndex = display.indexOf(item)
                val stepsIndex = display.take(displayIndex).count { !it.exiting }
                // 每一行各自一份 `PreciseClickState`（按行 id 做 key）：`anchorCoordinates` 只有一格，
                // 共用一份会把触点换算到别的行上去。
                val rowPreciseClick = remember(item.id) { PreciseClickState() }
                CardRow.Item(
                    title = stepTitle(item.token, ::appNameOf),
                    //  标题按行内统一的行数上限折行（[ROW_TEXT_MAX_LINES]，3 行 + 省略）：
                    //  这一行写的是 `打开应用: 微信 - LauncherUI` 这种整句，与其余行同一口径。
                    //  **没有副标题**（用户口径：去掉那个「第 N 步」）：这一步做什么已经在标题里了，
                    //  行次由行的位置自己说。
                    icon = stepIcon(item.token, configState.commands.value),
                    // 行尾的稳定身份：长按拖动排序时库按它认「拖的是哪一行」——
                    //  拿位次当 key 的话，松手改完顺序每一行都被当成新行、动画从头来一遍。
                    rowKey = item.id,
                    // 退场中的行**不吃点击**（`onClick = null` = 纯展示行，也不挂按压反馈）。
                    onClick =
                        if (item.exiting) {
                            null
                        } else {
                            {
                                XLog.w("多条命令：点第 ${stepsIndex + 1} 步（弹选择菜单，替换模式）—— ${probe.describe()}")
                                //  抽屉是按**下标**做事（换这一步算下标），而列表一变下标就挪位 ——
                                //  所以上面那个 effect 会在列表变化时把抽屉收掉。
                                stepSheet = stepsIndex
                            }
                        },
                    // 行尾与「添加命令」那一行**同一颗**选择器指示：整行可点、点了弹抽屉换这一步。
                    trailing = { RowEndIcon(PageIcons.Selector) },
                    modifier = Modifier.preciseClickAnchor(rowPreciseClick).gestureProbe(probe),
                    visible = item.state.targetState,
                    visibleState = item.state,
                )
            }
        //  一步都没有时**不摆空卡**：`CardList` 收到空表仍会画一条带内边距的窄条。
        if (stepRows.isNotEmpty()) {
            CardList(
                rows = stepRows,
                //  长按任意一行拖动换顺序；退场中的行不该被拖，正在播退场时整张卡也不收新手势。
                reorder =
                    CardListReorder(
                        onSettle = { from, to ->
                            moveStep(from, to)
                            //  **展示层当场跟上**：它平时由 `LaunchedEffect(stepsNow)` 差分同步，
                            //  比数据慢一帧 —— 落账那一帧位移刚归零、数据已是新序，卡片却还会按
                            //  旧顺序画一遍，就是松手后闪一下原始顺序。这里同步做掉，effect 之后
                            //  再跑一遍时次序已经一样，`sync` 自己会什么都不动。
                            commandDraft.stepRows.sync(
                                commandDraft.draft.serialForm.steps
                                    .toList(),
                            )
                        },
                        enabled = !display.any { it.exiting },
                    ),
            )
            Spacer(Modifier.height(CARD_GAP))
        }
        CardList(
            rows = listOf(stepAddRow(steps = steps, probe = probe) { stepSheet = STEP_PICK_APPEND }),
        )
    }

    // 这一页的「挑一步」只有这一支抽屉 —— 两条入口共用（追加 / 换一步），由 [stepSheet] 说清是哪一种。
    //  挂在这里而不是某一行里：它是浮层，与宿主位置无关，而按行挂会在行退场时连抽屉一起被带走。
    val sheetAt = stepSheet
    // 打开时那一刻的「当前这一步」是哪条动作（换一步才有；追加时谁都不打勾）
    val currentAction =
        sheetAt
            ?.takeIf { it >= 0 }
            ?.let { at ->
                steps
                    .getOrNull(at)
                    ?.let { runCatching { ActionCatalog.actionOf(it) }.getOrNull() }
            }
    StepPickerSheet(
        //  **只有「当前页就是命令页」时才画**：抽屉是压在这一页上的浮层，而这一页的组合在
        //  压了「选择应用」之后仍可能被重建（`resumeSheetAt` 那一手正是为重建准备的）。
        //  只判 `sheetAt != null` 的话，重建那一刻抽屉会**画在选择应用页上面**
        //  （真机口径「从组件界面点确认返回到选择页，抽屉就显示出来」）。
        //  回到命令页时 `screen` 变回 COMMANDS，它才该出现 —— 那也正是「回来把抽屉支起来」。
        show = sheetAt != null && screen == Screen.COMMANDS,
        sheet =
            StepSheetSpec(
                title =
                    if (sheetAt != null && sheetAt >= 0) {
                        I18n.get(Strings.COMMAND_STEP_REPLACE_TITLE)
                    } else {
                        I18n.get(Strings.COMMAND_ADD)
                    },
                current = currentAction,
                //  换一步那一趟才给「删除这一步」；追加模式没有目标可删。
                onDelete =
                    sheetAt
                        ?.takeIf { it >= 0 }
                        ?.let { at -> { deleteStep(at) } },
                //  两行关卡：都只是「收抽屉 → 压一页」，区别只在去哪一页。
                //  压页之前把「回来要开哪一档」记在页面级（这一页的组合会被注销）——没挑成、
                //  直接返回时抽屉原样支起来；挑成了由落盘那一路把这笔账清掉（见 `commitVarOp`）。
                //  `STEP_PICK_APPEND` 表示这一趟是追加，回来照旧从末尾加一步。
                onOpenPicker = { page ->
                    val at = if (sheetAt != null && sheetAt >= 0) sheetAt else STEP_PICK_APPEND
                    //  压页之前把「回来要开哪一档」记在页面级（这一页的组合会被注销）——没挑成、
                    //  直接返回时抽屉原样支起来；挑成了由落盘那一路把这笔账清掉（见 `commitStep`）。
                    picker.resumeSheetAt.value = ResumeSheet(Screen.COMMANDS, at)
                    //  抽屉**先收掉**：留着的话它一直挂在下面，挑成了回来也照样弹出来
                    //  （用户口径「点了确认，抽屉还在」）。回来要不要重开由上面那条
                    //  `LaunchedEffect(screen)` 按这笔账决定 —— 挑成了账已被清，就不开。
                    stepSheet = null
                    when (page) {
                        StepPickerPage.App -> openAppPickerForStep(at)
                        StepPickerPage.AppStop -> openAppPickerForStep(at, stop = true)
                        StepPickerPage.Vars -> openVarOpsForStep(at)
                    }
                },
                //  这一支**只由「确定」调**（点行只换高亮）：确定那一刻才真正加一步 / 换掉这一步。
                onPick = { token ->
                    if (sheetAt != null && sheetAt >= 0) replaceStep(sheetAt, token) else addStep(token)
                },
                onDismiss = { stepSheet = null },
                //  多条命令的步骤**可以引用已保存的命令，但只限单条**（用户口径：「单条命令无法引用
                //  任何命令，多条命令只能引用单条命令」）。于是引用图只有「多条 → 单条」一个方向、
                //  单条没有出边 —— 不可能成环，执行侧也就不需要任何环检测。
                //  单条那一栏本身仍由 `Action.hasSupportedFormat` 拦着，写不进 `cmd:`。
                filter = StepSheetFilter(singleCommandsOnly = true),
            ),
    )
}

/** 退场动画播完之后再摘的余量 —— 与 `HintQueue` 的 `EXIT_SETTLE_MS` 同一个意思（早摘一帧就是硬切）。 */
private const val STEP_EXIT_SETTLE_MS = 40L

/**
 * 「添加命令」—— 步骤卡下面那张**独立卡**里唯一的一行，同样是通用的 [CardRow.Item]。
 *
 *  满员时点不动的说法走 `disabledHint`（那一行自己的限制，与 `CardRow.Item` 的读法一致），
 *  点开的动作交给调用点。
 *
 * @param onAdd 点开「挑一步」抽屉（追加模式）
 */
@Composable
private fun SettingsPage.stepAddRow(
    steps: List<String>,
    probe: GestureProbe,
    onAdd: () -> Unit,
): CardRow {
    val stepsFull = steps.size >= Command.MAX_STEPS
    return CardRow.Item(
        title = I18n.get(Strings.COMMAND_ADD),
        icon = PageIcons.StepAdd,
        trailing = { RowEndIcon(PageIcons.Selector) },
        enabled = !stepsFull,
        disabledHint = I18n.format(Strings.TOAST_COMMAND_STEP_FULL, Command.MAX_STEPS),
        onClick = {
            // 诊断：这一下是点出来的还是滑出来的（见 [GestureProbe]）
            XLog.w("添加命令：行被点开 —— ${probe.describe()}")
            onAdd()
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

/** 把第 [from] 步挪到第 [to] 步（长按拖动松手时调用）；越界 / 原地不动。 */
internal fun SettingsPage.moveStep(
    from: Int,
    to: Int,
) {
    if (from == to) return
    //  同上：只动「多条」那一份（`draft.steps` 会跟着 `draft.kind` 的镜像走）
    val steps = commandDraft.draft.serialForm.steps
    if (from !in steps.indices || to !in steps.indices) return
    steps.add(to, steps.removeAt(from))
}
