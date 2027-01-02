package com.lookie.opluskey.ui.screen.common

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.model.Action
import com.lookie.opluskey.core.model.CommonCommand
import com.lookie.opluskey.core.model.GlobalConfig
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.chrome.LocalPageBottomInset
import com.lookie.opluskey.ui.chrome.PageCornerFabStack
import com.lookie.opluskey.ui.chrome.PageFabButton
import com.lookie.opluskey.ui.chrome.PageFabIcon
import com.lookie.opluskey.ui.chrome.PageScrollColumn
import com.lookie.opluskey.ui.chrome.currentHeaderHeight
import com.lookie.opluskey.ui.dialog.PickerActionDialog
import com.lookie.opluskey.ui.dialog.PickerOption
import com.lookie.opluskey.ui.feedback.EmptyStateGlyph
import com.lookie.opluskey.ui.feedback.tickNow
import com.lookie.opluskey.ui.kit.ConfirmDialog
import com.lookie.opluskey.ui.kit.NameDialog
import com.lookie.opluskey.ui.kit.SectionTitle
import com.lookie.opluskey.ui.kit.TitleCounter
import com.lookie.opluskey.ui.model.icon.FluidIconPicker
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.model.icon.commonCommandIcon
import com.lookie.opluskey.ui.model.page.APP_KIND_TAG_GAP
import com.lookie.opluskey.ui.model.page.CARD_CORNER
import com.lookie.opluskey.ui.model.page.PAGE_BOTTOM_PADDING
import com.lookie.opluskey.ui.model.text.commonCommandName
import com.lookie.opluskey.ui.model.theme.TAB_PAGE_SWITCH_MS
import com.lookie.opluskey.ui.model.theme.VISIBILITY_EXIT_MS
import com.lookie.opluskey.ui.screen.EditToggleFab
import com.lookie.opluskey.ui.screen.addCommonCommand
import com.lookie.opluskey.ui.screen.apppicker.AppKindTag
import com.lookie.opluskey.ui.screen.command.ActionPickerFilter
import com.lookie.opluskey.ui.screen.command.StepPickerPage
import com.lookie.opluskey.ui.screen.command.openActionPicker
import com.lookie.opluskey.ui.screen.pageWritable
import com.lookie.opluskey.ui.screen.replaceCommonCommand
import com.lookie.opluskey.ui.state.common.CommonCommandsEditState
import com.lookie.opluskey.ui.style.dropdownRowIcon
import com.lookie.opluskey.ui.style.rowStartIcon
import com.lookie.opluskey.ui.style.visibleAreaHeight
import com.lookie.opluskey.ui.write.openAppPickerForCommonCommand
import com.lookie.opluskey.ui.write.setCommonCommands
import com.lookie.opluskey.ui.write.write
import io.github.suqi8.coui.kmp.anim.AccelerateEasing
import io.github.suqi8.coui.kmp.anim.DecelerateEasing
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.BasicComponentColors
import io.github.suqi8.coui.kmp.basic.BasicComponentDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.Checkbox
import io.github.suqi8.coui.kmp.basic.DropdownArrowEndAction
import io.github.suqi8.coui.kmp.basic.DropdownDefaults
import io.github.suqi8.coui.kmp.basic.DropdownEntry
import io.github.suqi8.coui.kmp.basic.DropdownItem
import io.github.suqi8.coui.kmp.basic.EmptyState
import io.github.suqi8.coui.kmp.basic.PreciseClickState
import io.github.suqi8.coui.kmp.basic.ScrollBehavior
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.preciseClickAnchor
import io.github.suqi8.coui.kmp.popup.OverlayDropdownPopup
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.COUILayoutGrid
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// 「常用命令」页 —— 管那张**自己的清单**：收录哪几条、每条叫什么、每格画哪颗图标、要不要固定。
//
// 与「自定义命令」页是两套东西：那边写命令正文（可编辑、会出现在命令页），这边只是一串指向动作
// 的指针（`cmd:` 那一族 —— 命令库里的某条、或任意动作写法），正文由动作本身决定 ——
// 用户能动的只有名字、那张脸、以及「要不要出现在按键绑定页」。两页各管各的，谁也不进对方的列表；
// 但挑的时候**列的是同一张表**（命令库那一组也在，见 `addSheet`）：一条常用命令指向自己存的那条命令
// 是正经用法。
//
//  「固定」是**每条自己的**开关（`CommonCommand.showInBinding`）：这一页没有「全部显示 / 全部隐藏」
//  那种总闸 —— 常用命令只是快捷方式，哪几条值得常按由用户自己挑。

