package com.lookie.opluskey.ui.screen.command

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.i18n.Strings
import com.lookie.opluskey.core.model.BatteryThreshold
import com.lookie.opluskey.core.model.BranchCondition
import com.lookie.opluskey.core.model.ConditionKind
import com.lookie.opluskey.core.model.SceneRule
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.dialog.PickerOption
import com.lookie.opluskey.ui.dialog.SinglePickerDialog
import com.lookie.opluskey.ui.kit.MenuEntry
import com.lookie.opluskey.ui.kit.PageMenu
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.model.icon.conditionIcon
import com.lookie.opluskey.ui.model.text.conditionChoiceLabel
import com.lookie.opluskey.ui.model.text.conditionKindLabel
import com.lookie.opluskey.ui.model.text.conditionMenuSummary
import com.lookie.opluskey.ui.state.binding.BranchDraft
import com.lookie.opluskey.ui.state.picker.AppPickerState
import com.lookie.opluskey.ui.wire.appNameOf

// 条件那两张菜单 —— 一级选「种类」、二级选「那一档取值」，外加它们选完之后往哪儿落。
//
//  从 `CommandBranchMenus` 里分出来：那一张文件装的是「一块规则那行」的菜单（换条件 / 换命令 /
//  删除），而这两层是**点进来之后**的事，各自要维护「二级开着哪一档」「哪几档该灰掉」。

/**
 * 条件菜单 —— 一张菜单里三组：**这一块已有的条件** / **种类** / 「再加一条」与「删除」。
 *
 * ## 一块可以有**好几条**条件（同种类之间「或」，不同种类之间「且」）
 *
 *  数据层与判定层一直是支持的（`SceneRule.conditions` 是列表、`SceneRule.appliesTo` 按种类分组
 *  之后「组内或、组间且」），缺的只是界面能指到「第几条」。所以菜单最上面多了那一组：每条一行，
 *  点哪条就在下面改哪条（`menus.condIndexAt`）。之前这里写死「一次只编辑第一条」，第二条往后
 *  既改不了也删不掉，配错了只能删整行重来。
 *
 * ## 只有一条时不出那一组
 *
 *  一条条件时那组只有一行、且它就是当前在改的那条 —— 多一行只是让菜单变长。
 *  按 `conditions.size > 1` 判，不是按「有没有条件」：新加的那一行（0 条）同样不该有那一组。
 *
 * ## 「再加一条」为什么还要再点一次种类
 *
 *  点它只是把 `condIndexAt` 置成 `-1`（下面那组的标题随之变成「再加一条条件」），接着点的
 *  种类才写进这块 —— 与「改某一条」走同一条落盘路径（[applyBranchCondition]），不另开逻辑。
 *
 * ## 最后一条不给删
 *
 *  删到 0 条等于「这条规则还没配完」（`isReady` 假、格子里显示未选择），而用户想表达的
 *  「不要这条规则」有行尾菜单里那个删除。所以删除只在 `conditions.size > 1` 时出现。
 *
 * ## 每一档各给一颗字形（[conditionIcon]）
 *
 *  共用一颗的话菜单整列长得一样，只有文字能分。当前那一档走 `selected`（行首对勾 + 主题色）：
 *  改条件时最想知道的是「现在是什么」，不该还要从这几行里自己找一遍。
 */
