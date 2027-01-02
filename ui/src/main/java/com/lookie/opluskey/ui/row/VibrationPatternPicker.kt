package com.lookie.opluskey.ui.row

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.model.OwnSettings
import com.lookie.opluskey.core.model.VibrationPattern
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.dialog.PickerDialogSetup
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.style.rowStartIcon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.ListDialogItem
import io.github.suqi8.coui.kmp.overlay.OverlaySingleChoiceDialog
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.theme.COUITheme

/**
 * 「振动方式」选择器 —— 固定几档短/长节奏，单选。
 *
 *  走 COUI 2.3.0 的 `OverlaySingleChoiceDialog`（单选列表对话框）：
 *  与「选择按键」那一族同一套库组件。差别只有一处：点一行**不关窗** ——
 *  点一下先试听，点底部「确认」才落盘
 *  （用户口径：「点了后示例振动一下不要关闭，点下面的确认才关闭」）。
 *
 * @param current 这一档当前的组合 id（空串 = 默认）
 * @param strength 这一档生效的振动强度档位（0..2）—— 试听与执行同一条振幅
 * @param onConfirm 点「确认」时回调 —— 空串 = 落回默认
 */
@Composable
internal fun SettingsPage.VibrationPatternDialog(
    show: Boolean,
    current: String,
    strength: Int,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val presets = VibrationPattern.PRESETS
    //  下标 0 = 「默认」，1 起才是预设 —— 与 `isSelected` / `onClick` 同一套编号。
    //  **不缓存**：只有六条，每次组合期现算；缓存必须带语言档，否则切语言后仍是旧语言。
    val labels = listOf(I18n.get("pattern_picker_none")) + presets.map(::patternLabel)
    //  **只在窗打开 / 当前值变了时重新对齐**：点一行只改本层的选中态，不关窗。
    var selected by remember(show, current) {
        mutableStateOf(
            if (current.isBlank()) {
                0
            } else {
                val presetIndex = presets.indexOfFirst { it.id == current }
                if (presetIndex >= 0) presetIndex + 1 else presets.size + 1
            },
        )
    }
    val haptics = haptics
    val title = I18n.get("pattern_picker_title")
    PickerDialogSetup(show = show, title = title, onDismiss = onDismiss)
    val keepCustom = current.isNotBlank() && presets.none { it.id == current }
    val items =
        (if (keepCustom) labels + I18n.get("pattern_keep_custom") else labels)
            .map { ListDialogItem(text = it) }
    OverlaySingleChoiceDialog(
        show = show,
        title = title,
        items = items,
        selectedIndex = selected,
        onSelectedIndexChange = { index ->
            selected = index
            //  点一行**试听节奏**（窗不关）：与执行侧同一份波形。
            presets.getOrNull(index - 1)?.let { haptics.previewPattern(it, strength) }
        },
        negative =
            DialogButtonBarAction(
                text = I18n.get("dialog_cancel"),
                onClick = onDismiss,
            ),
        positive =
            DialogButtonBarAction(
                text = I18n.get("dialog_confirm"),
                recommended = true,
                onClick = {
                    if (selected <= presets.size) {
                        onConfirm(presets.getOrNull(selected - 1)?.id.orEmpty())
                    } else {
                        //  选中「非预设」那一行只是保留原值，不把合法的自定义 id 写成空串。
                        onDismiss()
                    }
                },
            ),
        onDismissRequest = onDismiss,
    )
}

/** 一档振动组合在界面上叫什么 —— 预设走字典，手改配置写进来的档位退回模型那句中文。 */
internal fun patternLabel(pattern: VibrationPattern): String =
    when (pattern) {
        VibrationPattern(1, 0) -> I18n.get("pattern_label_1_0")
        VibrationPattern(2, 0) -> I18n.get("pattern_label_2_0")
        VibrationPattern(0, 1) -> I18n.get("pattern_label_0_1")
        VibrationPattern(1, 1) -> I18n.get("pattern_label_1_1")
        VibrationPattern(0, 2) -> I18n.get("pattern_label_0_2")
        VibrationPattern(2, 1) -> I18n.get("pattern_label_2_1")
        else -> pattern.label
    }

/**
 * 「振动方式」那一行 —— 公共设置与每一档的独立设置共用这一份。
 *
 *  直接交给 COUI 的 `ArrowPreference`（标题 + 当前值 + 跳转箭头）：调用方把它放进
 *  `CardListGroup` 的一个 `item { }` 里，行位置与分隔线由组统一算。
 *  **振动反馈关着时整行不出现**（`show.vibrate` 为假时什么都不发），不让人去调一个不会执行的节奏。
 *  行尾右侧显示当前那一档（`短短长` / `长短` …），默认那一下短振写「默认」。
 */
@Composable
internal fun vibrationPatternRow(
    show: OwnSettings,
    enabled: Boolean,
    onPick: () -> Unit,
) {
    if (!show.vibrate) return
    val patternText =
        VibrationPattern.ofId(show.vibrationPattern)?.let(::patternLabel)
            ?: I18n.get("key_settings_pattern_none")
    ArrowPreference(
        title = I18n.get("key_settings_pattern"),
        startAction = rowStartIcon(PageIcons.VibrationPattern),
        endActions = {
            Text(
                text = patternText,
                modifier = Modifier.weight(1f, fill = false),
                style = COUITheme.textStyles.bodyS,
                color =
                    if (enabled) {
                        COUITheme.colorScheme.labelSecondary
                    } else {
                        COUITheme.colorScheme.disabledNeutral
                    },
                textAlign = TextAlign.End,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        onClick = onPick,
        enabled = enabled,
    )
}
