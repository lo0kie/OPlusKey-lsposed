package com.lookie.opluskey.ui.kit

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import com.lookie.opluskey.ui.model.page.GRID_ROW_GAP
import com.lookie.opluskey.ui.model.page.TILE_GRID_CHILD_GRID_NUMBER
import com.lookie.opluskey.ui.model.page.TILE_GRID_GAP
import com.lookie.opluskey.ui.model.page.TILE_GRID_MIN_WIDTH
import io.github.suqi8.coui.kmp.basic.ResponsiveGrid
import io.github.suqi8.coui.kmp.basic.ResponsiveGridSpec
import io.github.suqi8.coui.kmp.utils.COUILayoutGrid

/**
 * 动作 / 命令卡片共用的 COUI 响应式网格。
 *
 *  列数与左右边距取 COUI 布局栅格（每格跨 2 列，按 4 / 8 / 12 列断点排成 2 / 4 / 6 列）；
 *  横向格距保持 16dp（[TILE_GRID_GAP]）—— COUI `Grid` 模式的 gutter 固定 8dp，会把
 *  「卡片间横距」压得比原来紧一半，所以这里按 COUI 栅格算好列数后改走 `SpecificGap`，
 *  让格距自己说了算，版式仍由 COUI `ResponsiveGrid` 完成。
 *
 * @param onColumnsChanged 当前实际列数（给方向键焦点账本分行用）
 */
@Composable
internal fun TileResponsiveGrid(
    modifier: Modifier = Modifier,
    onColumnsChanged: ((Int) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val containerHeight = LocalWindowInfo.current.containerSize.height
        val windowHeight = with(density) { if (containerHeight > 0) containerHeight.toDp() else 0.dp }
        val margin = COUILayoutGrid.margin(maxWidth, windowHeight, COUILayoutGrid.MarginType.Small)
        val availableWidth = maxWidth - margin * 2
        // COUI 栅格给的是这一档的列数上限（4 / 8 / 12 列基准栅格按每格跨 2 列 ⇒ 最多 2 / 4 / 6 格）；
        // 具体排几列再按「放得下几张 [TILE_GRID_MIN_WIDTH] 的卡」来定，所以中等宽度能自然落到
        // 3 列、5 列，不必只在偶数 2 / 4 / 6 之间跳。
        val couiMaxColumns =
            (COUILayoutGrid.columnCount(maxWidth, windowHeight) / TILE_GRID_CHILD_GRID_NUMBER)
                .coerceAtLeast(1)
        val fitColumns =
            ((availableWidth + TILE_GRID_GAP) / (TILE_GRID_MIN_WIDTH + TILE_GRID_GAP))
                .toInt()
                .coerceAtLeast(1)
        val columns = minOf(couiMaxColumns, fitColumns)
        if (onColumnsChanged != null) {
            val currentOnColumnsChanged by rememberUpdatedState(onColumnsChanged)
            LaunchedEffect(columns) { currentOnColumnsChanged(columns) }
        }
        // 按 COUI 栅格的列数与页面边距平分内宽；减 0.5dp 只为避免浮点向下取整少算一列，
        // 实际卡片宽仍由 ResponsiveGrid 按 `availableWidth` 与列数均分。
        val childMinWidth = (availableWidth - TILE_GRID_GAP * (columns - 1)) / columns - 0.5.dp
        Box(Modifier.fillMaxWidth().padding(horizontal = margin)) {
            ResponsiveGrid(
                spec =
                    ResponsiveGridSpec.SpecificGap(
                        childMinWidth = childMinWidth,
                        horizontalGap = TILE_GRID_GAP,
                    ),
                verticalGap = GRID_ROW_GAP,
            ) {
                content()
            }
        }
    }
}
