package com.lookie.opluskey.ui.screen.general

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.i18n.Strings
import com.lookie.opluskey.core.model.Command
import com.lookie.opluskey.core.model.CommandBehavior
import com.lookie.opluskey.core.model.CommandBehaviorKey
import com.lookie.opluskey.core.model.OwnField
import com.lookie.opluskey.core.model.OwnSettingsValues
import com.lookie.opluskey.core.model.asOwnSettings
import com.lookie.opluskey.core.model.clearCommandBehavior
import com.lookie.opluskey.core.model.commandBehavior
import com.lookie.opluskey.core.model.defaultCommandBehavior
import com.lookie.opluskey.core.model.setCommandBehavior
import com.lookie.opluskey.core.model.writeCommandBehavior
import com.lookie.opluskey.core.present.CommandBehaviorCatalog
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.dialog.PageSheet
import com.lookie.opluskey.ui.dialog.SHEET_TITLE_MARGIN
import com.lookie.opluskey.ui.dialog.sheetCardColors
import com.lookie.opluskey.ui.kit.DialogBody
import com.lookie.opluskey.ui.kit.FrostedDialog
import com.lookie.opluskey.ui.kit.SectionTitle
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.model.icon.specIcon
import com.lookie.opluskey.ui.model.theme.VISIBILITY_ENTER
import com.lookie.opluskey.ui.model.theme.VISIBILITY_EXIT
import com.lookie.opluskey.ui.row.BehaviorFieldPolicy
import com.lookie.opluskey.ui.row.BehaviorSettingsCard
import com.lookie.opluskey.ui.row.CardList
import com.lookie.opluskey.ui.row.CardRow
import com.lookie.opluskey.ui.state.command.CommandsSave
import com.lookie.opluskey.ui.write.write

/** 公共设置「接口与显示」里进入命令级设置的入口。 */
internal fun SettingsPage.commandBehaviorRow(
    enabled: Boolean,
    onClick: () -> Unit,
): CardRow =
    CardRow.Item(
        title = I18n.get(Strings.COMMAND_BEHAVIOR_TITLE),
        icon = PageIcons.CommandBehavior,
        arrow = true,
        enabled = enabled,
        onClick = onClick,
    )

/** 先选命令的抽屉：内置目录与自定义命令各一组。 */
@Composable
internal fun SettingsPage.CommandBehaviorPickerSheet(
    show: Boolean,
    commands: List<Command>,
    onDismiss: () -> Unit,
    onPick: (CommandBehaviorCatalog.Choice) -> Unit,
    onDismissFinished: () -> Unit,
) {
    PageSheet(
        show = show,
        title = I18n.get(Strings.COMMAND_BEHAVIOR_TITLE),
        onDismiss = onDismiss,
        onDismissFinished = onDismissFinished,
    ) {
        SectionTitle(
            I18n.get(Strings.COMMAND_BEHAVIOR_BUILTIN),
            insideMargin = SHEET_TITLE_MARGIN,
        )
        CardList(
            margin = 0.dp,
            colors = sheetCardColors(),
            rows = CommandBehaviorCatalog.builtInChoices.map { commandBehaviorChoiceRow(it, onPick) },
        )
        val custom = CommandBehaviorCatalog.customChoices(commands)
        if (custom.isNotEmpty()) {
            SectionTitle(
                I18n.get(Strings.COMMAND_BEHAVIOR_CUSTOM),
                insideMargin = SHEET_TITLE_MARGIN,
            )
            CardList(
                margin = 0.dp,
                colors = sheetCardColors(),
                rows = custom.map { commandBehaviorChoiceRow(it, onPick) },
            )
        }
    }
}

private fun commandBehaviorChoiceRow(
    choice: CommandBehaviorCatalog.Choice,
    onPick: (CommandBehaviorCatalog.Choice) -> Unit,
): CardRow =
    CardRow.Item(
        title = choice.label,
        icon = specIcon(choice.spec),
        arrow = true,
        onClick = { onPick(choice) },
    )

