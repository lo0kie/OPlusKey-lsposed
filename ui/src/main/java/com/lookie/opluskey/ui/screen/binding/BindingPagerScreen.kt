package com.lookie.opluskey.ui.screen.binding

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.GestureTrigger
import com.lookie.opluskey.core.present.keyName
import com.lookie.opluskey.ui.Screen
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.feedback.HintText
import com.lookie.opluskey.ui.feedback.LocalTick
import com.lookie.opluskey.ui.feedback.tickNow
import com.lookie.opluskey.ui.kit.plain
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.model.page.PAGE_MARGIN
import com.lookie.opluskey.ui.model.text.gestureLabel
import com.lookie.opluskey.ui.screen.PagePagers
import com.lookie.opluskey.ui.screen.command.LeaveDiscardDialog
import com.lookie.opluskey.ui.screen.command.SceneBlockSave
import com.lookie.opluskey.ui.screen.command.branchDraftNow
import com.lookie.opluskey.ui.screen.command.saveSceneBlock
import com.lookie.opluskey.ui.screen.command.sceneGesturePages
import com.lookie.opluskey.ui.screen.keyEnabled
import com.lookie.opluskey.ui.screen.openAppPickerForControl
import com.lookie.opluskey.ui.screen.pageWritable
import com.lookie.opluskey.ui.state.binding.ComboEditState
import com.lookie.opluskey.ui.state.binding.KeyWatchState
import com.lookie.opluskey.ui.state.page.SettingsTarget
import com.lookie.opluskey.ui.style.LocalReduceRowIcons
import com.lookie.opluskey.ui.write.BindingTarget
import io.github.suqi8.coui.kmp.basic.ChipTab
import io.github.suqi8.coui.kmp.basic.ChipTabDefaults
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.ScrollBehavior
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.overScrollHorizontal
import kotlinx.coroutines.launch

// 「一档手势一屏动作」的那一页 —— **三个入口共用这一份实现**。
//
//  三页（「按键绑定」一颗键 / 「组合键」一档组合 / 「场景动作」一个场景块）的骨架完全一样：
//  顶栏底下一条手势带、下面是可横向翻的动作网格。
//  差别只有三处，全是**数据**、不是流程：
//    · 这一页在编的**几档**（三档 / 组合两档 / 场景块按表里那张定）；
//    · 这一页**开不开**（那颗键的 `enabled` / 那一组组合的 / 那一块场景的）；
//    · 动作**写到哪儿**（`BindingTarget` 的三支：配置 / 配置 / 草稿）。
//
//  所以是「一份实现 + 三个 Screen 值」，不是三份页面：
//  `ComboEditScreen` 与 `SceneBindingScreen` 两个副本已经删掉，`PageEntry` 那三支调的是同一个
//  `BindingPagerScreen`。**Screen 值仍然分开**（不是合成一个）—— 栈里这三个位置可能同时存在
//  （按键绑定 → 系统场景 → 场景动作），而页面级的取样源、顶栏高度、分页器都是**按 Screen 索引**的，
//  同一个值出现两次会互相覆盖。

/**
 * 「场景动作」页那颗「确认」按下之后 —— 写成之后**退回上一页**。
 *
 * ## 它只写**这一块**
 *
 *  这一页改的是「这一档做什么」，上一页改的是「这一块在什么时候生效」—— 两件事，两颗「确认」
 *  各管自己的账。所以这里只把草稿里**这一块的动作那几格**写回配置（`saveSceneBlock`），不整表写回：
 *  整表写回会把上一页还没确认的条件改动一起落盘，等于替用户按了那颗「确认」。
 *  写下去的那一块是「配置里的条件 + 草稿里的动作那几格」—— 条件那半仍归上一页。
 *
 *  也**不查条件配完没**（用户口径：两件事不该耦合，各自负责自己的）。条件那一侧归「系统场景」页。
 *
 * ## 写不了的时候
 *
 *  这一块还没进配置（新加的块，没有配置槽位）或配置在别处变过时，这一趟**不写** ——
 *  改动留在草稿里，退回上一页后那张表仍是「未保存」，上一页那颗「确认」会把它整表写下去。
 *  只有写盘真失败才留在原地（`SceneBlockSave.Failed`）。
 *
 * @return `true` = 可以退页；`false` = 写盘失败，人留在原地
 */
private fun SettingsPage.saveSceneBinding(): Boolean {
    val at = sceneBinding.at
    val result = saveSceneBlock(at)
    if (result == SceneBlockSave.Failed) return false
    //  「这一页改没改」的基准跟着挪到刚确认的那一块：还没退成（转场被取消 / 用户手快又按了一下）
    //  时，这一位就是唯一判据。
    sceneBinding = sceneBinding.withBaseline(branchDraftNow().scenes.getOrNull(at))
    return true
}

