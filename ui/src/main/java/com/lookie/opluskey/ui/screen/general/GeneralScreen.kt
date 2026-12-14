package com.lookie.opluskey.ui.screen.general

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.i18n.Strings
import com.lookie.opluskey.core.model.OwnField
import com.lookie.opluskey.core.model.OwnSettingsValues
import com.lookie.opluskey.core.present.CommandBehaviorCatalog
import com.lookie.opluskey.ui.Screen
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.chrome.PageScrollColumn
import com.lookie.opluskey.ui.chrome.currentHeaderHeight
import com.lookie.opluskey.ui.kit.SectionTitle
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.row.BehaviorSettingsCard
import com.lookie.opluskey.ui.row.CardList
import com.lookie.opluskey.ui.row.CardRow
import com.lookie.opluskey.ui.screen.binding.ClickDelayCard
import com.lookie.opluskey.ui.screen.binding.SHOW_COMMON_COMMANDS
import com.lookie.opluskey.ui.screen.binding.clickGlobalParams
import com.lookie.opluskey.ui.screen.combo.HoldComboCard
import com.lookie.opluskey.ui.screen.combo.WaitComboCard
import com.lookie.opluskey.ui.screen.combo.comboPublicParams
import com.lookie.opluskey.ui.screen.pageWritable
import com.lookie.opluskey.ui.write.setColorOsApi
import com.lookie.opluskey.ui.write.setKeepAwake
import com.lookie.opluskey.ui.write.setMiniWindowAnim
import com.lookie.opluskey.ui.write.setNoticeMode
import com.lookie.opluskey.ui.write.setStepNotice
import com.lookie.opluskey.ui.write.setToastTemplate
import com.lookie.opluskey.ui.write.setVibrate
import com.lookie.opluskey.ui.write.setVibrateOnNone
import com.lookie.opluskey.ui.write.setVibrateStrength
import com.lookie.opluskey.ui.write.setVibrationPattern
import io.github.suqi8.coui.kmp.basic.ScrollBehavior

/**
 * 「按键设置」页 —— 公共那份，**唯一的入口是首页「按键操作」卡的第二行**。
 *
 *  「按键绑定」页与「组合键编辑」页顶栏那颗设置键进的是**这一档**的「独立设置」
 *  （`Screen.KEY_SETTINGS`，见 `KeySettingsScreen`）—— 名字差一个字、改的对象完全不同：
 *  那一页改「这一颗键 / 这一组组合自己的覆盖」，本页改**所有档共用的默认值**。
 *  （「按键功能」页顶栏原先也有一颗进这里的齿轮，现在那一页顶栏只有「编辑 / 完成」。）
 *
 *  三节：**接口与显示**（走 ColorOS 专属接口还是 AOSP 标准接口、绑定页摆不摆常用命令）、**按键行为**（振动 / 执行提示）
 *  与**组合按键设置**（无操作时怎么走 / 两颗键之间等多久）。三节吃同一道闸 ——
 *  与首页那几行完全一致（模块总闸 + 链路齐 + 配置可写）。
 *
 * ## 与「独立设置」的关系
 *
 *  这一页上的都是**默认值**；每颗键（以及每一组组合键）可以在自己的「独立设置」页里
 *  另设一份，那几项**优先于**这里的 —— 判据只有一处：`Config` 上那五个 `xxxFor(owner)`。
 */
