package com.lookie.opluskey.ui.chrome

import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.feedback.rememberTick
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.model.page.PAGE_MARGIN
import com.lookie.opluskey.ui.state.signal.BandHeight
import com.lookie.opluskey.ui.style.ellipsizeToColumns
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.PreciseClickState
import io.github.suqi8.coui.kmp.basic.ScrollBehavior
import io.github.suqi8.coui.kmp.basic.TopAppBar
import io.github.suqi8.coui.kmp.basic.TopAppBarDefaults
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchState
import io.github.suqi8.coui.kmp.basic.preciseClickAnchor
import io.github.suqi8.coui.kmp.blur.LayerBackdrop
import io.github.suqi8.coui.kmp.blur.TopAppBarGlow
import io.github.suqi8.coui.kmp.theme.COUITheme

// 顶栏那一整套：**骨架**（高度通道、折叠几何、那条 `TopAppBar` 本身）、右侧那几颗圆键与
// 「按一下振一下」、以及副标题按可用宽度截断的两档账本。
//
//  三块各管一件事：骨架管「栏怎么摆、多高、怎么折」，圆键管「栏上能点哪几颗」，副标题管
//  「这一行字怎么截」。

/**
 * 「本页顶栏实测高度」的通道 —— **每页一份**，由 `PageEntry` 提供。
 *
 *  不能做成页面级单值（`SettingsPage` 上的字段）：转场期间相邻两屏同时在组合里，
 *  共用一个值会互相改对方的占位 —— 退页时读到上一页还没归零的高度，内容就缩到顶栏底下
 *  （真机实证）。固定带那条通道（`BandHeight` 的类注释）早就写明了这条纪律。
 */
internal val LocalHeaderBoxHeight = androidx.compose.runtime.staticCompositionLocalOf<BandHeight?> { null }

/**
 * 本页的顶栏高度通道 —— **没提供就是编程错误**（页面不挂在 `PageEntry` 里）。
 *
 *  以前默认给一份空实例：漏 provide 时静默读到 0，内容按兜底常量排、整体偏上一截，
 *  很难看出是“通道没接上”。debug 包（`STRICT_UI`）直接抛，release 兜底但留一行日志。
 */
@Composable
internal fun currentHeaderBand(): BandHeight =
    LocalHeaderBoxHeight.current ?: run {
        if (com.lookie.opluskey.core.STRICT_UI) {
            error("顶栏高度通道没提供：PageHeader 只能挂在 PageEntry 里（见 LocalHeaderBoxHeight）")
        }
        XLog.w("顶栏高度通道没提供：按兜底常量排版（这一页没挂在 PageEntry 里？）")
        BandHeight()
    }

/**
 * 系统栏顶边那一档（状态栏高度）。
 *
 * ## 为什么 0 时不跟
 *
 *  进入**最近任务**（或分屏预览）那一帧，窗口已经不可见了，系统会把 `WindowInsets` 清成 0。
 *  直接跟着它走，顶栏就矮掉一个状态栏、整页内容上移 —— 真机上就是「状态栏区域没了、界面整体
 *  上移了一个状态栏」（用户报的现象）。
 *
 *  所以只在**读到一个真值**（> 0）时才更新，读到 0 就沿用上一次那一档：旋转屏那种「真的变了」
 *  照样跟得上（新值也是 > 0），只有「窗口暂时不可见」这一种情形被挡住。
 */
@Composable
internal fun SettingsPage.headerStatusBarPadding(): Dp {
    val live = WindowInsets.systemBars.asPaddingValues().calculateTopPadding()
    val last = remember { mutableStateOf(live) }
    if (live > 0.dp) last.value = live
    return last.value
}

/**
 * 顶栏的**展开高度**（含系统栏顶边）—— 内容从哪儿开始就是按它算的。
 *
 *  展开高不硬编码 107dp：`PageHeader` 在布局期把自己量到的高度上报给 [BandHeight]，这里直接用
 *  那份实测值；还没量到（首帧 / 隐藏页）时退回库的 `ExpandedHeight` 加系统栏顶边。
 */
