package com.lookie.opluskey.ui.screen

import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.model.KeyId
import com.lookie.opluskey.ui.RootTab
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.feedback.LocalTick
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.screen.combo.pickedAllEnabled
import com.lookie.opluskey.ui.screen.combo.togglePickedEnabled
import com.lookie.opluskey.ui.screen.command.COMMAND_LIST_PAGE
import com.lookie.opluskey.ui.state.binding.KeysEditState
import com.lookie.opluskey.ui.state.command.CommandListEditState
import com.lookie.opluskey.ui.style.MaterialBackdropProviderScope
import com.lookie.opluskey.ui.style.MaterialFloatingBarBlurScope
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBar
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarDefaults
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarItem
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarScrim
import io.github.suqi8.coui.kmp.basic.NavigationBar
import io.github.suqi8.coui.kmp.basic.NavigationBarDefaults
import io.github.suqi8.coui.kmp.basic.NavigationBarItem
import io.github.suqi8.coui.kmp.blur.LayerBackdrop
import io.github.suqi8.coui.kmp.theme.COUITheme

/**
 * 底部悬浮导航的实际高度（含系统手势区让位）。
 *
 *  与 COUI `FloatingNavigationBar` 的自身量法同源: 88dp 容器 + 超出 8dp 间距的导航条 inset。
 *  页面滚动内容与 FAB 用它让位, 背景仍铺到屏幕底, 底栏才能采到内容磨砂。
 */
@Composable
internal fun SettingsPage.rememberPageBottomBarHeight(): Dp {
    val density = LocalDensity.current
    val bottomInsetPx =
        maxOf(
            WindowInsets.navigationBars.getBottom(density),
            WindowInsets.captionBar.getBottom(density),
        )
    val bottomInset = with(density) { bottomInsetPx.toDp() }
    if (!configState.config.value.global.floatingBottomBar) {
        return NavigationBarDefaults.ItemHeight + bottomInset
    }
    val containerHeight =
        FloatingNavigationBarDefaults.VerticalOutSidePadding * 2 +
            FloatingNavigationBarDefaults.Height
    val insetTrim =
        FloatingNavigationBarDefaults.VerticalOutSidePadding -
            FloatingNavigationBarDefaults.NavigationBarDistance
    return containerHeight + (bottomInset - insetTrim).coerceAtLeast(0.dp)
}

/**
 * 底栏整套 —— 底部渐隐 + 悬浮胶囊（四个一级页）。
 *
 *  挂在根壳里、页面 `layerBackdrop` 之外: 胶囊与编辑工具栏都采当前一级页的内容, 不把自己录进取样层。
 *  **整颗胶囊在四个一级页之间保持同一个组合实例**（只换选中项）—— 点击后的按压回弹不会因为
 *  切页被销毁重建而截断；push 二级页时整颗底栏跟着根壳留在下层, 由上层页自然压住。
 *
 *  **编辑态**（按键页 / 命令列表页）：底栏隐藏，底部居中显示 `FloatingToolbar` 批量操作栏；
 *  右下角的编辑 FAB 变成「完成」FAB，退出编辑后底栏回来。
 */