@Composable
internal fun SettingsPage.GeneralScreen(scrollBehavior: ScrollBehavior) {
    val pageEnabled = pageWritable()
    var pickerOpen by remember { mutableStateOf(false) }
    var dialogOpen by remember { mutableStateOf(false) }
    var openDialogAfterPicker by remember { mutableStateOf(false) }
    var selectedCommand by remember { mutableStateOf<CommandBehaviorCatalog.Choice?>(null) }
    PageScrollColumn(scrollBehavior = scrollBehavior) {
        // 顶栏叠在内容上，顶部要自己让出（动态值）。
        //  **不再另加 [PAGE_TOP_PADDING]**：这一页首行就是小标题，它自带的上间距（16 + 8）
        //  已经够撑开（与首页、更多选项同一笔账）。
        Spacer(Modifier.height(currentHeaderHeight(scrollBehavior)))

        //  块与块之间的间距由小标题自带（与首页同一套），页面不再写 `Spacer`。
        SectionTitle(I18n.get(Strings.GENERAL_SECTION_INTERFACE))
        InterfaceCard(pageEnabled, onCommandBehavior = { pickerOpen = true })
        SectionTitle(I18n.get(Strings.HOME_BINDING_CARD_TITLE))
        ActionsCard(pageEnabled)
        //  —— 单键（判定时机 + 连击等待窗口 + 单击和多击和长按延迟）——
        //  这一节是**全局默认值**：没开「使用独立设置」的键都按这一份判。
        //  前两行不吃「有没有多击手势」那道闸 —— 单键也要有个地方改「按下之后等多久」；
        //  第三行（三档「后长按」共用的按住时长）同样一直可调（用户口径「公共设置始终不禁用」）。
        //  逐键那一份在独立设置页里，闸门不同（见 `clickKeyParams`）。
        SectionTitle(I18n.get(Strings.KEY_SETTINGS_CLICK))
        ClickDelayCard(clickGlobalParams(pageEnabled))
        //  组合键那几项 —— 从「按键功能」页搬来：它们是**全局**设置，与「有哪几颗键」无关，
        //  与上面两节同一类。**按触发方式分成两节两张卡**（用户口径）：一条组合只认一种触发方式，
        //  两种方式的参数互不相干，并在一张卡里读起来像「同一套设置的四个旋钮」。
        //  两张卡本身在 `:combo` 包，与某一组「独立设置」页用的是同一份 —— 那边只换状态源。
        val combo = comboPublicParams(pageEnabled)
        SectionTitle(I18n.get(Strings.COMBO_SECTION_WAIT))
        WaitComboCard(combo)
        SectionTitle(I18n.get(Strings.COMBO_SECTION_HOLD))
        HoldComboCard(combo)
    }
    CommandBehaviorPickerSheet(
        show = pickerOpen,
        commands = configState.commands.value,
        onDismiss = {
            pickerOpen = false
            openDialogAfterPicker = false
        },
        onPick = { choice ->
            selectedCommand = choice
            openDialogAfterPicker = true
            pickerOpen = false
        },
        onDismissFinished = {
            if (openDialogAfterPicker) {
                openDialogAfterPicker = false
                dialogOpen = true
            }
        },
    )
    CommandBehaviorDialog(
        choice = selectedCommand,
        show = dialogOpen,
        pageEnabled = pageEnabled,
        onDismiss = { dialogOpen = false },
    )
}

/**
 * 「接口与显示」那张卡 —— 走 ColorOS 专属系统接口，还是 AOSP 标准接口；外加「显示常用命令」
 * 这一条只管页面显示的开关。
 *
 *  单独一张卡而不是塞进「按键行为」：接口那一条决定的是**命令怎么落地**（走哪套系统接口），
 *  「显示常用命令」决定的是**绑定页上摆不摆那一段** —— 两条都不碰「执行时振不振动、弹不弹提示」，
 *  与那张卡不是一件事。
 */
@Composable
private fun SettingsPage.InterfaceCard(
    pageEnabled: Boolean,
    onCommandBehavior: () -> Unit,
) {
    val cfg = configState.config.value
    val colorOs = cfg.global.colorOsApi
    CardList(
        rows =
            buildList {
                add(
                    CardRow.Switch(
                        title = I18n.get(Strings.HOME_COLOROS_TITLE),
                        icon = PageIcons.ColorOsLink,
                        checked = colorOs,
                        // 吃整页总闸（含主开关自己）：主开关一关，这一行跟着灰
                        enabled = pageEnabled,
                    ) {
                        setColorOsApi(it)
                    },
                )
                //  「熄屏判定时短暂唤醒 CPU」—— 延时判定枪（双击窗口 / 长按 / 连发 / 组合）
                //  在深睡里靠 postDelayed 到点，不顶 CPU 就会熄屏那一按没反应。机制开关，默认开；
                //  明确摆出来让人能关掉，避免被当成后台偷偷保活。与「走哪套接口」同类：决定判定
                //  怎么落地，吃整页总闸。拨完注入侧每次判定现读配置，立即生效。
                add(
                    CardRow.Switch(
                        title = I18n.get(Strings.HOME_KEEP_AWAKE_TITLE),
                        summaryOn = I18n.get(Strings.HOME_KEEP_AWAKE_DESC_ON),
                        summaryOff = I18n.get(Strings.HOME_KEEP_AWAKE_DESC_OFF),
                        icon = PageIcons.ScreenOffJudge,
                        checked = cfg.global.keepAwake,
                        enabled = pageEnabled,
                    ) {
                        setKeepAwake(it)
                    },
                )
                //  「前台转小窗时使用动画」：`zoom:mini` 那一下要不要播缩小动画。
                //  关（默认）= 原地收、无动画；开 = 调框架自己的切换（`toggleFlexibleWindow`，
                //  落点与动画都由服务端算，配方见 `docs/features/zoom-window/notes.md` §六之二），
                //  没受理才退「先原地收、再补播框架动画」那一档。
                //  放在这一张卡里而不是「按键行为」：它与「走哪套系统接口」同一类（决定命令怎么落地），
                //  与振动 / 提示那几项不是一件事。
                add(
                    CardRow.Switch(
                        title = I18n.get(Strings.HOME_MINI_ANIM_TITLE),
                        summaryOn = I18n.get(Strings.HOME_MINI_ANIM_DESC_ON),
                        summaryOff = I18n.get(Strings.HOME_MINI_ANIM_DESC_OFF),
                        icon = PageIcons.MiniAnim,
                        checked = cfg.global.miniWindowAnim,
                        enabled = pageEnabled,
                    ) {
                        setMiniWindowAnim(it)
                    },
                )
                add(commandBehaviorRow(enabled = pageEnabled, onClick = onCommandBehavior))
                //  「管理常用命令」—— 进清单页（收录哪几条、每条叫什么、换哪颗图标）。
                //  **不再配一颗「显示常用命令」**：常用命令本来就只是快捷方式，露不露由清单里
                //  有没有东西决定（空清单那一段只剩一行「去添加」），多一颗开关只是让人去关一个
                //  本该由内容决定的事。配置位仍留着（老配置读得懂），执行侧也照旧。
                if (SHOW_COMMON_COMMANDS) {
                    add(manageCommonCommandsRow(enabled = pageEnabled))
                }
            },
    )
}