@Composable
internal fun SettingsPage.BranchConditionMenu(
    draft: BranchDraft,
    rules: List<SceneRule>,
    menus: BranchMenuState,
    tick: () -> Unit,
) {
    val show = menus.condAt != AppPickerState.NOT_FOR_BRANCH
    val at = menus.condAt
    //  这一块现有的条件（空表 = 新加的那一行）
    val conditions = rules.getOrNull(at)?.conditions.orEmpty()
    //  二级在说哪一档；`null` = 没开
    var subKind by remember { mutableStateOf<ConditionKind?>(null) }
    //  一级的「改第几条」与二级的「开着哪一档」**都只跟着开合走**：菜单一关就都复位。
    //  一级那一半：打开前 `onCondition` 已经指了下标（点的是第几行），保持不动 —— 绝不能重置成 0，
    //  那样点第二行改的还是第一条；上一趟的下标越界 / 首次打开时回到「改第一条」，0 条时是「追加」。
    LaunchedEffect(show) {
        //  **`subKind` 不跟着菜单关**：选完种类时菜单会收起来（让位给取值弹窗），
        //  在这里清掉等于把刚弹出来的弹窗一起关掉。它由弹窗自己收（见 `ctx.onDismiss`）。
        if (!show) {
            return@LaunchedEffect
        }
        if (menus.condIndexAt !in conditions.indices) {
            menus.condIndexAt = if (conditions.isEmpty()) -1 else 0
        }
    }
    //  下标收敛：删掉一条之后 `condIndexAt` 可能越界，这里夹一次比在删除那边算更少出错
    val condIndex = menus.condIndexAt.coerceIn(-1, conditions.lastIndex.coerceAtLeast(-1))
    val editing = conditions.getOrNull(condIndex)
    //  **只看这一块**：别的行用过哪一档与这一块无关（见 [blockKindsOf] 的「跨块不禁」）
    val disabledKinds = blockKindsOf(conditions, condIndex)
    //  这一块**整体**到顶了没有 —— 只在「再加一条」那一趟算（`condIndex < 0`）：改现有的一条
    //  不涨条数，到顶了也该让人把已有那条改成别的一档。
    val blockFull = condIndex < 0 && conditions.size >= SceneRule.MAX_CONDITIONS
    //  **这一趟写哪一块、第几条，在点种类那一刻快照**：两档取值走的是「先关一级菜单、再弹取值窗」，
    //  关菜单那一下会把 `condAt` / `condIndexAt` 清成哨兵值；等取值回来再读 `menus` 就只能读到
    //  「关着」，于是改条件变成追加一条。快照值随 `ConditionPick` 一路带下去。
    var pickAt by remember { mutableIntStateOf(AppPickerState.NOT_FOR_BRANCH) }
    var pickSlot by remember { mutableIntStateOf(-1) }
    //  二级弹窗要的「当前取值」也在这里**一起快照**：紧接着 `closeConditionMenu()` 会把 `condAt`
    //  清成哨兵值，上面那两个派生值（`conditions` / `editing`）就全部按「关着」重算了 ——
    //  弹窗里「当前取值」不再打勾。
    var pickedCurrent by remember { mutableStateOf("") }
    //  「本块里这一档已经用掉的取值」同一趟快照：理由同上，而且它必须**不含正在改的这一条**
    //  （否则自己那一档在弹窗里是灰的）。同一种类能加好几条，重复的那一档要在二级里点不动。
    var pickedUsed by remember { mutableStateOf(emptySet<String>()) }
    //  选中种类之后怎么落盘 —— 三个去处都在 [commitCondition] 里（挑应用页 / 时间窗 / 直接写）。
    //  顺带把二级收掉：一级点「前台应用 / 时间区间」时二级本来就还没开。
    val commit: (ConditionKind, String) -> Unit = { kind, value ->
        commitCondition(
            ConditionPick(kind, value, pickAt, pickSlot, resetSub = { subKind = null }),
            draft,
            menus,
            tick,
        )
    }

    PageMenu(
        entries =
            if (!show) {
                emptyList()
            } else {
                buildList {
                    //  **没有「这一块的条件」那一组**：一块里的几条条件已经在页面上各占一行了，
                    //  菜单里再列一遍只是把同一份东西摆两处，还得让用户在两处之间对号。
                    //  点哪一行就编哪一行，菜单只回答「这一条是什么」。
                    add(
                        MenuEntry.Section(
                            title =
                                if (condIndex < 0) {
                                    I18n.get(Strings.COMMAND_BRANCH_ADD)
                                } else {
                                    I18n.format(Strings.COMMAND_BRANCH_CONDITION_INDEX, condIndex + 1)
                                },
                            rows =
                                conditionKindRows(
                                    current = editing?.kind,
                                    //  选中那一行的子标题写**这一条现在的取值**（「打开」/「22:00-07:00」）；
                                    //  「前台应用」换成个数（「已选择 3 个应用」）—— 名字全列出来比标题还长。
                                    //  取值没选（刚加的空条件）就是 null，那一行不出小字。
                                    currentSummary = conditionSummaryOf(editing),
                                    limits = ConditionKindLimits(disabledKinds, blockFull),
                                    //  直接落盘那一档（「前台应用 / 时间区间」）：点下去时菜单还开着，
                                    //  先把落点快照下来再交给 `commitCondition`。
                                    onPick = { kind, value ->
                                        pickAt = at
                                        pickSlot = condIndex
                                        commit(kind, value)
                                    },
                                ) { kind ->
                                    //  弹窗要出来了，菜单让位（用户口径「选择器出现时关掉菜单」）
                                    //  —— 所以落点必须在关之前快照。
                                    pickAt = at
                                    pickSlot = condIndex
                                    pickedCurrent = editing?.takeIf { it.kind == kind }?.let(::choiceKeyOf).orEmpty()
                                    pickedUsed = usedValuesOf(conditions, condIndex, kind)
                                    subKind = kind
                                    menus.closeConditionMenu()
                                },
                        ),
                    )
                    conditionDeleteRow(conditions, condIndex, at, menus)?.let(::add)
                }
            },
        preciseClick = menus.condAnchor,
        // 二级开着时这一层不接关闭请求 —— 否则同一毫秒又把它收回去，菜单打不开。
        onDismiss = { menus.closeConditionMenu() },
    )

    // 二级：这一档的取值（一级选中的种类 + 这里选的档位 = 一条完整条件）
    //  当前这一档的取值也标出来（老配置里 WIFI / 媒体没有取值 ⇒ 按默认档高亮）
    //  **退场要播完**：`subKind` 一变 null 就把这一支从组合里摘掉的话，弹窗是**直接消失**的
    //  （没有收起动画）。所以记住最后那一档、`show` 单独给 —— 与系统开关那三档同一个做法。
    var lastKind by remember { mutableStateOf<ConditionKind?>(null) }
    subKind?.let { lastKind = it }
    val shownKind = subKind ?: lastKind
    shownKind?.let { kind ->
        //  当前取值与「本块已用掉的取值」都用点种类那一刻的快照，不用此刻重算的 `editing`
        //  （见 [pickedCurrent] / [pickedUsed]）
        BranchValuePicker(
            show = subKind != null,
            ctx = BranchValueCtx(kind, pickedCurrent, pickedUsed, { v -> commit(kind, v) }, { subKind = null }),
        )
    }
}

