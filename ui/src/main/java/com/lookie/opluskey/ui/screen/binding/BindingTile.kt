package com.lookie.opluskey.ui.screen.binding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.present.ActionCatalog
import com.lookie.opluskey.ui.Screen
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.chrome.PageScrollColumn
import com.lookie.opluskey.ui.chrome.currentHeaderHeight
import com.lookie.opluskey.ui.kit.TILE_HEIGHT
import com.lookie.opluskey.ui.kit.TILE_SIDE_PADDING
import com.lookie.opluskey.ui.kit.TileFocusRing
import com.lookie.opluskey.ui.kit.rememberRowIconColor
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.model.page.CARD_CORNER
import com.lookie.opluskey.ui.model.page.ROW_ICON_SIZE
import com.lookie.opluskey.ui.model.theme.COLOR_TRANSITION_SPEC
import com.lookie.opluskey.ui.model.theme.VISIBILITY_ENTER
import com.lookie.opluskey.ui.model.theme.VISIBILITY_EXIT
import com.lookie.opluskey.ui.style.AnimatedFade
import com.lookie.opluskey.ui.style.LocalMonetColors
import com.lookie.opluskey.ui.style.appCardColors
import com.lookie.opluskey.ui.style.rowStartIcon
import com.lookie.opluskey.ui.write.BindingTarget
import com.lookie.opluskey.ui.write.openBranchesFor
import io.github.suqi8.coui.kmp.basic.Badge
import io.github.suqi8.coui.kmp.basic.BadgeColors
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.CardListPosition
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.ScrollBehavior
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.COUILayoutGrid
import io.github.suqi8.coui.kmp.utils.PressFeedbackType

/**
 * 网格格子行尾那颗指示器的边长 —— 取 20dp：比行首图标（[ROW_ICON_SIZE] 22dp）再小一档。
 *
 *  格子只有一格宽，行尾那颗是**提示**（「点了还有一层」/「选没选」/「是不是它」），不是内容：与行首同高时
 *  它会和标题抢横向空间（真机反馈「格子行尾的图标偏大」）。行尾那几种指示器（箭头 / 选择器 /
 *  勾选框 / 选中圆点）在同一位置四选一，必须同尺寸，否则格子里的内容会跟着挪。
 *
 *  **不并进行尾箭头 / 选中圈那一档通用尺寸（24dp）**：那一档给首页、选择应用、关于页那些行用，
 *  它们的可用宽度比两列的格子宽得多 —— 这一档只属于网格。
 */
internal val ENTRY_INDICATOR_SIZE = 20.dp

/**
 * 格子内容里**文字到行尾那颗指示器的距离** —— 4dp。
 *
 *  行尾这一段必须是我们说了算：交给 `endActions` 槽位的话，间距由库内部决定（库里没写、
 *  文档也没有），而这一格只有一格宽，改不动就永远调不紧。行首图标仍走 `startAction`，
 *  那一段的间距与这一格原来的观感一致、不动。
 */
private val TRAILING_INDICATOR_GAP = 4.dp

/**
 * Monet 档里「格子小字」那行强调色的透明度 —— 取 0.70。
 *
 *  选中格的标题是实色 `primary`，小字若也取实色就与标题同色（真机反馈「小标题和主标题在
 *  monet 下一样了」）。七成不透明度既留住「有色」，又比标题淡一级 —— 与 COUI 那几档弱化色
 *  （`0x66` = 40%、`0x8A` = 54%）比它更亮，因为它压的是「同一色族的标题」，不是中性底。
 */
private const val MONET_MUTED_ALPHA = 0.70f

/**
 * 动作网格里的一格。
 *
 * @param enabled 首页那个「按键绑定」主开关为关时传 false —— 整格置灰、不吃点击
 */
