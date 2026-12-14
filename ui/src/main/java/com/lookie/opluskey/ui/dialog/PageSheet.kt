package com.lookie.opluskey.ui.dialog

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.feedback.DisabledHint
import com.lookie.opluskey.ui.model.page.HEADER_ICON_SIZE
import com.lookie.opluskey.ui.model.page.PAGE_BOTTOM_PADDING
import com.lookie.opluskey.ui.model.page.PAGE_MARGIN
import com.lookie.opluskey.ui.model.page.SCROLLBAR_WIDTH
import com.lookie.opluskey.ui.model.theme.COLOR_TRANSITION_SPEC
import com.lookie.opluskey.ui.model.theme.EASING_EMPHASIZED_DECEL
import com.lookie.opluskey.ui.model.theme.VISIBILITY_ENTER_MS
import com.lookie.opluskey.ui.model.theme.isDarkScheme
import com.lookie.opluskey.ui.row.AppScrollBar
import dev.chrisbanes.haze.hazeSource
import io.github.suqi8.coui.kmp.basic.CardColors
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.SmallTitleDefaults
import io.github.suqi8.coui.kmp.overlay.OverlayBottomSheet
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.overScrollVertical
import kotlinx.coroutines.delay

// 底部抽屉的通用壳 —— 全项目**只有这一份**抽屉骨架。
//
// 这一层只管「抽屉长什么样、怎么进出、怎么滚」，一行业务内容都不认识：面板色、内边距、
// 高度上限、高度过渡、滚动与回弹、返回登记全在这里，调用点只递标题与内容。
//
//  为什么要收：同样的参数块（`show` / 标题 / 面板色 / `insideMargin` / `enableNestedScroll`）
//  加上「登记浮层 + 登记跟手返回」这两行，已经在三处各抄了一遍（步骤选择抽屉、变量的操作抽屉、
//  变量的新建抽屉）—— 其中两处还各抄了一份「暗色下面板抬一档」的配色算法，第三处漏了，
//  暗色下卡片直接透出底下的页面。抄第三遍就是该收的时候（AGENTS.md 一、3 的三次重复原则）。

/**
 * 抽屉面板的最高高度 —— 同一类界面同一档。
 *
 *  原先步骤抽屉写 460、变量抽屉写 480：两个数谁也没比谁更对，只是各自定的。收拢之后取 480
 *  —— 高出那一档全给内容，矮屏上也不会把整页盖死（面板仍按内容长，长了才停在这一档）。
 */
private val SHEET_MAX_HEIGHT = 480.dp

/**
 * 抽屉**上沿**两角的圆角 —— 库默认 20dp，这里与弹窗同档取 24dp。
 *
 *  抽屉从屏幕底边滑出，只有上面两角看得见；与确认 / 起名那套弹窗同一档，页面里几种浮层
 *  的弧才是一致的。底边两角仍是方的（库按「延伸到屏外」画）。
 */
private val SHEET_CORNER = 24.dp

/**
 * 进场定位最多试几次 —— 见 [PageSheet] 的「进场定位」那段。
 *
 *  每次之间隔 [SHEET_POSITION_STEP_MS]，所以这两个数一起是一个**时间上限**（8 × 40 ≈ 320ms）：
 *  要盖住面板滑入 + 内容高度过渡那一整段（[VISIBILITY_ENTER_MS] = 260ms）。
 *  **按帧数算不够**：一帧只有 16ms，5 帧 80ms 就收工，那时面板才滑到一半、视口还在长，
 *  请求被那一刻的小视口夹住 —— 看起来就是「滚了一点又回去了」。
 *  次数封顶是为了窗口一过就彻底不碰，不跟用户自己滚打架。
 */
private const val SHEET_POSITION_ATTEMPTS = 8

/** 两次定位之间隔多久 —— 见 [SHEET_POSITION_ATTEMPTS]。 */
private const val SHEET_POSITION_STEP_MS = 40L