/**
 * 一级里选中那一行的**子标题** —— 这一条现在的取值（`打开` / `22:00-07:00` /
 * `已选择 3 个应用`）；还没选就是 `null`（那一行不出小字）。
 *
 *  抽成一支：那一格是三层嵌套的 `let`，写在里面会把整段的节奏打断。
 */
private fun SettingsPage.conditionSummaryOf(editing: BranchCondition?): String? =
    editing?.let { condition -> condition.kind?.let { kind -> conditionMenuSummary(kind, condition) { appNameOf(it) } } }

/**
 * 二级：这一档的取值 —— **选择器弹窗**（用户口径：不用第二层菜单来选）。
 *
 *  壳用 [SinglePickerDialog] 那一份（与系统开关三档、语言、组合键同一套）：用过的档置灰、
 *  行首**不带字形**（用户口径：这一列是同一件事的不同取值，字形已经在列表那一行上）。
 *
 * @param ctx 这一层要的那五样（见 [BranchValueCtx]）
 */
@Composable
private fun SettingsPage.BranchValuePicker(
    show: Boolean,
    ctx: BranchValueCtx,
) {
    val rows = conditionChoiceRows(ctx.kind, ctx.currentValue, ctx.usedValues, ctx.onPick)
    SinglePickerDialog(
        show = show,
        title = conditionKindLabel(ctx.kind),
        options = rows.map { row -> PickerOption(label = row.title, enabled = row.enabled) },
        selectedIndex = rows.indexOfFirst { it.selected },
        onDismiss = ctx.onDismiss,
        onPick = { index -> rows.getOrNull(index)?.onPick?.invoke() },
    )
}

