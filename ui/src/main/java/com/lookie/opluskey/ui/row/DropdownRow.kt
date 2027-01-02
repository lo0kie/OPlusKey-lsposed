package com.lookie.opluskey.ui.row

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lookie.opluskey.ui.SettingsPage
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.DropdownArrowEndAction
import io.github.suqi8.coui.kmp.basic.DropdownDefaults
import io.github.suqi8.coui.kmp.basic.DropdownEntry
import io.github.suqi8.coui.kmp.basic.PreciseClickState
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.preciseClickAnchor
import io.github.suqi8.coui.kmp.popup.OverlayDropdownPopup
import io.github.suqi8.coui.kmp.theme.COUITheme

/**
 * 受控的下拉菜单行 —— 行尾写当前值，点击弹出 COUI `OverlayDropdownPopup`。
 *
 *  COUI 的 `OverlayDropdownPreference` 把展开状态关在组件内部，外面既没有受控入口，也没有
 *  可登记的关闭回调；系统返回就无法先收菜单（会直接把页面退掉）。这里按它同一套公开件拼：
 *  `BasicComponent` + 行尾值 + `DropdownArrowEndAction` + `OverlayDropdownPopup`，
 *  展开状态由调用方持有，并用 `OverlayCloser` 接进页面级返回账 —— 返回先收菜单，
 *  菜单的进出场动画仍走 COUI 自己的 `show` 切换。
 */
@Composable
internal fun SettingsPage.PageDropdownRow(
    entries: List<DropdownEntry>,
    title: String,
    value: String,
    startAction: (@Composable () -> Unit)?,
    preciseClickState: PreciseClickState,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    maxHeight: Dp? = null,
    enabled: Boolean = true,
    showValue: Boolean = true,
) {
    OverlayCloser(show = expanded) { onExpandedChange(false) }
    val valueColor = COUITheme.colorScheme.labelSecondary
    val actionColor = COUITheme.colorScheme.labelTertiary
    val dropdownColors = DropdownDefaults.dropdownColors()
    val nonEmptyEntries = entries.filter { it.items.isNotEmpty() }

    BasicComponent(
        modifier = Modifier.preciseClickAnchor(preciseClickState),
        title = title,
        startAction = startAction,
        enabled = enabled,
        endActions = {
            if (showValue && value.isNotEmpty()) {
                Text(
                    text = value,
                    modifier =
                        Modifier
                            .weight(1f, fill = false)
                            .align(Alignment.CenterVertically)
                            .padding(end = 4.dp),
                    style = COUITheme.textStyles.bodyS,
                    color = valueColor,
                    textAlign = TextAlign.End,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            DropdownArrowEndAction(actionColor)
            if (enabled && nonEmptyEntries.isNotEmpty()) {
                OverlayDropdownPopup(
                    entries = nonEmptyEntries,
                    show = expanded,
                    onDismiss = { onExpandedChange(false) },
                    onDismissFinished = { preciseClickState.clear() },
                    maxHeight = maxHeight,
                    dropdownColors = dropdownColors,
                    renderInRootScaffold = true,
                    collapseOnSelection = true,
                    preciseClickState = preciseClickState,
                )
            }
        },
        onClick =
            if (enabled) {
                { onExpandedChange(!expanded) }
            } else {
                null
            },
    )
}