@Composable
internal fun SettingsPage.currentHeaderHeight(
    @Suppress("UNUSED_PARAMETER") scrollBehavior: ScrollBehavior,
): Dp {
    // 只给**展开态**高度 —— 它是「内容从哪儿开始」的那个常量，与折叠进度无关。
    //
    //  这里**不能**加减折叠位移（`heightOffset`）：加上它以后，顶栏每折一点、顶部占位就矮一点，
    //  内容跟着一起上移 —— 表现就是「内容区和 header 一起滚」，而不是先折完再滚；
    //  从子页退回时 `heightOffset` 还留着子页的值，占位再矮一截，内容直接缩到顶栏底下。
    //  折叠本身由顶栏自己处理（整体上移 + 磨砂盖住列表），内容不参与排版。
    val measured = currentHeaderBand().dp()
    return if (measured > 0.dp) measured else TopAppBarDefaults.ExpandedHeight + headerStatusBarPadding()
}

/**
 * 把顶栏一次性折到底 —— 程序性跳转（`scrollToItem`）不走嵌套滚动，顶栏不会自己折。
 *
 *  只在 `heightOffsetLimit` 是有限负值时写。库在测量前给的是 `-Float.MAX_VALUE`（也满足这个
 *  条件），所以调用点必须在测量完成之后再调；把那个哨兵写进 `heightOffset` 会让整页的
 *  「当前顶栏高度」失真 —— 表现出来就是「定位跳完，目标行被压在展开的顶栏底下」。
 */
internal fun SettingsPage.collapseHeader(scrollBehavior: ScrollBehavior) {
    val limit = scrollBehavior.state.heightOffsetLimit
    // 同 [currentHeaderHeight]：首帧那个 `0` 不是「量到了」，写它等于没折。
    if (limit.isFinite() && limit < 0f) {
        scrollBehavior.state.heightOffset = limit
    }
}

/**
 * 本页顶栏 —— 标题 / 副标题 / 右上角动作 / 底下那条固定带（内容按页在 `PageTopBar` 里分派）。
 *
 *  **副标题一律排在标题下面、自己占一行**（库的 `subtitle` 槽位）：它装的是键名 / 应用名 /
 *  命令名，长度不受控，挤在大标题同一行只会把大标题压成省略号。宽度在这一层夹，调用点不该
 *  各自截一遍 —— 夹多少**按这一页当刻的可用宽度算**，展开 / 折叠两档分开判，账本在
 *  `HeaderSubtitleBar`。
 *
 *  副标题的字色**固定用库那档次要色**，不给参数：原先留了个 `subtitleColor` 只为「这一页整体按不动」
 *  时把它压暗一档，现已撤掉（用户口径：整页禁用时副标题不再压暗 —— 那行装的是这一页在编的名字，
 *  压暗只会让它难认；停用与否由页内那句原因与内容区整片变灰表达）。
 *
 *  注：参数**不逐条写 KDoc** —— 要解释的写在这里。
 *
 */
