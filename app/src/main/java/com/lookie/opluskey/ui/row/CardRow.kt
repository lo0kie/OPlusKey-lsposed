package com.lookie.opluskey.ui.row

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.lookie.opluskey.ui.feedback.DisabledHint
import com.lookie.opluskey.ui.feedback.LocalTick
import com.lookie.opluskey.ui.kit.rememberRowIconColor
import com.lookie.opluskey.ui.model.icon.DrawnIcons
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.model.page.CARD_CORNER
import com.lookie.opluskey.ui.model.page.PAGE_MARGIN
import com.lookie.opluskey.ui.model.page.ROW_END_ICON_SIZE
import com.lookie.opluskey.ui.model.page.ROW_START_ICON_GAP
import com.lookie.opluskey.ui.model.page.ROW_TITLE_INSET
import com.lookie.opluskey.ui.model.theme.COLOR_TRANSITION_SPEC
import com.lookie.opluskey.ui.model.theme.EASING_EMPHASIZED_DECEL
import com.lookie.opluskey.ui.model.theme.VISIBILITY_ENTER
import com.lookie.opluskey.ui.model.theme.VISIBILITY_ENTER_MS
import com.lookie.opluskey.ui.model.theme.VISIBILITY_EXIT
import com.lookie.opluskey.ui.model.theme.VISIBILITY_EXIT_MS
import com.lookie.opluskey.ui.style.AnimatedColumn
import com.lookie.opluskey.ui.style.AppDivider
import com.lookie.opluskey.ui.style.AppHeavyDivider
import com.lookie.opluskey.ui.style.LocalMonetColors
import io.github.lyxnx.compose.ui.tablericons.TablerIcons
import io.github.lyxnx.compose.ui.tablericons.filled.CircleCheck
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.BasicComponentColors
import io.github.suqi8.coui.kmp.basic.BasicComponentDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardColors
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.basic.CardListPosition
import io.github.suqi8.coui.kmp.basic.DividerDefaults
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.cardListPositionOf
import io.github.suqi8.coui.kmp.squircle.addSquircleRect
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// 设置页那种「一张卡里一列行」的列表 —— 项目自己的一份实现（`CardRow` 是行，`CardList` 是那张卡）。
//
// 替掉的是之前每处都要写的三件胶水：
//   1. 先数一遍这张卡有几行（`rows = BASE + if (extra) 1 else 0`）；
//   2. 给每一行算「我是首行 / 中间 / 末行」（`cardListPositionOf(index, rows)`）；
//   3. 在每两行之间手动插一条 `HorizontalDivider`（还得自己补 `DividerDefaults.CardInset`）。
// 三件事其实全是**列表本身**知道的：它遍历的时候手里就有 `index` 与 `size`。
// 收进来之后调用点只写「这一张卡有哪几行」，行数、位置、分隔线一概不碰；
// 条件行也就自然正确 —— 用 `buildList { if (…) add(…) }` 组出来那份清单就是真相。

/**
 * 一张卡里的**一行**。
 *
 *  三种形态覆盖了现有各页：普通行（跳转 / 打开菜单 / 触发动作）、开关行、以及「自己是一整行」
 *  的自定义内容（滑块、输入框、可展开段）。网格、步骤行那些不是列表，不进这里。
 */
internal sealed interface CardRow {
    /**
     * 普通行：行首图标 + 标题 + 副标题 + 行尾（箭头 / 自定义内容）。
     *
     * @param summary `null` = 不写副标题
     * @param icon `null` = 这一行整张卡里都不放图标（同卡其余行也别放，否则标题左边缘不齐）
     * @param startIcon 行首那一格**自己画**的东西 —— 应用图标这类不是 `ImageVector` 的图，
     *   或者需要按行自己取色的字形。非空时**优先于** [icon]（两者只需给一个）。
     * @param titleExtra 紧跟在标题右边的内容（「模块 / 系统 / 用户」这类小标签）。
     *   标题长了先缩标题，这一块始终留在行内可见。
     * @param iconTint 行首图标的**指定颜色**（`null` = 跟着启用态走）。
     *   `enabled = false` 时不给就自动用禁用灰 —— 库只给它自己画的东西上色，行首槽位原样渲染。
     * @param danger 行尾 / 标题按危险色画（删除这类）
     * @param arrow 行尾画一枚「进下一页」的箭头
     * @param trailing 行尾自定义内容（与 [arrow] 互斥，实现在这一层只取一个）
     * @param onClick `null` = 不可点（纯展示行），此时也不挂按压反馈
     */
    class Item(
        val title: String,
        /**
         * 这一行前面画**加深带**而不是默认那条细线 —— 「这一组 / 下一组」之间断开时用
         * （与浮层菜单里组间那条同一档）。默认 `false` = 细线。
         */
        val dividerBefore: Boolean = false,
        val summary: String? = null,
        /**
         * 标题最多几行（默认 [ROW_TEXT_MAX_LINES]，超出省略）。
         *
         *  与 [summaryMaxLines] 配套：行高定死的那几页（挑应用）标题也只能占一行 ——
         *  长应用名折到第二行时，整行会被父级高度裁掉，那是靠高度偶然裁出来的版式。
         */
        val titleMaxLines: Int = ROW_TEXT_MAX_LINES,
        /**
         * 副标题最多几行（默认 [ROW_TEXT_MAX_LINES]）。
         *
         *  给「这一行的行高是定死的」那种页用：行高只按「一行副标题」算的（图标要整高），
         *  这时副标题**必须写明一行** —— 写 3 行再指望父级高度把它裁掉，等于把版式押在
         *  「容器刚好不够高」这件偶然上：系统字号一调大，裁的位置就换了。
         */
        val summaryMaxLines: Int = ROW_TEXT_MAX_LINES,
        val icon: ImageVector? = null,
        /**
         * 「减少界面图标」开着时，这一行**仍然画**行首那颗字形。
         *
         *  给「图标就是这一行的身份」的那种列：候选抽屉（这一步是什么动作）—— 收掉之后
         *  只剩一串字，扫不起来。默认 `false`（跟着那一档一起收）。
         */
        val keepIcon: Boolean = false,
        /** 行首那一格自己画（见 KDoc）；非空时优先于 [icon]。 */
        val startIcon: (@Composable () -> Unit)? = null,
        /** 紧跟标题右边的内容（见 KDoc）；`null` = 没有。 */
        val titleExtra: (@Composable () -> Unit)? = null,
        /**
         * 标题那一块**自己画**；给了就代替 [title] 那颗 `Text`（[titleExtra] 照旧跟在它右边）。
         *
         *  给「一行里要摆**固定几列**」的那种行：组合按键那一列是「键名 和 键名」，
         *  两个键名各占一列、分隔符落在列边界上 —— 一列下来才竖着对齐。
         *  拼成一整串字符串做不到这件事：分隔符会跟着前一个名字的长短走（真机反馈
         *  「单独某个名字过长时全部都没对齐」）。
         *
         *  [title] 仍要给：它是这一行的**文字内容**（无障碍、以及没给这一块时的兜底）。
         */
        val titleContent: (@Composable () -> Unit)? = null,
        val iconTint: Color? = null,
        /**
         * 标题的**非禁用**颜色（`null` = 库默认那档）。
         *
         *  用于「这一行还能点、但内容还不完整」：例如条件表里「未选择条件」那一格 ——
         *  文字压到禁用色，行本身仍可点。真要整行不可用请用 [enabled] = false。
         */
        val titleTint: Color? = null,
        /**
         * 这一行是**当前选中的那一个**（`false` = 不是）。选中就地画一圈内边框（见 [selectedRowRing]）。
         *
         *  为什么放在这里、而不是让调用点自己拼 `Modifier`：这一圈只有一份画法（超椭圆描边 +
         *  向内让 2dp），由 [CardList] 在画行的那一层挂上 —— 调用点碰不到尺寸、颜色、描边宽度，
         *  几个列表的「选中」于是必然长得一样。
         */
        val selected: Boolean = false,
        val enabled: Boolean = true,
        /**
         * 这一行灰着被点一下时**这一行自己的说法**（`null` = 用整页那句，见 [DisabledHint]）。
         *
         *  为什么需要：整页那条说明的是「这一页现在为什么改不了」（链路没通 / 配置只读），
         *  而有些行是**因为它自己这一行的条件不够**才灰的 —— 例如「一颗自定义键都还没收时，
         *  组合按键配不出来」。拿整页那句回答它，等于答了另一个问题。
         *
         *  与 `MenuEntry.Row.disabledHint` 同一个意思、同一套读法；
         *  只在 `enabled = false` 时生效（能点的行不会被问「为什么点不了」）。
         */
        val disabledHint: String? = null,
        /**
         * 点这一行振不振 —— **默认振**（用户口径：能点的行默认就有触觉反馈）。
         *
         *  只有「点了会连着一串动作、或不希望它有反馈」的极少数行才传 `false`；
         *  默认开、个别关，比每处都记得振少一种漏法（原来每处自己在 `onClick` 里调 `tick()`，
         *  漏一处那一行就是「点了没感觉」）。
         */
        val vibrate: Boolean = true,
        val danger: Boolean = false,
        val arrow: Boolean = false,
        val trailing: (@Composable () -> Unit)? = null,
        val onClick: (() -> Unit)? = null,
        /** 挂在这一行根上的修饰符（`preciseClickAnchor` 这类按行定位的东西）。 */
        val modifier: Modifier = Modifier,
        /**
         * 这一行**在列表里的身份**（`null` = 按位次认）。只服务进出场动画。
         *
         *  为什么需要：行的进出场状态（下面 [visible] / [visibleState]）在 [CardList] 里是
         *  **按位次**（`remember(index)`）记的 —— 中间**插进**一行时，新行会落到原来那一行的槽上、
         *  继承它的状态。那份状态的 `currentState` 多半是 `true`（旧行一直在场），于是新行一帧就
         *  满高出现，再「收缩 → 展开」闪一下，看着就是生硬插入（真机口径「一块里加场景，是生硬
         *  插进去的」）。
         *
         *  给了身份之后，状态按「是哪一行」认：新行拿到一份从 `visible` 起步的新状态，进退场
         *  照常播。改动某一行自己的内容会改变这个值（例如条件行拿条件本身当身份）—— 那没关系，
         *  它换出来的新状态从 `visible` 起步，不播动画。
         */
        val rowKey: Any? = null,
        /**
         * 这一行**会不会时有时无**。`null` = 一直在（不参与显隐动画）；
         * 非 `null` = 由这个布尔控制，**连它上面那条细线一起**做进出场——
         * 只藏行会在卡里留一条孤零零的线。
         */
        val visible: Boolean? = null,
        /** 同 [Custom.visibleState]：这一行自带进出场状态时按它播（`visible` 仍用来算行位置）。 */
        val visibleState: MutableTransitionState<Boolean>? = null,
    ) : CardRow