/**
 * 顶栏底下那条手势标签带 —— 三页共用，与「自定义命令」页同款居中 COUI `ChipTab`。
 * 亮哪一档由分页器说了算，点击照旧 `animateScrollToPage`，左右滑动仍由分页器负责。
 *
 *  每颗芯片行首带这一档的手势图标（与按键设置 / 场景动作行同一份映射，`PageIcons.gestureIcon`）；
 *  颜色走 `ChipTab` 的 `LocalContentColor`，选中与禁用时跟着标签一起变；开着「减少界面图标」时不画。
 */
@Composable
internal fun SettingsPage.BindingTabBand(
    s: Screen,
    pagers: PagePagers,
) {
    val targets = bindingTargetsOf(s).orEmpty()
    if (targets.isEmpty()) return
    val labels = bindingBandLabels(targets)
    val pager = pagers.gesturesOf(s)
    val enabled = bindingTargetEnabled(s)
    val tick = LocalTick.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val reduceIcons = LocalReduceRowIcons.current
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val scrollState = rememberScrollState()
        Row(
            modifier =
                Modifier
                    .horizontalScroll(scrollState)
                    .widthIn(min = maxWidth)
                    .padding(horizontal = PAGE_MARGIN, vertical = ChipTabDefaults.RowVerticalPadding)
                    .onSizeChanged { bands[s].report(it.height) },
            horizontalArrangement =
                Arrangement.spacedBy(
                    ChipTabDefaults.ItemSpacing,
                    Alignment.CenterHorizontally,
                ),
        ) {
            val selected = pager.targetPage.coerceIn(0, labels.lastIndex)
            labels.forEachIndexed { index, label ->
                ChipTab(
                    selected = index == selected,
                    onClick = {
                        tick()
                        focusManager.clearFocus()
                        scope.launch { pager.animateScrollToPage(index) }
                    },
                    label = label,
                    enabled = enabled,
                    icon =
                        if (reduceIcons) {
                            null
                        } else {
                            {
                                Icon(
                                    imageVector = PageIcons.gestureIcon(targets[index].gesture),
                                    contentDescription = null,
                                    modifier = Modifier.size(ChipTabDefaults.IconSize),
                                )
                            }
                        },
                )
            }
        }
    }
}

/**
 * 一档手势一屏的那一页。
 *
 * @param s 这一趟是三个入口里的哪一个 —— 只用来取「在编谁、几档、开不开、写哪儿」
 * @param pager 这一页的手势分页器（`PagePagers.gesturesOf`）—— 顶栏那条手势标签带在**顶栏底带**里，
 *   两边只有共用同一个实例才对得上
 */
@Composable
internal fun SettingsPage.BindingPagerScreen(
    s: Screen,
    scrollBehavior: ScrollBehavior,
    pager: PagerState,
) {
    val targets = bindingTargetsOf(s)
    if (targets == null) {
        //  那一份不见了（组合被删 / 场景块被删、或调试通道直接跳页）：别摆一个空壳页，退回上一页
        BindingGone(s)
        return
    }

    val enabled = bindingTargetEnabled(s)
    //  每档一份滚动位置 —— 寄在页面级而不是就地 `remember`，理由见 `bindingScrollsFor`
    val scrolls = bindingScrollsFor(s, targets.size)
    //  页数会变（三档 / 两档），而分页器是页面级的、上一次可能停在第三页 —— 夹一道再取
    val page = pager.currentPage.coerceIn(0, targets.lastIndex)

    //  「这一页停在哪一档」要落到页面级（见 [PersistGesturePage]）
    PersistGesturePage(s, page)

    Box(
        Modifier
            .fillMaxSize()
            // 这一层自带不透明底：push 转场交叠时不透出下层残影（浮层布局下由这个 Box 承担）
            .background(COUITheme.colorScheme.backgroundWithCard),
    ) {
        HorizontalPager(
            state = pager,
            modifier =
                Modifier
                    .fillMaxSize()
                    //  横向也带回弹：几档来回滑到两端时弹一下，与纵向回弹是同一套弹簧
                    .overScrollHorizontal(),
            //  这一份被停用 / 整页不可写时翻不动：判据与网格同一把尺子
            userScrollEnabled = enabled,
        ) { index ->
            BindingList(
                s = s,
                target = targets[index],
                //  pager 会把相邻页一起留在组合里：只有当前那一页该抢焦点、收浮层、吃方向键
                page = BindingPageState(enabled = enabled, active = page == index),
                pickers = BindingPickers { t, stop -> openAppPickerForControl(t, stop) },
                scroll = BindingScroll(scrollBehavior, scrolls[index]),
            )
        }

        if (s == Screen.SCENE_BINDING) {
            BoundConfirmFab(
                visible = sceneBindingDirty(),
                onClick = {
                    tickNow()
                    //  写完才退：写盘失败时人留在页里（提示已说明原因）
                    if (saveSceneBinding()) popBackStack()
                },
            )
        }
    }

    //  「场景动作」页改了还没确认就按返回时，`goBack` 会先置这一位 —— 这个窗必须挂上，
    //  否则返回被拦住却**没有窗**（与「系统场景」页那张同一份实现）。
    //  另外两页不挂：它们点一格就当场落盘，没有「未确认」这一说。
    if (s == Screen.SCENE_BINDING) {
        LeaveDiscardDialog(
            title = I18n.get("dialog_discard_condition_title"),
            //  放弃 = **把这一块还原成进来时那份**。这一页改的是共享草稿的其中一块，
            //  草稿不会随离栈整份清（它属于还留在栈里的「系统场景」页）—— 只弹栈的话，
            //  改动仍躺在草稿里，退回上一页后那颗「确认」照样能把它写下去。
            onDiscard = { discardSceneBindingEdits() },
        )
    }
}

