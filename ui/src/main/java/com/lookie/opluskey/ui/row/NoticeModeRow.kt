package com.lookie.opluskey.ui.row

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.model.NoticeMode
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.style.dropdownRowIcon
import com.lookie.opluskey.ui.style.rowStartIcon
import io.github.suqi8.coui.kmp.basic.DropdownEntry
import io.github.suqi8.coui.kmp.basic.DropdownItem
import io.github.suqi8.coui.kmp.basic.rememberPreciseClickState

// 「执行时提示」的四档 —— 菜单那一行、菜单里每一行、以及写回配置的三颗布尔，三处共用这一份。
//
//  为什么落点是「一个菜单」而不是原来那两颗开关（提示 / 流体云）：四档是**互斥的一项属性**
//  （不提示 / 通知 / Toast / 流体云），拆成两颗开关时「通知」根本没有位置，而且
//  「不提示 + 走流体云」这种组合在界面上是能摆出来的、语义却没有。菜单把它压成一格。
//
//  ## 存下来的仍是三颗布尔
//
//  四档由 `NoticeMode.of` 从 `toastOnRun` / `toastNotify` / `toastFluid` 派生，写回时三颗一起写
//  （见各页的 `setNoticeMode` 与 `OwnSettingsValues.withNoticeMode`）——
//  这样老配置不用迁移：`on=false` 就是「不提示」，`on=true, fluid=true` 就是「流体云」。

/** 四档的图标 —— 菜单里每一行的行首用它。 */
internal fun noticeModeIcon(mode: NoticeMode): ImageVector =
    when (mode) {
        //  不提示用「眼睛划掉」：与旧版命令输出那四档的「不显示」同一个读法（`PageIcons.OutputNone`）
        NoticeMode.NONE -> PageIcons.OutputNone

        NoticeMode.NOTIFY -> PageIcons.FormatNotify

        NoticeMode.TOAST -> PageIcons.FormatToast

        NoticeMode.FLUID -> PageIcons.FormatFluid
    }

/** 四档的说法 —— 菜单标题与回执都读它。 */
internal fun noticeModeLabel(mode: NoticeMode): String =
    I18n.get(
        when (mode) {
            NoticeMode.NONE -> "home_toast_mode_none"
            NoticeMode.NOTIFY -> "home_toast_mode_notify"
            NoticeMode.TOAST -> "home_toast_mode_toast"
            NoticeMode.FLUID -> "home_toast_mode_fluid"
        },
    )

/**
 * 「执行时提示」那一行 —— 受控下拉行：行首图标 + 标题，行尾写当前那一档。
 *
 *  四档是**互斥的一项属性**（不提示 / 通知 / Toast / 流体云），用一个下拉选。
 *  流体云那一项在「使用 ColorOS 接口」关着时灰着并说明原因。
 *
 *  调用方把它放进 `CardListGroup` 的一个 `item { }` 里。
 *
 * @param mode 当前那一档
 * @param colorOsApi 「使用 ColorOS 接口」此刻开着没有 —— 决定「流体云」那一项能不能点
 * @param onPick 选了某一档
 */
@Composable
internal fun SettingsPage.noticeModeRow(
    mode: NoticeMode,
    enabled: Boolean,
    colorOsApi: Boolean,
    onPick: (NoticeMode) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val anchor = rememberPreciseClickState()
    PageDropdownRow(
        entries =
            listOf(
                DropdownEntry(
                    items =
                        NoticeMode.entries.map { item ->
                            DropdownItem(
                                text = noticeModeLabel(item),
                                selected = item == mode,
                                icon = dropdownRowIcon(noticeModeIcon(item)),
                                enabled = enabled && (item != NoticeMode.FLUID || colorOsApi),
                                summary =
                                    if (item == NoticeMode.FLUID && !colorOsApi) {
                                        I18n.get("home_toast_fluid_needs_coloros")
                                    } else {
                                        null
                                    },
                                onClick = { onPick(item) },
                            )
                        },
                ),
            ),
        title = I18n.get("home_toast_title"),
        value = noticeModeLabel(mode),
        startAction = rowStartIcon(PageIcons.CommandToast),
        preciseClickState = anchor,
        expanded = expanded,
        onExpandedChange = { expanded = it },
        enabled = enabled,
    )
}