    /**
     * 开关行。
     *
     *  副标题**真假各一句**（由 [CardList] 按 `checked` 取）：开关的两个状态说的是两件事，
     *  一句描述不了。口径与 `SwitchRow` 完全一致，见那边的说明。
     */
    class Switch(
        val title: String,
        /** 副标题（`null` = 这一行不画副标题，只留标题与开关）。 */
        val summaryOn: String? = null,
        val summaryOff: String? = null,
        val icon: ImageVector,
        val checked: Boolean,
        val enabled: Boolean = true,
        /** 同 [Item.keepIcon]：「减少界面图标」开着时这一行仍画行首那颗字形。 */
        val keepIcon: Boolean = false,
        /** 同 [Item.visible]：非 `null` 时这一行（连分隔线）跟着它进出场。 */
        val visible: Boolean? = null,
        /** 同 [Item.vibrate]：默认振，个别关。 */
        val vibrate: Boolean = true,
        /**
         * 这一行灰着被点一下时的说法（`null` = 用整页那句）——
         * 与 [Item.disabledHint] 同一个意思、同一套读法，只在 `enabled = false` 时生效。
         */
        val disabledHint: String? = null,
        val onCheckedChange: (Boolean) -> Unit,
    ) : CardRow

    /**
     * 自己是一整行的那种（滑块 / 输入框 / 可展开段）。
     *
     *  它拿得到自己在卡里的位置（首行 / 中间 / 末行）—— 需要它的行（滑块）自己取，
     *  不需要的（输入框）忽略即可。**调用点不再自己算**。
     */
    class Custom(
        /** 同 [Item.visible]：非 `null` 时这一行（连分隔线）跟着它进出场。 */
        val visible: Boolean? = null,
        /**
         * 这一行**自带**一份进出场状态时按它播（`visible` 仍用来算行位置）。
         *
         *  给「行的展开 / 收缩规格是这一页单独调的」那种用（自定义命令的步骤行）：
         *  用布尔重播一遍会把它自己的规格换掉。
         */
        val visibleState: MutableTransitionState<Boolean>? = null,
        val content: @Composable (CardListPosition) -> Unit,
    ) : CardRow
}

/** 跨过一行时，那一排让开 / 归位的时长。 */
private const val REORDER_SHIFT_MS = 150

/** 松手后被拖行从手指位置滑进落点槽位的时长（滑完才换数据）。 */
private const val REORDER_SETTLE_MS = 160

/**
 * 可拖的卡里所有行统一的最小高度。
 *
 *  COUI 的首 / 尾行把最小高度再抬 2dp（`CardListPosition` 的 `HeadOrTailPadding`，组件文档写的是
 *  「首 / 尾行有圆角边缘上 2dp 的首 / 尾内边距」），行高于是随位置变。拖动期间行不换位、量到的
 *  高度是稳定的；但**落账那一帧**数据换序、行换到新槽位，落进首 / 尾的行会矮 / 高 2dp，与
 *  拖动时摆好的位置差一截。可拖的卡里把最小高度统一抬到「最小高度 + 2dp」，首 / 尾那一档就
 *  落在同一档里，换序前后行高一致。
 */
private val REORDER_ROW_MIN_HEIGHT = BasicComponentDefaults.MinHeight + 2.dp

/**
 * 长按拖动排序（可选）—— 给了它，[CardList] 的行就能长按拖动换顺序。
 *
 *  只加在「整张卡的行可以换顺序」的地方（多条命令的步骤、系统场景的条件行）；其余卡片不传，
 *  走的还是原来那条 `Column` 直排，零行为变化。
 *
 * @param onSettle 把第 from 行挪到第 to 行 —— 调用方**必须同步改数据顺序**。调用时机是松手后的
 *  收尾动画播完那一刻：被拖行已经滑到落点槽位上，这里换数据正好和它当前位置重合
 * @param enabled `false` = 这一帧不许起拖（行正在退场 / 页面只读）
 * @param onMove 跨过相邻一行时回调（留作振动之类的反馈）
 * @param fixedTail 末尾这几行**不参与拖动**（如条件卡末尾的「添加场景」）：它们仍在同一张卡里、
 *   排在可拖区之后。`rows.size - fixedTail` 才是可以换顺序的那一段。
 */
internal class CardListReorder(
    val onSettle: (fromIndex: Int, toIndex: Int) -> Unit,
    val enabled: Boolean = true,
    val onMove: () -> Unit = {},
    val fixedTail: Int = 0,
)

/**
 * 一列行组成的卡片。
 *
 *  左右与网格同一档 [PAGE_MARGIN]（卡片自己的外边距），行间的细线与首尾的额外内边距由这一层统一给。
 *
 * @param rows 这张卡有哪几行 —— 条件行用 `buildList` 组，**行数不用自己数**
 */
