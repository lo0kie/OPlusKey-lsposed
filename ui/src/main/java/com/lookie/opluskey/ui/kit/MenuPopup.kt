package com.lookie.opluskey.ui.kit

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import io.github.suqi8.coui.kmp.basic.DropdownDefaults
import io.github.suqi8.coui.kmp.basic.DropdownGroupDivider
import io.github.suqi8.coui.kmp.basic.DropdownHeaderItem
import io.github.suqi8.coui.kmp.basic.PreciseClickState

// 浮层菜单那一族：分隔线、配色、菜单项模型、菜单本体与其中一行。

/**
 * 浮层菜单里**分组之间**那条分隔带 —— 直接使用 COUI `DropdownGroupDivider`。
 *
 *  行与行之间默认不画线；只有显式分组（`dividerBefore` / 相邻 `Section`）才用它断开。
 */
@Composable
internal fun PopupGroupDivider() {
    DropdownGroupDivider()
}

/**
 * 浮层菜单里的小标题 —— 直接使用 COUI `DropdownHeaderItem`；计数仍拼进同一句文字。
 *
 * @param count 标题后面那个括号计数（`null` = 不画）。只有「点开一格之后列出它的子动作」那张
 *   菜单给 —— 一眼看出这一格底下有几档，不必先数一遍。别的菜单（顶栏 ⋮、长按命令、条件取值）
 *   各自的条数由它们自己那一层说，不在这里重复。
 */
@Composable
internal fun PopupSectionTitle(
    text: String,
    count: Int? = null,
) {
    //  计数**直接拼进标题**（`响铃状态 (4)`），与标题同一份样式、不做任何差异处理：
    //  它本来就是同一句话的一部分（用户口径「改成和标题一样的，直接拼在标题里」）。
    //  拼成一串而不是并排两个控件，还顺带解决两件事：位置天然紧随，不必靠间距去凑；
    //  标题长到要省略时括号跟着一起省略，不会出现「标题被截了、计数孤零零贴在右边」。
    //
    //  拼接本身走 [titleWithCount]：分组标题那一族（动作网格、抽屉）用的是同一句，
    //  两处各拼一遍的话，括号前后的空格迟早有一边写成全角。
    val shown = if (count == null) text else titleWithCount(text, count)
    DropdownHeaderItem(text = shown)
}

/**
 * 浮层菜单的**一行**（[MenuPopup] 的入参模型）—— 四处菜单（顶栏 ⋮ / 命令长按 / 响铃档位 /
 * 「添加命令」一级与二级）共用这一张小表。
 *
 * ## 调用方只写「内容」，分隔由渲染层加
 *
 *  一份菜单 = `List<MenuEntry>`，里面只放 [Row] 与 [Section]。**默认不给分隔线**；只有显式标了
 *  `dividerBefore` 的行、以及相邻 `Section`（或组与裸行）之间由渲染层画一条细线 —— 早先这些是
 *  调用方自己在 `buildList` 里一项一项 `add(MenuEntry.RowLine)`，八处菜单各写一遍，漏一处就少
 *  一条线（「添加命令」那张就漏过）。
 *
 * 一行能表达现状的全部形态：
 *  - [enabled] `false`：置灰 + **吃掉点击**（菜单不关、也不派发）；
 *  - [selected]：单选组那一档（文字 / 图标走 `primary`，行尾显示 COUI 2 的选择状态图标），
 *    进场时还会**滚进视窗**
 *    （「换一步」时当前那一步常在第 7 项之后，不滚就看不见自己选的是哪个）；
 *  - [danger]：删除 / 重置这类破坏性动作（红）；
 *  - [summary]：标题下面一行小字（那一行的现状，如「绑的是哪个应用」）。既有的两条「说第二句」
 *    的路子与它分工不同：[Section] 小标题是**组**的名字、`disabledHint` 是**点了才说**的话。
 *  - [submenu]：行尾显示一个指示图标；COUI 2 下映射到官方 `DropdownItem.stateIcon`，
 *    默认是 `COUIIcons.Basic.ArrowRight`，不置时那一格不画。
 *  - [trailingIcon]：换掉该行尾指示图标（`null` = 用默认箭头）；必须同时置上 [submenu]。
 */