/**
 * 抽屉里小标题（`SectionTitle`）的左右缩进 —— **只补一档**（不比页面里更靠里）。
 *
 *  抽屉的 `insideMargin` 已经给过一档 [PAGE_MARGIN]；小标题再叠上库那份 32dp 就成了两档 + 32 ——
 *  比它管着的行文字靠里一大截，真机上就是「标题比内容还收」。这里只补一档 [PAGE_MARGIN]。
 *
 *  上下留白原样取库那份（[PaddingValues.calculateTopPadding] / `calculateBottomPadding`），
 *  行高与页面里那几处小标题一致。
 *
 *  **抽屉里的小标题一律传它**：两个抽屉各写各的，就会出现「这一层标题贴左、那一层缩进去」。
 */
internal val SHEET_TITLE_MARGIN: PaddingValues =
    with(SmallTitleDefaults.InsideMargin) {
        PaddingValues(
            start = PAGE_MARGIN,
            top = calculateTopPadding(),
            end = PAGE_MARGIN,
            bottom = calculateBottomPadding(),
        )
    }

/**
 * 抽屉内容的「把**已选那一行**滚进视窗」—— 见 [PageSheet] 的「进场定位」那段。
 *
 *  内容里给那一行挂 `Modifier.bringIntoViewRequester(LocalSheetBringIntoView.current)`
 *  即可，打开抽屉时壳会把它滚进视窗；没挂的抽屉什么都不会发生（`null`）。
 */
internal val LocalSheetBringIntoView = compositionLocalOf<BringIntoViewRequester?> { null }

/**
 * 一个底部抽屉。
 *
 * ## 它替你做了哪几件事
 *
 *  · **面板与进出**：底色、圆角、把手、进场 / 退场动画都由 `OverlayBottomSheet` 给，
 *    这里只把 `show` 原样递进去 —— 调用点**不要**再写 `if (!show) return`：
 *    一写就整棵子树消失，退场成了硬切（变量的新建抽屉原先就是这样）。
 *  · **进场定位到已选那一行**：打开的那一下把 [LocalSheetBringIntoView] 那个节点滚进视窗
 *    （见下）。
 *  · **高度过渡**：内容高度跳变时（分组列表 与 搜索结果 与 一张卡）面板跟着一跳很扎眼，
 *    这一层统一挂 [animateContentSize]，时长与缓动与全页其它「动态显隐」同一档。
 *  · **滚动**：内容一律可滚，滚到头在原地做橡皮筋回弹（`nestedScrollToParent = false`
 *    —— 余量往上传的话，滚到底再松手 = 把抽屉拽下去）。
 *  · **底部留白**：[PAGE_BOTTOM_PADDING] 挂在**滚动内容里**：挂到外层是给滚动视口内缩，
 *    视口被压短，最后一行照样被底边吃掉一截。
 *  · **返回**：登记进页面级浮窗表（系统返回先收抽屉、再退页；换页时一起收掉），
 *    并登记「这一退归我、而且要跟手」——后一条少了，返回就只剩一次性收起，
 *    下拉跟手那套预测返回效果会没掉。
 *
 * ## 进场定位为什么要「反复试几次」
 *
 *  抽屉是从屏幕底下滑上来的：打开那一帧面板还在视窗外、滚动视口的高度也还是上一趟的值
 *  （甚至 0）。这时候请求「滚到那一行」，滚动范围算出来是 0，等于没滚。
 *  原先的做法是「等两帧、请求一次」—— 真机上一次都没动过：两帧之后视口/范围仍未定型，
 *  请求被那一刻的范围夹住；而且**只试一次**，夹住就再也没有第二次机会。
 *
 *  所以改成**有界重试**（[SHEET_POSITION_ATTEMPTS] 次，每次隔 [SHEET_POSITION_STEP_MS]）：
 *  「视口已经量到、请求成功、滚动位一动没动」才说明这一行已经可见（或已经滚到头），提前收工；
 *  还在长就再试一次。典型情况是「第一次滚过去、第二次发现已可见」两步就停。
 *  窗口封顶（≈320ms）是为了不让它跟用户自己滚打架 —— 窗口一过就彻底不碰。
 *
 *  只滚**一次**的语义没变：之后用户自己滚，抽屉关掉再开才重新定位。
 *  滚的是「让它可见」而不是「顶到最上面」—— 已选那一行通常就在附近，顶到最上面会把上面
 *  那组小标题也顶出去，反而看不出自己在哪。
 *
 * ## 不滚的顶部那一块
 *
 *  [header] 是**不跟着滚**的部分（步骤抽屉顶上那个过滤框：翻几屏找候选时不该把搜索框滚走）。
 *  它下面才是滚动区。不需要固定内容时不用传。
 *
 * @param show 开着没有 —— 原样递给库，退场动画靠它（别在外面判 true 再调）
 * @param title 抽屉标题（把手下面那一行）
 * @param onDismiss 收起：点外部 / 下拉 / 系统返回 / 换页，四条路都走它
 * @param onDismissFinished 退场动画**播完**时回调（见 `FrostedDialog` 的同名参数）——
 *   要接着开下一层时排在这里，别和 [onDismiss] 同一帧同时切换两层浮窗
 * @param endAction 标题行**右端**那一格（「新建」这类提交键）；`null` = 不占位
 * @param header 顶部不滚的那一块（`null` = 内容直接占满）
 * @param scrollBarModifier 右边那条滚动条的**几何** —— 默认见 [SHEET_SCROLLBAR_DEFAULT]
 *   （贴面板右边缘、宽 [SCROLLBAR_WIDTH]）；某个抽屉要另摆时才由调用点自己给，
 *   宽度也一起给（盒子的宽度就是滚动条那一条的宽度）。
 * @param content 抽屉正文（在滚动区里，自带 [ColumnScope]）
 *
 * ## 为什么参数到 8 个（`@Suppress("LongParameterList")`）
 *
 *  `show` / `title` / `onDismiss` / `onDismissFinished` 是抽屉自己的开关与出口，`endAction` / `header` /
 *  `scrollBarModifier` / `content` 是「这一层抽屉怎么摆」—— 全是行参，与 `NameDialog` /
 *  `IconInputView` 那边同一个理由：拆成 options 对象只会让四个调用点各多一层壳。
 */