/**
 * 这一页（[com.lookie.opluskey.ui.Screen.COMMON_COMMANDS]）。
 *
 *  四种状态都在同一页上，各有各的落点：
 *  · 点一行 → 一层菜单（修改 / 重命名 / 图标 / 显示在按键绑定页 / 删除）；
 *  · 顶栏那颗「编辑 / 完成」→ 编辑态：点一行是**勾选**，勾了东西底部滑进 COUI 编辑栏
 *    （固定 / 取消固定、删除，见 `CommonCommandsEditState`）；
 *  · 右下角那颗 → **先问来源**（内置命令 / 手动选择）：内置那一档开居中的勾选窗，手动那一档
 *    开抽屉（复用命令页那一支，与「额外动作」同一套过滤）；
 *  · 空清单时给居中的空态（见 [CommonCommandsSection]），别让页面看起来像坏了。
 *
 *  清单为空是**合法状态**（用户把它们全删了），不在这里偷偷回填默认那几条 —— 回填等于否决用户。
 */
@Composable
internal fun SettingsPage.CommonCommandsScreen(scrollBehavior: ScrollBehavior) {
    val pageEnabled = pageWritable()
    val list = configState.config.value.global.commonCommands
    //  编辑态（顶栏那颗按钮、行尾勾选框、右下角那两颗共用）—— 页面级那一份
    val editing = CommonCommandsEditState.editing
    //  这一页的所有「开着哪一个」与两段动画的时机都在这里（见 `CommonCommandsUiState`）——
    //  摊成六个 `remember` 的话，主函数一半的行数都花在声明上。
    val st = remember { CommonCommandsUiState() }
    // 每一行自己的锚点：菜单要落在**被点的那一行**上（共用一份会弹到别的行）
    val anchors = remember(list) { list.associate { it.token to PreciseClickState() } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        //  空态要**在可见区里居中**：滚动容器的子项拿到的是无限高度约束（`fillMaxHeight()` 在那儿
        //  没有意义），只能由这里量一次视口再算给下面 —— 账走全项目那一支（[visibleAreaHeight]）。
        //  空态仍留在滚动内容里：它得跟着内容一起拖、一起弹。
        val emptyHeight =
            visibleAreaHeight(
                maxHeight = maxHeight,
                topInset = currentHeaderHeight(scrollBehavior),
                bottomInset = PAGE_BOTTOM_PADDING + LocalPageBottomInset.current,
            )
        PageScrollColumn(scrollBehavior = scrollBehavior) {
            Spacer(Modifier.height(currentHeaderHeight(scrollBehavior)))
            CommonCommandsSection(
                list = list,
                emptyHeight = emptyHeight,
                enabled = pageEnabled,
                anchors = anchors,
                st = st,
            )
        }
        //  编辑态 FAB 整体隐藏，退出编辑由底部工具栏里的「完成」承担。
        PageCornerFabStack(visible = pageEnabled && !editing) {
            EditToggleFab(
                enabled = list.isNotEmpty(),
                onClick = {
                    tickNow()
                    CommonCommandsEditState.toggleEditing()
                },
            )
            PageFabButton(
                onClick = {
                    tickNow()
                    //  先问来源（内置 / 手动），两条路各自开各自的浮层（见 `CommonCommandsSources`）
                    st.choosing = true
                },
            ) {
                PageFabIcon(PageIcons.MenuKeyAdd, contentDescription = null)
            }
        }
    }

    //  四层浮出与两段时机各自一支（见下面那几个函数）—— 主函数只留「页面长什么样」。
    //  改名窗自己按当前配置取那一条（确认那一笔已经写进配置了，用这里的 `list` 会覆盖回去）
    renameDialog(
        configState.config.value.global.commonCommands
            .firstOrNull { it.token == st.renameToken },
    ) {
        st.renameToken = null
    }
    CommonCommandsRemove(list, st)
    //  编辑态里的批量删除（勾中的那几条一起走，一次落盘）
    CommonCommandsBulkRemove(st)
    //  换图标：与命令页那一个选择器（`FluidIconPicker`）同一份，只是写回清单里这一条
    CommonCommandsIcon(st)
    CommonCommandsEntering(st)
    //  加号那一趟的两条去路：内置（居中勾选窗）/ 手动（动作选择页）
    CommonCommandsSources(list, st)
    //  编辑态里按返回那一问（置位在 `SettingsPage.goBack`）
    CommonCommandsLeaveEditConfirm()
}

/**
 * 页里那一段：**空态 与 清单**，两者之间走交叉过渡。
 *
 *  空态不再摆成一行「尚未添加命令」的卡片 —— 那一行读起来像「有一条不能点的命令」，而且整页看着
 *  像坏了。整页空态走 COUI `EmptyState`。
 *
 *  两者之间原来是 `if / else` 硬切 —— 删掉最后一条时清单「啪」地消失、空态「啪」地出现，中间没有
 *  任何交代。转场见 [COMMANDS_BODY_TRANSFORM]。
 *
 * @param emptyHeight 空态那一块的高度（可见区减顶栏、减页底留白，由调用点量好）
 */