internal sealed interface MenuEntry {
    data class Row(
        val title: String,
        val icon: ImageVector,
        /**
         * 标题下面那行小字（库的 `DropdownItem.summary`）；`null` = 单行。
         *
         *  只写**这一行代表的那件事的现状**（「应用控制 → 打开应用」绑的是哪个应用），
         *  不写「为什么点不动」—— 那是 [disabledHint]，两者别混用：一条是常驻说明，一条是点了才说的话。
         *  带子标题的行会比单行高，库那边是 `heightIn(min = …)`，字不会被裁；标题与小字各最多两行。
         */
        val summary: String? = null,
        /**
         * 行首图标的**指定颜色**；`null` = 按这一行的状态走（禁用灰 / 危险红 / 选中主色 / 常规色）。
         *
         *  只有「这一行的图形本身就在表达一个颜色」时才给（系统配色那五行：色块就是它的身份）——
         *  给了之后图标**不跟着状态变色**，恒是这一行的色；当前选中态由 COUI 2 的官方行尾状态图标表示。
         */
        val iconTint: Color? = null,
        val enabled: Boolean = true,
        val selected: Boolean = false,
        val danger: Boolean = false,
        val submenu: Boolean = false,
        val trailingIcon: ImageVector? = null,
        /**
         * [enabled] 为 false 时**点一下要说的话** —— 不填就用页面的统一原因（`blockedReason()`）。
         *
         *  逐行填的那种（「最多只能添加 5 颗自定义按键」「侧键不能改名」）是**这一行自己**的限制，
         *  与「整页为什么改不了」是两回事，不能拿页面那句顶替。
         */
        val disabledHint: String? = null,
        /** [disabledHint] 里那几个 `%s` 各是什么名字（见 `HintText`）。 */
        val disabledChips: List<String> = emptyList(),
        /** 这一行前面画一条细分隔线（默认 `false` = 不画；同一组里再分一小段时用）。 */
        val dividerBefore: Boolean = false,
        val onPick: () -> Unit,
    ) : MenuEntry

    /**
     * 一组：一行小标题 + 它下面那几行。
     *
     *  渲染层只在相邻两组（或组与上面那些裸行）之间画一条细分隔线；小标题下面与组内普通行之间
     *  默认不画线，组内再要断开由行自己的 `dividerBefore` 标记。
     *
     *  没有小标题的菜单直接把若干 [Row] 放进列表即可 —— 那种「裸行」之间默认不画线。
     */
    data class Section(
        val title: String,
        val rows: List<Row>,
        /**
         * 标题后面那个括号计数（`null` = 不画），画成 `响铃状态(4)`。
         *
         *  只有「点开一格之后列出它的子动作」那张菜单给（[ModeMenuPopups]）：那一层就是
         *  「这一格底下有几档」，标题右侧直接写出档数比让用户自己数省事。默认不画 ——
         *  别的菜单（顶栏 ⋮、长按命令、条件取值）的条数各有各的说法，不在这里顺手加。
         */
        val count: Int? = null,
    ) : MenuEntry
}

// 菜单行标题不再按格数预截断 —— 交给库按**两行**折行（`DropdownDefaults.TitleMaxLines`）。
//
//  预截断（原来 14 格）会在真正折行前先把长名字切成一行，第二行永远用不上；库的
//  `ListPopupColumn` 已把面板宽度夹在 `ListPopupDefaults.MaxWidth`（232dp）内，放开后只是让
//  过长的标题折到第二行、再出省略号，不会把整张菜单拉宽。

/**
 * [MenuPopup] 的「上一次内容」持有 —— 见那边关于退场动画的注释。
 *
 * 刻意**不是** `mutableStateOf`：写它不该触发重组。调用方每次重组都会新建一份
 * entries（里面还有新 lambda），用 state 存就会变成「组合期写 state → 重组 → 再写」
 * 的每帧循环；这里只要「上一次那份」这个事实。
 */
internal class MenuHold(
    var entries: List<MenuEntry>,
    var click: PreciseClickState,
)

/**
 * 「进场把**选中那一行**滚进视窗」—— 那个矩形按**实测行高**给。
 *
 * ## 为什么要量
 *
 *  `bringIntoView(rect)` 只保证**这个矩形**可见，所以矩形必须覆盖整行（含上下各一档内边距）。
 *  行高可能因为副标题而变高，量的是 COUI 默认图标槽的**父节点**——也就是这一行本身。
 *
 * ## 为什么是「先量、量到再请求」
 *
 *  组合刚结束时节点还没 attach / 布局，此时请求是空操作 ⇒ 等一帧；而高度要等布局完才有值，
 *  于是把它写进 state，等它变成非零再来一次（同一行只会重排这一次：值不再变，state 也就不再通知）。
 *
 * @param selected 这一行是不是当前绑的那一档（只有它需要滚进视窗）
 * @return 挂在图标格上的修饰符（会顺带量行高）
 */
@Composable
internal fun rememberMenuRowBringIntoView(
    selected: Boolean,
    requester: BringIntoViewRequester,
): Modifier {
    val heightPx = remember { mutableFloatStateOf(0f) }
    if (selected) {
        val density = LocalDensity.current
        LaunchedEffect(heightPx.floatValue) {
            if (heightPx.floatValue <= 0f) return@LaunchedEffect
            withFrameNanos { }
            val pad = with(density) { DropdownDefaults.MiddleVerticalPadding.toPx() }
            val rect =
                Rect(
                    left = 0f,
                    // 上下各扩一档：行的上下内边距不属于内容区，不给就只滚到内容区为止
                    top = -pad,
                    right = with(density) { DropdownDefaults.IconMinSize.toPx() },
                    bottom = heightPx.floatValue + pad,
                )
            runCatching { requester.bringIntoView(rect) }
        }
    }
    return Modifier.onGloballyPositioned { c ->
        if (selected) {
            heightPx.floatValue = c.parentLayoutCoordinates
                ?.size
                ?.height
                ?.toFloat() ?: 0f
        }
    }
}
