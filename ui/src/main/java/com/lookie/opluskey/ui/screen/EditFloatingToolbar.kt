package com.lookie.opluskey.ui.screen

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.ui.chrome.PageFabButton
import com.lookie.opluskey.ui.chrome.PageFabIcon
import com.lookie.opluskey.ui.model.icon.PageIcons
import io.github.suqi8.coui.kmp.basic.FloatingActionButton
import io.github.suqi8.coui.kmp.basic.FloatingEditToolbar
import io.github.suqi8.coui.kmp.basic.FloatingEditToolbarDefaults
import io.github.suqi8.coui.kmp.basic.FloatingEditToolbarItem
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.COUILayoutGrid

/** 编辑工具栏里一颗批量操作。 */
internal class EditToolbarAction(
    val icon: ImageVector,
    val label: String,
    val enabled: Boolean = true,
    val danger: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * 编辑态底部操作区 —— 中间是 COUI `FloatingEditToolbar`（图标在上、标题在下），
 * 左右各一颗独立圆形按钮：左「全选」、右「完成」。
 *
 *  显隐走组件自带的滑入滑出 / 放大缩小动画，调用点保持组合实例常驻、只切换 [visible]。
 */
@Composable
internal fun EditFloatingToolbar(
    actions: List<EditToolbarAction>,
    visible: Boolean,
    allSelected: Boolean,
    onToggleAll: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    defaultWindowInsetsPadding: Boolean = true,
) {
    val density = LocalDensity.current
    val bottomInsetPx =
        WindowInsets.navigationBars.getBottom(density) +
            WindowInsets.captionBar.getBottom(density)
    val bottomInset = if (defaultWindowInsetsPadding) with(density) { bottomInsetPx.toDp() } else 0.dp
    val toolbarColor = FloatingEditToolbarDefaults.color()
    val toolbarContentColor = FloatingEditToolbarDefaults.itemColors().contentColor
    Box(modifier = modifier) {
        FloatingEditToolbar(
            modifier = Modifier.align(Alignment.BottomCenter),
            visible = visible,
            materialEffect = true,
            defaultWindowInsetsPadding = defaultWindowInsetsPadding,
        ) {
            actions.forEach { action ->
                FloatingEditToolbarItem(
                    onClick = action.onClick,
                    icon = action.icon,
                    label = action.label,
                    enabled = action.enabled,
                    colors =
                        if (action.danger && action.enabled) {
                            FloatingEditToolbarDefaults.itemColors().copy(
                                contentColor = COUITheme.colorScheme.error,
                            )
                        } else {
                            FloatingEditToolbarDefaults.itemColors()
                        },
                )
            }
        }
        val selectAllModifier =
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = SIDE_FAB_MARGIN, bottom = bottomInset + SIDE_FAB_MARGIN)
        FloatingActionButton(
            onClick = onToggleAll,
            modifier = selectAllModifier,
            visible = visible,
            material = !allSelected,
            containerColor =
                if (allSelected) {
                    COUITheme.colorScheme.primary
                } else {
                    toolbarColor
                },
            contentColor =
                if (allSelected) {
                    COUITheme.colorScheme.onPrimary
                } else {
                    toolbarContentColor
                },
        ) {
            Icon(
                imageVector = PageIcons.SelectAll,
                contentDescription =
                    I18n.get(
                        if (allSelected) {
                            "keys_deselect_all"
                        } else {
                            "keys_select_all"
                        },
                    ),
                modifier = Modifier.size(28.dp),
            )
        }
        FloatingActionButton(
            onClick = onDone,
            modifier =
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = SIDE_FAB_MARGIN, bottom = bottomInset + SIDE_FAB_MARGIN),
            visible = visible,
            material = true,
            containerColor = toolbarColor,
            contentColor = toolbarContentColor,
        ) {
            Icon(
                imageVector = PageIcons.Confirm,
                contentDescription = I18n.get("common_done"),
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

/** 编辑 FAB —— 只在非编辑态显示；进入编辑态后隐藏，由右侧独立「完成」按钮退出。 */
@Composable
internal fun EditToggleFab(
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PageFabButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
    ) {
        PageFabIcon(
            PageIcons.CommandEdit,
            contentDescription = I18n.get("common_edit"),
        )
    }
}

/** 两侧独立按钮的边距 —— 与 OEnhance 的浮动底栏横向留白同档。 */
private val SIDE_FAB_MARGIN = COUILayoutGrid.CardMarginHorizontal

/**
 * 子页底部编辑工具栏占用的高度（含系统导航条让位）。
 *
 *  与 `FloatingEditToolbar` 的实际占位同源：88dp 容器 + 导航条 inset。
 */
@Composable
internal fun rememberFloatingToolbarHeight(): Dp {
    val density = LocalDensity.current
    val insetPx =
        WindowInsets.navigationBars.getBottom(density) +
            WindowInsets.captionBar.getBottom(density)
    return FloatingEditToolbarDefaults.MinHeight + with(density) { insetPx.toDp() }
}
