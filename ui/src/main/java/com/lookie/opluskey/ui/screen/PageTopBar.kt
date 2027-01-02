package com.lookie.opluskey.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.present.comboLabel
import com.lookie.opluskey.core.present.comboLabelOf
import com.lookie.opluskey.core.present.keyName
import com.lookie.opluskey.ui.RootTab
import com.lookie.opluskey.ui.Screen
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.chrome.HeaderIconButton
import com.lookie.opluskey.ui.chrome.HeaderMenuButton
import com.lookie.opluskey.ui.chrome.PageHeader
import com.lookie.opluskey.ui.kit.rememberMenuState
import com.lookie.opluskey.ui.kit.rememberRowIconColor
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.model.text.ACTIVITY_PICKER_TITLE
import com.lookie.opluskey.ui.model.text.BINDING_TITLE
import com.lookie.opluskey.ui.model.text.BRANCHES_TITLE
import com.lookie.opluskey.ui.model.text.COMBO_TITLE
import com.lookie.opluskey.ui.model.text.COMMANDS_TITLE
import com.lookie.opluskey.ui.model.text.DONATE_LIST_TITLE
import com.lookie.opluskey.ui.model.text.GENERAL_TITLE
import com.lookie.opluskey.ui.model.text.KEYS_TITLE
import com.lookie.opluskey.ui.screen.apppicker.AppPickerMenu
import com.lookie.opluskey.ui.screen.apppicker.labeledCount
import com.lookie.opluskey.ui.screen.apppicker.pickerSubtitle
import com.lookie.opluskey.ui.screen.binding.BindingKeyMenu
import com.lookie.opluskey.ui.screen.binding.BindingTabBand
import com.lookie.opluskey.ui.screen.binding.HeaderSettingsButton
import com.lookie.opluskey.ui.screen.combo.ComboEditMenu
import com.lookie.opluskey.ui.screen.command.BranchHeaderAdd
import com.lookie.opluskey.ui.screen.command.COMMAND_LIST_PAGE
import com.lookie.opluskey.ui.screen.command.CommandKindBand
import com.lookie.opluskey.ui.screen.command.branchOwnerLabel
import com.lookie.opluskey.ui.screen.home.HomeHeaderMenu
import com.lookie.opluskey.ui.state.binding.ComboEditState
import com.lookie.opluskey.ui.state.binding.KeyWatchState
import com.lookie.opluskey.ui.state.binding.KeysEditState
import com.lookie.opluskey.ui.state.command.CommandListEditState
import com.lookie.opluskey.ui.state.page.SettingsTarget
import com.lookie.opluskey.ui.state.page.SettingsTargetState
import com.lookie.opluskey.ui.wire.appNameOf
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.ScrollBehavior
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchBar
import io.github.suqi8.coui.kmp.basic.rememberTopAppBarSearchState
import io.github.suqi8.coui.kmp.blur.LayerBackdrop

/**
 * 顶栏 —— 标题 / 副标题 / 右上角动作 / 底下那条固定带，全部按页分派。
 *
 *  顶栏本身（[PageHeader]）不认识页面，只留几个槽位；「这一页该显示什么」全在这里。
 */
@Composable
internal fun SettingsPage.PageTopBar(
    s: Screen,
    scrollBehavior: ScrollBehavior,
    backdrop: LayerBackdrop,
    pagers: PagePagers,
) {
    //  展开式搜索的动画状态（OEnhance 同款）：收起时顶栏不占搜索带，点开才展开输入与取消键。
    //  两页不会同屏，共用一份 `searchExpanded`；`resetSession` 进新一趟时收掉。
    val searchState = rememberTopAppBarSearchState(active = picker.searchExpanded.value)
    PageHeader(
        title = pageTitle(s),
        // 大标题下面那行小标题走 COUI 2 官方 subtitle 槽位，折叠后保留。
        subtitle = pageSubtitle(s),
        // 右上角那几颗动作键按页分派：一级页默认不留顶栏按钮；
        // 「按键列表」页的公共按键设置是例外，进入编辑态后同样隐藏。
        // 顶栏只留一个 `actions` 槽位、不认识页面（见 [PageHeader]）。
        //
        //  「按键绑定」页不再提供进「自定义命令」页的入口；统一走底栏的「自定义命令」tab。
        actions = { PageActions(s) },
        scrollBehavior = scrollBehavior,
        backdrop = backdrop,
        //  四个一级页是底栏并列的 tab, 没有返回箭头; 子页照旧显示。
        //  按**本页是谁**判而不是按当前栈顶: 压栈 / 退栈转场期间底下那一页还在组合,
        //  按栈顶判会让根页在滑出 / 滑入的那一下短暂长出一颗返回箭头。
        showBack = RootTab.of(s) == null,
        //  只有顶级页（底栏四个 tab）折叠时保留副标题；子页照旧隐藏。
        hideSubtitleOnCollapse = RootTab.of(s) == null,
        // 顶栏底下那条**固定带**（三条带子各归各的页），见 [PageBottomBand]。
        bottomContent = { PageBottomBand(s, pagers) },
        searchState = searchState.takeIf { s == Screen.APP_PICKER || s == Screen.ACTIVITY_PICKER },
    )
}

