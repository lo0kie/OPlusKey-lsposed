package com.lookie.opluskey.ui.model.page

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.utils.COUILayoutGrid

// 尺寸 / 边距 / 行数 / 触达区（拆分后剩下的一档）。 —— 从 PageConst.kt 拆出（同包搬迁，调用点不变）。

/**
 * 页面共享常量（尺寸、文案、动画时长、色板）。
 */

internal const val STEP_MS = 50

/**
 * 所有卡片与格子的圆角 —— 直接取库默认（COUI 2.3.0 的 `CardDefaults.CornerRadius`，ColorOS 17 的
 * 卡片列表圆角 24dp）。
 *
 *  收在一处：行卡片、首页那张激活卡、动作格子、已保存命令卡、「支持的命令格式」卡
 *  与格子的焦点圈都按它画。分散写时改一处就漏一处，同一个页面里会出现两种弧。
 */
internal val CARD_CORNER = CardDefaults.CornerRadius

/**
 * 细滚动条那条窄带的宽度 —— 浮层菜单与「更新说明」弹窗共用这一份。
 *
 *  不能按库的触摸目标（48dp）给：这一层压在可点内容上面，它有多宽就吃掉多宽。
 *  12dp 只占右内边带里的一小条，菜单行与正文都碰不到；拇指本身 3dp + 右端留白，量起来仍够点中。
 */
internal val SCROLLBAR_WIDTH = 12.dp

/**
 * 滑杆轨道静止时的高度 —— 同时是 `Slider` 自己的布局高度。
 *
 *  库的默认是 `SliderDefaults.MinHeight`（20dp）—— 这里压到 18dp：轨道粗细与滑块半径
 *  （`height × 0.3`，20dp 时 6dp、18dp 时 5.4dp）一起小一档。
 *  库对这个参数**没有下限校验**（`MinHeight` 只是默认值，`Slider` 里只 require 了 `steps`
 *  与 `valueRange`），18dp 合法。
 *
 *  弹窗里那根滑杆的命中带直接取它（见 `PercentDialog` 的 `DIALOG_TAP_TRACK` 与
 *  `PageSlider.kt` 的 `SLIDER_DIALOG_TAP_TRACK`）。
 */
internal val SLIDER_TRACK_HEIGHT = 18.dp

/**
 * 「点轨道跳值」要的那条轨道几何 —— 手势节点边缘到轨道两端让出多少，以及贴着底边多高一条算滑杆。
 *
 *  手势挂在**外层节点**上（不挂滑杆自己的 `Modifier`，见 [com.lookie.opluskey.ui.tapSliderToSeek]），
 *  节点比滑杆大；两端让位与带子高度都是「那个节点的排版」决定的，所以按调用点各给一份，
 *  手势本身只认这三个数。
 */
internal class SliderTapTrack(
    val startInset: Dp,
    val endInset: Dp,
    val zone: Dp,
)

/**
 * 「添加命令」选择器浮层的最大高度 —— 取 320dp。
 *
 * COUI 的 `dropdownPositionProvider` 是「下方放不下翻到上方，两边都放不下就居中」，居中会把浮层压到屏幕中间、盖住锚点；
 * 320dp 下两种情形都能翻到锚点某一侧。行高 48dp + 组标题 32dp ⇒ 一屏约 6~7 行，其余滚动（`ListPopupColumn` 自带滚动）。
 */
internal val STEP_PICKER_MAX_HEIGHT = 320.dp

/**
 * 焦点账本用的**基准列数** —— 取 2。
 *
 *  网格本身交给 `TileResponsiveGrid`（COUI `ResponsiveGrid`）按宽度算列数，这个常数只剩
 *  `BindingGridState.columns` 在测量结果回来之前的初值。
 */
internal const val COLUMNS = 2

// 「一张卡有几行」不再写成常量：行的位置（首行 / 中间 / 末行）与分隔线由 COUI `CardListGroup`
// 按在场的行自己算，条件行用 `buildList { if (…) add(…) }` 组出来就是真相 ——
// 数错了会让卡片首尾圆角错位的那一类账，整类消失了。

