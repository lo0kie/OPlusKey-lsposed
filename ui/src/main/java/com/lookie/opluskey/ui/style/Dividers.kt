package com.lookie.opluskey.ui.style

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.HorizontalDivider
import io.github.suqi8.coui.kmp.theme.COUITheme

// 全项目**所有横向分隔**只有这一支：[AppDivider]。
//
//  以前散在十一处（卡片行、浮层菜单、选择器、对话框、导入目标、命令格式、捐赠名单、
//  首页激活卡）各写一遍 `HorizontalDivider`：颜色 / 粗细一旦要统一，就得一处一处找 ——
//  漏掉一处的结果是「这一块的线还是旧颜色」，而界面上很难一眼看出是哪一块没改。
//  所以收成这一支：要调色、调粗细只改这里。

/**
 * 「压在磨砂上、只要一个边界」的那一档描边不透明度系数 —— 乘在 `divider` 自己那档 alpha 上。
 *
 *  0.3：浮层菜单面板那一圈描边与 [appDividerColor] 共用这一档（两处都是同一种淡边界，各写一个
 *  系数迟早一深一浅）。要再淡 / 再亮都只动这一个数，别去换颜色角色 —— 换角色会把 Monet 那一档的
 *  `outlineVariant` 也一起换掉。
 *
 *  **顶栏圆键不用它**：那一圈描边已经换成淡阴影（见 `HeaderIconButton`），阴影的浓淡在
 *  `SOFT_SHADOW_ALPHA` 自己那一处。
 */
internal const val PANEL_BORDER_ALPHA = 0.3f

/**
 * 细线分隔 —— 卡片行之间、列表行之间、对话框里那一条。
 *
 *  **颜色与浮层菜单面板的描边是同一个表达式**（`divider` × [PANEL_BORDER_ALPHA]）—— 两处读起来
 *  必须是一条线，所以连那个系数也一起取，只留这一个出处可调。
 *
 *  色角色本身是跟主题走的：Monet 档下 `divider` 就是 MD3 的 `outlineVariant`（跟壁纸走），
 *  COUI 两档是标定过的那一条。以前这里取的是圆键的**底色**：Monet 浅色下它和卡片底只差两档 tone，
 *  压成细线几乎读不出来。
 *
 *  **粗细定 1dp**（库默认那档是 0.33dp）：0.33 在 3x 屏上只有一个物理像素，配上这条本就压得很淡
 *  的线，深色下几乎读不出「这里断开了一行」。
 *
 * @param modifier 只放内缩（左右起点）；颜色与粗细不在调用点覆盖 —— 那是这里的事
 */
@Composable
internal fun AppDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier,
        thickness = APP_DIVIDER_THICKNESS,
        color = appDividerColor(),
    )
}

/** 细线那一档**粗细**：与 OEnhance 的页面分隔保持同一档尺度（1dp）。 */
internal val APP_DIVIDER_THICKNESS: Dp = 1.dp

/**
 * 细线那一档**颜色**本身 —— [AppDivider] 用它，需要「同一条线」但不是横向分隔的地方也用它
 * （捐赠名单那张表：外框与竖线；手写 `border` / `VerticalDivider` 时颜色从这里取，
 * 别各自再去读 `divider`，否则又会长出第二份系数）。
 */
@Composable
internal fun appDividerColor(): Color = COUITheme.colorScheme.divider.let { it.copy(alpha = it.alpha * PANEL_BORDER_ALPHA) }