@Composable
internal fun SettingsPage.PageSheet(
    show: Boolean,
    title: String,
    onDismiss: () -> Unit,
    onDismissFinished: (() -> Unit)? = null,
    endAction: (@Composable () -> Unit)? = null,
    header: (@Composable () -> Unit)? = null,
    scrollBarModifier: Modifier = SHEET_SCROLLBAR_DEFAULT,
    content: @Composable ColumnScope.() -> Unit,
) {
    overlays.Closer(show = show, onDismiss = onDismiss)
    overlays.BackCapturing(show = show)
    //  进场定位用的那一份 —— 内容里谁挂谁滚（见 [LocalSheetBringIntoView]）。没挂的抽屉
    //  调用 `bringIntoView()` 是空操作（`runCatching` 兜住「requester 没找到父节点」那一下）。
    val bringIntoView = remember { BringIntoViewRequester() }
    //  抽屉自己的滚动位 —— 定位要读它判断「这一下到底滚动了没有」（见下面那段）。
    //  **不按 `show` 重建**：重建的话关闭那一刻内容还在播退场动画，滚动位一归零列表就在
    //  滑下去的半路跳回顶部。归零改成「打开时滚一下」（见下）。
    val scrollState = remember { ScrollState(0) }
    LaunchedEffect(show, scrollState) {
        if (!show) return@LaunchedEffect
        //  每次打开都从顶上开始，再往下定位到已选那一行（不复用上一次的滚动位）
        scrollState.scrollTo(0)
        repeat(SHEET_POSITION_ATTEMPTS) { attempt ->
            //  一段等待：面板还在滑上来、视口高度也还是旧值（见上面那段）
            delay(SHEET_POSITION_STEP_MS)
            val before = scrollState.value
            val error = runCatching { bringIntoView.bringIntoView() }.exceptionOrNull()
            //  **只有第一轮记 W**：内容整段放得下（没有可滚的）或没有行挂 requester 时，
            //  视口一直是 0 ⇒ 这里会跑满 8 轮；每轮一条 W 就是 8 行噪音，把别的判据冲干净。
            //  后面几轮降到 `d`：真要看逐轮位移，log 包里照样有（release 里被编译期消灭）。
            val line =
                "抽屉定位：第 ${attempt + 1} 次 视口=${scrollState.viewportSize} " +
                    "范围=${scrollState.maxValue} 位移=$before→${scrollState.value} " +
                    (error?.let { "抛 $it" } ?: "ok")
            if (attempt == 0) XLog.w(line) else XLog.d(line)
            //  **视口还没量到就必须再试**：那一刻范围一定是 0，请求会被夹成「原地不动」——
            //  这既不是「已可见」也不是「没得滚」，正是原先「一次都没动过」的根因。
            if (scrollState.viewportSize <= 0) return@repeat
            //  视口有了、请求成功、滚动位一动没动 ⇒ 这一行已经可见（或内容根本不用滚）
            if (error == null && scrollState.value == before) return@LaunchedEffect
        }
    }
    //  **抽屉自己也要进磨砂取样层**：它画在 `COUIPopupHost` 里（页面那层之外），不登记的话，
    //  抽屉里弹出来的菜单采到的还是**抽屉底下那一页** —— 菜单上看到的是页面内容，
    //  看上去就像抽屉被穿透了（真机反馈）。
    //  登记进页面那一份（`pageHazeState`）：菜单本来就采样它，多一个源之后
    //  「页面（含抽屉外的部分）+ 抽屉」一起糊，菜单盖到抽屉外沿时也不会缺一块。
    //  时序上页面先登记、抽屉后登记，Haze 按登记顺序叠，抽屉就在页面之上。
    val frostState = chrome.pageHazeState
    OverlayBottomSheet(
        show = show,
        cornerRadius = SHEET_CORNER,
        modifier = frostState?.let { Modifier.hazeSource(it) } ?: Modifier,
        title = title,
        //  标题行右端那一格（右上角）—— 库自己的槽，不从标题里抢位置
        endAction = endAction,
        backgroundColor = sheetSurfaceColor(),
        onDismissRequest = onDismiss,
        //  **不把 `onDismiss` 复用成 `onDismissFinished`**：给同一个回调等于让调用方的关闭回调执行两次
        //  （一次在请求时、一次在退场播完），带副作用的关闭（清草稿、翻页、落盘）会做两遍，
        //  而且第二遍发生在状态已经被改过之后。本层另留一个独立回调，只服务
        //  「收场之后再开下一层」那一种调用点。
        onDismissFinished = onDismissFinished,
        //  **横向内边距全在这一个参数上**（它同时套在把手 / 标题 / 内容上）：收到 [PAGE_MARGIN]
        //  之后标题与行文字的左边线才落在同一条线上。
        insideMargin = DpSize(PAGE_MARGIN, 0.dp),
        //  **内容那一半的边距归我们**（补丁 `0017` 给库加的这一位，默认仍是 `insideMargin`）：
        //  内容区拿到整幅面板宽，于是右边那条滚动条能贴到面板边缘 —— 内边距收进来的话，
        //  条再怎么 `offset` 也只是在自己的盒子里挪，越过内缩线就会被面板裁掉。
        //  标题 / 把手仍吃 [insideMargin]，两边的左边线不受影响。
        contentInsideMargin = DpSize(0.dp, 0.dp),
        //  断掉抽屉对内容滚动的接管：否则「内容滚不动之后的余量」会被当成往下拽抽屉，
        //  滚到底一松手抽屉就没了。硬性 false，不接受调用点覆盖。
        enableNestedScroll = false,
    ) {
        //  把进场定位那一份递给内容（只有内容里的行知道「哪一行是已选的」）
        CompositionLocalProvider(LocalSheetBringIntoView provides bringIntoView) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = SHEET_MAX_HEIGHT)
                    .animateContentSize(tween(VISIBILITY_ENTER_MS, easing = EASING_EMPHASIZED_DECEL)),
            ) {
                //  顶部那块不滚的内容也归我们加边距（`contentInsideMargin` 归零之后，内容区
                //  拿到的是整幅面板宽 —— 见上面那一段）。
                if (header != null) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = PAGE_MARGIN)) { header() }
                }
                //  可滚那块与滚动条叠在同一个盒子里：滚动条贴右侧、与内容同高（`fillMaxHeight`
                //  取的是这个 Box 的高度，而 Box 由内容定 —— 不会长出内容一截）。
                //  **只有真能滚时才画**（`maxValue > 0`）：内容短的抽屉不滚，画一条全长拇指
                //  只会让人以为下面还有东西。
                Box(
                    Modifier
                        .fillMaxWidth()
                        //  `fill = false`：内容短时抽屉跟着内容长（不撑到上限），长了才吃满剩余空间。
                        //  这里必须给 weight 而不是再套一层 `heightIn`：顶部那一块的高度是它自己算的
                        //  （会随字号 / 语言变），写死一个数去减，换语言就溢出。
                        .weight(1f, fill = false),
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            //  左右同一条边距（`contentInsideMargin` 归零之后这两个数是我们自己给的）：
                            //  滚动条那一条**正好落在右边距之外**（盒子就是面板边那 [SCROLLBAR_WIDTH]），
                            //  所以不必再额外让出「滚动条那条道」—— 让了就成了右边比左边多一截。
                            .padding(horizontal = PAGE_MARGIN)
                            .overScrollVertical(nestedScrollToParent = false)
                            .verticalScroll(scrollState)
                            .padding(bottom = PAGE_BOTTOM_PADDING),
                        content = content,
                    )
                    if (scrollState.maxValue > 0) {
                        //  通用那条（`ui/row/AppScrollBar`）：常亮 + 按住滑块走通用振动 + 轨道两端留白。
                        //  **位置由调用点给**（`scrollBarModifier`）：面板内缩各抽屉不一样，
                        //  这一层不再替谁钉死一个数。
                        AppScrollBar(
                            scrollState,
                            Modifier
                                .align(Alignment.CenterEnd)
                                .then(scrollBarModifier)
                                .fillMaxHeight(),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 抽屉那条滚动条的**默认位置** —— 贴面板右边缘，只占 [SCROLLBAR_WIDTH] 那一条。
 *
 *  内容区拿的是**整幅面板宽**（`contentInsideMargin = DpSize(0.dp, 0.dp)`，见上面那段），
 *  所以这里不需要任何 `offset`：盒子右边缘就是面板右边缘，拇指由库自己留 5.5dp
 *  （`ScrollBarDefaults.EndPadding`），既贴边又不会被面板的圆角裁剪削掉。
 *
 *  面板内缩与别处不一样的抽屉由调用点自己传 `scrollBarModifier`。
 */
private val SHEET_SCROLLBAR_DEFAULT = Modifier.width(SCROLLBAR_WIDTH)

/**
 * 抽屉标题行右端那颗**圆键里的图标**边长。
 *
 *  取 20dp 与行尾那几颗图标键同一档（见 `CommandSteps` 的 `STEP_BUTTON_GLYPH_RATIO`）—— 两个位置都是「一颗小图标按钮」，
 *  在真机上不该有两种大小。满格字形（`trash` 这种）也是靠这一档收住的，不靠调用点各写一个数。
 */
private val SHEET_ACTION_ICON = 20.dp

/**
 * 抽屉标题行右端那颗圆键（`PageSheet` 的 `endAction` 里就放它）。
 *
 * ## 它把哪些事收了进来
 *
 *  · **触达区**：与顶栏那几颗同一档（[HEADER_ICON_SIZE]）。库的 `IconButton` 默认是 48dp 的
 *    按压圈，摆在标题行里比标题还高一截 —— 每个调用点自己记得给，迟早漏一个。
 *  · **图标大小**：固定 [SHEET_ACTION_ICON]（不按字形默认的 24dp，满格字形会重一圈）。
 *  · **配色**：可用 `onSurfaceContainer`、破坏性动作 `error`、**禁用压暗**
 *    （`disabledOnSecondaryVariant`），三档之间走 [COLOR_TRANSITION_SPEC] 过渡 ——
 *    库的 `IconButton` 只管文字那一档，图标色得自己算，那件事不该落在调用点上。
 *  · **禁用态与它的说法**：[hint] 非 null 就是「灰着 + 点一下说这句」。灰着不给原因是
 *    用户只会反复点的经典坑，所以这里把「灰」和「为什么灰」做成同一个参数 —— 想禁用它，
 *    就必须说得出理由。
 *
 * @param icon 那颗字形
 * @param description 无障碍描述（图标没有可见文字，这一项是唯一的语义来源）
 * @param onClick 点一下做什么（禁用时不会触发，改由 [DisabledHint] 说一句）
 * @param hint `null` = 能点；非 `null` = 灰着，且被点一下时说这句
 * @param error 破坏性动作（删除这类）—— 用 `error` 上色；`hint` 非 null 时仍优先上灰
 */
@Composable
internal fun SheetAction(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    hint: String? = null,
    error: Boolean = false,
) {
    val scheme = COUITheme.colorScheme
    val enabled = hint == null
    val color by animateColorAsState(
        targetValue =
            when {
                !enabled -> scheme.disabledOnSecondaryVariant
                error -> scheme.error
                else -> scheme.onSurfaceContainer
            },
        animationSpec = COLOR_TRANSITION_SPEC,
        label = "SheetAction",
    )
    DisabledHint(hint) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            minWidth = HEADER_ICON_SIZE,
            minHeight = HEADER_ICON_SIZE,
            cornerRadius = HEADER_ICON_SIZE / 2,
        ) {
            Icon(icon, contentDescription = description, modifier = Modifier.size(SHEET_ACTION_ICON), tint = color)
        }
    }
}