@Composable
internal fun CardList(
    rows: List<CardRow>,
    modifier: Modifier = Modifier,
    /** 卡片左右的外边距。默认与页面同一档 [PAGE_MARGIN]；已经在带边距的容器里时传 `0.dp`。 */
    margin: Dp = PAGE_MARGIN,
    /**
     * 这张卡的颜色。`null` = 库默认（`surfaceContainer`，与页面上各卡片同一档）。
     *
     *  给「卡片的宿主不是页面底色」那种容器用：底色比页面高一档时，卡片要再高一档 ——
     *  否则面与卡片同色，卡的边界就没了。加到哪一档由调用点按自己的底色定，这里不预设。
     */
    colors: CardColors? = null,
    /** 长按拖动排序；`null` = 这张卡的行顺序固定。 */
    reorder: CardListReorder? = null,
) {
    //  卡片底色只算一次：拖起来的那一行要拿它当自己的底，否则跟手时和下面的行叠字。
    val cardColors = colors ?: CardDefaults.defaultColors()
    Card(
        modifier = modifier.fillMaxWidth().padding(horizontal = margin),
        cornerRadius = CARD_CORNER,
        colors = cardColors,
    ) {
        //  **行序按「这一行此刻还在（或正赶来）」算** —— 既不是 `rows.size`，也不是 `visible`
        //  一变就让位。两个边界各自对应一种真机上能看出来的毛病：
        //   · 按 `rows.size` 算：末行藏起来时上面那行还是 Middle —— 少掉 Tail 那一档的内缩与圆角，
        //     看着像卡片缺了一个角（真机上一张行数会变少的卡就是这么看出来的）；
        //   · 让位时机对不上：这一档内缩在换档那一帧整体挪到另一行身上，谁在它下面谁就被顶一下。
        //     退场行让位太早 ⇒ 还在收缩的行先被顶下去；进场行算得太晚 ⇒ 它自己先在低一档的位置
        //     出现、长完再弹回原位。
        //  所以判据是 `currentState || targetState`：**退场要播完才让位，进场从第一帧就算在场**。
        //  两个方向换档都是净零 —— 多出来 / 少掉的那一档落在卡片的边上，那儿没有别的内容。
        val states = arrayOfNulls<MutableTransitionState<Boolean>>(rows.size)
        rows.forEachIndexed { index, row ->
            val visible = row.visible()
            //  状态按「位次 + 这一行的身份」认（身份见 [CardRow.Item.rowKey]）：只按位次的话，
            //  中间**插进**一行会继承原槽那份状态（多半是「一直在场」），新行满高出现一帧、
            //  再收缩再展开 —— 看着像生硬插入。
            val state = remember(index, row.identity) { MutableTransitionState(visible ?: true) }
            //  自带状态的行走它自己那一份（见下面 `ownState`），这里只接管由 `visible` 驱动的行
            if (visible != null && row.explicitState() == null) {
                state.targetState = visible
                states[index] = state
            }
        }
        val shown =
            rows.indices.filter { index ->
                //  自带状态的那几行（步骤行）仍按 `visible` 算：它们的状态从 `false` 起步、
                //  一插进来就要算在场（见 `CommandSteps`），与这里的判据是同一个意思。
                val state = states[index]
                if (state != null) state.currentState || state.targetState else rows[index].visible() != false
            }
        //  行间那条细线的左起点：这张卡的行首有没有图标那一列 —— 有就缩进到**标题左缘**
        //  （[ROW_TITLE_INSET]），没有就与卡片自己的内边距对齐，别凭空让出一格。
        //  「减少界面图标」开着时这一列可能整列都不画（`keepIcon` 那几行除外）：
        //  线也要跟着回到卡片内边距，否则左边会多出一段悬空的缩进。
        val reduceIcons = LocalReduceRowIcons.current
        val hasIconColumn = rows.any { it.drawsStartIcon(reduceIcons) }
        val positionOf =
            shown.withIndex().associate { (order, index) -> index to cardListPositionOf(order, shown.size) }
        if (reorder == null) {
            rows.forEachIndexed { index, row ->
                CardListDivider(row = row, index = index, shown = shown, hasIconColumn = hasIconColumn)
                CardListRow(
                    row = row,
                    //  已经彻底藏好、但这一帧还挂在组合里的行（退场刚播完那一刻）取
                    //  [CardListPosition.Middle]：它一高都没有，也不该再去争首 / 末那一档内缩。
                    position = positionOf[index] ?: CardListPosition.Middle,
                    state = states[index],
                )
            }
        } else {
            //  长按整行起拖，落点与让位自己算 —— 不用第三方拖动库。
            //
            //  为什么自己写：库按「行尺寸 + 行距」算让位位移，前提是每行等高；而这里的行高
            //  随内容变（一行 / 两行标题），首 / 尾行还会多 2dp 最小高度（COUI 的
            //  `CardListPosition`）。行高只要不一致，换序后的落点就与库算的差一截，松手才归位。
            //  自己实现直接量**每一行的真实槽位顶边与高度**，按它们算落点、让位与收尾位移。
            //
            //  几何：行在布局里的位置不随拖动变（位移画在 `graphicsLayer` 上），所以
            //  `onGloballyPositioned` 记下的槽位顶边 / 高度在拖动期间是稳定的。
            //
            //  手法：被拖行**跟手指走**（位移 = 手指位置 - 起手位置），其余行走让位动画；
            //  松手后它先滑到落点槽位，滑完那一帧才换数据 —— 换数据时它已经在最终位置上。
            //
            //  分隔线仍是卡片的（见 `CardListDivider`）：行位移、线不动。
            //
            //  末尾的固定行（`fixedTail`）不进可拖区：它们画在后面，不跟着位移，
            //  也不会被拖起来 —— 例如条件卡末尾那颗「添加场景」。
            val movableCount = (rows.size - reorder.fixedTail).coerceIn(0, rows.size)
            val slotTops = remember { mutableMapOf<Int, Int>() }
            val slotHeights = remember { mutableMapOf<Int, Int>() }

            var draggedIndex by remember { mutableStateOf<Int?>(null) }
            //  起手那一刻手指落在行内多深：跟手位移 = 手指纵坐标 - 这一格 - 行原来的顶边。
            var grabOffset by remember { mutableFloatStateOf(0f) }
            //  手指在卡片坐标系里的纵坐标（起拖时由行顶边 + 行内触点换算出来）。
            var fingerY by remember { mutableFloatStateOf(0f) }
            var targetIndex by remember { mutableIntStateOf(0) }
            //  落点落账时抬一版：让每一行的位移动画**就地归零**（见 `shiftAnim` 的 `remember` 键）。
            var dragSession by remember { mutableIntStateOf(0) }
            //  松手后的收尾：被拖行正从手指位置滑向落点槽位。这一段里数据还没换 —— 滑到位那
            //  一帧才换，换完两边位置刚好重合，所以看不见任何一次跳动。
            var settling by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            //  长按判成拖动的这一刻振一下 —— 走页面那条通用振动通道（[LocalTick]，
            //  与可点行同一份判据：系统静音 / 触感开关都由它决定），不另起一套。
            val tick = LocalTick.current

            /** 第 [index] 行此刻该让位多少（px）：被拖那一行走过的行，按它的高度让开。 */
            fun shiftOf(index: Int): Float {
                val from = draggedIndex ?: return 0f
                if (index == from) return 0f
                val height = (slotHeights[from] ?: 0).toFloat()
                return when {
                    from < targetIndex && index in (from + 1)..targetIndex -> -height
                    from > targetIndex && index in targetIndex until from -> height
                    else -> 0f
                }
            }

            /**
             * 手指落在第几行（按各行的**槽位中心**算，被拖行自己不算）。
             *
             *  拿的是手指的绝对纵坐标：跟手的位移是「手指位置 - 起手位置」，跟手那一行自己的
             *  投影中心与手指同步移动，两者算出来的是同一件事，直接用手指更少一层换算。
             */
            fun targetOf(
                from: Int,
                finger: Float,
            ): Int {
                var count = 0
                for (index in 0 until movableCount) {
                    if (index == from) continue
                    val top = slotTops[index] ?: continue
                    val height = (slotHeights[index] ?: 0).toFloat()
                    if (top + height / 2f < finger) count++
                }
                return count.coerceIn(0, movableCount - 1)
            }

            /**
             * 落点处被拖行的位移：换序之后它在布局里的顶边减去原来的顶边。
             *
             *  换序用的是「取出再插到第 to 位」（与调用的 `moveStep` / `moveBranchCondition`
             *  同一口径）：往下拖时它落在**原来第 to 行之后**，前面的行是 `0..to` 去掉自己，
             *  所以顶边 = 第 to 行的下沿 - 自己的高度；往上拖时前面是 `0..to-1`，就是第 to 行的顶边。
             */
            fun settleTranslation(
                from: Int,
                to: Int,
            ): Float {
                val fromTop = slotTops[from] ?: return 0f
                val toTop = slotTops[to] ?: return 0f
                val fromHeight = slotHeights[from] ?: 0
                val toHeight = slotHeights[to] ?: 0
                val newTop = if (to > from) toTop + toHeight - fromHeight else toTop
                return (newTop - fromTop).toFloat()
            }

            /**
             * 被拖行此刻跟手的位移：手指纵坐标减掉起手时在行内的位置，再减掉它原来的顶边。
             *
             *  拖动期间**不走动画**，位移直接等于这个值 —— 跟手就是跟手，中间隔一层 `Animatable`
             *  只会让「手指到了、行没到」，看着像拖不动。
             */
            fun followTranslation(index: Int): Float = fingerY - grabOffset - (slotTops[index] ?: 0)

            /**
             * 松手：先让被拖行从手指位置滑进落点槽位，滑完那一帧再换数据并把位移归零。
             *
             *  两件事**必须在同一帧**发生：滑到位时它的位置就是换序后它的位置，所以换数据那一帧
             *  什么都不动。先换数据再补动画会「先弹回原位、再滑过去」；只滑不换则会停在半路。
             *
             *  动画的是**指尖这个变量本身**，行的位移始终按它算 —— 换成另一个「收尾位移」状态去画，
             *  那一帧它还没被赋初值、会先按 0 画出原始顺序，就是松手时闪一下的来源。
             *
             *  取消（滚动手势抢走 / 页面切走）按「回原位」收尾，不写数据。
             */
            fun release(commit: Boolean) {
                val from = draggedIndex ?: return
                if (settling) return
                val to = targetIndex
                val move = commit && to != from
                val fromTop = slotTops[from] ?: 0
                //  滑到位之后指尖该在哪：反解 `followTranslation` —— 位移取落点位移，补上起手位置与行顶边。
                val restFingerY = (if (move) settleTranslation(from, to) else 0f) + grabOffset + fromTop
                settling = true
                scope.launch {
                    animate(fingerY, restFingerY, animationSpec = tween(REORDER_SETTLE_MS)) { value, _ ->
                        fingerY = value
                    }
                    if (move) reorder.onSettle(from, to)
                    draggedIndex = null
                    settling = false
                    fingerY = 0f
                    grabOffset = 0f
                    targetIndex = 0
                    dragSession++
                }
            }

            for (index in 0 until movableCount) {
                val row = rows[index]
                //  可拖的卡里线不占高度（见 `CardListDivider` 的 `overlay`）：行首尾相接，
                //  让位位移按真实高度算，落点不会有零头。
                CardListDivider(
                    row = row,
                    index = index,
                    shown = shown,
                    hasIconColumn = hasIconColumn,
                    overlay = true,
                )
                key(row.identity ?: index) {
                    //  让位动画：`remember(dragSession)` 让落账那一帧**直接归零**而不是再动画一次
                    //  （那时行已经换到新槽位，再补一段位移就成了二次移动）。
                    val shiftAnim = remember(dragSession) { Animatable(0f) }
                    val shiftTarget = shiftOf(index)
                    LaunchedEffect(shiftTarget, dragSession) {
                        shiftAnim.animateTo(shiftTarget, tween(REORDER_SHIFT_MS))
                    }
                    val lifted = draggedIndex == index
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { coordinates ->
                                val top = coordinates.positionInParent().y.roundToInt()
                                val height = coordinates.size.height
                                if (slotTops[index] != top || slotHeights[index] != height) {
                                    slotTops[index] = top
                                    slotHeights[index] = height
                                }
                            }.graphicsLayer {
                                translationY = if (lifted) followTranslation(index) else shiftAnim.value
                                //  抬起来的那一行加一点阴影与缩放，跟手时读得出「它被拿起来了」
                                if (lifted) {
                                    scaleX = 1.02f
                                    scaleY = 1.02f
                                    shadowElevation = 12.dp.toPx()
                                }
                            }
                            //  拿起来的那一行铺一层卡片底色：跟手时会压在别的行上，不铺底就叠字。
                            //  **必须排在 `graphicsLayer` 之后**：链上它右边的部分才进这个图层，
                            //  排在前面画出来的是一块不跟手、也不缩放的死矩形，正好盖住让位上来的那行。
                            .background(if (lifted) cardColors.color else Color.Transparent)
                            .zIndex(if (lifted) 1f else 0f)
                            .pointerInput(index, reorder.enabled) {
                                if (!reorder.enabled) return@pointerInput
                                detectDragGesturesAfterLongPress(
                                    onDragStart = start@{ start ->
                                        //  收尾动画没播完之前不起新的拖：那时数据还没换，
                                        //  再抓一行会把两套位移搅在一起。
                                        if (draggedIndex != null || settling) return@start
                                        draggedIndex = index
                                        grabOffset = start.y
                                        fingerY = (slotTops[index] ?: 0) + start.y
                                        targetIndex = index
                                        tick()
                                    },
                                    onDrag = { change, amount ->
                                        if (draggedIndex == index) {
                                            change.consume()
                                            fingerY += amount.y
                                            val next = targetOf(index, fingerY)
                                            if (next != targetIndex) {
                                                targetIndex = next
                                                reorder.onMove()
                                            }
                                        }
                                    },
                                    onDragEnd = {
                                        release(commit = true)
                                    },
                                    onDragCancel = {
                                        release(commit = false)
                                    },
                                )
                            },
                    ) {
                        CardListRow(
                            row = row,
                            position = positionOf[index] ?: CardListPosition.Middle,
                            state = states[index],
                            minHeight = REORDER_ROW_MIN_HEIGHT,
                        )
                    }
                }
            }
            //  固定尾行：同一张卡、同样的分隔线与圆角，只是不参与拖动。
            rows.drop(movableCount).forEachIndexed { offset, row ->
                val index = movableCount + offset
                CardListDivider(row = row, index = index, shown = shown, hasIconColumn = hasIconColumn)
                CardListRow(
                    row = row,
                    position = positionOf[index] ?: CardListPosition.Middle,
                    state = states[index],
                    minHeight = REORDER_ROW_MIN_HEIGHT,
                )
            }
        }
    }
}

