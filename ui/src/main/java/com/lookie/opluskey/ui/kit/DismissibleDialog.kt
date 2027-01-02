package com.lookie.opluskey.ui.kit

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.suqi8.coui.kmp.basic.Checkbox
import io.github.suqi8.coui.kmp.basic.HorizontalDivider
import io.github.suqi8.coui.kmp.basic.RadioButton
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.DialogButtonBarDefaults
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.layout.ListDialogItem
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.theme.COUITheme

/**
 * 全项目弹窗的统一壳。
 *
 * 直接委托 COUI 的 [OverlayDialog]：面板圆角（45dp + Large 平滑权重）、边缘光 / 内阴影
 * （`materialStroke`）、模糊材质、进出场与返回手势全部沿用 COUI 默认观感，不在项目里
 * 另画一份。
 */
@Composable
internal fun DismissibleDialog(
    show: Boolean,
    onDismissRequest: (() -> Unit)?,
    onDismissFinished: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    title: String? = null,
    titleColor: Color = DialogDefaults.titleColor(),
    summary: String? = null,
    summaryColor: Color = DialogDefaults.summaryColor(),
    backgroundColor: Color = DialogDefaults.backgroundColor(),
    enableWindowDim: Boolean = true,
    /** `true` 强制屏幕居中；`false` 强制底部滑入；`null` 按 COUI 大屏判据自动选择。 */
    largeScreen: Boolean? = null,
    materialStroke: Boolean = false,
    customContent: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit = {},
) {
    OverlayDialog(
        show = show,
        modifier = modifier,
        title = title,
        titleColor = titleColor,
        summary = summary,
        summaryColor = summaryColor,
        backgroundColor = backgroundColor,
        enableWindowDim = enableWindowDim,
        onDismissRequest = onDismissRequest,
        onDismissFinished = onDismissFinished,
        largeScreen = largeScreen,
        materialStroke = materialStroke,
        customContent = customContent,
        content = content,
    )
}

/** 列表动作弹窗（整宽胶囊按钮行）—— 点遮罩可关。 */
@Composable
internal fun DismissibleListDialog(
    show: Boolean,
    title: String,
    items: List<ListDialogItem>,
    onItemClick: (Int) -> Unit,
    onDismissRequest: () -> Unit,
    onDismissFinished: (() -> Unit)? = null,
) {
    DismissibleDialog(
        show = show,
        onDismissRequest = onDismissRequest,
        onDismissFinished = onDismissFinished,
        title = title,
        customContent = {
            val scrollState = rememberScrollState()
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp)
                        .verticalScroll(scrollState),
            ) {
                items.forEachIndexed { index, item ->
                    // COUI 的 customContent 自身在底部留 8dp；最后一项再留 4dp，合计 12dp。
                    val padBottom = 4.dp
                    TextButton(
                        text = item.text,
                        onClick = { onItemClick(index) },
                        enabled = item.enabled,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(
                                    start = 12.dp,
                                    end = 12.dp,
                                    top = 4.dp,
                                    bottom = if (item.summary == null) padBottom else 4.dp,
                                ),
                        cornerRadius = 24.dp,
                        minHeight = 44.dp,
                        colors = DialogButtonBarDefaults.buttonColors(),
                    )
                    item.summary?.let { summary ->
                        Text(
                            text = summary,
                            color = if (item.enabled) COUITheme.colorScheme.labelSecondary else COUITheme.colorScheme.disabledNeutral,
                            style = COUITheme.textStyles.bodyS.copy(fontSize = 12.sp, lineHeight = 16.sp),
                            textAlign = TextAlign.Center,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = 24.dp, end = 24.dp, top = 2.dp, bottom = padBottom),
                        )
                    }
                }
            }
        },
    )
}

/** 单选 / 多选列表弹窗 —— 点遮罩可关。 */
@Composable
internal fun DismissibleChoiceDialog(
    show: Boolean,
    title: String,
    summary: String? = null,
    items: List<ListDialogItem>,
    checked: (Int) -> Boolean,
    multiChoice: Boolean,
    onItemClick: (Int) -> Unit,
    negative: DialogButtonBarAction? = null,
    positive: DialogButtonBarAction? = null,
    neutral: DialogButtonBarAction? = null,
    onDismissRequest: () -> Unit,
    onDismissFinished: (() -> Unit)? = null,
) {
    DismissibleDialog(
        show = show,
        onDismissRequest = onDismissRequest,
        onDismissFinished = onDismissFinished,
        title = title,
        summary = summary,
        customContent = {
            val scrollState = rememberScrollState()
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        // COUI 的 customContent 底部留 8dp；这里再补 8dp 到 16dp，与按钮栏拉开。
                        .padding(bottom = 8.dp)
                        .verticalScroll(scrollState),
            ) {
                items.forEachIndexed { index, item ->
                    ChoiceRow(
                        item = item,
                        checked = checked(index),
                        multiChoice = multiChoice,
                        showDivider = index != items.lastIndex,
                        onClick = { onItemClick(index) },
                    )
                }
            }
        },
        content = {
            if (negative != null || positive != null || neutral != null) {
                DialogButtonBar(
                    negative = negative,
                    positive = positive,
                    neutral = neutral,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
    )
}

@Composable
private fun ChoiceRow(
    item: ListDialogItem,
    checked: Boolean,
    multiChoice: Boolean,
    showDivider: Boolean,
    onClick: () -> Unit,
) {
    val scheme = COUITheme.colorScheme
    val textColor = if (item.enabled) scheme.labelPrimary else scheme.disabledNeutral
    val summaryColor = if (item.enabled) scheme.labelSecondary else scheme.disabledNeutral
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(enabled = item.enabled, onClick = onClick),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            item.icon?.let { icon ->
                ChoiceIcon(icon = icon, tint = textColor)
            }
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(top = 10.dp, bottom = 10.dp, end = 16.dp),
            ) {
                Text(
                    text = item.text,
                    color = textColor,
                    style = COUITheme.textStyles.headlineXS,
                )
                item.summary?.let { summary ->
                    Text(
                        text = summary,
                        color = summaryColor,
                        style = COUITheme.textStyles.bodyM,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            if (multiChoice) {
                Checkbox(
                    state =
                        androidx.compose.ui.state
                            .ToggleableState(checked),
                    onClick = null,
                    modifier = Modifier.padding(vertical = 10.dp),
                    enabled = item.enabled,
                )
            } else {
                RadioButton(
                    selected = checked,
                    onClick = null,
                    modifier = Modifier.padding(vertical = 10.dp),
                    enabled = item.enabled,
                )
            }
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 24.dp),
                color = scheme.divider,
            )
        }
    }
}

@Composable
private fun ChoiceIcon(
    icon: ImageVector,
    tint: Color,
) {
    Image(
        imageVector = icon,
        contentDescription = null,
        modifier =
            Modifier
                .padding(end = 16.dp, top = 20.dp, bottom = 20.dp)
                .size(24.dp),
        colorFilter =
            androidx.compose.ui.graphics.ColorFilter
                .tint(tint),
    )
}