/**
 * 这一页的大标题 —— **一张纯映射表**：一页一行，没有业务分支。
 *
 *  `CyclomaticComplexMethod` 在这类「一个大 `when`、每个分支一句常量」的地方没有意义
 *  （它的「复杂度」等于页数），拆成几张表反而要多维护几处；所以这里显式压掉，
 *  **不是因为改不动**。真出现需要判断的分支时，再拆。
 */
private fun SettingsPage.pageTitle(s: Screen): String =
    when (s) {
        // 首页标题 = **模块自己的名字**（`OPlusKey`，与 `app_name` 同一串）。
        //  不再显示宿主 Activity 那句「快捷键」：这一页是模块的门面，标题该说「这是谁」。
        Screen.SHORTCUTS -> {
            I18n.get("home_title")
        }

        Screen.SETTINGS -> {
            I18n.get("settings_title")
        }

        Screen.BINDING -> {
            BINDING_TITLE
        }

        // 「独立设置」= 这一档对公共项的覆盖，与公共那一页（「按键设置」）**不同名**：
        //  两页都叫「按键设置」时，用户分不清进的是默认值还是覆盖值。副标题写「在改哪一颗」
        //  （见 [pageSubtitle]）。
        Screen.KEY_SETTINGS -> {
            I18n.get("key_settings_title")
        }

        Screen.COMMANDS -> {
            COMMANDS_TITLE
        }

        // 「常用命令」：与绑定页那一段同名 —— 同一个东西在两处叫两个名字只是多一处要记。
        Screen.COMMON_COMMANDS -> {
            I18n.get("binding_common_commands")
        }

        Screen.BRANCHES -> {
            BRANCHES_TITLE
        }

        //  **不与「系统场景」同名**：那一页是这张表，这一页是表里某一块的某一档 ——
        //  两页都写「系统场景」时分不清退一层会回到哪里。
        Screen.SCENE_BINDING -> {
            I18n.get("command_branch_binding_title")
        }

        Screen.ACTION_PICKER -> {
            actionPickerRoute.title.ifBlank { I18n.get("command_add") }
        }

        Screen.CONDITION_PICKER -> {
            conditionPickerRoute.title.ifBlank { I18n.get("command_branch_pick_condition") }
        }

        Screen.COMMAND_BEHAVIOR -> {
            I18n.get("command_behavior_title")
        }

        Screen.APP_PICKER -> {
            //  这一页两个状态共用，主标题直接说这一趟做什么，挑的是谁交给标题下面那行小标题
            //  （「已选择: 微信」）—— 原来两件事挤在标题一个「选择应用」里，下面那行再拼一遍
            //  「打开应用 · 微信」，重复。
            //
            //  **多选那一趟（给条件挑前台应用）说的是「多选应用」**：那一趟点一行是勾选、右下角
            //  才落盘，写「打开应用」会被读成「点一下就打开它」。三档的判据与行尾图标、
            //  点行行为同一个 `appOnly` 家族，不另立一套。
            when {
                picker.forBranch -> I18n.get("app_picker_multi_title")
                picker.stopApp -> I18n.get("tool_stop_app")
                else -> I18n.get("tool_open_app")
            }
        }

        Screen.ACTIVITY_PICKER -> {
            ACTIVITY_PICKER_TITLE
        }

        Screen.DONATE_LIST -> {
            DONATE_LIST_TITLE
        }

        Screen.HELP -> {
            I18n.get("more_about_help")
        }

        Screen.GENERAL -> {
            GENERAL_TITLE
        }

        // 两页不同名：列表页写「组合键列表」，编辑页写「组合键」——
        //  顶栏一眼能看出自己在哪一层（在编哪一组由标题下面那行小标题说，见 [pageSubtitle]）。
        Screen.KEYS -> {
            KEYS_TITLE
        }

        Screen.COMBO_EDIT -> {
            COMBO_TITLE
        }
    }