/** 丢掉「场景动作」页这一趟的改动：把在编那一块还原成进来时那份（见 `sceneBinding.baseline`）。 */
private fun SettingsPage.discardSceneBindingEdits() {
    val base = sceneBinding.baseline ?: return
    XLog.w("场景动作：放弃第 ${sceneBinding.at + 1} 块的改动，已还原成进来时那份")
    branchDraftNow().update(sceneBinding.at, base)
}

/**
 * 在编的那一份**不在了** —— 别摆一个空壳页，退回上一页。
 *
 *  只在**本页确实是栈顶**时退：退场途中不再补一刀（与「选择界面」页同一套）。
 */
@Composable
private fun SettingsPage.BindingGone(s: Screen) {
    LaunchedEffect(Unit) {
        XLog.w("${s.name}：在编的那一份不在了，栈=$navStack → 退回上一页")
        if (navStack.lastOrNull() == s) goBack()
    }
}

/**
 * 把「这一页停在哪一档」落到页面级 —— 调试通道按它挑手势，「组合键」页的 ⋮「条件执行」按它
 * 挑短按 / 长按（`ComboEditState.page`）。
 *
 *  必须写在 effect 里：pager 状态在这个 composable 里、跨树拿不到，「停在哪一页」只有组合
 *  这一层知道；而组合期只读不写是本项目的纪律。
 */
@Composable
private fun SettingsPage.PersistGesturePage(
    s: Screen,
    page: Int,
) {
    LaunchedEffect(s, page) {
        when (s) {
            Screen.BINDING -> branchGesture = page
            Screen.COMBO_EDIT -> ComboEditState.page = page
            else -> Unit
        }
    }
}

// 「这一页**是什么**」的那几个纯函数。
//
//  它们只看页面状态、不碰布局：在编哪几档、这一页开不开、要不要压暗、手势带量到哪份高度、
//  那几档叫什么。页面骨架那边只负责把它们接进顶栏与网格。

/**
 * 这一页**每档一份**的滚动位置。
 *
 *  `ScrollState` 内部只有一个 `scrollableState`，几档共用一个会互相打架（滑一档另一档跟着动），
 *  所以按档数一档一份。
 *
 *  **寄在页面级**（[SettingsPage.bindingScrolls]）而不是就地 `remember`：被「选择应用」盖住时
 *  这一页的整棵组合会被销毁，就地 remember 的那份跟着没 —— 退回来列表直接回顶部
 *  （用户口径「从子页返回绑定页后滚动距离会归零」）。
 *
 *  档数会变（组合键三档 / 场景两档 / 按键三档），上一次那一份尺寸对不上就重开一份 ——
 *  把旧的那份按新档数续用会张冠李戴（第 2 档用上第 3 档的偏移）。
 */
@Composable
internal fun SettingsPage.bindingScrollsFor(
    s: Screen,
    pages: Int,
): List<ScrollState> =
    remember(pages) {
        bindingScrolls[s]
            ?.takeIf { it.size == pages }
            ?: List(pages) { ScrollState(0) }.also { bindingScrolls[s] = it }
    }