/**
 * 「自定义命令」卡片里图标行到名字的间距 —— 卡片高度至少等于宽度、步骤多时会跟着长高，
 * 所以这里只是排版间距，不承担纵向预算。
 *
 *  取 4dp（比行标题那一档紧）：名字是这张卡的主键，上面那截白一大，整张卡看着就空。
 *  名字下面不再垫间距，摘要紧跟着它（见 `CommandTileBody`）。
 */
internal val TILE_TITLE_GAP = 4.dp

/**
 * 「自定义命令」卡片里，摘要行**每一步**行首小图标的边长 —— 比步骤行的
 * [ROW_ICON_SIZE]（22dp）小一档，它跟着的是摘要那行小字（`bodyS`）。
 */
internal val SUMMARY_REF_ICON = 14.dp

/** 那枚小图标与它后面那行摘要之间的间距。 */
internal val SUMMARY_REF_GAP = 4.dp

/**
 * 页面左右留白 —— 取**弹窗面板离屏幕边那一档**（`DialogDefaults.outsideMargin`，16dp）。
 *
 *  卡片行、顶栏、抽屉、固定带、空态说明、网格全部落在这一条线上：弹窗压上来时，面板左右边缘与
 *  卡片边缘同一条竖线（用户口径「card row / 捐赠列表和 header 的左右留白改成和 dialog 一样」）。
 *  以前这里是 12dp，比弹窗窄一档，一开弹窗就露出两套边距。
 *
 *  取的是**面板外边距**而不是正文那 24dp：那一档是面板自己内缩给标题 / 正文用的，卡片没有
 *  「面板」这一层，照它对齐会比弹窗还宽。
 *
 *  网格页的横向边距与列距由 COUI `ResponsiveGrid` 按 4 / 8 / 12 列栅格算，不取这一档；
 *  在 compact 档上栅格外边距与这档一致（16dp）。
 */
internal val PAGE_MARGIN = DialogDefaults.outsideMargin.width

/**
 * 各页内容区底部 padding —— 统一取 32dp（各页不统一的话翻页时会看出来）。
 */
internal val PAGE_BOTTOM_PADDING = COUILayoutGrid.MarginLarge

/**
 * 内容区距顶栏底边的那一档 —— 8dp。
 *
 * 补不补看首行是什么：首行是卡片的那一页（「选择应用」）要补一档，因为它没有
 * `SmallTitle` 自带的上内边距；首行是 `SmallTitle` 的那几页不补。两条固定带只带下边这一档。
 */
internal val PAGE_TOP_PADDING = 8.dp

/**
 * 「选择应用」页列表头部占的项数 —— 1（「顶栏让位 + 固定搜索带」那一项）。
 *
 * 任何按下标的滚动（进场定位到已选应用）都要加上这个偏移。
 */
internal const val APP_LIST_HEADER_ITEMS = 1

/**
 * 「打开应用」页每行定死的高度 —— 只为让行首那枚应用图标能整高。
 *
 * 图标要 `fillMaxHeight().aspectRatio(1f)` 才跟着行高走，而 `fillMaxHeight()` 在无界约束下退化成 0
 * （`LazyColumn` 的项无界）⇒ 行高必须先定死。64dp 是这一行自然高度向上取整；代价是系统字号调大时行不会变高。
 */
internal val APP_ROW_HEIGHT = 64.dp

/**
 * 「选择应用」页那两处状态图的边长 —— 32dp（加载转圈与空态大图标同档，两者不同框）。
 *
 * 转圈不能只改 `size`：库按 26dp 画布推出来的三个数（ring 24.14 / stroke 1.857）得按同一比例一起放大，
 * 只放大画布等于只多留白、圈没变大。
 */
internal val APP_STATE_ICON_SIZE = 32.dp

