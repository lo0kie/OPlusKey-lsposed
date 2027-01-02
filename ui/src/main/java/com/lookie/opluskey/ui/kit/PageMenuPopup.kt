package com.lookie.opluskey.ui.kit

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Dp
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.feedback.HintText
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.model.page.STEP_PICKER_MAX_HEIGHT
import com.lookie.opluskey.ui.model.theme.COLOR_TRANSITION_SPEC
import com.lookie.opluskey.ui.style.LocalReduceRowIcons
import com.lookie.opluskey.ui.style.tinted
import com.lookie.opluskey.ui.wire.GestureProbe
import com.lookie.opluskey.ui.wire.disabledClickReason
import com.lookie.opluskey.ui.wire.gestureProbe
import com.lookie.opluskey.ui.wire.rememberGestureProbe
import io.github.suqi8.coui.kmp.basic.DropdownImpl
import io.github.suqi8.coui.kmp.basic.DropdownItem
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.ListPopupColumn
import io.github.suqi8.coui.kmp.basic.ListPopupDefaults
import io.github.suqi8.coui.kmp.basic.PreciseClickState
import io.github.suqi8.coui.kmp.basic.preciseClickAnchor
import io.github.suqi8.coui.kmp.basic.rememberPreciseClickState
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.basic.ArrowRight
import io.github.suqi8.coui.kmp.overlay.OverlayListPopup
import io.github.suqi8.coui.kmp.theme.COUITheme

/** 展开之后的一项 —— 渲染层只认这三种（调用方永远看不到它们）。 */
private sealed interface MenuPart {
    data class Title(
        val text: String,
        /** 行尾那格计数（`null` = 不画），由 `MenuEntry.Section.count` 递下来。 */
        val count: Int? = null,
    ) : MenuPart

    data class Item(
        val row: MenuEntry.Row,
    ) : MenuPart

    data object Divider : MenuPart
}

/**
 * 把调用方那份「只有内容」的列表展开成「内容 + 分隔」。
 *
 *  **默认不给分隔线**：只有显式标了 `dividerBefore` 的行、以及相邻的 `Section`（或组与上面
 *  那些裸行）之间才插一条细线。小标题与第一行之间、组内普通相邻行之间都不画线。
 */
private fun expandMenu(entries: List<MenuEntry>): List<MenuPart> =
    buildList {
        entries.forEach { entry ->
            when (entry) {
                is MenuEntry.Row -> {
                    if (entry.dividerBefore && isNotEmpty()) add(MenuPart.Divider)
                    add(MenuPart.Item(entry))
                }

                is MenuEntry.Section -> {
                    //  **空组整段不出**：只剩标题、下面什么都没有，读起来像「渲染坏了」。
                    //  调用方按条件现算行表时（这一档暂时没有可选项）很容易给到空表。
                    if (entry.rows.isEmpty()) return@forEach
                    if (isNotEmpty()) add(MenuPart.Divider)
                    add(MenuPart.Title(entry.title, entry.count))
                    entry.rows.forEachIndexed { index, row ->
                        if (index > 0 && row.dividerBefore) add(MenuPart.Divider)
                        add(MenuPart.Item(row))
                    }
                }
            }
        }
    }