/**
 * 二级那一层要的那几样 —— 打成一个对象：这几样本就是「这一层要说的一件事」
 * （口径与 `StepSheetCtx` 那一套相同）。
 *
 * @param kind 一级里刚点的那一档
 * @param currentValue 这一条**现在**的取值（老配置里可能没有 ⇒ 空串，二级按默认档高亮）
 * @param usedValues 本块里**别的**几条已经用掉的取值（那几行点不动）
 * @param onPick 选中某一档取值之后怎么落盘
 * @param onDismiss 收掉二级（一级那一层不动）
 */
private class BranchValueCtx(
    val kind: ConditionKind,
    val currentValue: String,
    val usedValues: Set<String>,
    val onPick: (String) -> Unit,
    val onDismiss: () -> Unit,
)

/**
 * 一条条件在二级取值弹窗里**占的是哪一格**。
 *
 *  多数档的取值就是候选本身（`wifi:on` 占「开」）；电量阈值存的是「方向:数值」
 *  （`below:20`），而二级菜单列的是方向 —— 直接拿整串比永远对不上，于是「低于 20」与
 *  「低于 50」会同时可选，同一个方向在同一块里就写了两条。
 */
private fun choiceKeyOf(condition: BranchCondition): String =
    if (condition.kind == ConditionKind.BATTERY) {
        BatteryThreshold
            .parse(condition.effectiveValue)
            ?.comparison
            ?.id
            .orEmpty()
    } else {
        condition.effectiveValue
    }

/**
 * 这一块里**别的**几条条件占掉的取值 —— 二级取值弹窗据此置灰。
 *
 *  只数同一种类、且跳过正在改的那一条（[skipIndex] 为 `-1` = 这一趟是「再加一条」，全都要算）。
 *  只比本块：拿「整张表里用过没有」去比会把别的块堵掉，那是这一页犯过的错
 *  （见 `blockKindsOf` 的「跨块不禁」）。
 *
 *  取值取 [BranchCondition.effectiveValue]（电量阈值取其中的方向，见 [choiceKeyOf]）：
 *  老配置里 `wifi` / `media` 没有取值，按默认档算，与判定侧同一个口径 —— 否则弹窗会把
 *  「实际已经在用的那一档」留成可点的。
 */
private fun usedValuesOf(
    conditions: List<BranchCondition>,
    skipIndex: Int,
    kind: ConditionKind,
): Set<String> =
    conditions
        .filterIndexed { index, _ -> index != skipIndex }
        .filter { it.kind == kind }
        .map(::choiceKeyOf)
        .toSet()

/**
 * 条件定下来之后**往哪儿走** —— 三个去处：挑应用页 / 时间窗 / 直接写进这一块。
 *
 *  与「菜单怎么摆」无关的一支：它只回答「这一次选择落到哪里」。
 *
 * @param pick 选了哪一档、什么取值，以及「顺手把二级收掉」那一下（一级点「前台应用 /
 *   时间区间」时二级本来就还没开，收一下也没副作用）
 */