@Composable
internal fun SettingsPage.PageBottomChrome(
    selected: RootTab,
    visible: Boolean,
    backdrop: LayerBackdrop?,
    pagers: PagePagers,
    modifier: Modifier = Modifier,
) {
    val onCommandList = pagers.commands.currentPage == COMMAND_LIST_PAGE
    val editing =
        when (selected) {
            RootTab.KEYS -> KeysEditState.editing
            RootTab.COMMANDS -> CommandListEditState.editing && onCommandList
            else -> false
        }
    val scrimAlpha by
        animateFloatAsState(
            targetValue = if ((visible || editing) && configState.config.value.global.floatingBottomBar) 1f else 0f,
            animationSpec = tween(durationMillis = 250, easing = EaseInOut),
            label = "PageBottomScrimAlpha",
        )
    Box(modifier, contentAlignment = Alignment.BottomCenter) {
        FloatingNavigationBarScrim(
            modifier = Modifier.align(Alignment.BottomCenter).alpha(scrimAlpha),
            color = COUITheme.colorScheme.backgroundWithCard,
        )
        MaterialBackdropProviderScope(backdrop) {
            RootTabBar(
                selected = selected,
                visible = visible,
            )
            //  编辑态工具栏（左右 FAB + 中间工具栏）套首页底栏那一档模糊参数
            MaterialFloatingBarBlurScope(backdrop) {
                when (selected) {
                    RootTab.KEYS -> {
                        KeysEditFloatingToolbar(
                            visible = editing,
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }

                    RootTab.COMMANDS -> {
                        if (onCommandList) {
                            CommandListEditFloatingToolbar(
                                visible = editing,
                                modifier = Modifier.align(Alignment.BottomCenter),
                            )
                        }
                    }

                    else -> {
                        @Suppress("UNUSED_EXPRESSION")
                        Unit
                    }
                }
            }
        }
    }
}

/** 按键页编辑工具栏 —— 全选 / 停用启用 / 删除，未勾选时后两颗禁用。 */
@Composable
private fun SettingsPage.KeysEditFloatingToolbar(
    visible: Boolean,
    modifier: Modifier,
) {
    val tick = LocalTick.current
    val cfg = configState.config.value
    val allKeys = cfg.allKeys.mapTo(HashSet()) { it.id }
    val allCombos = cfg.combos.mapTo(HashSet()) { it.id }
    val allPicked =
        KeysEditState.pickedKeys == allKeys && KeysEditState.pickedCombos == allCombos
    val turningOn = !pickedAllEnabled(cfg)
    val toggleLabel =
        I18n.get(
            if (turningOn) {
                "keys_enable"
            } else {
                "keys_disable"
            },
        )
    val hasSelection = KeysEditState.count > 0
    val actions =
        listOf(
            EditToolbarAction(
                icon = if (turningOn) PageIcons.MasterSwitch else PageIcons.Cancel,
                label = toggleLabel,
                enabled = hasSelection,
                onClick = {
                    tick()
                    togglePickedEnabled()
                },
            ),
            EditToolbarAction(
                icon = PageIcons.CommandDelete,
                label = I18n.get("common_delete"),
                enabled = hasSelection,
                danger = true,
                onClick = {
                    tick()
                    val deletable =
                        (KeysEditState.pickedKeys - KeyId.PLUS.id).isNotEmpty() ||
                            KeysEditState.pickedCombos.isNotEmpty()
                    if (deletable) KeysEditState.confirmDeletePicked = true
                },
            ),
        )
    EditFloatingToolbar(
        actions = actions,
        visible = visible,
        allSelected = allPicked,
        onToggleAll = {
            tick()
            KeysEditState.toggleAll(allKeys, allCombos)
        },
        onDone = {
            tick()
            KeysEditState.toggleEditing()
        },
        modifier = modifier,
    )
}

/** 命令列表编辑工具栏 —— 全选 / 删除，未勾选时删除禁用。 */
@Composable
private fun SettingsPage.CommandListEditFloatingToolbar(
    visible: Boolean,
    modifier: Modifier,
) {
    val tick = LocalTick.current
    val commands = configState.commands.value
    val allTokens = commands.mapTo(HashSet()) { it.token }
    val allPicked = allTokens.isNotEmpty() && CommandListEditState.picked == allTokens
    val actions =
        listOf(
            EditToolbarAction(
                icon = PageIcons.CommandDelete,
                label = I18n.get("common_delete"),
                enabled = CommandListEditState.count > 0,
                danger = true,
                onClick = {
                    tick()
                    CommandListEditState.confirmDeletePicked = true
                },
            ),
        )
    EditFloatingToolbar(
        actions = actions,
        visible = visible,
        allSelected = allPicked,
        onToggleAll = {
            tick()
            CommandListEditState.toggleAll(allTokens)
        },
        onDone = {
            tick()
            CommandListEditState.toggleEditing()
        },
        modifier = modifier,
    )
}

/**
 * 胶囊本体 —— 四个一级页并排。
 */
@Composable
private fun SettingsPage.RootTabBar(
    selected: RootTab,
    visible: Boolean,
) {
    val tick = LocalTick.current
    val floating = configState.config.value.global.floatingBottomBar
    val itemIcon: (RootTab, Boolean) -> androidx.compose.ui.graphics.vector.ImageVector = { tab, isSelected ->
        when (tab) {
            //  选中走填充版；命令页的 terminal-2 描边 / 填充都来自上游 3.60 的按引用生成。
            RootTab.HOME -> if (isSelected) PageIcons.TabHomeFilled else PageIcons.TabHome

            RootTab.KEYS -> if (isSelected) PageIcons.TabKeysFilled else PageIcons.TabKeys

            RootTab.COMMANDS -> if (isSelected) PageIcons.TabCommandsFilled else PageIcons.TabCommands

            RootTab.SETTINGS -> if (isSelected) PageIcons.TabSettingsFilled else PageIcons.TabSettings
        }
    }
    val itemLabel: (RootTab) -> String = { tab ->
        when (tab) {
            RootTab.HOME -> I18n.get("tab_home")
            RootTab.KEYS -> I18n.get("tab_keys")
            RootTab.COMMANDS -> I18n.get("tab_commands")
            RootTab.SETTINGS -> I18n.get("tab_settings")
        }
    }
    if (floating) {
        FloatingNavigationBar(visible = visible) {
            RootTab.entries.forEach { tab ->
                val isSelected = selected == tab
                FloatingNavigationBarItem(
                    selected = isSelected,
                    onClick = {
                        tick()
                        selectRootTab(tab)
                    },
                    icon = itemIcon(tab, isSelected),
                    label = itemLabel(tab),
                )
            }
        }
    } else {
        NavigationBar(visible = visible) {
            RootTab.entries.forEach { tab ->
                val isSelected = selected == tab
                NavigationBarItem(
                    selected = isSelected,
                    onClick = {
                        tick()
                        selectRootTab(tab)
                    },
                    icon = itemIcon(tab, isSelected),
                    label = itemLabel(tab),
                )
            }
        }
    }
}