/**
 * 顶栏大标题下面那行小标题按页分派 —— **每一页都有**（用户口径：副标题缺一页时
 * 顶栏矮一截，翻页 / 返回时整页跟着跳）。
 *
 * 首页那一行是**这个模块是干什么的**（`home.subtitle`），不是版本号：大标题已经是模块名，
 * 下面再跟一串 `1.4.0-debug-…` 对用户没有意义 —— 要看版本的去「更多选项」页，
 * 首页那张「激活状态」卡里也有一行。
 *
 * 「按键绑定」= **现在这一组**叫什么（「快捷键」或收集来的那颗键的名字）；
 * 「自定义命令」= 已保存的命令条数（[ConfigState.commands] 变了跟着重组）；
 * 「选择应用」= 这一趟要绑的应用名（见 `pickerSubtitle`）；
 * 其余各页要么是「在编谁」（[editingKeyName] / [branchOwnerLabel] / 组合名），
 * 要么一句静态的「这一页是什么」。
 *
 * `CyclomaticComplexMethod` 与 [pageTitle] 同一个口径显式压掉：这是一个「一页一行」的映射表，
 * 复杂度等于页数，没有可拆的分支。
 */
private fun SettingsPage.pageSubtitle(s: Screen): String =
    when (s) {
        // 首页这一行**不写版本号**（用户口径）：一句模块是干什么的，短，且不随构建变。
        //  版本只在下面「激活状态」那张卡里（见 `appVersionLabel`）。
        Screen.SHORTCUTS -> {
            I18n.get("home_subtitle")
        }

        Screen.SETTINGS -> {
            I18n.get("settings_subtitle")
        }

        // 停在哪一颗就写哪一颗：侧键那一组仍叫「快捷键」，收集来的键用它自己的名字。
        //  与顶栏 ⋮ 那份菜单（[BindingKeyMenu]）同一个口径：菜单第一项就是这句话 ——
        //  这一行是菜单里那个「当前值」在大标题下面的复述，不进菜单也知道自己在哪一组。
        Screen.BINDING -> {
            editingKeyName()
        }

        //  「独立设置」页：写**这一趟在改谁** —— 单键是键名、组合是成员键名连起来那一串。
        //  它由 `SettingsTargetState` 决定，与「从哪一页进来」无关（两页进的是同一页）。
        Screen.KEY_SETTINGS -> {
            settingsTargetLabel(SettingsTargetState.current)
        }

        // 一条都没保存时不报数（「已保存0条命令」读起来像统计，也不成句）——
        // 直接说「没有保存的命令」，与页内那块空态同一句话。
        Screen.COMMANDS -> {
            if (configState.commands.value.isEmpty()) {
                I18n.get("command_no_saved_commands")
            } else {
                I18n.format("command_saved_count", configState.commands.value.size)
            }
        }

        // 这一行说**这张清单有几条**（与绑定页那一段标题同一个数）：页内那一段自己带条数，
        // 顶栏这一行说的则是「钉住的有几条」，两者是同一件事的两种呈现。
        //
        //  条数**嵌进句子**（「已添加 3 个动作」）而不是拼成 `标题 (3)`：这一行是副标题，
        //  读的是一句说明，不是一个小标题 + 一格计数 —— 与「已保存 3 条命令」同一写法。
        //  一条都没有时同样不报数（「已添加 0 个动作」读起来像统计，也不成句），
        //  与上面「已保存的命令」那一页同一个口径。
        Screen.COMMON_COMMANDS -> {
            val count = configState.config.value.global.commonCommands.size
            if (count == 0) {
                I18n.get("common_commands_subtitle_empty")
            } else {
                I18n.format("common_commands_subtitle", count)
            }
        }

        Screen.ACTION_PICKER, Screen.CONDITION_PICKER -> {
            ""
        }

        Screen.COMMAND_BEHAVIOR -> {
            I18n.get("command_behavior_subtitle")
        }

        Screen.APP_PICKER -> {
            pickerSubtitle()
        }

        // 「条件执行」页这一行写**在编哪一颗键**（`「快捷键」` / `「侧键」+「电量 +」`）：
        //  这一页是从「按键绑定」的某颗键上进来的，进来之后整页再没有别处提过它是哪一颗 ——
        //  而「改的是哪一颗键」正是这一页最容易搞错的东西。哪一档手势不写在这里：它由顶栏下
        //  那条手势带说，两边各说一半（见 [branchOwnerLabel]）。
        Screen.BRANCHES -> {
            //  这一页的副标题自己排这一行（见 [PageTopBar] 的 `subtitleContentSlot`）；这句只在
            //  「没排」的极端情形下兜底 —— 与那一行里的名字同一份来源。
            branchOwnerLabel()
        }

        // 场景动作页：这一行写**在编第几块**（「场景 3」）—— 标题只写「场景动作」，
        //  而这一页改的是表里某一格，不写就分不出改的是哪一块。哪一档手势不写在这里：
        //  它由顶栏下那条手势带说，两边各说一半（与场景页那套同一个分工）。
        Screen.SCENE_BINDING -> {
            //  `+1` 之后再夹一道：这一位在**出栈清回 -1 之后**还会被画上几百毫秒（退场动画），
            //  不夹就会在那一段写着「场景 0」。
            I18n.format("command_branch_item", (sceneBinding.at + 1).coerceAtLeast(1))
        }

        // 二级页：这行小字说明**在看哪个应用**（页面标题只写「选择界面」，那一行放不下应用名）
        Screen.ACTIVITY_PICKER -> {
            picker.activityTarget?.let { appNameOf(it) }
                ?: I18n.get("app_picker_none_selected")
        }

        // 组合键编辑页：这一行写**在编哪一组**（`侧键 和 电量 +`）—— 标题只写「组合键」，
        //  而这一页改的是其中一档，不写就分不出在看哪一组。
        //  那一组刚被删掉（退场那一帧）时没有名字可写，交给下面那句兜底。
        //  实际画的是框（见 [pageSubtitleChips]），这一句同样只兜「没有框」的极端情形。
        Screen.COMBO_EDIT -> {
            val cfg = configState.config.value
            ComboEditState.editingId
                ?.let { id -> cfg.combos.firstOrNull { it.id == id } }
                //  **用 `comboLabel` 而不是 `comboLabelOf`**：按顺序那一档要念「A 后 B 再 C」，
                //  只看名字拼不出先后。
                ?.let { comboLabel(cfg, it) }
                ?: I18n.get("combo_pick_keys")
        }

        // 「按键功能」：这一页就是两张清单，标题已经说了叫什么，这一行说清单里是什么。
        Screen.KEYS -> {
            I18n.get("keys_entry_desc")
        }

        // 「捐赠列表」：与首页「捐赠打赏」那一行同一句（说的是这一页为什么存在）；
        //  页内空态那句「收到的每一份支持都会记在这里」讲的是列表本身，两处不混。
        Screen.DONATE_LIST -> {
            I18n.get("home_donate_summary")
        }

        Screen.HELP -> {
            I18n.get("help_subtitle")
        }

        // 「按键设置」（公共那份）：与每颗键自己那份「独立设置」相对 —— 这里改的是默认值。
        Screen.GENERAL -> {
            I18n.get("general_subtitle")
        }
    }

