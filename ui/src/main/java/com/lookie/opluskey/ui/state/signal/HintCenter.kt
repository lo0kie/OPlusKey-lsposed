package com.lookie.opluskey.ui.state.signal

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import com.lookie.opluskey.ui.Screen

/**
 * 页面级的**一问一答**：一个待确认的载荷，加上「有没有人在等回答」这一位。
 *
 * ## 为什么收成一个
 *
 *  项目里那几问（停用 / 启用键与组合的连带、切触发方式、关掉「松手时触发」）原先各写一个
 *  `object`，每条字段各占一个 `mutableStateOf`，`ask()` 挨个赋值、`clear()` 挨个归零。
 *  三个毛病：
 *
 *  · **组合状态会被读到半截** —— `ask()` 赋完 `kind` 还没赋 `keys` 的那一帧，
 *    已经有人在读「问的是什么、要改哪几项」；
 *  · **归零漏一位就挂住** —— 少清一个字段，下一问就带着上一问的残留（某一问的「连带项」）。
 *  · 同一个模式复制三份，`asking` / `clear` 的正确性要在三处各修一遍。
 *
 *  一个载荷对象换一个字段（`mutableStateOf` 的读写在快照上是一个整体），上面三条一起消失。
 *
 * ## 它只做三件事
 *
 *  · [set] 挂上一问（同一时刻只有一问，后到的覆盖前的）；
 *  · [get] 读那一问（`null` = 没人等回答）；
 *  · [clear] 收掉。
 *
 *  业务判据（问什么、答了之后改哪几位）留在各自的 `object` 里 —— 这一层不认识键、组合或触发方式。
 */
internal class PendingAsk<T : Any> {
    private var payload by mutableStateOf<T?>(null)

    /** 有没有人在等回答 —— 窗该不该露面。 */
    val asking: Boolean get() = payload != null

    /** 当前那一问（`null` = 没有）。 */
    val pending: T? get() = payload

    /** 挂上一问 —— 覆盖前一个（同一时刻只该有一问）。 */
    fun set(value: T) {
        payload = value
    }

    /** 收掉（取消 / 答完都要走这里，唯一的归零点）。 */
    fun clear() {
        payload = null
    }
}

/**
 * 顶栏那条**固定带**的高度 —— 带子在顶栏 `bottomContent` 那棵树里自己量，页内容那棵树里读。
 *
 *  为什么要有这条通道：三条带子（「按键绑定」的分段控件 / 「自定义命令」的类型选择器 /
 *  「选择应用」的搜索框）都挂在**顶栏**里 —— 位置、底色、模糊、下沿那条细线全由顶栏那一层
 *  负责（见 `PageHeader` 的 `bottomContent`），而页内容顶上那个等高的占位 Spacer 在**另一棵树**
 *  里，两边只有走页面级状态这一条路能对齐。
 *
 *  一页一份，**不共用**：页面转场期间相邻两屏可能同时在组合里，共用一个值只会互相改对方的占位。
 *
 *  首帧还没量到时是 0（占位少一截），下一帧自纠 —— 不要为此在带子里写死高度：
 *  带子高度随字号与语言变过（[report] 进来的就是实测值）。
 */
internal class BandHeight(
    initialPx: Int = 0,
    /**
     * 量到之后回写一份（按页缓存，见 `PageChrome.headerHeights`）。
     *
     *  为什么需要它：页面出栈再回来时这一份状态是**重新建**的，起点回到 0 就只能按兜底常量
     *  排版一帧，而实测值往往与那个常量差几个 dp —— 真机表现就是「从子页退回，内容整体上移
     *  一点点」。有缓存就从上次量到的值起步。
     */
    private val onReport: (Int) -> Unit = {},
) {
    private val px = mutableStateOf(initialPx)

    /** 带子那一侧：把 `Modifier.onSizeChanged` 报来的高度原样交进来。 */
    fun report(heightPx: Int) {
        px.value = heightPx
        onReport(heightPx)
    }

    /** 页内容那一侧：读成 dp —— 组合期读，跟着测量结果重组。 */
    @Composable
    fun dp(): Dp = with(LocalDensity.current) { px.value.toDp() }
}

/**
 * 上面那份 [BandHeight] 的**按页分档** —— 一页一份，第一次用到时现建。
 *
 *  为什么是一张表而不是每页一个字段：带子是「页面自带的一样东西」，每加一页就得往页面对象上
 *  挂一个新字段，而那些字段唯一的差别就是名字（曾经有七个，其中一个还没人读）。按 `Screen`
 *  索引之后，「这一页的带子」只有一种取法（`bands[screen]`），加页面不必再动页面对象。
 *
 *  **仍然不共用**：同一个 `Screen` 一个实例，转场期间相邻两页各拿各的，不会互相改占位。
 */
internal class BandHeights {
    private val heights = HashMap<Screen, BandHeight>()

    /** 这一页的带子（第一次问时现建一份）。 */
    operator fun get(screen: Screen): BandHeight = heights.getOrPut(screen) { BandHeight() }
}