/**
 * **单层菜单的唯一入口** —— 调用方只给「现在开没开」「开着画哪些行」和「手指锚点」，别的一律不写。
 *
 *  显示状态只认 [show]：退场时可以把上一帧的行表原样留着继续画（[MenuPopup] 内部也会自行
 *  保留退场内容），**绝不能拿行表空不空当开关** —— 那会重演「清空数据后菜单关不掉」。
 *  弹层位置、分隔、最大高度、磨砂这些都由这里与 [MenuPopup] 定，
 *  调用方一个都碰不到 —— 以前十几处各写一遍 `show / maxHeight / enableWindowDim / columnAnchor`，
 *  漏一处就是「这张菜单没有关闭动画」或者「这一层长到屏幕外还滚不动」。
 *
 *  入口格那类「点一行还要再问一句」的不要用它，用 [ModeMenuPopups]：一层菜单加一层弹窗的
 *  编排（连同「弹窗开着时别被菜单的 dismiss 带走」那条守卫）只有那一份实现。
 *
 * @param show 现在开没开（唯一判据）
 * @param entries 开着时画的行（关着时传什么都不影响显示）
 * @param preciseClick 开菜单那个控件自己的触点锚点
 * @param columnAnchor 只给「还要再弹一层」的调用方：把这一层里的按下点记下来当下一层的锚点
 * @param dim 叠在另一层上面时压暗背景（单层菜单不用管）
 */
@Composable
internal fun SettingsPage.PageMenu(
    show: Boolean,
    entries: List<MenuEntry>,
    preciseClick: PreciseClickState,
    onDismiss: () -> Unit,
    columnAnchor: PreciseClickState? = null,
    dim: Boolean = false,
) {
    MenuPopup(
        show = show,
        preciseClick = preciseClick,
        entries = entries,
        onDismiss = onDismiss,
        options =
            MenuPopupOptions(
                // 长菜单一律封顶：不给的话面板按内容自然高度长，条数一多就顶出屏幕、而且滚不动
                //  （「添加命令」那张、系统开关那十个开关都踩过）。给了之后超出部分由库的列表自己滚。
                maxHeight = STEP_PICKER_MAX_HEIGHT,
                dim = dim,
                columnAnchor = columnAnchor,
            ),
    )
}

/**
 * 一个浮层菜单的「开 / 关 + 锚点」—— 这两样是同一件事的两面（「这块内容此刻弹没弹出来、
 * 从哪个触点弹的」），三处调用点原先各写一遍 `remember { mutableStateOf(false) }` +
 * `rememberPreciseClickState()`，再在 `PageMenu` 那处拼空表与 `onDismiss`。
 *
 *  取值一律走 [open] / [show] / [dismiss]：外部**没有**直接写这一位的口子 —— 写 false 与写 true
 *  的时机必须与锚点、与调用方那份行表在同一帧上对齐，散在各处写迟早对不齐。
 */
internal class MenuState(
    /** 开菜单那个控件自己的触点锚点（弹层定位用）。 */
    val anchor: PreciseClickState,
) {
    var open by mutableStateOf(false)
        private set

    fun show() {
        open = true
    }

    fun dismiss() {
        open = false
    }
}

/** 记住一份 [MenuState]（锚点跟着组合一起建）。 */
@Composable
internal fun rememberMenuState(): MenuState {
    val anchor = rememberPreciseClickState()
    return remember(anchor) { MenuState(anchor) }
}

/**
 * 「有状态的菜单」—— [MenuState] 那一版：[entries] 只在开着时求值，空表自动当作关闭。
 *
 *  比裸 [PageMenu] 少掉三件每次都要写对的事：`if (menu) … else emptyList()`、把锚点递进去、
 *  以及 `onDismiss` 复位。行表在关着时**根本不求值**（`entries` 是 lambda），所以里面可以放心
 *  用「当前选中值」现算，不必在开合之间维持一份快照。
 */
@Composable
internal fun SettingsPage.PageMenu(
    state: MenuState,
    entries: () -> List<MenuEntry>,
) {
    val rows = if (state.open) entries() else emptyList()
    val show = state.open && rows.isNotEmpty()
    //  **行表空就把 `open` 一起复位**：只靠 `show` 关掉的话 `open` 会留在 true，
    //  标题箭头显示「展开中」，再点一次写同值不触发重组 —— 这张菜单再也打不开。
    LaunchedEffect(rows.isEmpty()) {
        if (rows.isEmpty() && state.open) state.dismiss()
    }
    PageMenu(
        show = show,
        entries = rows,
        preciseClick = state.anchor,
        onDismiss = state::dismiss,
    )
}

