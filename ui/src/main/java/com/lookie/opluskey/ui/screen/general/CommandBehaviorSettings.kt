package com.lookie.opluskey.ui.screen.general

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.lookie.opluskey.core.i18n.I18n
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
import com.lookie.opluskey.core.present.ActionCatalog
import com.lookie.opluskey.core.present.CommandBehaviorCatalog
import com.lookie.opluskey.ui.Screen
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.chrome.PageScrollColumn
import com.lookie.opluskey.ui.chrome.currentHeaderHeight
import com.lookie.opluskey.ui.feedback.rememberTick
import com.lookie.opluskey.ui.kit.DialogBody
import com.lookie.opluskey.ui.kit.FrostedDialog
import com.lookie.opluskey.ui.kit.SectionTitle
import com.lookie.opluskey.ui.kit.titleWithCount
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.model.icon.tileIcon
import com.lookie.opluskey.ui.model.page.CARD_CORNER
import com.lookie.opluskey.ui.model.theme.VISIBILITY_ENTER
import com.lookie.opluskey.ui.model.theme.VISIBILITY_EXIT
import com.lookie.opluskey.ui.row.BehaviorFieldPolicy
import com.lookie.opluskey.ui.row.BehaviorSettingsCard
import com.lookie.opluskey.ui.screen.pageWritable
import com.lookie.opluskey.ui.state.command.CommandsSave
import com.lookie.opluskey.ui.style.rowStartIcon
import com.lookie.opluskey.ui.write.write
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.ScrollBehavior
import io.github.suqi8.coui.kmp.basic.TagView
import io.github.suqi8.coui.kmp.basic.TagViewDefaults
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.COUILayoutGrid

/** 公共设置「接口与显示」里进入命令级设置的入口 —— 打开命令选择路由页。 */
@Composable
internal fun SettingsPage.commandBehaviorRow(enabled: Boolean) {
    val tick = rememberTick()
    ArrowPreference(
        title = I18n.get("command_behavior_title"),
        startAction = rowStartIcon(PageIcons.CommandBehavior),
        enabled = enabled,
        onClick = {
            tick()
            navTo(Screen.COMMAND_BEHAVIOR)
        },
    )
}

/**
 * 「命令级按键行为」路由页 —— 按动作目录分组列出命令，点一条在同一页上叠设置窗。
 *
 *  原先入口用 `ActivityDialogPreference` 整页浮层挑命令；这里换成与动作 / 场景选择页
 *  同一套路由页与卡片列表，后续设置窗直接叠在本页上，关掉后留在列表里可继续挑下一条。
 */
@Composable
internal fun SettingsPage.CommandBehaviorPage(scrollBehavior: ScrollBehavior) {
    val pageEnabled = pageWritable()
    val tick = rememberTick()
    var selectedCommand by remember { mutableStateOf<CommandBehaviorCatalog.Choice?>(null) }
    var dialogOpen by remember { mutableStateOf(false) }
    val customCommands = configState.commands.value
    val customChoices = CommandBehaviorCatalog.customChoices(customCommands)
    val cfg = configState.config.value
    val groups =
        buildList {
            CommandBehaviorCatalog.builtInChoiceGroups.forEach { (title, choices) ->
                add(ActionCatalog.groupTitleLabel(title) to choices)
            }
            if (customChoices.isNotEmpty()) {
                add(I18n.get("command_saved_commands") to customChoices)
            }
        }

    PageScrollColumn(scrollBehavior = scrollBehavior) {
        Spacer(Modifier.height(currentHeaderHeight(scrollBehavior)))
        groups.forEach { (title, choices) ->
            SectionTitle(titleWithCount(title, choices.size))
            Card(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = COUILayoutGrid.CardMarginHorizontal),
                cornerRadius = CARD_CORNER,
            ) {
                CardListGroup {
                    choices.forEachIndexed { index, choice ->
                        item(key = index) {
                            ArrowPreference(
                                title = choice.label,
                                startAction = rowStartIcon(tileIcon(choice.spec)),
                                endActions = { CommandBehaviorTag(modified = choice.key in cfg.commandBehaviors) },
                                enabled = pageEnabled,
                                onClick = {
                                    tick()
                                    selectedCommand = choice
                                    dialogOpen = true
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    CommandBehaviorDialog(
        choice = selectedCommand,
        show = dialogOpen,
        pageEnabled = pageEnabled,
        onDismiss = { dialogOpen = false },
    )
}

/** 命令行尾的状态标签：未覆盖用描边「默认」，有命令级覆盖用实心「已修改」。 */
@Composable
private fun CommandBehaviorTag(modified: Boolean) {
    val scheme = COUITheme.colorScheme
    if (modified) {
        TagView(
            text = I18n.get("command_behavior_tag_modified"),
            colors =
                TagViewDefaults.tagViewColors(
                    containerColor = scheme.primary,
                    contentColor = scheme.onPrimary,
                ),
        )
    } else {
        TagView(
            text = I18n.get("command_behavior_tag_default"),
            colors =
                TagViewDefaults.tagViewColors(
                    containerColor = Color.Transparent,
                    contentColor = scheme.primary,
                    strokeColor = scheme.primary,
                ),
            strokeWidth = 1.dp,
        )
    }
}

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
                    I18n.get("command_behavior_step_notice_parallel_disabled")
                } else {
                    null
                },
        )

    FrostedDialog(
        show = show,
        title = choice.label,
        subTitle = I18n.get("command_behavior_subtitle"),
        onDismiss = onDismiss,
    ) {
        DialogBody {
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = CARD_CORNER,
            ) {
                CardListGroup {
                    item {
                        SwitchPreference(
                            checked = current == null,
                            onCheckedChange = { follow ->
                                persistCommandFollow(choice.key, follow)
                            },
                            title = I18n.get("command_behavior_follow_default"),
                            startAction = rowStartIcon(PageIcons.MasterSwitch),
                            enabled = pageEnabled,
                        )
                    }
                }
            }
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