/**
 * 顶栏右上角那几颗动作键。
 *
 *  首页的 ⋮ 菜单放这里；「按键列表」页保留公共按键设置入口，编辑态隐藏。
 *  编辑态操作统一收在底部悬浮工具栏里（见 `PageBottomChrome`）。
 */
@Composable
private fun SettingsPage.PageActions(s: Screen) {
    when (s) {
        Screen.SHORTCUTS -> {
            val menu = rememberMenuState()
            Box {
                HeaderMenuButton(menu.anchor, onOpen = menu::show)
                HomeHeaderMenu(
                    preciseClick = menu.anchor,
                    open = menu.open,
                    onOpenChange = { menu.dismiss() },
                )
            }
        }

        Screen.KEYS -> {
            if (!KeysEditState.editing) {
                HeaderGeneralSettingsButton()
            }
        }

        Screen.BINDING -> {
            val menu = rememberMenuState()
            HeaderSettingsButton(SettingsTarget.Key(KeyWatchState.editing(configState.config.value)))
            //  菜单弹层收在末颗按钮的 `Box` 里，不作为 `actions` 行的平级子项：
            //  否则 `Arrangement.spacedBy` 会在它那格 0 宽子项前多插一档间距，把整组按钮推离右边距。
            Box {
                HeaderMenuButton(menu.anchor, onOpen = menu::show)
                BindingKeyMenu(preciseClick = menu.anchor, open = menu.open, onOpenChange = { menu.dismiss() })
            }
        }

        Screen.APP_PICKER -> {
            AppPickerMenu()
        }

        // 「条件执行」页那颗「添加」：这一页唯一的加法入口。右下角只留「确认」一颗 FAB，
        //  加法放在「这一页有什么」那一层的工具位置上（用户口径）。
        Screen.BRANCHES -> {
            BranchHeaderAdd()
        }

        Screen.COMBO_EDIT -> {
            val menu = rememberMenuState()
            ComboEditState.editingId?.let {
                HeaderSettingsButton(SettingsTarget.Combo(it))
            }
            Box {
                HeaderMenuButton(menu.anchor, onOpen = menu::show)
                ComboEditMenu(preciseClick = menu.anchor, open = menu.open, onOpenChange = { menu.dismiss() })
            }
        }

        // 「按键设置」/「独立设置」两页各一颗「重置」（`restore`）——
        //  重置的是**这一页上的那几项**，不是整个模块（那一档正门在首页 ⋮ 里）。
        Screen.GENERAL -> {
            HeaderReset(ResetScope.GENERAL)
        }

        Screen.KEY_SETTINGS -> {
            HeaderReset(ResetScope.KEY_SETTINGS)
        }

        Screen.COMMAND_BEHAVIOR -> {
            HeaderReset(ResetScope.COMMAND_BEHAVIOR)
        }

        else -> {
            // 其余页顶栏没有动作
        }
    }
}