@Composable
internal fun SettingsPage.PageHeader(
    title: String,
    subtitle: String = "",
    scrollBehavior: ScrollBehavior,
    backdrop: LayerBackdrop,
    showBack: Boolean = true,
    /** 大标题折叠时副标题要不要跟着隐藏 —— 顶级页不隐藏（用户口径），子页隐藏。 */
    hideSubtitleOnCollapse: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    bottomContent: @Composable () -> Unit = {},
    /** 展开式搜索的动画状态（只有「选择应用 / 选择界面」两页给），由 COUI `TopAppBar` 驱动标题过渡。 */
    searchState: TopAppBarSearchState? = null,
) {
    //  「按一下振一下」在这一层备好、由两个槽位各自提供给里面的圆键（见 [LocalHeaderTick]）——
    //  调用点不必各自 rememberTick，也不会因为挂在槽位容器上把空白处一起算进去。
    val tick = rememberTick()
    val headerBand = currentHeaderBand()
    // 顶栏里那条固定带的高度（没有带子时为 0）：上报顶栏高度时扣掉它。
    val bandHeightPx = remember { mutableIntStateOf(0) }
    //  副标题的**最大宽度**在这一层夹，调用点只管传全文（键名 / 应用名 / 命令名都会很长）：
    //  不夹的话会铺满整行、读起来像正文。只改**画出来的那一份** —— 日志与配置仍是原文。
    //  宽度**不是**一个常数：展开态与折叠态各算一档，右侧按钮几颗也进账（口径见
    //  `HeaderSubtitleBar`）。这里只负责把三个宽度量出来写进账本。
    val subtitleBar = rememberHeaderSubtitleBar(scrollBehavior)
    val colors = COUITheme.colorScheme
    TopAppBar(
        title = title,
        //  只走 COUI 2 官方 `subtitle` 槽位（标题**下面**、自己占一行）——
        //  同一行那个 `trailingSubtitle` 槽位不再用：它贴在大标题右边，长一点的键名 / 命令
        //  就把大标题压成省略号，而这一行装的全是不受控的名字（口径见本函数的 KDoc）。
        //
        subtitle = subtitleBar.shown(subtitle),
        //  副标题与主标题之间的 3.5dp 就是设计值：两行的行盒都由 `AppTextStyles` 统一分配，
        //  行盒之间的空隙就是眼睛看到的空隙。
        //  **两行的间距归库**（它按副标题盒子高度堆标题），这里只决定整组离栏底多远 ——
        //  所以下面那条底 padding 抬的是两行一起，间距不受影响。
        //  折叠时标题收成折叠栏里的单行标题；副标题只有**顶级页**不隐藏、子页照旧隐藏
        //  （用户口径：只有顶级页的副标题不隐藏，其他的要隐藏）。
        hideSubtitleOnCollapse = hideSubtitleOnCollapse,
        //  三个水平边距统一到**卡片那一档**（[PAGE_MARGIN]）：整页所有卡片的外边距、固定带里
        //  的分段控件、选择应用页的搜索框都是这一档，顶栏两侧的圆键与大标题跟着走同一条竖线
        //  （原来用库默认的 `TitlePadding` / `NavigationIconPadding` / `ActionIconPadding`
        //  三处 16dp，比卡片多 4dp，左边一片看着「差一点点」）。
        //  `navigationIcon` 那一格内部还额外垫了 8dp（见 `HeaderBackIcon`）—— 那是给折叠标题
        //  让位，不算外边距，别把它折算进这一档。
        titlePadding = PAGE_MARGIN,
        navigationIconPadding = PAGE_MARGIN,
        actionIconPadding = PAGE_MARGIN,
        scrollBehavior = scrollBehavior,
        searchState = searchState,
        // 顶栏原来就全程磨砂；固定满档滚动量，沿用 COUI 17「凝光」渐变模糊而不引入滚动显隐。
        color = Color.Transparent,
        glow = {
            TopAppBarGlow(
                backdrop = backdrop,
                scrollOffsetPx = { Float.MAX_VALUE },
                isDark = colors.isDark,
                baseColor = colors.backgroundWithCard,
                enabled = true,
            )
        },
        modifier =
            Modifier
                // 顶栏自己报高度（含系统栏顶边、**不含下面那条固定带**）——
                //  页内容顶上那个占位 Spacer 读它，见 `currentHeaderHeight`。
                //  带子高度各页已各自读过一遍，这里必须扣掉，否则有带子的页面让两次。
                .onSizeChanged {
                    headerBand.report(it.height - bandHeightPx.value)
                    //  副标题两档上限都按这条栏的宽度算（见 `HeaderSubtitleBar`）
                    subtitleBar.barWidthPx.value = it.width
                },
        navigationIcon = {
            //  一级页 (底栏四个根页) 没有返回箭头: 根页之间是并列关系, 没有「上一页」可退。
            //  空槽位宽度为 0, 库会自动把标题和折叠标题起点收回到标题边距。
            if (showBack) {
                CompositionLocalProvider(LocalHeaderTick provides tick) {
                    HeaderBackIcon { subtitleBar.navigationWidthPx.value = it }
                }
            }
        },
        actions = {
            //  右侧那一组同样只挂振动：`Row` 保持「一个挨一个靠右」，与库那排的排法一致。
            //  顺带量宽度：**多一颗按钮就少一格字**，折叠态的副标题得让开它（见
            //  `collapsedSubtitleColumns`）。
            Row(
                modifier =
                    Modifier
                        //  振动不挂在这一层：容器含两颗按钮之间的间距与让位那一档，
                        //  按在空白处也会振（见 [LocalHeaderTick]）
                        .onSizeChanged { subtitleBar.actionsWidthPx.value = it.width },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(TopAppBarDefaults.ActionItemSpacing, Alignment.End),
                content = {
                    CompositionLocalProvider(LocalHeaderTick provides tick) { actions() }
                },
            )
        },
        bottomContent = {
            Box(Modifier.onSizeChanged { bandHeightPx.value = it.height }) { bottomContent() }
        },
    )
}