@Composable
private fun SettingsPage.CommonCommandsSection(
    list: List<CommonCommand>,
    emptyHeight: Dp,
    enabled: Boolean,
    anchors: Map<String, PreciseClickState>,
    st: CommonCommandsUiState,
) {
    //  目标态传的是**列表本身**，不是 `isEmpty()` 那个布尔 —— `AnimatedContent` 把旧值交给退场那一侧，
    //  若只传布尔，退场侧拿到的仍是「非空」分支、而数据已经空了 ⇒ 它渲染不出任何行，那半场会瞬间
    //  塌成 0 高，过渡等于没有。`contentKey` 只看空 / 非空 ⇒ 增删某一条（空非空没变）不重播过渡，
    //  那种变化由 `shown` 的逐 token 过滤（`leavingTokens` / `enteringToken`）处理。
    AnimatedContent(
        targetState = list,
        contentKey = { it.isEmpty() },
        transitionSpec = { COMMANDS_BODY_TRANSFORM },
        contentAlignment = Alignment.TopCenter,
        label = "common-commands",
    ) { shown ->
        if (shown.isEmpty()) {
            //  整页空态走 COUI `EmptyState`：一颗插画字形 + 一句状态 + 一句「现在怎么加」。
            //  高度取「可见区减顶栏、减页底留白」，由库自己在有界高度里摆位。
            //  字形取「这里什么都没有」那张脸（[PageIcons.NoMatch]），与「条件执行」「选择应用」
            //  「已保存的命令」那几块同一个读法；上面那句说状态、下面那句说下一步 —— 只给
            //  「尚未添加命令」的话，用户还得自己去找加号在哪。
            EmptyState(
                title = I18n.get("common_commands_empty"),
                subtitle = I18n.get("common_commands_empty_desc"),
                modifier = Modifier.fillMaxWidth().height(emptyHeight),
                illustration = { EmptyStateGlyph(PageIcons.NoMatch) },
            )
        } else {
            //  **必须自己套一层 `Column`**：`AnimatedContent` 的内容位是叠放式的，直接往里发
            //  小标题 + 卡片会让两件事叠在同一处。
            Column(Modifier.fillMaxWidth()) {
                //  条数走**行尾的 `n/20`**（`TitleCounter`）：这张表有上限，光写「有几个」
                //  看不出还剩几格 —— 与命令列表那两段同一个画法。空态那一支不画它。
                SectionTitle(
                    text = I18n.get("binding_common_commands"),
                    trailing = { TitleCounter(shown.size, GlobalConfig.MAX_COMMON_COMMANDS) },
                )
                Card(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = COUILayoutGrid.CardMarginHorizontal),
                    cornerRadius = CARD_CORNER,
                ) {
                    CardListGroup {
                        shown
                            .filterNot { it.token in st.leavingTokens || it.token == st.enteringToken }
                            .forEach { cmd ->
                                item(key = cmd.token) {
                                    commonCommandRow(
                                        cmd = cmd,
                                        anchor = anchors[cmd.token] ?: st.coldAnchor,
                                        enabled = enabled,
                                        menuExpanded = st.menuToken == cmd.token,
                                        onMenuExpandedChange = { open ->
                                            st.menuToken = if (open) cmd.token else null
                                        },
                                        onMenuAction = { index -> commonCommandMenuAction(list, cmd, index, st) },
                                    )
                                }
                            }
                    }
                }
            }
        }
    }
}

/**
 * 空态 与 清单那一层的转场：**只做交叉淡入淡出**，不插值尺寸。
 *
 *  空态那块按可见区撑满、清单再长也短于它；一旦插值高度，观感就是「先收再涨」多滑一下。
 *  时长取整块内容淡入淡出那一档（[TAB_PAGE_SWITCH_MS]）；「条件执行」页的空态 ↔ 表格同一套做法。
 */
private val COMMANDS_BODY_TRANSFORM: ContentTransform =
    ContentTransform(
        targetContentEnter = fadeIn(tween(TAB_PAGE_SWITCH_MS, easing = DecelerateEasing())),
        initialContentExit = fadeOut(tween(TAB_PAGE_SWITCH_MS, easing = AccelerateEasing())),
        sizeTransform = null,
    )

/**
 * 这一页的界面状态 —— 「哪一个浮层开着」以及进 / 退场各由哪一条在做。
 *
 *  收成一个类：这几格互相咬合（菜单点「移除」把 token 交给移除窗、确认之后又交给退场那一段、
 *  播完才真删），摊成六个 `remember` 会让主函数一半的行数花在声明上，也让「谁清掉了谁」散在四处。
 */
private class CommonCommandsUiState {
    /** 行菜单开着哪一条（按 token 记：改名之后对象会换，按下标记会指错）。 */
    var menuToken by mutableStateOf<String?>(null)