/**
 * 卡片自己画的那条分隔线 —— 在**两行之间**，不归任何一行。
 *
 *  画在行的外面（`CardList` 的 Column 里）：拖动时库给行加的是整块位移，线在行外就留在
 *  槽位上，不会跟着被拖走，拖动期间也不必再把线藏起来。
 *
 *  归属仍跟着**下面那一行**：首行之上不画线、行进出场时线跟着收放 —— 判据与那一行自己
 *  的可见性同源（[CardRow.visible] / 自带的 `visibleState`），不然会出现「行没了、线还在」。
 *
 *  **「首行」按此刻**还在场的**那几行算**（`shown`），不是按物理位次 `index`：
 *  上面那些行藏起来之后，这一行就是卡片的第一行，再给它画一条线，卡片顶上会多出一根
 *  悬空的细线（真机上「按住组合 → 独立设置」里那根「首键按住时长」就是这样 —— 它前面的
 *  「按键之间的等待」只对等窗口那一档出现）。
 */
@Composable
private fun CardListDivider(
    row: CardRow,
    index: Int,
    shown: List<Int>,
    hasIconColumn: Boolean,
    /**
     * 零高、画在槽位边界上（可拖动的卡用）。
     *
     *  拖动库给让位行算的位移是「行的尺寸 + 行距」，行距读的是 Column 的
     *  `verticalArrangement.spacing`（这里是 0）。线若自己占 1dp 高度、又不在行尺寸里，
     *  让位行就会少走这 1dp —— 松手、状态重建时才落回原位（真机表现「轻微偏差」）。
     *  所以可拖的卡里线不占高度：行与行首尾相接，库的账正好对上，线画在边界上。
     */
    overlay: Boolean = false,
) {
    if (index !in shown || index == shown.firstOrNull()) return
    //  与这一行同一份「还在不在场」的判据：自带状态的行按它的目标态（与行同时起播），
    //  其余按 `visible`（`null` = 一直在）。
    val visible = row.explicitState()?.targetState ?: (row.visible() ?: true)
    if (overlay) {
        //  零高容器把线**放在边界上方**（`wrapContentHeight` 底部对齐、不裁剪）：线压住上一行
        //  的最后一像素，正是分隔线该在的位置；容器本身不占高度。进出场只淡入淡出 ——
        //  高度本来就是 0，没有可展开的量。
        val alpha by animateFloatAsState(
            targetValue = if (visible) 1f else 0f,
            animationSpec = tween(durationMillis = if (visible) VISIBILITY_ENTER_MS else VISIBILITY_EXIT_MS),
            label = "dividerAlpha",
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(0.dp)
                .wrapContentHeight(align = Alignment.Bottom, unbounded = true)
                .alpha(alpha),
        ) {
            DividerLine(row = row, hasIconColumn = hasIconColumn)
        }
    } else {
        AnimatedVisibility(
            visible = visible,
            enter = VISIBILITY_ENTER,
            exit = VISIBILITY_EXIT,
        ) {
            DividerLine(row = row, hasIconColumn = hasIconColumn)
        }
    }
}

/** 一条线本身（细线 / 分组带）—— 颜色与粗细只在 `ui/style/Dividers.kt` 定。 */
@Composable
private fun DividerLine(
    row: CardRow,
    hasIconColumn: Boolean,
) {
    Box {
        if (row.wantsHeavyDivider) {
            AppHeavyDivider()
        } else {
            AppDivider(
                Modifier.padding(
                    start = if (hasIconColumn) ROW_TITLE_INSET else DividerDefaults.CardInset,
                    end = DividerDefaults.CardInset,
                ),
            )
        }
    }
}