/**
 * 这一页的顶栏量到高度了没有 —— 没量到就先别画内容（底色与页面同值，看不出来）。
 *
 *  首帧的组合早于布局，顶栏高度那一刻还不存在；先按兜底值把内容排上、下一帧再落回，
 *  就是用户看到的那一次「闪」。150ms 兜底：极少数情况下顶栏尺寸为 0（隐藏页），不能一直不画。
 */
@Composable
internal fun headerReady(headerBand: BandHeight): Boolean {
    val measured = headerBand.dp()
    var forced by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(150)
        forced = true
    }
    return measured > 0.dp || forced
}

// 页面顶栏那行副标题（`PageHeaderWidget` 的一支）—— 三个宽度量出来交给它。

/**
 * 顶栏副标题的宽度账本 —— 展开态与折叠态**分开算**，右侧按钮几颗也进账。
 *
 * ## 为什么要分两档
 *
 *  同一句话在两档占的是两块不一样大的地方：
 *  · **展开态**：副标题独占标题下面那一行，左右各让一个 [PAGE_MARGIN] 就完事。右侧那排圆键
 *    这一刻坐在栏顶那一行（垂直居中于 52dp），与副标题那一行不重叠 ⇒ 不用为它们让位。
 *  · **折叠态**：副标题被滑进 52dp 那条栏里，左边贴着「返回」那一格（库的 `collapsedTitleX`），
 *    右边顶着动作键那一组（库的 `collapsedTitleEnd`）。圆键是垂直居中的，副标题占的是栏底那一行
 *    —— 两者在竖直方向重叠十几 dp，字一长就压到圆键底下。
 *
 *  所以「右侧有没有第二颗按钮」只在折叠态才影响可用宽度，而它一旦变窄，画出去的字也必须跟着变少。
 *
 * ## 为什么是「换一次文案」而不是逐帧算
 *
 *  库把折叠做在**布局期**（读 `heightOffset` 算位置），所以逐帧跟着算宽度就等于每帧重组整条顶栏。
 *  这里用一个 `derivedStateOf` 只观察「折到底了没有」这一个布尔值：它在 `collapsedFraction`
 *  翻过 [SUBTITLE_SWAP_AT_COLLAPSED] 那一刻才通知一次，两档之间不来回抖。
 *
 * ## 宽度从哪来
 *
 *  三个 `MutableIntState` 由 `PageHeader` 在布局里量到后写入：整条栏、左边「返回」那一格、
 *  右边动作那一组。首帧还没量到时按「窗口宽 + 两个 0」算 —— 那时页面一定是展开的，
 *  折叠态那一档用不上，展开态则与最终值相等（竖屏下栏宽就是屏宽）。
 *
 * @param density 换算用（`sp` / `dp` → px）
 * @param scrollBehavior 这一页顶栏的滚动状态（读折叠进度）
 * @param screenWidthPx 首帧的栏宽估计值（见上面「宽度从哪来」）
 * @param columnWidthPx 一格多宽（= `bodyM` 字号的一半），由 [rememberHeaderSubtitleBar] 按主题算
 */