    /** 改名窗开着哪一条。 */
    var renameToken by mutableStateOf<String?>(null)

    /** 换图标的选择器开着哪一条（与改名同学交付：菜单点一下就把 token 挪到这里）。 */
    var iconToken by mutableStateOf<String?>(null)

    /** 移除确认窗开着哪一条。 */
    var removingToken by mutableStateOf<String?>(null)

    /** 加号那颗开出来的「先问来源」那层窗（内置 / 手动）。 */
    var choosing by mutableStateOf(false)

    /** 内置命令那层勾选窗开着没有（见 `BuiltInCommandsDialog`）。 */
    var builtin by mutableStateOf(false)

    /**
     * 正在退场、暂不画的那几条 —— 从 `shown` 里过滤掉，退场窗口结束才从清单里删。
     *
     *  **是集合不是单个**：退场要等 240ms，这期间用户完全可能连删第二条。只留一个 token 的话，
     *  第二次删除会把第一条的退场状态顶掉：那一行又「回来」一次，而且它那条协程被取消 ——
     *  动画播完了、落盘却没发生，下次进页它还在（真机上就是「删了又回来」）。
     */
    var leavingTokens by mutableStateOf<Set<String>>(emptySet())

    /** 刚收录、还没播进场的那一条 —— 先按「不在场」组合一帧，下一帧才展开。 */
    var enteringToken by mutableStateOf<String?>(null)

    /**
     * 行锚点的兜底：过渡期间退场那一侧画的是**旧列表**，里面有这一页已经删掉的那条 token，
     * `anchors` 里就没有它 —— 菜单得有个从零起算的落点，不能拿 `!!`。
     */
    val coldAnchor = PreciseClickState()
}

/**
 * 换图标 —— 与命令页那一格**同一个选择器**（[FluidIconPicker]，网格、副标题、写盘全在那边）。
 *
 *  这一页不摆「图标」那一行（[FluidIconRow] 的入口形状是卡片行，而这里每一条的入口是行菜单），
 *  所以直接调选择器，不做那一行。
 *
 *  选中之后**照当前配置重算整张清单**再写：改名 / 移除可能刚在同一轮里落过盘，拿调用点那份
 *  旧列表拼会把别的改动覆盖回去 —— 与 `renameDialog` 现读配置是同一条理由。
 *
 *  `cmd == null` 仍照常调用（`show = false`）：壳自己播退场，在这里 `?.let` 一刀切掉的话
 *  那一层是「啪」地消失的。
 */
@Composable
private fun SettingsPage.CommonCommandsIcon(st: CommonCommandsUiState) {
    val cmd =
        configState.config.value.global.commonCommands
            .firstOrNull { it.token == st.iconToken }
    FluidIconPicker(
        show = cmd != null,
        onPick = { id ->
            val token = cmd?.token
            st.iconToken = null
            if (token != null) {
                val now = configState.config.value.global.commonCommands
                setCommonCommands(
                    now.map { row -> if (row.token == token) row.copy(icon = id) else row },
                    notice = I18n.get("common_commands_icon_changed"),
                )
            }
        },
        onDismiss = { st.iconToken = null },
    )
}

/**
 * 移除：先确认，再**先播退场、后真删**。
 *
 *  直接从清单里删的话那一行是硬消失；这里先把那一条收进 `leavingTokens`（`shown` 里过滤掉），
 *  退场窗口结束再从清单里删 —— 与原先的退场时机一致。
 *
 *  **只摘清单，绑定保持原样**（用户口径）：常用命令只是一条快捷方式，把它从这张表里拿掉
 *  不等于「这条动作不存在了」—— 已经绑到按键上的那一处该继续按原样执行。
 *  所以这里**不清掉已有绑定**：早先那一步会把绑过它的地方全清成「无操作」，
 *  用户只是想收拾一下这张清单，结果那颗键一起失灵，代价比收益大得多。
 *
 *  （真正「这条命令不存在了」发生在删除自定义命令那一侧：那里会把指向它的常用命令条目
 *  一并摘掉，见 `removeCommand` 的 `clearCommandBindings`。）
 *
 *  不给提示：这一下之后那一行还会自己退场 —— 再弹一句「已保存」只是噪音；写失败由 `write`
 *  那条共同收尾报。
 */