private fun SettingsPage.commitCondition(
    pick: ConditionPick,
    draft: BranchDraft,
    menus: BranchMenuState,
    tick: () -> Unit,
) {
    //  **落点用 `pick` 带下来的快照**，不读 `menus`：两档取值这条路在菜单关掉之后才回来，
    //  那时 `condAt` / `condIndexAt` 已经是哨兵值（读它就变成「追加一条」）。
    val ruleAt = pick.at
    val slot = pick.slot
    menus.condAt = AppPickerState.NOT_FOR_BRANCH
    menus.condIndexAt = -1
    pick.resetSub()
    when (pick.kind) {
        // 应用那一族两档都先去挑是哪个应用（进另一页），槽位与**档位**一起带过去：
        //  挑完要写回这一条，而且「前台应用」与「前台应用以外」写的是不同的 `kind`。
        ConditionKind.APP, ConditionKind.APP_NOT -> {
            openAppPickerForBranch(ruleAt, conditionIndex = slot, kind = pick.kind)
        }

        // 「时间区间」没有候选可以列（一天里任选一段），交给时间选择窗
        ConditionKind.TIME -> {
            menus.timeAt = ruleAt
            menus.timeCondIndex = slot
        }

        // 电量阈值：方向（低于 / 高于）已经在二级菜单里选完，这里只等数值窗那一次确定
        ConditionKind.BATTERY -> {
            menus.batteryAt = ruleAt
            menus.batteryCondIndex = slot
            menus.batteryDirection = pick.value
        }

        else -> {
            tick()
            applyBranchCondition(draft, ruleAt, slot, BranchCondition.of(pick.kind, pick.value))
        }
    }
}

/**
 * [commitCondition] 那一件事要的五样 —— 打成一个对象（口径与 `StepSheetCtx` 那一套相同）。
 *
 * @param at 落在**哪一块**（`AppPickerState.NEW_BRANCH` = 新加一行）；点种类那一刻的快照
 * @param slot 落在那一块里的**第几条条件**（`-1` = 再添一条）；同上
 * @param resetSub 收掉二级取值层（见 [commitCondition] 的说明）
 */
private class ConditionPick(
    val kind: ConditionKind,
    val value: String,
    val at: Int,
    val slot: Int,
    val resetSub: () -> Unit,
)

// 条件菜单那两层各自的行 —— 一级「选种类」、二级「选取值」。
// 从 `CommandBranchMenus.kt` 拆出来：那边是「菜单什么时候开、二级挂在哪儿」，
// 这边只是「一行怎么画」，两件事各自涨。

/**
 * 一级菜单里每一档**点不点得动** —— 两个层级的原因合成一个对象。
 *
 *  这一支本来就是「行怎么画」，参数该只有三样 —— 现在选的是谁、哪几档点不动、点下去做什么。
 *
 * @param used **这一块里**已经加满的那几档（同一种类写重了）
 * @param blockFull 这一块**整体**到顶了（[SceneRule.MAX_CONDITIONS] 条）—— 每一档都点不动，
 *   说的那句话也换成整块那一句。只在「再加一条」那一趟成立：改现有的一条不涨条数。
 */
internal class ConditionKindLimits(
    val used: Set<ConditionKind>,
    val blockFull: Boolean,
)

/**
 * 一级菜单那几行 —— 一种条件一行，[ConditionKindLimits.used] 里的置灰、`current` 那一档打勾。
 *
 *  抽成一支只为把 [BranchConditionMenu] 压回 `LongMethod` 的阈值：这里只有「行怎么画」，
 *  与「菜单开没开、二级挂在哪儿」无关。
 *
 * @param current 这一条现在那一档（画成选中）；`-1` 那一趟（再加一条）传 `null`
 * @param currentSummary 选中那一行的**子标题**（已拼好：`打开` / `已选择 3 个应用` / `22:00-07:00`）——
 *   一级菜单里那一行只写种类名，选中了之后看不出选的是哪一档（「开 / 关」这种字本身不带主语）。
 *   `null` = 不出小字（还没选、或那一档不该列取值）。拼法见 `conditionMenuSummary`。
 * @param limits 哪几档点不动、为什么（见 [ConditionKindLimits]）
 * @param onPick 种类定下来之后的落盘（挑应用页 / 时间窗 / 直接写，见 [BranchConditionMenu] 的 `commit`）
 * @param onSub 要开二级取值的那一档
 */