/**
 * 卡片里的一行 —— 只有行内容，外面套这一行自己的进出场。分隔线归卡片（见 [CardListDivider]）。
 *
 *  从 [CardList] 的循环里抽出来：直排与「长按拖动」两条路都要画同一行，抽出来才不会
 *  在两条路上各写一遍 `ownState` 那一套。
 */
@Composable
private fun ColumnScope.CardListRow(
    row: CardRow,
    position: CardListPosition,
    state: MutableTransitionState<Boolean>?,
    /** 非空 = 统一抬到这一档最小高度（可拖的卡用，见 [REORDER_ROW_MIN_HEIGHT]）。 */
    minHeight: Dp? = null,
) {
    //  行高**不做过渡**（用户口径：加上之后开关行自己的动画就没了，观感更差，去掉）。
    //  试出来的结论留在这里，免得下次又走一遍：
    //   · 默认 `Alignment.TopStart`：内容按最终高度摆好、只有外框在动
    //     ⇒ 行首图标 / 行尾开关在动画第一帧就跳到最终位置（「瞬移」）；
    //   · 改成 `Alignment.Center` + `clipToBounds()`：控件跟着动了，
    //     但动画途中内容比外框高，上下各被裁掉半个行距，字被切一刀；
    //   · 都不裁剪则收缩时点击波纹画到卡片外面。
    //  根本原因是文本重排不可能逐帧渐变 —— 要么裁字，要么控件瞬移。不值得，去掉。
    val block: @Composable ColumnScope.() -> Unit = {
        if (minHeight == null) {
            RowContent(row, position)
        } else {
            Column(Modifier.fillMaxWidth().heightIn(min = minHeight)) { RowContent(row, position) }
        }
    }
    //  自带状态的行按它播（规格由调用点定），其余按上面那份 `visible` 状态播
    val ownState = row.explicitState()
    when {
        ownState != null -> {
            AnimatedVisibility(
                visibleState = ownState,
                enter = VISIBILITY_ENTER,
                exit = VISIBILITY_EXIT,
            ) {
                block()
            }
        }

        else -> {
            if (state == null) block() else AnimatedColumn(visibleState = state, content = block)
        }
    }
}

/**
 * 这一行会不会画行首那一格（决定分隔线要不要缩进到标题左缘）。
 *
 *  写成**计算属性**而不是 `fun drawsStartIcon()`：这三支（含下面两支）都只是「这一行是什么」的
 *  纯读取，没有副作用也不带参数，属性才是它的自然形态（口径与 `CardRow.Item.visible`
 *  那些字段一致）。
 *
 *  @param reduceIcons 「减少界面图标」开着没有 —— 开着时只有 `keepIcon` 那几行还算有图标列
 */
private fun CardRow.drawsStartIcon(reduceIcons: Boolean): Boolean =
    when (this) {
        is CardRow.Switch -> keepIcon || !reduceIcons

        //  `startIcon`（应用图标那种自己画的）从不受这一档影响
        is CardRow.Item -> startIcon != null || (icon != null && (keepIcon || !reduceIcons))

        is CardRow.Custom -> false
    }

/** 这一行前面要不要画**加深带**（`false` = 默认那条细线）。 */
private val CardRow.wantsHeavyDivider: Boolean
    get() =
        when (this) {
            is CardRow.Item -> dividerBefore
            is CardRow.Switch -> false
            is CardRow.Custom -> false
        }

/** 这一行会不会时有时无（`null` = 一直在）—— 三种行同一条判定。 */
private fun CardRow.visible(): Boolean? =
    when (this) {
        is CardRow.Item -> visible
        is CardRow.Switch -> visible
        is CardRow.Custom -> visible
    }

/** 这一行是不是自带一份进出场状态（步骤行那种，规格由调用点定）；`null` = 由 [CardList] 自己管。 */
private fun CardRow.explicitState(): MutableTransitionState<Boolean>? =
    when (this) {
        is CardRow.Item -> visibleState
        is CardRow.Switch -> null
        is CardRow.Custom -> visibleState
    }

/**
 * 这一行**在列表里的身份**（见 [CardRow.Item.rowKey]）—— 只有条件行给了，
 * 其余行按位次认（`null`），行为与加这一位之前完全一致。
 *
 *  与上面两支同一个理由：纯读取、无参，写成计算属性。
 */
private val CardRow.identity: Any?
    get() =
        when (this) {
            is CardRow.Item -> rowKey
            is CardRow.Switch -> null
            is CardRow.Custom -> null
        }

/** 把一行画出来（位置由列表算好递进来）。 */
@Composable
private fun ColumnScope.RowContent(
    row: CardRow,
    position: CardListPosition,
) {
    when (row) {
        is CardRow.Item -> {
            //  这一行自己带了「为什么灰着」的说法时，就地换掉整页那条（见 [DisabledHint]）。
            //  只有**灰着**才换：能点的行不会被问这个问题。
            val disabledHint = if (row.enabled) null else row.disabledHint
            DisabledHint(disabledHint) { ItemRow(row, position) }
        }

        is CardRow.Switch -> {
            //  与 [CardRow.Item] 同一套：灰着被点时说的那句原因，由行自己带（`null` 用整页那条）
            val disabledHint = if (row.enabled) null else row.disabledHint
            DisabledHint(disabledHint) {
                SwitchRow(
                    title = row.title,
                    summaryOn = row.summaryOn,
                    summaryOff = row.summaryOff,
                    //  「减少界面图标」开着时这一格不画（与普通行同一条，见 [LocalReduceRowIcons]）
                    icon = if (LocalReduceRowIcons.current && !row.keepIcon) null else row.icon,
                    checked = row.checked,
                    position = position,
                    enabled = row.enabled,
                    vibrate = row.vibrate,
                    onCheckedChange = row.onCheckedChange,
                )
            }
        }

        is CardRow.Custom -> {
            row.content(position)
        }
    }
}

/**
 * 普通行 —— 库的 [BasicComponent] 加两样项目口径：行首图标自己上色、行尾箭头自己画。
 *
 *  单独一支只为让 [CardList] 那支短下来；它与 `SwitchRow` 是同级的两条分支。
 */
@Composable
private fun ItemRow(
    row: CardRow.Item,
    position: CardListPosition,
) {
    // 两档色自己管（与整页其余行同一套）：库的箭头图标集与本项目的 Tabler 图标不是一支笔，
    //  而 `startAction` 槽位库不会按 `enabled` 上色 —— 不给就成了「字灰了、图标还亮着」。
    val iconTint by
        rememberRowIconColor(
            enabled = row.enabled,
            icon = row.icon,
            //  行自己指定了颜色（强调色色块那几行）以它为准：那块色就是这一行的身份
            override = row.iconTint,
            label = "CardRowIcon",
        )
    val arrowTint by animateColorAsState(
        targetValue = rowEndIconTint(enabled = row.enabled),
        animationSpec = COLOR_TRANSITION_SPEC,
        label = "CardRowArrow",
    )
    //  标题 / 副标题这一块**自己画**（不用库那两个 `String` 参数）：没有副标题的行要让标题
    //  做一次光学修正（见 [ItemText]），而库那一版把 `Text` 写死在内部、插不进修饰符。
    //  样式逐项照抄库那一版（`headline1` + Medium、副标题 `body2`、两行之间 2dp）。
    val titleColors =
        row.titleTint?.let { BasicComponentColors(color = it, disabledColor = it) }
            ?: BasicComponentDefaults.titleColor()
    val summaryColors = BasicComponentDefaults.summaryColor()
    BasicComponent(
        //  选中那一圈内边框**由这一层挂**：调用点只给 [CardRow.Item.selected]，
        //  画法与尺寸全在这一处（见 [selectedRowRing]）—— 几个列表的选中必须长得一样。
        //  挂在行自己那个 modifier **之后**（内层）：行的定高先量出来，这一圈才量到那个高度。
        modifier = row.modifier.selectedRowRing(row.selected),
        startAction = cardRowStartAction(row, iconTint),
        endActions = {
            //  行尾那一格在「箭头 / 自有控件 / 空」三档之间**就地换控件**（编辑态把箭头换成多选框、
            //  只读时收起箭头都走这里）。同位置换组件**不做淡入淡出**（用户口径：替换动画一律去掉，
            //  内容原地变），箭头与多选框同尺寸 ⇒ 盒宽不变，右侧不会「啪」地换一块，标题也不会被推一下。
            //
            //  **这一格也要知道整行现在能不能点**：箭头那支由本层自己算色，而 `trailing` 是调用方
            //  画的东西 —— 不把状态递下去，行灰着、行尾那颗选择器却还亮着（`RowEndIcon` 读
            //  [LocalRowEnabled] 自己压暗；别的自定义内容想要同一套读它即可，不该由每个调用点各自判）。
            CompositionLocalProvider(LocalRowEnabled provides row.enabled) {
                when {
                    row.trailing != null -> row.trailing.invoke()
                    row.arrow -> RowEndIcon(tint = arrowTint)
                    else -> Unit
                }
            }
        },
        cardListPosition = position,
        enabled = row.enabled,
        //  **点这一行就振一下**（默认行为，见 `LocalTick`）：控件层不认 `SettingsPage`，
        //  振动从页面那条通道下来。`vibrate = false` 的行不叫这一声。
        onClick =
            row.onClick?.let { action ->
                val tick = LocalTick.current
                {
                    if (row.vibrate) tick()
                    action()
                }
            },
    ) {
        ItemText(row, titleColors, summaryColors)
    }
}