/** 按键列表页顶栏的公共按键设置入口 —— 编辑态由调用点隐藏。 */
@Composable
private fun SettingsPage.HeaderGeneralSettingsButton() {
    val writable = pageWritable()

    HeaderIconButton(
        onClick = { navTo(Screen.GENERAL) },
        enabled = writable,
    ) {
        Icon(
            PageIcons.SettingsCog,
            contentDescription = I18n.get("general_title"),
            tint =
                rememberRowIconColor(
                    enabled = writable,
                    label = "HeaderGeneralSettingsIcon",
                ).value,
        )
    }
}

/**
 * 顶栏底下那条**固定带**（三条带子各归各的页）。
 *
 *  不能各页各叠一层浮层（自带取样层 / 模糊 / 半透明底 / 内容里等高占位），统一搬进顶栏这个
 *  `bottomContent` 槽位：位置、底色、模糊、下沿那条细线都由顶栏那一份负责，见 [PageHeader]
 *  与三个带子自己的 KDoc。
 *  带子跨度与内容高度都各自报给页面级状态（[SettingsPage.bands]），页内那个占位
 *  Spacer 读 —— 带子与内容分处两棵树，只有这一条路能对齐。
 */
@Composable
private fun SettingsPage.PageBottomBand(
    s: Screen,
    pagers: PagePagers,
) {
    when (s) {
        //  按键绑定 / 组合键编辑 / 场景动作三页的手势带走顶栏底下的 COUI `TabRow`
        Screen.BINDING, Screen.COMBO_EDIT, Screen.SCENE_BINDING -> {
            BindingTabBand(s, pagers)
        }

        Screen.COMMANDS -> {
            val onCommandList = pagers.commands.currentPage == COMMAND_LIST_PAGE
            val showTabs = !(CommandListEditState.editing && onCommandList)
            //  外层量高度：进出场动画逐帧改变它，内容顶占位跟着平滑收放，不跳一档。
            Box(Modifier.fillMaxWidth().onSizeChanged { bands[Screen.COMMANDS].report(it.height) }) {
                AnimatedVisibility(
                    visible = showTabs,
                    enter = expandVertically(animationSpec = tween(240)) + fadeIn(tween(240)),
                    exit = shrinkVertically(animationSpec = tween(200)) + fadeOut(tween(160)),
                ) {
                    CommandKindBand(pagers.commands)
                }
            }
        }

        // 「常用命令」页没有带子：它不是「某一档手势」，也没有分页器 —— 一张清单到底。
        Screen.COMMON_COMMANDS -> {
        }

        // 「系统场景」页**没有带子**：翻转之后一张表里每块自带三档，页面不再按手势分页，
        //  所以这一页既没有分段控件、也不占带子那一段高度（见 `BranchScreen` 的布局）。
        Screen.BRANCHES -> {
            //  这一页没有带子（见上一行）
        }

        Screen.APP_PICKER -> {
            TopAppBarSearchBar(
                query = picker.filter.value,
                onQueryChange = { next ->
                    picker.filter.value =
                        if (picker.filter.value.isEmpty()) next.trimStart() else next
                },
                expanded = picker.searchExpanded.value,
                onExpandedChange = { active ->
                    picker.searchExpanded.value = active
                    if (!active) picker.filter.value = ""
                },
                cancelText = I18n.get("dialog_cancel"),
                label =
                    labeledCount(
                        I18n.get("app_picker_search_app"),
                        appPickerUi.shown.size,
                        picker.filter.value,
                    ),
                modifier = Modifier.onSizeChanged { bands[Screen.APP_PICKER].report(it.height) },
            )
        }

        // 二级页那条搜索带与上面同一套，只是搜索词与上报高度各归各的
        Screen.ACTIVITY_PICKER -> {
            TopAppBarSearchBar(
                query = picker.activityFilter.value,
                onQueryChange = { next ->
                    picker.activityFilter.value =
                        if (picker.activityFilter.value.isEmpty()) next.trimStart() else next
                },
                expanded = picker.searchExpanded.value,
                onExpandedChange = { active ->
                    picker.searchExpanded.value = active
                    if (!active) picker.activityFilter.value = ""
                },
                cancelText = I18n.get("dialog_cancel"),
                label =
                    labeledCount(
                        I18n.get("app_picker_search_activity"),
                        picker.entryCount.value,
                        picker.activityFilter.value,
                    ),
                modifier = Modifier.onSizeChanged { bands[Screen.ACTIVITY_PICKER].report(it.height) },
            )
        }

        // 首页 / 设置 /「捐赠列表」都没有固定带。
        //  「按键设置」（按键级那一页）也不摆：它是一次把四节看完的直列，没有档可切。
        Screen.SHORTCUTS, Screen.SETTINGS, Screen.HELP, Screen.DONATE_LIST, Screen.GENERAL,
        Screen.KEY_SETTINGS, Screen.KEYS, Screen.ACTION_PICKER, Screen.CONDITION_PICKER,
        Screen.COMMAND_BEHAVIOR,
        -> {
            // 这几页不摆固定带
        }
    }
}