/**
 * [MenuPopup] 那三样「面板怎么摆」—— 合成一个对象，也让调用点一眼看出「这几样只影响面板本身」。
 *
 * @param maxHeight 面板最高多少（`null` = 按内容长）
 * @param dim 叠在另一层上面时压暗背景
 * @param columnAnchor 只给「还要再弹一层」的调用方：把这一层里的按下点记下来当下一层的锚点
 */
internal class MenuPopupOptions(
    val maxHeight: Dp? = null,
    val dim: Boolean = false,
    val columnAnchor: PreciseClickState? = null,
)

@Composable
internal fun SettingsPage.MenuPopup(
    show: Boolean,
    preciseClick: PreciseClickState,
    entries: List<MenuEntry>,
    onDismiss: () -> Unit,
    options: MenuPopupOptions = MenuPopupOptions(),
) {
    // 页面离开时跟着一起收（见 [SettingsPage.closeOverlays]）
    OverlayCloser(show = show) { onDismiss() }
    //  菜单不要预测返回跟手动画：只留 `OverlayCloser` 的 openCount，系统返回走一次性收起。
    // 整列的手势账本 —— 抓「滑动被当成点一下」那种偶发现场（见 [GestureProbe]）。
    val probe = rememberGestureProbe("浮层列表")
    //  每开一次把账本归零：对象跨开合不重建，留着上一次的
    //  `contentY` 基线只会把日志里那行「列表内容移位」算错 —— 判定（`isDrag`）不受影响，
    //  但那行日志是排查时的判据。
    LaunchedEffect(show) { if (show) probe.reset() }
    // —— 退场动画期间，**内容与锚点都得保持住**——
    //  调用方一关就把内容清空（网格入口格那份 `modes` 直接跟着 `tileMenu` 变成空表、
    // 「添加命令」二级跟着 `subTile` 变空）、锚点也换回别的格子：库那条淡出淡的就是
    // 「一个已经空掉、还换了位置的面板」—— 面板高度塌成 0，观感上等于**没有关闭动画**
    // （真机反馈「网格的浮动菜单没有关闭动画」）。
    //  库的 `show = false` 只负责**开始**淡出、跑完才卸载，所以这段时间里得继续供上一次的内容。
    //  写的是普通对象（见 [MenuHold]）：不触发重组，不会和调用方每帧新建的那份 list 打架。
    val held = remember { MenuHold(entries, preciseClick) }
    if (show) {
        held.entries = entries
        held.click = preciseClick
    }
    OverlayListPopup(
        show = show,
        popupPositionProvider = ListPopupDefaults.DropdownPositionProvider,
        preciseClickState = held.click,
        maxHeight = options.maxHeight,
        enableWindowDim = options.dim,
        onDismissRequest = onDismiss,
    ) {
        val shown = held.entries
        val source = chrome.pageBackdrop
        if (source == null && !chrome.frostDegradeLogged) {
            chrome.frostDegradeLogged = true
            XLog.w("浮层模糊跳过：页面取样层未就绪 ⇒ 这一轮仍用不透明底")
        }
        val anchor = options.columnAnchor
        val boxModifier = if (anchor == null) Modifier.gestureProbe(probe) else Modifier.preciseClickAnchor(anchor).gestureProbe(probe)
        Box(boxModifier, propagateMinConstraints = true) {
            ListPopupColumn {
                MenuEntries(shown, interactive = show, probe = probe)
            }
        }
    }
}

/**
 * 一列菜单的**内容** —— 先把调用方那份「只有行与小标题」的列表展开成「内容 + 分隔」的展示序列
 * （见 [expandMenu]），再逐项画。
 *
 *  抽成一支只为把 [MenuPopup] 压回 `LongMethod` 的阈值：这里与「面板怎么摆、磨砂取哪一层、
 *  退场期间用哪一份内容」无关，纯渲染。
 *
 * @param interactive 淡出期间（`show = false`，内容还留着）传 `false` —— 那一帧不再派发点击，
 *   见 [MenuRow] 的 `interactive`。
 */