internal class HeaderSubtitleBar(
    private val density: Density,
    private val scrollBehavior: ScrollBehavior,
    screenWidthPx: Int,
    private val columnWidthPx: Float,
) {
    /** 整条栏的实测宽度（px）—— 两档上限都从它出发。 */
    val barWidthPx = mutableIntStateOf(screenWidthPx)

    /** 左边「返回」那一格的外框宽度（px，含末端给折叠标题让位的 8dp）。 */
    val navigationWidthPx = mutableIntStateOf(0)

    /** 右边动作那一组的实测宽度（px）—— 多一颗按钮就少一格字。 */
    val actionsWidthPx = mutableIntStateOf(0)

    /** 折到底了没有（与库换折叠标题同一档，见 [SUBTITLE_SWAP_AT_COLLAPSED]）。 */
    private val collapsed =
        derivedStateOf { scrollBehavior.state.collapsedFraction >= SUBTITLE_SWAP_AT_COLLAPSED }

    /**
     * 这一页此刻**该画出去**的那一行副标题（只改画出来的那一份，日志与配置仍是全文）。
     *
     *  **能放多少就画多少**：上限就是那一档实测出来的可用宽度，不再另压一道格数天花板
     *  （两端留白由 [PAGE_MARGIN] 与折叠态那套让位算法给）。
     *  只有量不到宽度时（主题字号为 0 / 栏宽为 0）才退回 [FALLBACK_SUBTITLE_COLUMNS] ——
     *  宁可长一点，也别画成只剩一个省略号。
     */
    fun shown(subtitle: String): String {
        if (subtitle.isEmpty()) return subtitle
        val measured =
            if (collapsed.value) {
                collapsedSubtitleColumns(
                    barWidthPx = barWidthPx.value,
                    navigationWidthPx = navigationWidthPx.value,
                    actionsWidthPx = actionsWidthPx.value,
                    columnWidthPx = columnWidthPx,
                    density = density,
                )
            } else {
                expandedSubtitleColumns(barWidthPx.value, columnWidthPx, density)
            }
        val columns = if (measured > 0) measured else FALLBACK_SUBTITLE_COLUMNS
        return ellipsizeToColumns(subtitle, columns)
    }
}

/**
 * 拿这一页的 [HeaderSubtitleBar]。
 *
 *  一格 = 半个全角字 = `bodyM` 字号的一半（约 14sp → 7dp）。取主题里那一档而不是写死 14sp，
 *  按 `sp.toPx()` 换算，所以系统字体放大时格数自动跟着变少。
 */
@Composable
internal fun rememberHeaderSubtitleBar(scrollBehavior: ScrollBehavior): HeaderSubtitleBar {
    val density = LocalDensity.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp.dp
    val columnWidthPx = with(density) { (COUITheme.textStyles.bodyM.fontSize / 2).toPx() }
    return remember(scrollBehavior, columnWidthPx) {
        HeaderSubtitleBar(
            density = density,
            scrollBehavior = scrollBehavior,
            screenWidthPx = with(density) { screenWidthDp.roundToPx() },
            columnWidthPx = columnWidthPx,
        )
    }
}

/**
 * 量不到宽度时的**兜底格数** —— 32 格 = 16 个汉字。
 *
 *  正常路径走不到它：整条栏的宽度首帧就有（[HeaderSubtitleBar.barWidthPx] 的初值就是窗口宽），
 *  展开态第一帧就能算出真实格数。只有主题字号为 0 / 栏宽为 0 那种病态情形才退回这里 ——
 *  宁可长一点，也别画成只剩一个省略号。
 *
 *  早先这一档还是**天花板**（`minOf(measured, 32)`）：在 1272px / 560dpi 上实测只用到可用宽度的
 *  七成（46 格可用、画 32 格），长包名 / 长命令名右边明明还有空却被截了。两端留白本来就由
 *  [PAGE_MARGIN] 给，不需要再压一道。
 */
private const val FALLBACK_SUBTITLE_COLUMNS = 32

/**
 * 省略号自己占的格数 —— 从预算里先扣掉。
 *
 *  `ellipsizeToColumns` 是「砍到 N 格，**再**补一个省略号」，省略号不在它的预算里；
 *  不先扣，截断后的那一行就比算出来的宽度多出两格，折叠态下正好顶到圆键边上。
 *  按 2 格算（`…` 在中文字体里通常是全角，`isFullWidth` 那套粗判不认识它）。
 */
private const val SUBTITLE_ELLIPSIS_COLUMNS = 2

/**
 * 折叠到**几分之几**才换成窄的那一版副标题。
 *
 *  与库换折叠标题那一档对齐（`CollapsedTitleSwapFraction`）：两边同一次「落定」，
 *  看起来像顶栏整体收好了，而不是文字自己先跳一下。中间过程不换 —— 那一段副标题还在
 *  往上滑，换文案会看成闪一下。
 */
private const val SUBTITLE_SWAP_AT_COLLAPSED = 0.9999f