/**
 * 当前这颗键在界面上叫什么 —— 侧键那一组仍叫「快捷键」，收集来的键用它自己的名字。
 *
 *  与「按键绑定」页那组名同一个口径（顶栏 ⋮ 菜单第一项就是这句话）：那一页的顶栏副标题、
 *  分叉页的「在编哪一档」都用它，免得同一个东西两处两个叫法。
 *
 *  住在这一层而不是 `ui/model/PageCopy`：它读的是页面状态（在编辑哪颗键），
 *  而 `ui/model` 只放纯展示数据，不许反持页面。
 */
internal fun SettingsPage.editingKeyName(): String =
    KeyWatchState
        .editing(configState.config.value)
        .let { if (it.isCustom) it.label else I18n.get("binding_section_keys") }

/**
 * 「独立设置」页那一行副标题 —— 在改**哪一颗键 / 哪一组组合**。
 *
 *  组合走 `comboLabel`（成员键名连起来，`「侧键」和「电量 +」`）：它才是用户认得出的名字，
 *  `cmb1` 只是内部 id，写出来等于什么都没说。单键走 `KeyId.label`（侧键 / 用户起的名字）。
 *
 *  放在这一层而不是 `SettingsTarget` 上：取名字要用 `comboLabel` 与配置里的键名表，
 *  那是界面层的东西，`ui/state` 不该反持。
 */
internal fun SettingsPage.settingsTargetLabel(target: SettingsTarget): String {
    val cfg = configState.config.value
    return when (target) {
        is SettingsTarget.Key -> {
            keyName(target.id)
        }

        is SettingsTarget.Combo -> {
            cfg.combos
                .firstOrNull { it.id == target.id }
                //  **组合走 `comboLabel`**：按顺序那一档要念「A 后 B 再 C」，只拼成员名读不出先后。
                ?.let { comboLabel(cfg, it) }
                // 那一组刚被删掉（退场那一帧）：报 id 总比空串强，页面自己会退
                ?: comboLabelOf(listOf(target.id))
        }
    }
}