/**
 * 「按键行为」那张卡 —— 振动反馈（+ 开着时的振动强度）/ 执行时提示（都是**全局**项，不分手势）。
 *
 *  「长按连发」那几个设置不在这张卡里（它们只管长按那一个手势，摆在首页会让人以为对三个手势
 *  都生效，见 `LongRepeatCard`）。
 */
@Composable
private fun SettingsPage.ActionsCard(pageEnabled: Boolean) {
    BehaviorSettingsCard(
        owner = configState.config.value.global,
        enabled = pageEnabled,
        hint = null,
        onWrite = { values, field -> writeGlobalBehavior(values, field) },
        onStrengthCommit = { level -> setVibrateStrength(level) },
    )
}

/**
 * 公共页的「按键行为」写入口 —— 按 [OwnField] 把共用卡交回来的那一格落到 `global`。
 *
 *  卡片的行与弹窗由 [BehaviorSettingsCard] 统一提供；这里只负责「公共设置」这一侧的落点。
 */
private fun SettingsPage.writeGlobalBehavior(
    values: OwnSettingsValues,
    field: OwnField,
) {
    when (field) {
        OwnField.VIBRATE -> {
            setVibrate(values.vibrate)
        }

        OwnField.VIBRATE_ON_NONE -> {
            setVibrateOnNone(values.vibrateOnNone)
        }

        OwnField.STRENGTH -> {
            setVibrateStrength(values.vibrateStrength)
        }

        OwnField.PATTERN -> {
            setVibrationPattern(values.vibrationPattern)
        }

        OwnField.MODE -> {
            setNoticeMode(values.noticeMode)
        }

        OwnField.STEP_NOTICE -> {
            setStepNotice(values.stepNotice)
        }

        OwnField.TEMPLATE -> {
            setToastTemplate(values.toastTemplate)
        }

        OwnField.USE_OWN -> {
            // 公共页没有「使用独立设置」这一项；共用卡也不会从这一页写出这一位。
        }
    }
}

/**
 * 「管理常用命令」那一行 —— 进清单页（收录哪几条、每条叫什么、换哪颗图标）。
 *
 *  **单独一行，不再与上面一颗开关配成对**：那一段露不露已经由清单内容决定（见 `InterfaceCard`）。
 *  行尾箭头：点开是一整页。
 *
 *  **不画副标题**（用户口径）：标题已经说清这一行去哪，「添加、改名、换图标与固定」是进去
 *  之后才看得到的东西，摆在这一行只是把同一件事说两遍。
 */
private fun SettingsPage.manageCommonCommandsRow(enabled: Boolean): CardRow =
    CardRow.Item(
        title = I18n.get(Strings.COMMON_COMMANDS_MANAGE),
        icon = PageIcons.CommonCommandsManage,
        arrow = true,
        enabled = enabled,
        onClick = { navTo(Screen.COMMON_COMMANDS) },
    )