@Composable
private fun SettingsPage.CommonCommandsRemove(
    list: List<CommonCommand>,
    st: CommonCommandsUiState,
) {
    val target = list.firstOrNull { it.token == st.removingToken }
    //  每一笔删除**各自一条协程**：挂在 `LaunchedEffect(leavingTokens)` 上时，240ms 内删第二条
    //  会把第一条那条取消 —— 动画播完了、落盘没发生，下次进页它又回来了。
    val scope = rememberCoroutineScope()
    removeDialog(
        show = target != null,
        cmd = target,
        onDismiss = { st.removingToken = null },
        onRemove = { token ->
            st.removingToken = null
            st.leavingTokens = st.leavingTokens + token
            //  **删的是最后一条时不等**：这一下整块要变成空态，高度由外层（空态 与 清单）那套交叉过渡
            //  接管；再等一轮「行收起 200ms + 结算 40ms、然后空态淡入 260ms」就是两段串在一起
            //  （「条件执行」页删最后一块同一套处理）。直接删，那一行跟着整块一起淡出。
            val wait = if (list.size > 1) VISIBILITY_EXIT_MS + ROW_EXIT_SETTLE_MS else 0L
            scope.launch {
                //  **确认删除之后这笔写盘必须落地**：`scope` 随本页离开组合被取消 ——
                //  在 `VISIBILITY_EXIT_MS + ROW_EXIT_SETTLE_MS`（240ms）的退场窗口里切页 / 返回 /
                //  从设置重进，写盘就整个不发生了：行已经从界面收起、配置里那条还在，
                //  下次进页它又出现（用户以为自己删掉了）。`NonCancellable` 只兜这一段：
                //  一旦按下「移除」，语义上就已经是「要删」。
                withContext(NonCancellable) {
                    if (wait > 0) delay(wait)
                    val cfg = configState.config.value
                    write(
                        cfg.copy(
                            global = cfg.global.copy(commonCommands = cfg.global.commonCommands.filterNot { it.token == token }),
                        ),
                        "common_commands=remove",
                    )
                    st.leavingTokens = st.leavingTokens - token
                }
            }
        },
    )
}

/**
 * 编辑态里的批量删除 —— 勾中的那几条**一起**退场，退场播完再**一次**落盘。
 *
 *  时机与落盘理由与单条那条（[CommonCommandsRemove]）完全一致：
 *   · **一起收进 `leavingTokens`**：`shown` 按它把每一行过滤掉，退场窗口结束才真删；
 *   · **整张清单都被勾上时不等**：那一下整块要变成空态，高度由外层（空态 与 清单）那套交叉过渡
 *     接管，再等一轮「行收起 + 结算」就是两段串在一起；
 *   · **确认之后这笔写盘必须落地**：`scope` 随本页离开组合被取消 —— 退场窗口里切页 / 返回，
 *     写盘就整个不发生了（行已经收起、配置里那几条还在，下次进页它们又出现）。
 *
 *  **一次落盘**：勾了几条就写一遍。分几次写会播几条通知，后一条还会把前一条盖掉。
 *
 *  退出编辑态在**确认那一刻**就做（勾选随之清空）：那几条的收起已经由 `leavingTokens` 接管，
 *  留着编辑态只会让用户在退场那两百毫秒里又勾一批。
 */
@Composable
private fun SettingsPage.CommonCommandsBulkRemove(st: CommonCommandsUiState) {
    val list = configState.config.value.global.commonCommands
    val scope = rememberCoroutineScope()
    CommonCommandsDeleteConfirm(
        show = CommonCommandsEditState.confirmDeletePicked,
        count = CommonCommandsEditState.count,
        onDismiss = { CommonCommandsEditState.confirmDeletePicked = false },
        onConfirm = {
            CommonCommandsEditState.confirmDeletePicked = false
            //  **现读一次**：勾选在确认窗开着这期间也可能变（行仍在下面，点得到）
            val tokens = CommonCommandsEditState.picked
            if (tokens.isNotEmpty()) {
                st.leavingTokens = st.leavingTokens + tokens
                val wait = if (list.size > tokens.size) VISIBILITY_EXIT_MS + ROW_EXIT_SETTLE_MS else 0L
                CommonCommandsEditState.toggleEditing()
                scope.launch {
                    withContext(NonCancellable) {
                        if (wait > 0) delay(wait)
                        val cfg = configState.config.value
                        write(
                            cfg.copy(
                                global =
                                    cfg.global.copy(
                                        commonCommands = cfg.global.commonCommands.filterNot { it.token in tokens },
                                    ),
                            ),
                            "common_commands=remove=${tokens.size}",
                        )
                        st.leavingTokens = st.leavingTokens - tokens
                    }
                }
            }
        },
    )
}

/**
 * 新收录一行的进场时机 —— 先按「不在场」组合一次，下一帧才翻成在场。
 *
 *  清单本来是空的时候不给这一行单独播进场（见 [openCommonCommandActionPicker] 的注释）。
 */
@Composable
private fun SettingsPage.CommonCommandsEntering(st: CommonCommandsUiState) {
    LaunchedEffect(st.enteringToken) {
        if (st.enteringToken == null) return@LaunchedEffect
        withFrameNanos { }
        st.enteringToken = null
    }
}