/**
 * 行里的两行字 —— 标题，以及（有的话）副标题。
 *
 *  这一块项目自己画：库那版 `BasicComponent` 把两行 `Text` 写在内部，`titleContent` 那种
 *  「一行里摆几列」的布局插不进去。
 *
 *  上下留白由 `AppTextStyles` 那一档 `LineHeightStyle(Center, Trim.Both)` 负责 ——
 *  行盒贴住墨迹，`Column` 排出来本身就是视觉居中的，这里不再补任何偏移。
 */
@Composable
private fun ItemText(
    row: CardRow.Item,
    titleColors: BasicComponentColors,
    summaryColors: BasicComponentColors,
) {
    //  标题 / 副标题两档色同样带过渡：整页闸门一拨、或这一行自己从「待补条件」变成「填好了」时，
    //  行首图标与行尾箭头本来就在渐变（见 [rememberRowIconColor] 与 `arrowTint`）——
    //  文字硬切就成了「图标在淡、字在跳」。
    val titleColor by animateColorAsState(
        targetValue = if (row.enabled) titleColors.color else titleColors.disabledColor,
        animationSpec = COLOR_TRANSITION_SPEC,
        label = "CardRowTitle",
    )
    val summaryColor by animateColorAsState(
        targetValue = if (row.enabled) summaryColors.color else summaryColors.disabledColor,
        animationSpec = COLOR_TRANSITION_SPEC,
        label = "CardRowSummary",
    )
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (row.titleContent != null) {
                //  **整列占满**：自己画的那一块要能按列分宽度（见 [CardRow.Item.titleContent]），
                //  这里就不能按内容宽度收缩。
                Box(Modifier.weight(1f)) { row.titleContent.invoke() }
            } else {
                //  **标题换了就换，不淡**：同一行原地换内容的场合不少（条件行从「未选择场景」
                //  换成真的那一档、动作格从「无操作」换成具体命令），但同位置替换一律不做淡入淡出
                //  （用户口径）—— 一行字淡出淡入反而像「这一行被删掉、又插了一行新的」。
                //  行首那颗字形也不再交叉淡（同上），两处一起换成硬切，行内不会出现「图标在淡、字在跳」。
                RowTitleLine(
                    text = row.title,
                    color = titleColor,
                    modifier = Modifier.weight(1f, fill = false),
                    maxLines = row.titleMaxLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            row.titleExtra?.let {
                Spacer(Modifier.width(ROW_TITLE_EXTRA_GAP))
                it()
            }
        }
        ItemSummary(row, summaryColor)
    }
}

/** 标题与副标题之间那一档 —— 与库的 `MarginBetweenLine` 同一值（2dp）。 */
internal val ROW_LINE_GAP = 2.dp

/**
 * 行内文字的**行数上限** —— 标题与副标题同一个口径：最多 3 行，超出省略号。
 *
 *  不按内容无限撑高：一条命令 / 一串条件说明可以任意长，放开之后一整行会被几行字吃掉半屏，
 *  同一张卡里行高也不再是一个量级。这一档由**行**定，不由调用点定 —— 于是 [CardRow.Item]
 *  没有「标题几行」这种参数。
 */
internal const val ROW_TEXT_MAX_LINES = 3

/** 标题与紧跟其后那一块（小标签）之间那一档 —— 与标签之间的间距同一值（6dp）。 */
private val ROW_TITLE_EXTRA_GAP = 6.dp

/**
 * 选中那一行外面那一圈**内边框** —— 「选择应用」「选择界面」「命令抽屉」与「常用命令」那一段共用。
 *
 * ## 上层能力，下层直调
 *
 *  行内容的各个调用点**不自己拼**这一圈：给 [CardRow.Item.selected] 传 `true` 即可，
 *  [CardList] 在画行的那一层挂上它（见 [ItemRow]）。这样几个调用点的「选中」只有行尾字形与
 *  标题色不同，这一圈必然一模一样 —— 同一种状态在两处长得不一样，用户会以为选中的东西不同。
 *
 * ## 四角必须是**超椭圆**，不能用 `RoundedCornerShape`
 *
 *  COUI 的圆角全是 squircle（卡片 / 按钮 / 弹窗 / 顶栏都是），而 `Modifier.border` 配一个
 *  `RoundedCornerShape` 画出来的是**正圆角**：两者在四角处的曲率不一样，正圆角那一段会伸到
 *  卡片自己的轮廓**外面**，被卡片的裁剪切掉 ⇒ 描边在四个角上断一截（真机反馈「圆角处不完整」）。
 *  所以这一圈用库的 `addSquircleRect` 自己拼路径 —— 形状定义只有库那一份，与卡片是同一族曲线。
 *
 * ## 为什么还要往里让 2dp
 *
 *  贴着边画等于把描边压在卡片的裁剪线上：抗锯齿会吃掉外侧那一半，深色下看着像「线不实」。
 *  让出 [SELECTED_RING_AIR] 之后整圈描边都落在卡片轮廓**里面**，四个角是完整的弧。
 *  半径同时减去这一档，内外两条曲线才同心 —— 不减的话四角又会被顶到轮廓外。
 *
 *  整圈**一律四角全弧**（就是命令抽屉里原来那一份的画法）：行在卡里是首 / 中 / 末行都不分档。
 *  一组卡片里只有两端是圆的，于是中间行的框角比卡片边角内收一点 —— 描边仍在卡片内，不会缺角。
 *
 *  @param selected 没选中时**一个修饰符都不挂** —— 这些列表动辄几百行，绝大多数都没选中，
 *   不必为它们各加一层绘制节点。
 */
@Composable
internal fun Modifier.selectedRowRing(selected: Boolean): Modifier {
    if (!selected) return this
    val color = COUITheme.colorScheme.primary
    val ring =
        with(LocalDensity.current) {
            RingGeometry(
                stroke = SELECTED_RING_WIDTH.toPx(),
                inset = SELECTED_RING_AIR.toPx(),
                radius = (CARD_CORNER - SELECTED_RING_AIR).toPx(),
            )
        }
    return drawWithContent {
        //  `BasicComponent` 自己的底色画在这一层**之前**（真机确认：描边看得见），
        //  所以先让它画完，再把这一圈压在最上面。
        drawContent()
        val width = size.width - ring.inset * 2
        val height = size.height - ring.inset * 2
        if (width <= 0f || height <= 0f) return@drawWithContent
        val path =
            Path().apply {
                addSquircleRect(width = width, height = height, cornerRadius = ring.radius)
            }
        translate(ring.inset, ring.inset) {
            drawPath(path, color, style = Stroke(width = ring.stroke))
        }
    }
}

/** 内边框的三档像素值 —— 每帧要用，先算好（density 变了会重新组合出来）。 */
private class RingGeometry(
    val stroke: Float,
    val inset: Float,
    val radius: Float,
)

/**
 * 选中那一圈内边框的线宽 —— 2dp。
 *
 *  再细一档（1dp）在 2.5x 屏上是 2~3 个像素，与卡片自身的明暗差混在一起看不出来；
 *  再粗就变成「按钮描边」，而这一圈说的是「这一行就是当前这个」，不是「按我」。
 */
private val SELECTED_RING_WIDTH = 2.dp

/** 内边框离卡片边缘那一档 —— 2dp（见 [selectedRowRing] 的「为什么还要往里让」）。 */
private val SELECTED_RING_AIR = 2.dp