/**
 * 应用名右边那枚标签（[AppKindTag]）之间的间距。
 *
 *  标签本身的外观（圆角、字号、内边距）由 COUI `TagView` 给；颜色只有一处来源：
 *  三档各给一个色（见 `appKindTagTint`），用户 = 中性、系统 = 主题蓝、模块 = 下面那对紫。
 */
internal val APP_KIND_TAG_GAP = 6.dp

/**
 * 动作网格与命令卡片网格共用的 COUI 响应式栅格断点参数 —— 每个子项跨 2 个栅格列，按 COUI 的
 * 4 / 8 / 12 列断点排成 2 / 4 / 6 列；左右边距由 COUI 栅格按宽度给。
 */
internal const val TILE_GRID_CHILD_GRID_NUMBER = 2

/** 网格横向格距 —— 保持 16dp，不取 COUI Grid 模式固定的 8dp gutter。 */
internal val TILE_GRID_GAP = PAGE_MARGIN

/** 卡片网格一格的最小可用宽度 —— 窗口窄到排不下两列时落到单列，不把卡片挤成百来 dp。 */
internal val TILE_GRID_MIN_WIDTH = 150.dp

/** 网格的行距 —— 保持一档 16dp。 */
internal val GRID_ROW_GAP = PAGE_MARGIN

/**
 * 「捐赠打赏」窗口里那张收款码的边长 —— 二维码要够大才扫得动（也是那个窗口的主要面积）。
 *
 *  图还没有时（`assets/donate/<id>.webp` 不在包里）退成品牌字形，用的是同一个尺寸。
 */
internal val DONATE_CODE_SIZE = 220.dp

/**
 * 行首图标的边长 —— 全页「22dp 图标纪律」。
 *
 *  网格格子、步骤行、输入框行首、空状态那一枚都取它：同一个页面里行首图标忽大忽小，
 *  比整体偏大偏小更明显。原来几处各写一遍 `22.dp`（或各留一个私有常量）。
 */
internal val ROW_ICON_SIZE = 22.dp

/**
 * 卡片行里**标题左缘**距卡片左缘多少 —— 56dp。
 *
 *  行内边距 16 + 行首图标那一列 24（Tabler 图标的默认视口）+ 库在图标后固定的 16
 *  （COUI 2.3.0 的 `StartActionSpacing`）。行间那条细分隔线的左端按它缩进，线才从**标题最左处**
 *  起，不会伸进图标那一格里。
 */
internal val ROW_TITLE_INSET = 56.dp

// 外链 —— 从 PageConst.kt 拆出（同包搬迁，调用点不变）。

/**
 * 「查看地址」行点开的目标 —— 本仓库的线上地址（`AboutScreen` 那行的 `summary` 与 `onClick` 都直接引它）。
 */
internal const val REPO_URL = "https://github.com/lo0kie/OPlusKey-lsposed"

/**
 * 「反馈与交流」菜单里「酷安」那一项的目标 —— 作者的酷安主页。
 *
 *  这一行的地址由 `FeedbackTarget` 自己带着（[FeedbackTarget.url]），界面不判空、也不置灰，
 *  所以这一行有值就等于菜单里那一项是亮的。
 */
internal const val COOLAPK_URL = "https://www.coolapk.com/u/1014357"

/**
 * 「反馈问题」菜单里「QQ 群」那一项的目标 —— 群的分享链接。
 *
 *  `qm.qq.com/q/<短码>` 是 QQ 群的分享短链形式，点开会拉起 QQ 进群卡片。
 *  短码由服务端分配、没法由群号拼出来，所以换群时要整串换掉（群号 `1059327071`）。
 */
internal const val QQ_GROUP_URL = "https://qm.qq.com/q/UV86g8pjGe"

/**
 * 「反馈问题」菜单里「Telegram」那一项的频道地址。
 *
 *  这一串是 Telegram 那种 `+` 开头的**邀请链接**（不是 `t.me/<频道名>` 的公开频道形式），
 *  点开会先过一个「加入」确认页 —— 正常，不用改。
 */
internal const val TELEGRAM_URL = "https://t.me/+u3I5kFTb25BkMjA1"