/**
 * 加号那颗的**第一层**：「内置命令」还是「手动选择」。
 *
 *  两条路各自开各自的浮层，形态也不同（用户口径）：
 *  · **内置** → 居中的勾选窗（[BuiltInCommandsDialog]）：模块自带的那几条，勾完一次性落两张表；
 *  · **手动** → 底部抽屉（[addSheet]）：从**所有动作**里挑一条，落点只有这张清单。
 *
 *  两者不能合并成一个窗：抽屉那一列是全量动作（分组、二级菜单、搜索都在里头），而内置只是四条
 *  固定候选；混在一起会让「内置」那几条埋进几十行里，也让内置那一趟的「同时写命令库」这个副作用
 *  变得不可解释。
 *
 *  点完就收（[PickerActionDialog] 自己先 `onDismiss` 再回调）：下一层紧跟着开，与行菜单 → 抽屉
 *  那一趟同一个时序。
 */
@Composable
private fun SettingsPage.CommonCommandsSources(
    list: List<CommonCommand>,
    st: CommonCommandsUiState,
) {
    PickerActionDialog(
        show = st.choosing,
        title = I18n.get("common_commands_add"),
        options =
            listOf(
                PickerOption(I18n.get("common_commands_source_builtin")),
                PickerOption(I18n.get("common_commands_source_manual")),
            ),
        onDismiss = { st.choosing = false },
        onPick = { index ->
            if (index == 0) {
                st.builtin = true
            } else {
                openCommonCommandActionPicker(list, editing = null, st = st)
            }
        },
    )
    //  内置那一窗与上面那层是两个 `show`：谁也不替谁关，用户从哪一层退都只收自己那一层
    BuiltInCommandsDialog(show = st.builtin, onDismiss = { st.builtin = false })
}

/**
 * 改名窗 —— `cmd` 为 `null` 时整支不画（那是「没开着」）。
 *
 *  清单在自己的窗口里再读一次配置：确认那一笔已经写进配置了，拿调用点那份旧列表去拼会把它覆盖回去。
 */
@Composable
private fun SettingsPage.renameDialog(
    cmd: CommonCommand?,
    onDismiss: () -> Unit,
) {
    //  **不整支 `return`**：`NameDialog` 的开关是 `show`，退场那两百毫秒还得让窗留在组合里，
    //  当场摘掉的话它是「啪」地消失的（用户口径「dialog 消失没有动画」）。
    val list = configState.config.value.global.commonCommands
    NameDialog(
        show = cmd != null,
        title = I18n.get("common_commands_rename"),
        //  占位只写「留空则用什么」，不再单摆一行小字：框空着时它就摆在那儿，框里一有字，
        //  「留空」这个前提也已经不成立了（与「提示文案」那一窗同一个写法）。
        label = I18n.get("common_commands_rename_placeholder"),
        initial = cmd?.name.orEmpty(),
        //  空 = 回到动作自带的名字（`commonCommandName` 那一套），所以允许空
        allowEmpty = true,
        onDismiss = onDismiss,
        onConfirm = { text ->
            onDismiss()
            //  退场途中那一下不再落盘（`cmd` 已经空了）—— 与「音量窗退场途中又点一次确定」同一个口径
            val token = cmd?.token
            if (token != null) {
                setCommonCommands(
                    list.map { row -> if (row.token == token) row.copy(name = text.trim()) else row },
                    notice = I18n.get("common_commands_renamed"),
                )
            }
        },
    )
}

/**
 * 移除确认窗 —— 一句标题 + 一句正文 + 「取消 / 删除」两颗按钮。
 *
 *  正文那一句（用户口径）：**只从常用命令里移除，不会删除源命令**。这是这一问唯一要说清的事 ——
 *  清单里的一行只是一条快捷方式，摘掉它既不动命令库、也不动已经绑好的那一处；不写这句，用户会
 *  以为按「删除」等于把那条命令本身删了，于是不敢按。
 *
 *  **正文不插命令名**：这句与「是哪一条」无关，是固定的。早先那版插了名字，于是退场那两百毫秒里
 *  数据先空、正文跟着空成一个空壳（当时为此留了一份「最后画过的」缓存）；不再依赖数据之后，
 *  那份缓存一并删掉了。
 *
 *  **真删不在这一层**：确认之后把 token 交给调用点，由它先播退场、再从清单里删
 *  （见 `CommonCommandsScreen` 的 `leavingToken`）—— 在这里直接删的话那一行是硬消失。
 *
 * @param cmd 要摘掉的那一条（`null` = 这一行已经在退场）；只从它身上取 token
 * @param onRemove 确认之后拿这一条的 token
 */