@Composable
private fun SettingsPage.MenuEntries(
    entries: List<MenuEntry>,
    interactive: Boolean,
    probe: GestureProbe?,
) {
    val parts = expandMenu(entries)
    val optionSize = parts.count { it is MenuPart.Item }
    var index = -1
    parts.forEach { part ->
        when (part) {
            is MenuPart.Item -> {
                index++
                MenuRow(
                    row = part.row,
                    index = index,
                    optionSize = optionSize,
                    interactive = interactive,
                    probe = probe,
                )
            }

            is MenuPart.Title -> {
                PopupSectionTitle(part.text, part.count)
            }

            MenuPart.Divider -> {
                PopupGroupDivider()
            }
        }
    }
}

/**
 * 菜单里的一行 —— 行首图标 + 文字，整行可点。**全项目就这一份实现**。
 *
 * 图标 tint 必须自己补：库只管文字那一档（`alert` / `selected` / 禁用色都是库上的），
 * 不补就会出现「对勾是蓝的、图标还是灰的」「文字红了、图标没红」。
 *
 * 动画值放 `remember` **外面**（icon lambda 执行时才读值，键里不加它，免得动画每帧重建
 * item）；但**键里必须有 `selected` / `danger`** —— 颜色由它们决定，只按标题记的话换一档
 * 之后取回来的还是上一次那个 `DropdownItem`（颜色不跟着走）。
 *
 * @param interactive 浮层现在是不是**真的开着**（= `MenuPopup` 的 `show`）。`false` 时这一行
 *   **不再派发点击** —— 库的 `show = false` 只负责开始淡出、跑完才卸载，这段时间里内容仍在
 *   （[MenuPopup] 用 `held` 那一次的内容供着它），行照样可点 ⇒ 淡出期再点一下会**二次派发**：
 *   「编辑」把草稿再灌一遍、「删除」把确认窗再弹一次。
 */