/**
 * 这一页在编的**几档**，顺序即分页器页序；`null` = 在编的那一份已经不在了（该退页）。
 *
 *  「不在了」只有两处会真发生：组合键在别处被删、场景块被删 / 草稿被重置 ——
 *  一颗键永远回得出一份（`Config.key` 有默认值兜底），所以 `BINDING` 那一支不会给 `null`。
 */
internal fun SettingsPage.bindingTargetsOf(s: Screen): List<BindingTarget>? =
    when (s) {
        Screen.COMBO_EDIT -> {
            val combo = editingComboOrNull() ?: return null
            //  **只有两页**（短按 / 长按）—— 「这一档是怎么按出来的」不占页签，它是 ⋮ 菜单里
            //  那一行「触发方式」（`ComboEditMenu` → `ComboModeDialog`）。
            //
            //  这样做是因为它是这一档的**身份**（`ComboKey.mode`），不是同一条手势底下并列的
            //  第二维度：三种触发方式共用 `single` / `long` 这一对槽，所以换方式改的是这一档的
            //  判据，动作表还是这两页。
            //
            //  **长按那一页只在「不分顺序」时存在**（判据见 `ComboKey.hasLong`）：按顺序触发那一档
            //  量的是成员之间的先后，整组按满多久不是它能表达的 —— 见 `comboGestureSlots`。
            comboGestureSlots().map { g -> BindingTarget.Combo(combo.id, g) }
        }

        Screen.SCENE_BINDING -> {
            val draft = branchDraftNow()
            val at = sceneBinding.at
            if (draft.scenes.getOrNull(at) == null) return null
            //  「这一档属于哪一组组合」随目标一起带过去：组合的场景表背后没有某一颗键，
            //  长按那几张卡要写回**那一组**的参数（见 `BindingTarget.Scene.comboId`）
            sceneGesturePages().map { BindingTarget.Scene(draft, at, it, branchDraft.comboId) }
        }

        else -> {
            val cfg = configState.config.value
            val id = KeyWatchState.editing(cfg)
            val key = cfg.key(id)
            //  三击 / 四击 / 单击后长按那几页**跟着这颗键自己那几颗开关走**
            //  （`KeyConfig.extraClicksOn` / `clickThenLongOn`）：没开的档根本不存在，
            //  不是「存在但灰着」—— 页都少一页，带子上也不列。
            GestureTrigger.slotsOn(key.extraClicksOn, key.doubleClickOn, key.thenLongClicks).map { BindingTarget.Key(id, it) }
        }
    }

/** 这一页现在**能不能改** —— 整页那几道闸 × 在编的那一份自己开没开。 */
internal fun SettingsPage.bindingTargetEnabled(s: Screen): Boolean =
    when (s) {
        // 组合键**不叠加**「这颗键开没开」：它有自己的开关（那一组），所以吃的是整页闸门
        // （主开关 + 链路 + 只读）+ 自己那一位。
        Screen.COMBO_EDIT -> {
            val combo = editingComboOrNull()
            pageWritable() && combo?.enabled != false
        }

        // **场景整条路只看整页闸门**（主开关 + 链路 + 只读）：这一块 / 这一颗键自己停用了
        //  照样要能先把动作配好、再回去启用 —— 与「独立设置」页同一条口径。
        Screen.SCENE_BINDING -> {
            pageWritable()
        }

        // 一颗键那一页吃它自己的 `enabled`（模块总闸另有一层，关着时整页走 `blockedReason`），
        // 外加**「只参与非首键的按住组合」**：那颗键不判单键手势，配一档动作也没处执行 —— 整页灰掉。
        // **只灰绑定页**：独立设置 / 按键设置不走这个函数，用户仍要能把这一位关回来。
        else -> {
            val cfg = configState.config.value
            val id = KeyWatchState.editing(cfg)
            keyEnabled(id) && !cfg.key(id).comboOnly
        }
    }