/**
 * 单条命令的设置弹窗。
 *
 * “跟随默认”开着时不存覆盖；关闭后立即写入出厂覆盖并展开该命令适用的行为设置。
 * “无操作时振动”没有可命中的命令身份，命令级不显示；“逐条提示”只属于串行多条命令，
 * 并行时显示但禁用，并说明此时只提示命令名。
 */
@Composable
internal fun SettingsPage.CommandBehaviorDialog(
    choice: CommandBehaviorCatalog.Choice?,
    show: Boolean,
    pageEnabled: Boolean,
    onDismiss: () -> Unit,
) {
    if (choice == null) return
    val config = configState.config.value
    val current = config.commandBehavior(choice.key)
    var lastOverride by remember(choice.key) { mutableStateOf(current) }
    LaunchedEffect(current) {
        if (current != null) lastOverride = current
    }
    val behavior = current ?: lastOverride ?: defaultCommandBehavior()
    val shown = behavior.asOwnSettings(config.global.colorOsApi)
    val command = choice.custom
    val fields =
        BehaviorFieldPolicy(
            showVibrateOnNone = false,
            showStepNotice = command?.supportsStepNotice == true,
            stepNoticeDisabledHint =
                if (command?.stepNoticeBlockedByParallel == true) {
                    I18n.get(Strings.COMMAND_BEHAVIOR_STEP_NOTICE_PARALLEL_DISABLED)
                } else {
                    null
                },
        )

    FrostedDialog(
        show = show,
        title = choice.label,
        subTitle = I18n.get(Strings.COMMAND_BEHAVIOR_SUBTITLE),
        onDismiss = onDismiss,
    ) {
        DialogBody {
            CardList(
                margin = 0.dp,
                rows =
                    listOf(
                        CardRow.Switch(
                            title = I18n.get(Strings.COMMAND_BEHAVIOR_FOLLOW_DEFAULT),
                            icon = PageIcons.MasterSwitch,
                            checked = current == null,
                            enabled = pageEnabled,
                        ) { follow ->
                            persistCommandFollow(choice.key, follow)
                        },
                    ),
            )
            AnimatedVisibility(
                visible = current != null,
                enter = VISIBILITY_ENTER,
                exit = VISIBILITY_EXIT,
            ) {
                Column {
                    Spacer(Modifier.height(12.dp))
                    BehaviorSettingsCard(
                        owner = shown,
                        enabled = pageEnabled,
                        hint = null,
                        cardMargin = 0.dp,
                        fields = fields,
                        onWrite = { values, field ->
                            persistCommandField(choice.key, values, field)
                        },
                        onStrengthCommit = { level ->
                            persistCommandBehavior(
                                choice.key,
                                behavior.copy(vibrateStrength = level),
                            )
                        },
                    )
                }
            }
        }
    }
}

private fun SettingsPage.persistCommandFollow(
    key: CommandBehaviorKey,
    follow: Boolean,
) {
    val config = configState.config.value
    val next =
        if (follow) {
            config.clearCommandBehavior(key)
        } else {
            config.setCommandBehavior(key, defaultCommandBehavior())
        }
    if (next == config) return
    write(next, "命令级按键行为：${if (follow) "跟随默认" else "关闭跟随默认"}（${key.value}）")
}

private fun SettingsPage.persistCommandField(
    key: CommandBehaviorKey,
    values: OwnSettingsValues,
    field: OwnField,
): Boolean {
    val config = configState.config.value
    val next = config.writeCommandBehavior(key, values, field)
    if (next == config) return true
    return write(next, "命令级按键行为：${field.name}（${key.value}）") != CommandsSave.Failed
}

private fun SettingsPage.persistCommandBehavior(
    key: CommandBehaviorKey,
    behavior: CommandBehavior,
): Boolean {
    val config = configState.config.value
    val next = config.setCommandBehavior(key, behavior)
    if (next == config) return true
    return write(next, "命令级按键行为：vibrate_strength（${key.value}）") != CommandsSave.Failed
}