internal fun conditionKindRows(
    current: ConditionKind?,
    currentSummary: String?,
    limits: ConditionKindLimits,
    onPick: (ConditionKind, String) -> Unit,
    onSub: (ConditionKind) -> Unit,
): List<MenuEntry.Row> =
    ConditionKind.entries.map { kind ->
        MenuEntry.Row(
            title = conditionKindLabel(kind),
            // 子标题只给**当前选中的那一档**：其余行写了「取值」会被读成「也选了」。
            summary = if (kind == current) currentSummary else null,
            icon = conditionIcon(kind),
            // 这一块里同一种类加到了上限才置灰（别的行用过哪一档与本块无关）；
            //  整块到顶时每一档都灰，理由换成「这一块最多 N 条」
            enabled = !limits.blockFull && kind !in limits.used,
            disabledHint =
                if (limits.blockFull) {
                    I18n.format(Strings.COMMAND_BRANCH_CONDITION_LIMIT, SceneRule.MAX_CONDITIONS)
                } else {
                    I18n.get(Strings.COMMAND_BRANCH_KIND_FULL)
                },
            // 这一条现在是这一档 ⇒ 画成选中（行首对勾 + 文字主题色）
            selected = kind == current,
            //  行尾**不画选择器**：点下去弹的是选择器弹窗（不是另一层菜单），行尾那枚
            //  「还有一层」的字形会读成「这里会再弹一张菜单」。
            //  「前台应用」仍是进另一页挑应用，那一枚右箭头留着。应用那一族两档一样（见
            //  `ConditionKind.isAppFamily`）：同一个列表、同一套多选，只是写回去的 `kind` 不同。
            submenu = kind.isAppFamily,
            trailingIcon = if (kind.isAppFamily) PageIcons.EnterArrow else null,
        ) {
            // 应用那一族先去挑是哪个应用（进另一页）、「时间区间」弹时间窗 —— 这几档都没有
            //  可列的候选；其余每一档都开二级选值。
            //  关一级菜单由调用点做：它得先读 `condAt` 才知道落哪一条。
            if (kind.isAppFamily || kind == ConditionKind.TIME) onPick(kind, "") else onSub(kind)
        }
    }

/**
 * 取值那一层的行 —— [ConditionKind.choices] 非空的那几档用（WIFI / 媒体状态 / 响铃状态 / 屏幕方向…）。
 *
 *  **只置灰本块里这一档已经用过的取值**：同一种类能加好几条（见 [blockKindsOf]），再加一个
 *  同样的状态就是白占一格 —— `[锁屏, 锁屏]` 与 `[锁屏]` 说的是一件事。
 *  跨块不管：同一个取值可以出现在不同的块里（`[亮屏 + 微信]` 与 `[亮屏 + 相机]` 是两条不同的
 *  场景），拿整张表去比会把第二块那条合法条件堵掉。
 *
 * @param currentValue 这一档**现在**的取值（用来画选中）；空值由调用方按默认档给
 * @param usedValues 本块里**别的**几条已经用掉的取值（正在改的这一条自己不算，否则它自己会灰）
 */
internal fun conditionChoiceRows(
    kind: ConditionKind,
    currentValue: String,
    usedValues: Set<String>,
    onPick: (String) -> Unit,
): List<ChoiceRow> =
    kind.choices.map { value ->
        ChoiceRow(
            title = conditionChoiceLabel(kind, value),
            //  这一块里已经有一条同取值的条件 ⇒ 点不动（判定侧是「或」，加第二条不改变结果）
            enabled = value !in usedValues,
            selected = value == currentValue,
            onPick = { onPick(value) },
        )
    }

/**
 * 取值那一层的一行 —— **不是菜单行**（它是选择器弹窗里的一项，用户口径：二级不用菜单）。
 *
 *  所以它没有图标：选择器那一列现在一律不带行首字形（见 `PickerOption`）。
 *  原先复用 `MenuEntry.Row` 是为了少一个类型，代价是「菜单才能用的图标」被带进了弹窗。
 */
internal class ChoiceRow(
    val title: String,
    val enabled: Boolean,
    val selected: Boolean,
    val onPick: () -> Unit,
)