/**
 * 这一份**现在不能给它配动作**的原因 —— 能配回 `null`。
 *
 *  三个读者都在这一页族里，判据必须同一份：页面顶部那条「系统场景」入口、⋮ 菜单里那一行、
 *  「自定义命令」小标题要不要接跳转。
 *  （用户口径：按键 / 组合键禁用时，这几处一并不给用。）
 *
 * ## 两个来源，同一条结论
 *
 *  · **这一份自己被停用**（`enabled = false`）—— 用户把它关了；
 *  · **「只参与非首键的按住组合」**（`KeyConfig.comboOnly`）—— 这颗键不判单键手势，配一档动作没处执行。
 *
 *  后者原先只拦住绑定页整页（见 [bindingTargetEnabled]），这一族三处却还亮着：系统场景能点进去、
 *  菜单里那行还能选 —— 而那里配出来的东西永远不会被执行。用户口径是「一并不给用」，
 *  所以两者在这里收成同一个答案：**现在不能往它身上配动作**。
 *
 *  说法**不在这里另写**：停用那句与「独立设置」入口、两页顶栏那颗设置键同一个出口
 *  （[SettingsTarget.disabledReason]，`按键「X」已停用` / `组合键「X」已停用`）；
 *  「只参与非首键的按住组合」那句与绑定页整页灰共用 `BINDING_COMBO_ONLY_BLOCKED` —— 同一件事在页面上
 *  与这三个入口上说成两句不同的话，用户会以为是两个毛病。
 *
 *  **只认「这一份」**：整页闸门（主开关 / 链路 / 只读）不在这里 —— 那是另一件事，
 *  页面另有整片压灰与自己那句原因（见 [bindingTargetEnabled] / `disabledClickReason`）。
 *  场景块（[BindingTarget.Scene]）永远回 `null`：那一页的闸门只看整页（见 [bindingTargetEnabled]）。
 */
internal fun SettingsPage.bindingTargetStopped(target: BindingTarget): String? {
    val cfg = configState.config.value
    return when (target) {
        is BindingTarget.Key -> {
            val reason =
                SettingsTarget.Key(target.id).disabledReason(cfg)
                    ?: if (cfg.key(target.id).comboOnly) {
                        HintText(
                            I18n.get("binding_combo_only_blocked"),
                            listOf(keyName(target.id)),
                        )
                    } else {
                        null
                    }
            reason?.plain()
        }

        is BindingTarget.Combo -> {
            SettingsTarget.Combo(target.id).disabledReason(cfg)?.plain()
        }

        is BindingTarget.Scene -> {
            null
        }
    }
}

/**
 * 手势底栏上那几档的**文案** —— 组合键那两档叫「短按 / 长按」，其余叫「单击 / 双击 / 长按 / 三击 / 四击」。
 *
 *  这套叫法与「组合键」页其余文案一致（`ComboKey` 只有短按 / 长按），不能统一成一套：
 *  多成员组合没有双击，把短按写成「单击」会让人去找那颗并不存在的单击。
 *
 *  **单成员按住组合**是例外：它的手势带上多出成员连击那几档（双击 / 三击 / 单击后长按），
 *  那几档用本名（与单键那几档是同一件事）。
 */
internal fun bindingBandLabels(targets: List<BindingTarget>): List<String> =
    if (targets.firstOrNull() is BindingTarget.Combo) {
        //  组合那一页**只有手势这几档**：触发方式（等窗口 / 先按住第一颗 / 先按住第二颗）不占
        //  页签，它是 ⋮ 菜单里那一行（见 `ComboEditMenu`）。
        targets.map { target ->
            when (val g = target.gesture) {
                //  短按在组合页上一直叫「短按」（不叫「单击」）：同一档，但主语是这一组
                is GestureTrigger.Click -> {
                    if (g.count == 1) I18n.get("combo_short") else gestureLabel(g)
                }

                GestureTrigger.LongPress -> {
                    I18n.get("combo_long")
                }

                //  成员连击那几档（双击 / 三击 / 单击后长按）用本名
                else -> {
                    gestureLabel(g)
                }
            }
        }
    } else {
        targets.map { gestureLabel(it.gesture) }
    }

/**
 * 「组合键」编辑页现在排**几档** —— 顺序即分页器页序。
 *
 *  长按那一档只在不分顺序时才存在（判据在 core：`ComboKey.hasLong`，清单由
 *  `GestureTrigger.comboSlots` 给）。分页器的页数、带上那几档、内容摆哪几页**都只读这一支**：
 *  各读一份的话会演出「带子只剩一档、分页器还是两页」或者反过来。
 *
 *  在编的那一档刚被删掉那一帧回「短按一档」：那一帧整页正在往下退（见 [bindingTargetsOf] 的
 *  `null` 分支），页数与目标数对得上就行，不在这里判「该不该退」。
 */
internal fun SettingsPage.comboGestureSlots(): List<GestureTrigger> {
    val combo = editingComboOrNull()
    return GestureTrigger.comboSlots(combo?.hasLong ?: true, combo?.memberGestures)
}

/** 在编的那一档组合（`null` = 没在编 / 刚被删）—— 三处判据都从这一支取。 */
private fun SettingsPage.editingComboOrNull() =
    ComboEditState.editingId?.let { id ->
        configState.config.value.combos
            .firstOrNull { it.id == id }
    }