@Composable
internal fun SettingsPage.ActionTile(
    spec: ActionCatalog.Spec?,
    icon: ImageVector?,
    selected: Boolean,
    focused: Boolean,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /**
     * 标题那一行 —— 默认取 [spec] 的名字。
     *
     *  有调用方给得出「格子」但给不出 `Spec`（「常用命令」那一段的条目是模块自带清单，
     *  不在 `ActionCatalog.ALL` 里），于是这一格改成可传名字 / 可传行尾那一档：
     *  `spec = null` + [title] + [trailingDot] 就能复用同一套卡片，不必再拼第二份。
     */
    title: String = spec?.label.orEmpty(),
    /**
     * 标题下面那行**小字**（空则不画）：内置的「打开应用」格放绑定的应用名、
     * 入口格（系统导航 / 系统按键 / 响铃状态 / 媒体控制）放当前档位，自定义命令那些格子放**命令执行间隔**。
     */
    subtitle: String? = null,
    /**
     * 行尾改画一枚**选中圆点**（默认按 [spec] 的 `clickKind` 画那三种字形）。
     *
     *  「常用命令」那一段的条目是模块自带清单、**不在 `ActionCatalog.ALL` 里**（查不出
     *  `clickKind`，给不出 `Spec`），而这一格要说的只是「就是它」—— 圆点的位置、尺寸、
     *  间距仍由这一格自己排，调用方只给这一位。
     */
    trailingDot: Boolean = false,
    onClick: () -> Unit,
) {
    val scheme = COUITheme.colorScheme
    // 这一档是三态（禁用 / 选中 / 常规）切换，**带过渡** —— 与下面 [tileMutedColor]、
    // 外面那圈 [TileFocusRing]、以及页里其他状态色同一组参数。它同时是 `Card` 的
    // `contentColor`（标题 / 图标那一整片都吃它）⇒ 一次过渡整格同步。
    //
    //  选中那一档取 `primary`（强调色），与行尾指示字形、焦点圈同源 —— 全页「选中」只有这一个色。
    //  **不能改用其他容器前景色**：卡片底是 `cardBackground`，两者不是一对；Monet 下三级色相
    //  还与主色不是一个色族，选中格的标题会变成别的颜色（真机反馈「选中后标题取色不对」）。
    //  两档色（+ 选中那一档）取全项目那一份：禁用优先于选中，选中走 `primary`，
    //  过渡参数统一 —— 不在这一格再抄一遍三档判据。
    val contentColor by rememberRowIconColor(
        enabled = enabled,
        selected = selected,
        label = "TileContent",
    )
    //  标题下面那行**小字**的配色（应用名 / 入口格档位 / 命令间隔），可用/禁用切换带过渡。
    //
    //  **Monet 那一档、且这一格是选中的，才换用强调色**：主题选 Monet 时 COUI 把
    //  `labelSecondaryVariant` 映射到 MD3 的 `onSurfaceVariant`（见库里 `MonetMapping.kt`）——
    //  那是一档「近乎无彩」的灰，整页底色、卡片、边线都被壁纸染过了，只有这行字还是灰的
    //  （真机反馈「格子的小标题没有 monet 配色」）。
    //  **但未选中的格子不能用它**：整片网格里每格的小字都亮着强调色，「强调色」就不再表示
    //  「这一格绑着当前手势」—— 一屏十几格全在喊，选中那格反而看不出来。所以只有选中格取
    //  70% 的强调色，其余仍是 COUI 的 `labelSecondaryVariant`。
    //  **选中格还要比标题弱一档**：标题本身已经是 `primary`，小字若也取实色，两行会一模一样
    //  （真机反馈「小标题和主标题在 monet 下一样了」）—— 同一色族、淡一级，主次仍在。
    //  非 Monet 那几档一律 `labelSecondaryVariant`（`0x66000000` / `0x66FFFFFF`）：那一档是压在
    //  中性底子上标定出来的弱化色，换成强调色会在浅色底上糊成一片蓝。
    val mutedBase =
        if (LocalMonetColors.current && selected) {
            scheme.primary.copy(alpha = MONET_MUTED_ALPHA)
        } else {
            scheme.labelSecondaryVariant
        }
    val tileMutedColor by animateColorAsState(
        targetValue = if (enabled) mutedBase else contentColor,
        animationSpec = COLOR_TRANSITION_SPEC,
        label = "TileMuted",
    )
    // 行尾那颗指示字形（选择器 / 勾选框 / 窗口 + 加号）的配色。
    //
    //  可用那两档照 COUI 的 `RadioButtonDefaults.radioButtonColors()`（选中 `primary`、未选中
    //  `labelTertiary`）。**禁用时不再分选中**：原先选中的那一格用 `disabledPrimary`，
    //  那是一档带主题色的灰蓝 —— 整片网格都灰了，只有它还在「亮着选中的味道」，读起来像
    //  「这一格依旧被选中」，而这一档真正要说的是「这颗键现在不接管」（真机反馈）。
    //  勾选框的**形状**仍在，看得到绑的是哪一格；只是不再用主题色喊。
    val entryIndicatorColor by animateColorAsState(
        targetValue =
            when {
                !enabled -> scheme.disabledSecondaryVariant
                selected -> scheme.primary
                else -> scheme.labelTertiary
            },
        animationSpec = COLOR_TRANSITION_SPEC,
        label = "TileEntryIndicator",
    )
    //  行尾那一格**这一帧到底画不画东西** —— 只有两种是「真的画」：
    //   · 入口格（跳页 / 原地弹菜单）：那颗右箭头 / 选择器**恒在**；
    //   · 其余格：选中了才画那枚勾（「常用命令」那段是圆点），没选中时那一格是空的。
    //
    //  **空着就不占位**：20dp + 4dp 那一格白留着，等于替标题手动设了一道宽度上限 ——
    //  文字明明还有地方，却先在那一线前面被省略号截掉（用户口径「没有行尾图标的格子不用
    //  手动设文字上限，让它自动裁」）。空着时标题用满整格，长了由它自己在格边省略。
    //  代价：同一格切换选中态时，长标题会左右动一点点 —— 那一格本来就只有这一下会变。
    val clickKind = if (trailingDot) null else ActionCatalog.clickKind(requireNotNull(spec))
    val trailingDrawn =
        when (clickKind) {
            null -> selected

            ActionCatalog.ClickKind.PAGE_APP,
            ActionCatalog.ClickKind.MENU,
            -> true

            else -> selected
        }
    //  行尾那一格的边长：不画东西时收到 0（`Box` 仍在，选中那一刻的淡入才不会被打断）。
    val trailingSize = if (trailingDrawn) ENTRY_INDICATOR_SIZE else 0.dp
    //  行首那颗图标：整格的内容色（启用 / 选中 / 禁用三档）与「随机图标配色」那一档合成一个目标。
    //
    //  **随机配色必须也走这里**：它换的是整屏格子的图标色（用户一拨开关，几十颗一起变），
    //  直接拿 `tinted()` 的结果去画就是整片硬切 —— 硬切在这页最扎眼，比任何一档状态色都明显。
    //  三档语义色仍优先：灰 / 主色是这一格「能不能点、选没选中」的说法，随机色只管剩下的常规态。
    //
    //  三档顺序（禁用 > 选中 > 随机色）与卡片行那一处是同一套，所以直接用
    //  [rememberRowIconColor] —— 两处各写一遍时，改一档就漏一档。
    val iconTint by
        rememberRowIconColor(
            enabled = enabled,
            icon = icon,
            selected = selected,
            label = "TileIcon",
        )

    // 外层 `Box` **只为焦点圈**留一个浮层位置（见 [TileFocusRing]）。
    //
    //  这一格只有轻点一个手势：长按不接（库的 `Card` 在 `onLongPress` 为 null 时走
    //  `Modifier.clickable`，不是 `combinedClickable`）。自定义命令那条「进编辑」因此只剩
    //  「已选中时再点一次」一个入口 —— 见网格里 `CustomTile` 的 `onClick`。
    //
    //  主开关为关时 `onClick` 置 null ⇒ 库的 `isClickable` 为 false，整个 `Card` 不可点。
    Box(modifier.height(TILE_HEIGHT)) {
        Card(
            modifier =
                Modifier
                    .fillMaxSize()
                    .focusRequester(focusRequester)
                    //  **必须自己补一个焦点目标**（真机定位）：
                    // 这个版本的 `Modifier.combinedClickable` / `clickable` **不带 focusable** ——
                    // `androidx.compose.foundation.ClickableKt` 里对 `FocusableKt`
                    // 的引用数为 **0**，`AbstractClickableNode` 也只实现
                    // `KeyInputModifierNode`、不是 `FocusTargetModifierNode`。
                    // 后果：格子里没有 FocusTarget ⇒ `FocusRequester.requestFocus()` 找不到目标、
                    // ⇒ 按键事件只发给根节点（`FocusOwnerImpl.dispatchKeyEvent` 在
                    // `findFocusTargetNode()` 为 null 时只走根节点的 key 节点）
                    // ⇒ [BindingList] 那个 `onPreviewKeyEvent` 一次都不会被调用。
                    // 顺序不能反：`focusRequester` 必须在这个焦点目标**之前**（链上更靠外）。
                    .focusTarget(),
            cornerRadius = CARD_CORNER,
            //  三档底色与命令卡、卡片列表同一份（见 [appCardColors]）；这一格的内容色是动画值
            colors = appCardColors(contentColor = contentColor),
            // 按压反馈**只要涟漪**：`showIndication` 让 `clickable` 用
            // `LocalIndication`，与 `BasicComponent` 那个 `clickable` 同一份，
            // 视觉与换之前逐像素一致。`Tint`（底色渐变到 `pressedColor`）显式关掉 ——
            pressFeedbackType = PressFeedbackType.None,
            showIndication = true,
            onClick = if (enabled) onClick else null,
        ) {
            BasicComponent(
                //  **不给 `onClick`**：行内容自己那个 `clickable` 会在 Main 趟
                // 把事件消费掉，外层 `Card` 的 `clickable` 就永远等不到 ——
                // 轻点 / 涟漪**全部**由外层 `Card` 负责。
                //
                //  **行首图标仍走 `startAction`**（间距由库内部给，与这一格原来的观感一致）。
                //  **行尾不用 `endActions`**：那一段库里没写、也不随我们改，而这一格只有一格宽，
                //  行尾那颗离文字多远必须是我们说了算 —— 所以指示器挪进内容里，间距取
                //  [TRAILING_INDICATOR_GAP]。
                startAction = {
                    // 图标列只有这一枚 22dp（尺寸沿用全页的 22dp 纪律，见 ActionIcons 的注释）。
                    //  入口格的行首随档位变，见网格里 `icon = boundMode ?: spec` 那一句。
                    //  「随机图标配色」开着时这一格的行首图标用**它自己那一色**；
                    //  禁用 / 选中两档不上色（灰与主色各自带语义）—— 三档合出来的目标见 [iconTint]。
                    icon?.let {
                        Icon(
                            it,
                            null,
                            Modifier.size(ROW_ICON_SIZE),
                            tint = iconTint,
                        )
                    }
                },
                // 默认 16dp 的内边距在两列的格子里会把标题挤没（见类注释的宽度账）
                insideMargin = PaddingValues(horizontal = TILE_SIDE_PADDING),
                // 格子是独立的卡片，按 COUI 的「卡片组里唯一一行」处理（上下各补 2dp）
                cardListPosition = CardListPosition.Full,
                // `enabled` 只管这一行**内容**的置灰（标题 / 图标 / radio）；
                // 能不能点由外层 `Card` 的两个回调（上面按 `enabled` 置 null）决定
                enabled = enabled,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    //  标题与小字合成一列、占满中间那段 ⇒ 行尾那颗离文字的间距**恒为**
                    //  [TRAILING_INDICATOR_GAP]（原先交给 `endActions` 时，那一段由库决定、改不动）。
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = COUITheme.textStyles.bodyM,
                            fontWeight = FontWeight.Medium,
                            color = contentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        // 只写一行标题时看不出这一格绑的是什么（应用名 / 入口格的档位 / 命令执行间隔），
                        // 这行就是那个值。格子高 52dp、BasicComponent 最小高 48dp：两行（14sp + 12sp）装得下。
                        //  注意：这里**不能**用 [AnimatedFade]（只淡、不动高度）：那样这行字的
                        //  **布局高度是立刻占上的**，上面那行标题会**瞬间**被顶上去 ——
                        //  而要的正是「标题给这行字让位 / 复位」这个**位移本身滑出来**。
                        //  所以走 [VISIBILITY_ENTER] / [VISIBILITY_EXIT]（淡入 + 竖向展开，
                        //  与页里其他显隐同一套规格）：高度从 0 长到满，标题随之平滑上移；
                        //  收起时反向。两行（14sp + 12sp）在 52dp 的格子里装得下，不会溢出。
                        //  **起手就取当前这一档**（`!subtitle.isNullOrBlank()`），不写死 `false`：
                        //  写死的话「首帧 = 没展开」是每次**重新组合**都成立的 —— 翻 tab、从子页回来
                        //  都会把这一格新建一遍，那行小字于是每换一页就重播一次展开（高度 0 → 满，
                        //  标题跟着上下动一下）。取当前值之后，只有小字**真的出现 / 消失**时才播。
                        val subtitleShown = remember { MutableTransitionState(!subtitle.isNullOrBlank()) }
                        subtitleShown.targetState = !subtitle.isNullOrBlank()
                        //  COUI 2 的 `bodyXS` 正好是 12sp（行高约 1.143em）：比 13sp 的 `bodyS` 更小一档，
                        //  又不会像旧主题的 11sp 小字那样发糊；与 14sp 的标题拉开主次。
                        val subtitleStyle = COUITheme.textStyles.bodyXS
                        AnimatedVisibility(
                            visibleState = subtitleShown,
                            enter = VISIBILITY_ENTER,
                            exit = VISIBILITY_EXIT,
                        ) {
                            Text(
                                text = subtitle.orEmpty(),
                                style = subtitleStyle,
                                color = tileMutedColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                // 与标题同一档行高样式（贴墨迹），两行一起落在格的视觉中心
                            )
                        }
                    }
                    Spacer(Modifier.width(if (trailingDrawn) TRAILING_INDICATOR_GAP else 0.dp))
                    //  入口格不再画单选圈（那读作「这一格是一个可选项」），按**点开去哪**分两种字形：
                    //  · 弹一层菜单（系统导航 / 系统按键 / 媒体控制 / 响铃状态 / 应用控制）→ 选择器字形
                    //    （[PageIcons.Selector]：一个框 + 右下角小三角，读作「点了要选点什么」）；
                    //  · 进另一个页面（「应用控制」→ 选择应用）→ **右箭头**（与菜单、列表那几处同一颗）。
                    //  · 第三种（`trailingDot`）是一枚实心圆点，只出现在「常用命令」那一段 ——
                    //    那里要说的是「这一格就是当前绑的」，不是「点了还有一层」。
                    //
                    //  **只问 `clickKind`**：这一格点下去干什么，清单里已经答了。这里再列一遍 token
                    //  的话，弹原地菜单的格子就会被写成右箭头 —— 抽屉那边原先正是这么错的。
                    //  尺寸与配色逐档对齐（[ENTRY_INDICATOR_SIZE] / [entryIndicatorColor]），
                    // 换掉之后占位与观感不变。
                    if (trailingDot) {
                        //  「这一格就是当前绑的」那一枚圆点（「常用命令」那一段用它：那一段的条目
                        //  不在清单里，查不出 `clickKind`）。**只在选中时占位**（见 [trailingDrawn]）：
                        //  未选中的格子行尾是空的，标题因此能用满整格。
                        //
                        //  颜色取整格那个动画值 [contentColor]：选中 `primary`、禁用一档灰 ——
                        //  与标题同源、跟着同一段过渡走，禁用时不会剩下一个还亮着的主题色圆点。
                        Box(
                            modifier = Modifier.size(trailingSize),
                            contentAlignment = Alignment.Center,
                        ) {
                            AnimatedFade(visible = selected) {
                                Badge(
                                    colors =
                                        BadgeColors(
                                            containerColor = contentColor,
                                            contentColor = scheme.onPrimary,
                                            strokeColor = scheme.cardBackground,
                                        ),
                                )
                            }
                        }
                    } else {
                        //  不走圆点就必须给得出 `Spec`：两个参数是同一个契约的两半
                        //  （给不出 `Spec` 的调用方，正是那个传 `trailingDot = true` 的）。
                        when (requireNotNull(clickKind)) {
                            //  换页的入口（「应用控制」→ 挑应用）
                            //  ⇒ 行尾那颗是右箭头（与菜单、列表那几处同一颗）。
                            ActionCatalog.ClickKind.PAGE_APP,
                            -> {
                                Icon(
                                    PageIcons.EnterArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(trailingSize),
                                    tint = entryIndicatorColor,
                                )
                            }

                            //  其余档位那一层是**原地弹**（菜单），不跳页 —— 所以是选择器字形而不是箭头。
                            ActionCatalog.ClickKind.MENU -> {
                                Icon(
                                    PageIcons.Selector,
                                    contentDescription = null,
                                    modifier = Modifier.size(trailingSize),
                                    tint = entryIndicatorColor,
                                )
                            }

                            //  取值格（不是入口格）的选中指示 —— **只有选中时画那一枚带勾方框**，
                            //  未选中时那一格空着（原先画一个空心框，整片网格里每个没选的格子都挂着
                            //  一个空圈，看着像「待办清单」）。
                            //
                            //  **空着就不留那 20dp**（见 [trailingDrawn]）：没选中的格子把这一格
                            //  还给标题，长了由它自己在格边省略。
                            //
                            //  「录屏」那一格也走这里：它点开虽然弹弹窗，但**格子本身就是那个动作**
                            //  （三档只是它的状态），挂选择器字形等于告诉用户「下面还有一层清单」——
                            //  而那一层已经没有了（见 `ActionCatalog.clickKind` 的 `STATE` 档）。
                            else -> {
                                Box(
                                    modifier = Modifier.size(trailingSize),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    //  淡入淡出与旁边那片底色同源
                                    AnimatedFade(visible = selected) {
                                        Icon(
                                            PageIcons.TileChecked,
                                            contentDescription = null,
                                            modifier = Modifier.size(ENTRY_INDICATOR_SIZE),
                                            tint = entryIndicatorColor,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        // 禁用时不画焦点圈（`focused` 可能还是旧值，但整格已经不吃输入了）
        TileFocusRing(focused && enabled)
    }
}

// TileFocusRing 已搬到 ui/row/TileWidgets.kt（与 ActionTile 共用 TILE_HEIGHT / TILE_SIDE_PADDING / 焦点圈逻辑）。

// 「按键绑定」页 —— 一页 = 一个手势档。
//
// 这一页原来是一个 666 行的函数（派生值、焦点账本、方向键派发、两张网格、设置卡、入口菜单全在里面）。
// 现在按「状态 / 格子 / 纵向顺序」分开：
//   · 本文件               —— 参数、三条 effect、滚动骨架；
//   · `BindingGridState.kt` —— 焦点账本 + 点击 / 确认键的派发入口 + 方向键处理器；
//   · `BindingGrids.kt`     —— 内置网格 / 自定义命令网格 / 入口菜单；
//   · `BindingSections.kt`  —— 纵向顺序（哪一段之间该给间距）；
//   · `KeySettingsScreen.kt` —— **按键级**设置那一页（那颗键的全部参数），从顶栏设置键进。
//  三张设置卡（`BindingSettings.kt` / `InstantSingleCard.kt` / `LongRepeatCard.kt`）现在由
//  那一页调用 —— 它们不再挂在本页三个手势 tab 里（调一颗键的手感不该翻三个 tab）。

/** 选择器入口回调（应用控制 / 磁贴）—— 带上「哪一格」与「打开还是结束」，组合键那一页也用这一份。 */
internal data class BindingPickers(
    /** @param stop `false` = 打开应用，`true` = 结束应用（「应用控制」那一层菜单选出来的）。 */
    val onAppControl: (BindingTarget, Boolean) -> Unit,
)

/**
 * 一页手势绑定。
 *
 * @param g 这一页是哪一档手势。
 * @param page 这一页此刻的状态（主开关开着吗、是不是 pager 的当前页）。
 *
 *  pager 会把相邻页一起留在组合里（滑动转场要它），于是三页的 `LaunchedEffect` /
 *  `onPreviewKeyEvent` / 浮层状态全都活着。三样东西必须由它把住：
 *   · 进场请求焦点 —— 否则三页同时 `requestFocus()`，最后请求到的说了算，
 *     真机表现是「翻到第二页，方向键却在动第一页的圈」；
 *   · 入口浮层 —— 上一页开着菜单时翻页，浮层会跟着这一页一起活到下一帧，而它的锚点属于上一页那一格；
 *   · 方向键 / 确认键 —— 非当前页不能吃键，否则按键被它抢先消费掉。
 *
 * @param pickers 选择器入口回调（打开应用 / 控制中心磁贴）。
 * @param scroll 本页的滚动骨架（见 [BindingScroll]）。
 */
@Composable
internal fun SettingsPage.BindingList(
    s: Screen,
    target: BindingTarget,
    page: BindingPageState,
    pickers: BindingPickers,
    scroll: BindingScroll,
) {
    val st = rememberBindingGridState(target, pickers.onAppControl)
    //  焦点圈跟着选中项走（进场 / 改了绑定都收回来）——
    //  与「组合按键」编辑页共用同一份实现，两页的圈只能有一套行为（见 [BindingGridFocus]）。
    BindingGridFocus(st, page.active, "按键绑定")

    // 翻走这一页时把入口浮层收掉：它是**每个手势页各一份**的状态，而 pager 会把上一页留在
    // 组合里 —— 浮层于是跟着那一页活过了翻页，锚点还指着上一页那一格（弹到屏幕外 / 弹在别处）。
    LaunchedEffect(page.active) {
        if (!page.active) {
            st.tileMenu = null
        }
    }

    // 滚动时把入口浮层收掉。锚点是**按压那一点**换算出来的窗口坐标：行一滚走，那一格就不在
    // 锚点处了 —— 菜单留在原地会指着一格已经滚走的内容。库那层「点外面关」只认 tap、拖动不算。
    LaunchedEffect(scroll.state) {
        snapshotFlow { scroll.state.value }.collect { st.tileMenu = null }
    }

    val onKey = rememberBindingKeyHandler(st, page.enabled, page.active)

    //  这一档的**系统场景入口卡** —— 场景先判、命中就轮不到下面这些绑定，所以这一页要摆一句；
    //  而它同时是这一页进「系统场景」的入口，于是**一条都没配时也留着这一行**
    //  （用户口径「不管有没有都显示」）：只配过才出现的话，没配过的人找不到这个功能。
    //  说明 / 闸门就地按同一个口径算（同一个字符串键、同一条判据）—— 组合页那一支见 [scenarioEntry]。

    //  滚动状态用**外面递进来的**那份（三个手势页共用一份）—— 分段控件在 pager 之外，
    //  要靠它算自己该滑到哪儿；预览阶段的方向键接管挂在链尾（见 `rememberBindingKeyHandler`）。
    //  **不用 `Arrangement.spacedBy`**：它会在**每一对相邻子项**之间插间距，于是标题与它下面
    //  那一段之间也被插了间距 —— 全页的规矩是「标题紧贴它下面的内容」，需要分隔的地方
    //  自己给一个显式 Spacer（见 `BindingGroups`）。
    PageScrollColumn(
        scrollBehavior = scroll.behavior,
        state = scroll.state,
        modifier = Modifier.onPreviewKeyEvent(onKey),
    ) {
        //  顶栏叠在内容上，顶部让出「顶栏 + 手势标签带」（三页的手势带回顶栏 `bottomContent`）。
        //  按**这一页自己的** `s` 取带高：切页转场时 `screen` 已翻到目标页，读它会让本页顶部
        //  占位瞬间缩掉一截、内容上移到 tab 下面。
        Spacer(Modifier.height(currentHeaderHeight(scroll.behavior) + bands[s].dp()))
        //  首屏内容与手势标签带之间的留白 —— 摆在这一层，有没有「系统场景」入口卡都一样。
        Spacer(Modifier.height(BINDING_FIRST_CARD_PAD_TOP))
        //  组合那一页的「触发方式」**不在内容里**：它是 ⋮ 菜单里那一行加一个单选窗
        //  （见 `ComboEditMenu`）—— 那条换的是这一档的判据，与页面里那些格子不是一回事。
        //  单键 / 场景没有这个维度。
        //  **场景那一页没有这一行**：它本身就是「系统场景」里的一行进来编的，
        //  再摆一个「进系统场景」的入口就成了自己指向自己（用户口径「没有额外设置」）。
        //
        //  其余每一档都摆 —— 包括三击 / 四击：一块场景能接管哪几档由它自己的 `actions` 说
        //  （见 `SceneRule`），所以这几档与前三档在这一行上没有区别。
        if (target !is BindingTarget.Scene) {
            //  这一份自己被停用（键 / 组合）时，这一条跟着「独立设置」一起灰 —— 用户口径：
            //  绑定禁用时系统场景入口也禁用。灰着点一下说的是同一句停用原因。
            val stopped = bindingTargetStopped(target)
            //  这一行的说明：规则表里有启用中的那几条就报条数，一条都没有 / 全停用用「还没有」那一句
            //  （与 `scenarioEntry` 同一个口径：同一个字符串键、同一条判据）。
            val enabledScenes = target.rulesIn(configState.config.value).count { it.enabled }
            val sceneEntryTitle =
                if (enabledScenes == 0) {
                    I18n.get("command_branch_scenario_none")
                } else {
                    I18n.format("command_branch_scenario_count", enabledScenes)
                }
            Card(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = COUILayoutGrid.CardMarginHorizontal),
                cornerRadius = CARD_CORNER,
            ) {
                CardListGroup {
                    item {
                        //  点这一行进「系统场景」的**这一档**（档位与「为谁编」都由 target 给 ——
                        //  单键清掉组合目标、组合带上它自己的 id，写成一处就不必两页各记一遍）。
                        ArrowPreference(
                            title = sceneEntryTitle,
                            onClick = { openBranchesFor(target) },
                            enabled = stopped == null,
                            startAction = rowStartIcon(PageIcons.CommandBranch),
                        )
                    }
                }
            }
        }
        BindingGroups(target, page.enabled, st)
    }
}

/**
 * 一页手势绑定的滚动骨架 —— 两样东西在整条链路上是**一起动**的，收成一个参数免得每次往下传。
 *
 *  @param state 本页的滚动状态 —— **每个手势页各持一份**（由 `BindingPagerScreen` 建）。
 *    注意：不能写「三个手势页共用同一个实例」：`ScrollState` 内部只有一个 `scrollableState`，
 *    而 pager 滑动时相邻两页同时在场、互相打架 ⇒「切回来就滚不动」。
 */
internal class BindingScroll(
    val behavior: ScrollBehavior,
    val state: ScrollState,
)

/** 首屏第一张卡到顶栏手势标签带下沿的留白 —— 含 `ChipTab` 带高测量的那一点差值。 */
private val BINDING_FIRST_CARD_PAD_TOP = 28.dp

/**
 * 这一页此刻的状态 —— 主开关开着吗、是不是 pager 的**当前页**。
 *
 *  合成一个参数是因为它们总是一起决定「这一页能不能动」：主开关关 ⇒ 整页禁用；
 *  非当前页 ⇒ 不吃方向键、不收浮层、不抢焦点。分成两个参数时，每个下游都得判两次。
 */
internal class BindingPageState(
    val enabled: Boolean,
    val active: Boolean,
)