@Composable
private fun SettingsPage.removeDialog(
    show: Boolean,
    cmd: CommonCommand?,
    onDismiss: () -> Unit,
    onRemove: (String) -> Unit,
) {
    ConfirmDialog(
        show = show,
        title = I18n.get("common_commands_remove_title"),
        summary = I18n.get("common_commands_remove_body"),
        action = I18n.get("common_commands_remove"),
        onDismiss = onDismiss,
        onConfirm = {
            onDismiss()
            //  退场途中那一下不再落盘（`cmd` 已经空了）
            cmd?.let { onRemove(it.token) }
        },
    )
}

/**
 * 「添加 / 修改」那一趟 —— 打开 [Screen.ACTION_PICKER] 路由页挑一条动作。
 *
 *  **同一张页也负责「修改」**（行菜单第一项）：两者只差落点 —— 加号那一趟追加一条，
 *  「修改」那一趟换掉 [editing] 指的那一条，所以标题也跟着换一句。
 *
 *  过滤条件与「松手额外动作」那几处**一模一样**（用户口径）：不滤命令库那一组 —— 一条常用命令
 *  当然可以指向自己存的某条命令。「无操作」那一格也不列：钉一条什么都不做没有意义。
 *
 * @param editing 非空 = 这一趟是**换掉清单里的这一条**（`null` = 加一条）
 */
private fun SettingsPage.openCommonCommandActionPicker(
    list: List<CommonCommand>,
    editing: String?,
    st: CommonCommandsUiState,
) {
    openActionPicker(
        title =
            if (editing == null) {
                I18n.get("common_commands_add")
            } else {
                I18n.get("common_commands_edit")
            },
        current = editing?.let { Action.parse(it) },
        filter = ActionPickerFilter(),
        added = buildSet { list.forEach { if (it.token != editing) add(it.token) } },
        onDelete = null,
        onPick = { token ->
            when {
                //  入口格那种「标记」写法（`appctl:open` 这种）不是能执行的动作：收录进来也跑不了，
                //  而且读盘那一道会把它丢掉（见 `CommonCommandDto.toCommonCommand`）。
                Action.parse(token) is Action.None -> {
                }

                //  已经在清单里就不重复收录（同一个动作出现两次只是噪音）。
                //  改的那一条自己也在 `list` 里，所以先放它过去。
                token != editing && list.any { it.token == token } -> {
                }

                editing != null -> {
                    //  「修改」：换掉这一条指向的动作（名字 / 图标 / 固定位都留着），
                    //  条数不变，所以没有进场可播
                    replaceCommonCommand(editing, Action.parse(token))
                }

                else -> {
                    //  **与「挑应用」那条入口共用同一支**（去重 / 上限 / 落盘都在 `addCommonCommand`）。
                    //  清单**本来是空的**时不给这一行播进场：那一下整块正从空态交叉淡入到
                    //  清单，行再自己从零高展开就是同一件事播两遍（用户口径「从空态到列表
                    //  不要滑出来」）。它直接以在场状态组合，跟着整块一起显出来。
                    if (list.isNotEmpty()) st.enteringToken = token
                    addCommonCommand(Action.parse(token))
                }
            }
        },
        onOpenPicker = { page ->
            when (page) {
                StepPickerPage.App -> openAppPickerForCommonCommand(replaceToken = editing)
                StepPickerPage.AppStop -> openAppPickerForCommonCommand(stop = true, replaceToken = editing)
            }
        },
    )
}

/** 退场窗口收尾的余量（毫秒）—— 让「状态落到不在场」与下一次组合错开一帧。 */
private const val ROW_EXIT_SETTLE_MS = 40L

/**
 * 清单里的一行：平时点它开菜单（修改 / 改名 / 显不显示 / 删除），行尾给**选择器**表示「还有一层」；
 * **编辑态里点它是勾选**，行尾换成勾选框（与「按键功能」页那几行同一套，见 [CommonCommandsEditState]）。
 */