/**
 * 这一行**现在能不能点** —— 行尾那类「调用方自己画的」内容从这里取状态。
 *
 *  为什么要有它：`enabled = false` 时，库只给**它自己画的东西**上禁用色（标题 / 副标题 / 开关），
 *  行首图标由本层按 [CardRow.Item.iconTint] 那套算，而 `trailing` 是调用方塞进来的组件 ——
 *  本层既不是它的作者、也不该去猜它的形状。于是把状态递下去，由组件自己决定怎么压暗：
 *  [RowEndIcon] 读它换禁用色，别的自定义内容（文字 / 勾选框）想统一也读它。
 *
 *  默认 `true`：不在行里（或调用方明确要亮色）时不影响任何现有调用点。
 */
internal val LocalRowEnabled = compositionLocalOf { true }

/**
 * 「**减少界面图标**」—— 页面级给一次（`PageContent` 读 `GlobalConfig.reduceIcons`），
 * 行按它决定画不画行首那颗**字形**。
 *
 *  只收字形，不收**内容**：`startIcon`（应用图标那一格自己画的）照旧画 —— 它是这一行的答案，
 *  不是装饰；网格里的图也不在这里（那些是格子本身）。默认 `false`（画），
 *  不在页面里时不影响任何调用点。
 */
internal val LocalReduceRowIcons = compositionLocalOf { false }

/** 手风琴的开合状态 —— 由调用点 `remember` 住（见 [rememberAccordionState]）。 */
internal class AccordionState(
    initiallyExpanded: Boolean = false,
) {
    var expanded by mutableStateOf(initiallyExpanded)
        private set

    fun toggle() {
        expanded = !expanded
    }
}

/** 页面级记住一份开合状态（与页面同寿命，进出子页不重置）。 */
@Composable
internal fun rememberAccordionState(): AccordionState = remember { AccordionState() }

/**
 * 行尾那颗**指示性图标**的颜色 —— 四处共用这一份（`CardRow.Item` 的箭头 / [AccordionChevron] /
 * [RowEndIcon] / `ExpandableRow` 的箭头）。
 *
 *  **默认就是 `onSurfaceVariantActions` 原样**（系数 1.0）：它是「行尾指示图标」这一档的
 *  唯一取色口，想让它比行内文字更弱时改 [rowEndIconDim] 那对常量，不要回到调用点各写一份。
 *
 *  真要压时**乘在它自己那一档 alpha 上，不要写死一个 alpha**：这一格本身就是半透明色
 *  （COUI 给的 `onSurfaceVariantActions`），写成 `copy(alpha = 0.7f)` 反而可能**把它抬高**；
 *  乘在原值上则不管那一档是 1.0 还是 0.5，结果都只会更暗。
 *
 * @param enabled 这一行点不点得动；`false` 走禁用色（那一档已经够淡，不再叠）
 */
@Composable
internal fun rowEndIconTint(enabled: Boolean): Color =
    if (enabled) {
        COUITheme.colorScheme.onSurfaceVariantActions.let { it.copy(alpha = it.alpha * rowEndIconDim()) }
    } else {
        COUITheme.colorScheme.disabledOnSecondaryVariant
    }

/**
 * 行尾指示图标这一档的降幅 —— 两套取色各一只旋钮（判据是 [LocalMonetColors]）。
 *
 *  两个系数现在都是 1.0（= 与原来一样）。要让这一档比行内文字更弱就压低它们：固定色板与
 *  Monet 分开给，因为同一套规则落到动态色上时那一格会显得更亮。
 */
@Composable
private fun rowEndIconDim(): Float = if (LocalMonetColors.current) ROW_END_ICON_DIM_MONET else ROW_END_ICON_DIM

/** 行尾指示图标在原 alpha 上再乘的系数 —— 见 [rowEndIconTint]。**默认 1.0 = 与原来一样**。 */
private const val ROW_END_ICON_DIM = 1.0f

/**
 * Monet 下那一只旋钮 —— 同一档落在动态色上更亮，要压就压低它（见 [rowEndIconDim]）。
 * **默认 1.0 = 与固定色板同一档、也就是原来的样子**。
 */
private const val ROW_END_ICON_DIM_MONET = 1.0f

/**
 * 行尾**文字**那一档的颜色 —— 与 [rowEndIconTint] 同一族，但用次要不透明色、不叠降幅。
 *
 *  图标可以比字更弱（它只是「还有下一层」的指示），字得读得清 —— 两处共用这一份：
 *  [RowEndSummary] 那句当前值、`SliderRow` 行尾那个值。要调这一档就改这里的色源。
 */
@Composable
internal fun rowEndTextTint(enabled: Boolean): Color =
    if (enabled) {
        COUITheme.colorScheme.onSurfaceVariantSummary
    } else {
        COUITheme.colorScheme.disabledOnSecondaryVariant
    }

/**
 * 手风琴**表头行尾那颗箭头** —— 收起朝下、展开转 180°；转动与正文的展开 / 收起同一时长。
 *
 *  它只是指示，不单独挂点击：整行就是命中区（与 [CardRow.Item.onClick] 同一处）。
 */
@Composable
internal fun AccordionChevron(expanded: Boolean) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(VISIBILITY_ENTER_MS, easing = EASING_EMPHASIZED_DECEL),
        label = "AccordionChevron",
    )
    Icon(
        PageIcons.StepDown,
        contentDescription = null,
        modifier = Modifier.rotate(rotation).size(ROW_END_ICON_SIZE),
        tint = rowEndIconTint(enabled = true),
    )
}

/**
 * **手风琴**：一张卡里的「一行表头 + 一组正文行」。点表头整行展开 / 收起，
 * 正文行跟着高度动画进出（走 [CardList] 的 `visible` 那一套：滑下来 / 收回去，连分隔线一起）。
 *
 *  正文行**始终在表里**，只是 `visible` 跟着状态走 —— 不要用 `if (expanded) add(...)`
 *  那样行是直接出现 / 消失的，没有高度过渡。
 *
 * @param state 开合状态（[rememberAccordionState]）
 * @param header 表头那一行；回调里的 `toggle` 由调用点挂到 [CardRow.Item.onClick] 上
 * @param body 正文行 —— 以「现在可不可见」为参数，调用点把它挂到每一行的 `visible` 上
 */
@Composable
internal fun AccordionCard(
    state: AccordionState,
    header: @Composable (expanded: Boolean, toggle: () -> Unit) -> CardRow.Item,
    body: @Composable (visible: Boolean) -> List<CardRow>,
) {
    CardList(rows = listOf(header(state.expanded) { state.toggle() }) + body(state.expanded))
}

/**
 * 行尾那颗**指示性图标**（`trailing` / `endActions` 槽里那一颗）—— 全项目只此一份。
 *
 * ## 为什么收在这里
 *
 *  同一颗图标原来有三份实现：`ui/screen/about/AboutScreen` 的 `RowEndIcon`、
 *  `ui/screen/command/CommandBranches` 的 `SelectorGlyph`、以及首页 / 变量页里各写一遍的
 *  `Icon(…, size(ROW_END_ICON_SIZE), onSurfaceVariantActions)`。三份的差别只在**字形**，
 *  尺寸与颜色一模一样 —— 而尺寸和颜色正是「行尾那一档」的定义，不该由调用点各记一遍。
 *
 *  位置也顺带修正了：原来那份定义在「关于」页里，别的页要么跨页 import、要么自己再抄一份。
 *  行尾槽是 `CardRow` 的东西，图标跟着它走。
 *
 * ## 字形怎么选
 *
 *   · 进**页内下一层**（或跳出去）→ 默认的 `EnterArrow`；
 *   · 点开的是一层**菜单 / 选择器** → `PageIcons.Selector`（读作「点了要选点什么」）；
 *   · 点了**跳外部链接** → `PageIcons.Link`（链接字形比箭头具体）。
 *  只读的行（不给 `onClick`）一律**不给**这颗图标 —— 它说的是「点了有下一站」。
 *
 * ## 尺寸与颜色
 *
 *  [ROW_END_ICON_SIZE]（24dp）+ `onSurfaceVariantActions`：比行首那颗图标弱一档，
 *  它表示「点这一行还有下一层」，不是动作本身。要更强的读法（比如已选中）由调用方自己传
 *  [tint]，**不要**在这里加分支。
 *
 *  **禁用态自动压暗**：整行 `enabled = false` 时换成 `disabledOnSecondaryVariant` —— 这一档
 *  同样不该由调用点各记一遍（原来 `trailing` 槽没人管，「字灰了、行尾那颗还亮着」）。
 *  调用方传了 [tint] 就以它为准（那是「这一行图标本身在表达颜色」的那几处）。
 *
 * @param icon 字形。默认「进入下一层」的箭头
 * @param tint 颜色；`null` = 按整行的启用态取（见上）
 */