/**
 * 抽屉面板的底色。
 *
 *  页面底色是 `surface`，而 COUI 暗色里 `surface` 与抽屉下面那点缝隙几乎是同一个黑，
 *  面板浮不起来 ⇒ 暗色抬一档到 `surfaceContainer`；浅色仍用页面那个 `surface`
 *  （「配色和页面一样」在浅色下原样成立）。
 *
 *  **必须 `compositeOver` 合一次**：COUI 暗色的层级色是**半透明白**（`surfaceContainer` =
 *  `0x1AFFFFFF`），设计上是叠在页面那层实黑上的。抽屉面板画在独立窗口上，直接把半透明色
 *  交给它就是**真透明** —— 底下的页面会透上来。先按「页面黑底」合出实色，观感与 COUI
 *  原本一致，只是不再透。
 */
@Composable
private fun sheetSurfaceColor(): Color {
    val pageSurface = COUITheme.colorScheme.surface
    return if (COUITheme.colorScheme.isDarkScheme) {
        COUITheme.colorScheme.surfaceContainer.compositeOver(pageSurface)
    } else {
        pageSurface
    }
}

/**
 * 抽屉里**卡片**的颜色 —— 浅色不覆盖（`null` = 库默认，与页面里的卡片同一档）。
 *
 *  暗色下卡片要比面板再亮一档，否则面与卡片同色，卡的边界就没了。底取**页面那层**而不是
 *  抽屉面：那样算出来的色与页面里的卡片**同值**，于是层级是「页面 < 抽屉面 < 卡片」，
 *  卡片还是用户熟悉的那一档。
 *
 *  卡片同样要吃 `compositeOver`（理由见 [sheetSurfaceColor]）：半透明色画在独立窗口上就是真透明。
 *
 *  抽屉里的 `CardList` 一律传它 —— 漏一处就是「暗色下那张卡透出底下的页面」。
 */
@Composable
internal fun sheetCardColors(): CardColors? {
    if (!COUITheme.colorScheme.isDarkScheme) return null
    val pageSurface = COUITheme.colorScheme.surface
    val cardColor = COUITheme.colorScheme.surfaceContainerHigh.compositeOver(pageSurface)
    return CardDefaults.defaultColors(
        color = cardColor,
        pressedColor = COUITheme.colorScheme.surfaceContainerHigh.compositeOver(cardColor),
    )
}