@Composable
private fun SettingsPage.MenuRow(
    row: MenuEntry.Row,
    index: Int,
    optionSize: Int,
    /** 浮层是不是真开着（见上面的 `@param`）。 */
    interactive: Boolean,
    /** 整列的手势账本（见 [GestureProbe]）：点击日志要带上「这一段滑了多远」。 */
    probe: GestureProbe?,
) {
    //  「减少界面图标」开着时行首那一格不画，选中态改由行尾对勾表示。
    val reduceIcons = LocalReduceRowIcons.current
    val iconColor by animateColorAsState(
        targetValue =
            when {
                !row.enabled -> COUITheme.colorScheme.disabledNeutral
                row.danger -> COUITheme.colorScheme.error
                row.selected -> COUITheme.colorScheme.primary
                else -> COUITheme.colorScheme.labelPrimary
            },
        animationSpec = COLOR_TRANSITION_SPEC,
        label = "MenuRowIcon",
    )
    //  「随机图标配色」那一档（见 [LocalIconTint]）同样要过渡：开关一拨，整列图标的色相一起换，
    //  硬切就是一列字在跳。与上面那几档合成一个目标，避免两条动画各走各的。
    val randomTint = row.icon.takeIf { row.enabled && !row.danger && !row.selected }?.tinted()
    val rowIconTint by animateColorAsState(
        targetValue = row.iconTint ?: randomTint ?: iconColor,
        animationSpec = COLOR_TRANSITION_SPEC,
        label = "MenuRowTint",
    )
    // 进场定位到当前那一行：requester 挂在**整行内容区一样高**的盒子上，请求的是**上下各
    // 扩一档内边距**的矩形 —— 无参的 `bringIntoView()` 只保证「这个节点」可见，行的上下
    // 内边距会被裁掉（真机反馈「当前行没有整行（包括上下内边距）显示出来」）。
    // 行内边距有两档（中间行 8dp、首尾行 10dp），取大的那档一次覆盖。
    //  **行高按实测**，不按单行那条常量猜（带子标题的行更高），见 [rememberMenuRowBringIntoView]。
    val bringIntoView = remember { BringIntoViewRequester() }
    val measureRow = rememberMenuRowBringIntoView(row.selected, bringIntoView)
    //  COUI 2 的 `stateIcon` 负责行尾状态位；旧模型里 `submenu` 只是「行尾要一格」，
    //  选中时让位给官方勾选图标。
    val trailingIcon =
        when {
            reduceIcons && row.selected -> PageIcons.Confirm
            !row.submenu || row.selected -> null
            row.trailingIcon != null -> row.trailingIcon
            else -> COUIIcons.Basic.ArrowRight
        }
    val item =
        remember(
            row.title,
            row.summary,
            row.icon,
            row.iconTint,
            row.enabled,
            row.danger,
            row.selected,
            row.submenu,
            row.trailingIcon,
        ) {
            DropdownItem(
                text = row.title,
                summary = row.summary,
                enabled = row.enabled,
                alert = row.enabled && row.danger,
                stateIcon = trailingIcon,
                icon = { defaultIconModifier ->
                    val tracked =
                        defaultIconModifier
                            .bringIntoViewRequester(bringIntoView)
                            .then(measureRow)
                            .let { base ->
                                // 第 0 行兼当「列表滚了没有」的探针：挂在行内容上 ——
                                // 滚的是列表**内层**，外层那一圈与浮层窗口自己都不动
                                // （见 [GestureProbe.onContentPosition]）。
                                if (index == 0 && probe != null) {
                                    base.onGloballyPositioned { c ->
                                        probe.onContentPosition(c.positionInWindow().y)
                                    }
                                } else {
                                    base
                                }
                            }
                    if (reduceIcons) {
                        //  仍占住行首那格的实测节点：进场定位与滚动探针都挂在这里。
                        Spacer(tracked)
                    } else {
                        Icon(
                            row.icon,
                            null,
                            tracked,
                            //  随机配色只在「能点、不是危险项、不是选中项」时生效：
                            //  那三档的颜色各自带语义（灰 / 红 / 主色），染成随机色就丢了意思。
                            //  三档合出来的目标见 [rowIconTint]。
                            tint = rowIconTint,
                        )
                    }
                },
            )
        }
    val disabledHint =
        if (row.enabled) {
            null
        } else {
            row.disabledHint?.takeIf { it.isNotBlank() }?.let { HintText(it, row.disabledChips) }
                ?: disabledClickReason()
        }

    DropdownImpl(
        item = item,
        optionSize = optionSize,
        isSelected = row.selected,
        index = index,
        onSelectedIndexChange = {
            // 「滑动不许选中」：库在**抬指那一刻**派发这一行，而它判「滚动还是选行」只看内部
            //  `isDynamicSelection`（= 量不出滚动范围才允许拖拽选行）——长列表上会偶发判错，
            //  真机两笔：位移 261px / 273px、列表跟着滚了 261px / 273px，
            //  抬指却选中了手指下那一行（见 `docs/device/coui.md` 二十）。
            //  这里按**这一段手势自己的位移**兜一道：越过阈值就是滑动，吞掉这次选中。
            //  真点击是 0~几 px（同批日志），不会误吞。
            val dragged = probe?.isDrag() == true
            XLog.w(
                "浮层点选：${row.title} —— ${probe?.describe() ?: "没有位移账本"}" +
                    if (!interactive) {
                        "；浮层正在淡出 ⇒ 已吞掉这次选中"
                    } else if (dragged) {
                        "；这一段是滑动 ⇒ 已吞掉这次选中"
                    } else {
                        ""
                    },
            )
            if (interactive && !dragged) row.onPick()
        },
    )
}