/**
 * 这段宽度放得下多少**格**字 —— 副标题两档上限共用的那把尺子。
 *
 *  [columnWidthPx] 是「一格多宽」，由调用点按主题字号算好传进来（这里不读主题：
 *  `COUITheme.textStyles` 是 @Composable 的，读在这儿会让下面几个纯函数跟着变 @Composable）。
 *  算不出来（还没量到宽度）时给 0，由调用点退回 [FALLBACK_SUBTITLE_COLUMNS]。
 */
private fun columnsForWidth(
    widthPx: Int,
    columnWidthPx: Float,
): Int {
    if (widthPx <= 0 || columnWidthPx <= 0f) return 0
    return (widthPx / columnWidthPx).toInt() - SUBTITLE_ELLIPSIS_COLUMNS
}

/**
 * **展开态**的副标题格数 —— 标题下面那一行是它自己的，左右各让一个 [PAGE_MARGIN] 就完事。
 *
 *  右侧那排圆键在展开态坐在栏顶那一行（垂直居中于 52dp），与副标题那一行不重叠，
 *  所以**不用**为它们让位：这一档的宽度只跟屏宽有关。
 */
private fun expandedSubtitleColumns(
    barWidthPx: Int,
    columnWidthPx: Float,
    density: Density,
): Int = columnsForWidth(barWidthPx - 2 * with(density) { PAGE_MARGIN.roundToPx() }, columnWidthPx)

/**
 * **折叠态**的副标题格数 —— 这一档窄得多，两头都要让位。
 *
 *  折叠后副标题被滑进 52dp 那条栏里，左边贴着「返回」那一格（库的 `collapsedTitleX`），
 *  右边顶着动作键那一组（库的 `collapsedTitleEnd`）；圆键是垂直居中的，副标题占的是
 *  栏底那一行 —— 两者在竖直方向重叠十几 dp，字一长就压到圆键底下（这就是要分开判的原因）。
 *
 *  让位量与库自己那套算法**逐项对齐**（`TopAppBarLayout` 的 measure 里那几行）：
 *  `maxWidth − actionIconPadding − actions − ActionIconGap` 减
 *  `navigationIconPadding + nav + NavigationIconGap`。
 *  其中两个 Gap 直接取库的常量，不抄数值 —— 抄了以后库一调就错位。
 *  这样「右侧有几颗按钮」自然进了账：多一颗就是多一个间距 + 一个圆键。
 */
private fun collapsedSubtitleColumns(
    barWidthPx: Int,
    navigationWidthPx: Int,
    actionsWidthPx: Int,
    columnWidthPx: Float,
    density: Density,
): Int {
    val marginPx = with(density) { PAGE_MARGIN.roundToPx() }
    val navigationGapPx = with(density) { TopAppBarDefaults.NavigationIconGap.roundToPx() }
    val actionGapPx = with(density) { TopAppBarDefaults.ActionIconGap.roundToPx() }
    //  没有返回键 / 没有右侧动作时库不扣对应的 Gap, 这里跟着它算; 一级页没有返回键,
    //  漏掉这一支会让副标题无端少掉一格多。
    val navigationBudget = if (navigationWidthPx > 0) navigationWidthPx + navigationGapPx else 0
    val actionBudget = if (actionsWidthPx > 0) actionsWidthPx + actionGapPx else 0
    val available =
        barWidthPx - marginPx - navigationBudget -
            marginPx - actionBudget
    return columnsForWidth(available, columnWidthPx)
}

// 顶栏右侧那几颗按钮（返回 / 刷新 / 菜单）与它们共用的「按一下振一下」。

/**
 * 顶栏那一份「按一下振一下」—— 由 [PageHeader] 提供，[HeaderIconButton] 自己取用。
 *
 *  **不能挂在槽位容器上**：容器比按钮大一圈（两侧那 8dp 让位、两颗之间的间距、以及每颗按钮
 *  外面那圈内边距都在容器里），按在那些地方一样会振 —— 表现就是「这儿没有按钮，手机却震了」。
 *  所以改成每颗圆键按**自己的边界**振：这一层仍保住「新加一颗顶栏按钮自动带振动」，
 *  只是不再把空白也算进去。
 */
internal val LocalHeaderTick = staticCompositionLocalOf<() -> Unit> { {} }