@Composable
private fun SettingsPage.commonCommandRow(
    cmd: CommonCommand,
    anchor: PreciseClickState,
    enabled: Boolean,
    menuExpanded: Boolean,
    onMenuExpandedChange: (Boolean) -> Unit,
    onMenuAction: (Int) -> Unit,
) {
    //  编辑态与勾选集合在这一层直接读（两者都是页面级状态，传进来只会多两个参数）
    val editing = CommonCommandsEditState.editing
    val picked = cmd.token in CommonCommandsEditState.picked
    val titleTint = if (cmd.showInBinding) null else COUITheme.colorScheme.labelSecondaryVariant
    //  换过图标就画换的那颗，没换过按来源取：`cmd:` 引用看命令自己的类型
    //  （单条按写法 / 身份、多条按步骤数），内置动作仍走动作表
    val startAction =
        rowStartIcon(commonCommandIcon(cmd, configState.commands.value))
    //  行首那颗是「这一条是什么动作」的唯一线索（内置动作 / 单条 / 多条 / 哪个应用）。
    //  在按键绑定页不显示的那几条压一档色：一眼能看出哪些不会出现在那一段
    //  （每条自己一个开关，见上面菜单里的「显示在按键绑定页」）。
    val titleColor =
        if (titleTint != null) {
            BasicComponentColors(titleTint, titleTint)
        } else {
            BasicComponentDefaults.titleColor()
        }
    //  「固定」小标签紧跟主标题：只标固定、不标未固定（未固定的标题已压色，不重复说两遍）。
    //  常态菜单走 COUI 下拉选择器，编辑态在同一 `BasicComponent` 的行尾画勾选框。
    val titleInk = if (enabled) titleColor.color else titleColor.disabledColor
    if (editing) {
        //  编辑态里点它是勾选：勾选框自己不挂点击，整行都是它的点击区（与「按键功能」页同一个读法）。
        BasicComponent(
            modifier = Modifier.preciseClickAnchor(anchor),
            startAction = startAction,
            enabled = enabled,
            onClick = { CommonCommandsEditState.toggle(cmd.token) },
            endActions = {
                Checkbox(
                    state = if (picked) ToggleableState.On else ToggleableState.Off,
                    onClick = null,
                )
            },
        ) {
            CommonCommandTitle(cmd, titleInk)
        }
    } else {
        //  平时点它：就地弹一层 COUI 下拉选择器（修改 / 重命名 / 图标 / 固定 / 删除）。
        val menuItems =
            listOf(
                I18n.get("common_commands_edit") to PageIcons.CommandEdit,
                I18n.get("common_commands_rename") to PageIcons.MenuRename,
                I18n.get("common_commands_icon") to PageIcons.FluidIcon,
                I18n.get(if (cmd.showInBinding) "common_commands_unpin" else "common_commands_pinned") to
                    (if (cmd.showInBinding) PageIcons.PinnedOff else PageIcons.Pinned),
                I18n.get("common_commands_remove") to PageIcons.CommandDelete,
            )
        OverlayCloser(show = menuExpanded) { onMenuExpandedChange(false) }
        val dropdownColors = DropdownDefaults.dropdownColors()
        BasicComponent(
            modifier = Modifier.preciseClickAnchor(anchor),
            startAction = startAction,
            enabled = enabled,
            endActions = {
                DropdownArrowEndAction(COUITheme.colorScheme.labelTertiary)
                OverlayDropdownPopup(
                    entries =
                        listOf(
                            DropdownEntry(
                                items =
                                    menuItems.mapIndexed { index, (text, vector) ->
                                        DropdownItem(
                                            text = text,
                                            icon = dropdownRowIcon(vector),
                                            onClick = { onMenuAction(index) },
                                        )
                                    },
                            ),
                        ),
                    show = menuExpanded,
                    onDismiss = { onMenuExpandedChange(false) },
                    maxHeight = null,
                    onDismissFinished = { anchor.clear() },
                    dropdownColors = dropdownColors,
                    renderInRootScaffold = true,
                    collapseOnSelection = true,
                    preciseClickState = anchor,
                )
            },
            onClick = { onMenuExpandedChange(!menuExpanded) },
        ) {
            CommonCommandTitle(cmd, titleInk)
        }
    }
}

/** 常用命令的主标题行：固定标记贴着标题，不占整列右端。 */
@Composable
private fun SettingsPage.CommonCommandTitle(
    cmd: CommonCommand,
    color: Color,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = commonCommandName(cmd),
            style = COUITheme.textStyles.headlineXS,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (cmd.showInBinding) {
            Spacer(Modifier.width(APP_KIND_TAG_GAP))
            AppKindTag(
                text = I18n.get("common_commands_pinned"),
                tint = COUITheme.colorScheme.primary,
            )
        }
    }
}

/**
 * 那一行整页列表里选了一项之后干什么 —— 顺序与 `commonCommandRow` 的 entries 一致
 * （0 修改 / 1 重命名 / 2 图标 / 3 固定 / 4 删除）。
 */
private fun SettingsPage.commonCommandMenuAction(
    list: List<CommonCommand>,
    cmd: CommonCommand,
    index: Int,
    st: CommonCommandsUiState,
) {
    when (index) {
        0 -> {
            st.menuToken = null
            openCommonCommandActionPicker(list, editing = cmd.token, st = st)
        }

        1 -> {
            st.menuToken = null
            st.renameToken = cmd.token
        }

        2 -> {
            st.menuToken = null
            st.iconToken = cmd.token
        }

        3 -> {
            st.menuToken = null
            val pin = !cmd.showInBinding
            val now = configState.config.value.global.commonCommands
            setCommonCommands(
                now.map { row -> if (row.token == cmd.token) row.copy(showInBinding = pin) else row },
                notice = I18n.get(if (pin) "common_commands_pinned_done" else "common_commands_unpinned_done"),
            )
        }

        else -> {
            st.menuToken = null
            st.removingToken = cmd.token
        }
    }
}