@Composable
internal fun RowEndIcon(
    icon: ImageVector = PageIcons.EnterArrow,
    tint: Color? = null,
) {
    val rowEnabled = LocalRowEnabled.current
    val resolved = tint ?: rowEndIconTint(enabled = rowEnabled)
    Icon(
        icon,
        contentDescription = null,
        modifier = Modifier.size(ROW_END_ICON_SIZE),
        tint = resolved,
    )
}

/** 「当前值 + 选择器」两段之间的空隙 —— 与行内其余小间距同档，别把行尾挤成一串。 */
private val ROW_END_SUMMARY_GAP = 6.dp

/**
 * 行尾那一格写成「**当前值** + 行尾图标」—— 主题 / 强调色 / 语言 / 执行时提示这几行用。
 *
 *  这几行回答的是「现在选的是哪一档」：答案贴在右侧、与行尾图标同一组，
 *  读起来是「这一行 → 现在是什么 → 点开还能改」，不必再从标题下面那行副标题抬头找答案。
 *
 *  **文字与图标同一族、字的那一档更亮**：[rowEndTextTint] 给文字、[rowEndIconTint] 给图标 ——
 *  图标只是「还有下一层」的指示，可以更弱；字要读得清。字号仍是 `body2`（与副标题同档）。
 *  整行禁用 / 内容未配时两者一起落到禁用色。
 *
 * @param text 当前值那一句
 * @param icon 行尾那颗图标：弹一层菜单的行用默认的选择器，换页的行传 `EnterArrow`；
 *   `null` = 这一行没有「下一站」（只读的状态行），行尾只留文字
 * @param muted 这一行**内容还没配**（如场景动作的「跟随默认」）—— 文字与图标一起压到禁用色，
 *   行本身仍可点（与 `CardRow.Item.titleTint` 同一档，别用 `enabled = false`）
 * @param modifier 这一格自己那一份 —— 调用点把它套进别的 `Row` 时在这里给 `weight`，
 *   否则长文字会把同一行里后面的控件顶出去
 */
@Composable
internal fun RowEndSummary(
    text: String,
    icon: ImageVector? = PageIcons.Selector,
    muted: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val rowEnabled = LocalRowEnabled.current
    val off = !rowEnabled || muted
    val iconTint = rowEndIconTint(enabled = !off)
    val textTint = rowEndTextTint(enabled = !off)
    Row(
        //  `modifier` 挂在**这一格自己**身上：调用点若把这一行再套进别的 `Row`（手风琴那行
        //  「当前值 + 折叠箭头」就是），限宽得由外层给 `weight`，里面这层只管文字与图标的先后。
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ROW_END_SUMMARY_GAP),
    ) {
        //  **当前值让行尾那颗控件**：`Row` 里不带 `weight` 的子项是按「进来还剩多宽」量的，
        //  不是按「兄弟占完之后」量 —— 所以长值会把图标整个顶出可视区（连省略号都来不及收）。
        //  `fill = false` 只要上限、不撑满：短值仍旧紧贴图标。与 `DisabledStateWithPick` 同一条判据。
        Text(
            text = text,
            modifier = Modifier.weight(1f, fill = false),
            style = COUITheme.textStyles.body2,
            color = textTint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (icon != null) {
            RowEndIcon(icon, tint = iconTint)
        }
    }
}

/**
 * 行尾那一格换成**勾选框**（编辑态）—— 两档都是圆：没勾是手绘的细圆环（[DrawnIcons.PickRing]，
 * 图标库那颗 `circle` 笔画 2.0，压在行尾比实心那档重）、勾上是实心圆带勾（`circle-check-filled`）。
 *
 * ## 为什么不用库的 `Checkbox`
 *
 *  库那颗自带 48dp 触达区、按下去还有一圈涟漪与缩放动画：塞进行尾会把整行撑高，与平时那颗
 *  箭头（[RowEndIcon]，24dp）对不齐 —— 进出编辑态时行高会跳一下。而这几处**整行都是点击区**
 *  （勾选框自己 `onClick = null`），它只需要一个字形，不需要第二个点击目标。
 *
 *  所以走与 [RowEndIcon] 同一格尺寸：箭头与勾选框在行里占同一处，切换时不跳。
 *
 * ## 颜色
 *
 *  勾上是主色（与「选中的那一项」同一个读法）、没勾是次要那档、整页不可写时是禁用色。
 *  字形本身不表达「不可按」，所以禁用要在这里换色 —— 否则那颗勾选框看起来照样能按。
 *
 * @param picked 勾上了没有
 * @param enabled 这一页现在能不能改（整页闸门关着时勾选框跟着压暗）
 */
@Composable
internal fun PickBox(
    picked: Boolean,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Icon(
        if (picked) TablerIcons.Filled.CircleCheck else DrawnIcons.PickRing,
        contentDescription = null,
        modifier = modifier.size(ROW_END_ICON_SIZE),
        tint =
            when {
                !enabled -> COUITheme.colorScheme.disabledOnSecondaryVariant
                picked -> COUITheme.colorScheme.primary
                else -> COUITheme.colorScheme.onSurfaceVariantSummary
            },
    )
}

/**
 * 行内「标题 + 副标题」那两行字 —— 字号 / 字重 / 行距全项目一处。
 *
 *  三处在用：卡片行（[ItemText]）、可展开行（`ExpandableRow`）、滑杆行（`SliderRowTexts`）。
 *  三处原先各自手抄「`headline1` + Medium / `body2` / 2dp」，抄漏一处就是「这一页的标题比
 *  那一页细一点」——那种差 1dp / 少一个字重的走形，对着一页看是看不出来的。
 *
 *  各处的**行为**仍归各处：行数上限、是否跟随内容动画、量不量溢出、要不要 `weight`，
 *  都留给调用点（它们是这一行自己的排版，不是「这一行长什么样」）。
 */
@Composable
internal fun RowTitleLine(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    Text(
        text = text,
        modifier = modifier,
        style = COUITheme.textStyles.headline1,
        fontWeight = FontWeight.Medium,
        color = color,
        maxLines = maxLines,
        overflow = overflow,
    )
}

@Composable
internal fun RowSummaryLine(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
) {
    Text(
        text = text,
        modifier = modifier,
        style = COUITheme.textStyles.body2,
        color = color,
        maxLines = maxLines,
        //  行数不设上限时不需要省略号；设了就是「最多这几行、多的省略」——
        //  这两档在三个调用点上永远成对出现，所以不另开一个参数。
        overflow = if (maxLines == Int.MAX_VALUE) TextOverflow.Clip else TextOverflow.Ellipsis,
        onTextLayout = { result -> onTextLayout?.invoke(result) },
    )
}

/**
 * 副标题那一行（有的话）—— 一整句话，按这一行自己的上限（[CardRow.Item.summaryMaxLines]）折行、
 * 超出省略。
 */
@Composable
internal fun ItemSummary(
    row: CardRow.Item,
    summaryColor: Color,
) {
    val summary = row.summary ?: return
    RowSummaryLine(
        text = summary,
        color = summaryColor,
        modifier = Modifier.padding(top = ROW_LINE_GAP),
        maxLines = row.summaryMaxLines,
    )
}

/**
 * 行首那一格 —— 自己画的（`startIcon`，应用图标那种）优先，否则是 `ImageVector` 那颗。
 *
 *  两者**都要补一档 [ROW_START_ICON_GAP]**：库在 `startAction` 与文字之间只留 8dp，而行内左边距
 *  是 16dp —— 不补的话图标左边看着比右边宽一倍（见那个常量的说明）。两种行首走同一档，
 *  同一张卡里的左缘才对得齐。
 *
 *  「减少界面图标」开着时**只有 `startIcon` 还画**：那一格是内容（应用图标、色块），
 *  通用字形才是可以收掉的装饰（见 [LocalReduceRowIcons]）。
 */
@Composable
internal fun cardRowStartAction(
    row: CardRow.Item,
    iconTint: Color,
): (@Composable () -> Unit)? {
    val startIcon = row.startIcon
    if (startIcon != null) {
        return {
            Box(Modifier.padding(end = ROW_START_ICON_GAP)) { startIcon() }
        }
    }
    val glyph = row.icon ?: return null
    if (LocalReduceRowIcons.current && !row.keepIcon) return null
    return {
        //  字形会随状态换（停用的键换成禁用图标、序号键换成禁用图标那几处）。同位置替换不做
        //  淡入淡出（用户口径）：直接换这颗字形，颜色照旧由状态驱动（[iconTint] 自己走色过渡）。
        Icon(
            glyph,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.padding(end = ROW_START_ICON_GAP),
        )
    }
}