/**
 * 「按一下振一下」—— 挂在**控件自己的边界**上（顶栏那几颗圆键由 [HeaderIconButton] 挂，
 * 见 [LocalHeaderTick]）。
 *
 *  为什么不挂在槽位容器上：容器比按钮大一圈（两颗之间的间距、返回键末端那 8dp 让位、
 *  按钮外圈的内边距都在容器里），按在那些空白上也会振 —— 用户读到的就是「这儿没有按钮，
 *  手机却震了」。挂在控件自己身上，边界正好等于看得见的那一块。
 *
 *  不消费事件、不改排版：只在按下那一刻振一下，点击照旧由里面的按钮自己处理
 *  （`Main` 那一趟里子节点先拿到事件，这里既不会抢走点击、也不会重复触发）。
 *  代价是**置灰的按钮也会振一下** —— 那颗按钮此刻确实被按到了，只是不做任何事。
 */
internal fun Modifier.headerPressTick(tick: () -> Unit): Modifier =
    pointerInput(tick) {
        awaitPointerEventScope {
            while (true) {
                awaitFirstDown(requireUnconsumed = false)
                tick()
                // 等这一下收场再收下一按下：拖动 / 取消都不额外振
                do {
                    val event = awaitPointerEvent()
                } while (event.changes.any { it.pressed })
            }
        }
    }

/**
 * 顶栏上的一颗图标按钮 —— 返回 / ⋮ / 添加 / 新建 / 重置 / 设置全走这一份。
 *
 *  外观、尺寸、圆角、材质与按压反馈全部使用 COUI 2 默认 [IconButton]；这一层只补项目自己的
 *  按键触觉与调用方传入的布局修饰。
 *
 * @param enabled 按钮自己的可用性
 * @param content 图标本体（`Icon` 自带 `contentDescription`，不在这一层传）
 */
@Composable
internal fun HeaderIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val tick = LocalHeaderTick.current
    IconButton(
        onClick = onClick,
        modifier =
            modifier
                //  按一下振一下，**按这颗圆自己的边界**（见 [LocalHeaderTick]）：槽位容器比它大，
                //  挂在容器上会让「没有按钮的地方」也振
                .headerPressTick(tick),
        enabled = enabled,
    ) {
        content()
    }
}

/**
 * 顶栏左侧那颗「返回」—— 退一页；已经在首页就关掉整页。
 *
 *  **末端那 8dp 是给折叠后的标题让位**：库把折叠标题放在「导航图标宽 + 4dp」处
 *  （`TopAppBarDefaults.NavigationIconGap`），那颗圆键收进栏里之后离标题只有 4dp，挤成一团；
 *  把这 8dp 加在**图标槽内部**，圆键本身距屏幕边缘仍是 `PAGE_MARGIN`（与展开的大标题、与卡片
 *  同一条线），只有折叠标题的起点右移。
 *
 *  顺带把这一格的**外框宽度**报出去（[onWidth]）：折叠态副标题要按它算可用宽度
 *  （见 `HeaderSubtitleBar`）。报的是外框、含末端那 8dp —— 正好是库算 `collapsedTitleX` 用的那个数。
 */
@Composable
internal fun SettingsPage.HeaderBackIcon(onWidth: (Int) -> Unit) {
    Box(
        //  振动归里面的圆键（见 [LocalHeaderTick]）：这 8dp 让位不是按钮，按它不该振
        Modifier
            .onSizeChanged { onWidth(it.width) }
            .padding(end = 8.dp),
    ) {
        HeaderIconButton(
            onClick = {
                if (!goBack()) {
                    XLog.w("顶栏返回：已在首页，关页面")
                    closeOverlays("顶栏返回关页面")
                    activity?.finish()
                }
            },
        ) {
            Icon(PageIcons.Back, contentDescription = I18n.get("common_back"))
        }
    }
}

/**
 * 顶栏右侧那颗 ⋮ ——「选择应用」与「重置」两处菜单的触发键**逐字相同**（同一颗图标、同一个
 * 按压槽位、浮层都锚在按下的那一点），收在这里一处。
 */
@Composable
internal fun SettingsPage.HeaderMenuButton(
    preciseClick: PreciseClickState,
    onOpen: () -> Unit,
) {
    HeaderIconButton(
        onClick = onOpen,
        modifier = Modifier.preciseClickAnchor(preciseClick),
    ) {
        Icon(PageIcons.Menu, contentDescription = I18n.get("common_menu"))
    }
}
