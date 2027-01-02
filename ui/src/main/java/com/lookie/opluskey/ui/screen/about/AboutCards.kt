package com.lookie.opluskey.ui.screen.about

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.lookie.opluskey.core.DEBUG_PROBE
import com.lookie.opluskey.core.config.ConfigProfiles
import com.lookie.opluskey.core.config.isDefaultProfile
import com.lookie.opluskey.core.i18n.AppLanguage
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.model.GlobalConfig
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.dialog.PickerOption
import com.lookie.opluskey.ui.dialog.SinglePickerDialog
import com.lookie.opluskey.ui.feedback.LocalTick
import com.lookie.opluskey.ui.feedback.switchToNotice
import com.lookie.opluskey.ui.feedback.writeAndNotice
import com.lookie.opluskey.ui.kit.SECTION_TITLE_PAD_TOP
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.model.page.CARD_CORNER
import com.lookie.opluskey.ui.model.page.ROW_ICON_SIZE
import com.lookie.opluskey.ui.model.page.STEP_PICKER_MAX_HEIGHT
import com.lookie.opluskey.ui.model.text.languageLabel
import com.lookie.opluskey.ui.model.text.paletteLabel
import com.lookie.opluskey.ui.model.text.themeTitle
import com.lookie.opluskey.ui.model.theme.AppTheme
import com.lookie.opluskey.ui.model.theme.EASING_EMPHASIZED_ACCEL
import com.lookie.opluskey.ui.model.theme.EASING_EMPHASIZED_DECEL
import com.lookie.opluskey.ui.model.theme.PagePalette
import com.lookie.opluskey.ui.model.theme.VISIBILITY_ENTER_MS
import com.lookie.opluskey.ui.model.theme.VISIBILITY_EXIT_MS
import com.lookie.opluskey.ui.row.PageDropdownRow
import com.lookie.opluskey.ui.row.SliderRow
import com.lookie.opluskey.ui.row.SliderSpec
import com.lookie.opluskey.ui.state.host.UpdateState
import com.lookie.opluskey.ui.style.LocalReduceRowIcons
import com.lookie.opluskey.ui.style.dropdownRowIcon
import com.lookie.opluskey.ui.style.rowStartIcon
import com.lookie.opluskey.ui.style.tinted
import com.lookie.opluskey.ui.wire.linkChecks
import com.lookie.opluskey.ui.write.setDetailedKeySettings
import com.lookie.opluskey.ui.write.setFloatingBottomBar
import com.lookie.opluskey.ui.write.setLanguage
import com.lookie.opluskey.ui.write.setMonetColors
import com.lookie.opluskey.ui.write.setPageScale
import com.lookie.opluskey.ui.write.setPredictiveBack
import com.lookie.opluskey.ui.write.setRandomIconTint
import com.lookie.opluskey.ui.write.setReduceIcons
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.CardListPosition
import io.github.suqi8.coui.kmp.basic.DropdownEntry
import io.github.suqi8.coui.kmp.basic.DropdownItem
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.LocalCardListPosition
import io.github.suqi8.coui.kmp.basic.preciseClickAnchor
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.CardEntranceItem
import io.github.suqi8.coui.kmp.preference.CardEntrancePreference
import io.github.suqi8.coui.kmp.preference.CardEntrancePreferenceDefaults
import io.github.suqi8.coui.kmp.preference.CardEntranceType
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.COUILayoutGrid
import io.github.suqi8.coui.kmp.utils.PressFeedbackType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// 「更多选项」页里那几张卡 —— 从 `AboutScreen.kt` 拆出来。
//
//  `AboutScreen` 原来是一个 378 行的函数，从头到尾平铺五段内容 + 三个菜单。按**一张卡**切开之后：
//   · 本文件              —— 运行状态卡 / 配置卡；
//   · `AboutMachineCard.kt` —— 「关于」卡（版本 / 捐赠打赏 / 签名 / 反馈）；
//   · `AboutMenus.kt`     —— 那三行各自弹出来的菜单。
//  页面本身只剩「铺顺序」这一件事。

/**
 * 「整体状态」—— 模块要正常工作，得**几段**都通（YukiHook 的模块激活、
 * 宿主侧的服务、注入侧的接管点、配置送达、以及宿主真读到配置），外加一段只能靠实践拿到的证据。
 *
 *  有新版本时最前面还有一张「发现新版本」卡（点在更新弹窗上），不改动状态卡本身的判定。
 *  「整体状态」那一张常驻；下面只列**非正常**的段（`可能需要重启` 即使 `ok` 仍为真也列出来）。
 *  没走过「使用验证」不算故障（`neverRed`），不占地方。
 *
 *  注意：数据是**读缓存**、不是「进页时现取」：`linkChecks()` 读的是 `hostServiceUp` /
 *  `injectStatus` 这些**已经缓存在页面状态里**的结论，本页**不发任何问句**；主动报活只有首页
 *  那条自检会做，注入侧也只应答、不主动报。所以进本页看到的是「最近一次自检的结论」，
 *  想刷新就回首页走一遍。
 *
 *  这一页是「细节」的落点，措辞仍是给用户看的：段名与取值都不出现内部结构（不写「注入侧 /
 *  同步 / 读取 / 就绪」），想知道「怎么坏的」去看日志。
 */
@Composable
internal fun SettingsPage.LinkStatusCard() {
    val checks = linkChecks()
    //  调试通道（`--es checks all`）：**所有段全列出来、每段都换成「坏」的字形**（汇总行同）——
    //  只看行与字形，不反映真实结论。
    val showAllBroken = DEBUG_PROBE && link.debugShowAllChecks
    val restartNote = I18n.get("link_check_restart_required")
    //  汇总行常留：它负责回答「到底有没有事」。
    //  明细只列非正常的段；「使用验证」没走过不算异常（[LinkCheck.neverRed]），
    //  「可能需要重启」即使 `ok` 仍为真也要列出来。
    val visible =
        if (showAllBroken) {
            checks
        } else {
            checks.filter { (!it.ok && !it.neverRed) || it.detail == restartNote }
        }
    val fault =
        if (showAllBroken) {
            checks.firstOrNull()
        } else {
            visible.firstOrNull { it.blocking && it.detail != restartNote }
        }
    val restart = visible.firstOrNull { it.detail == restartNote }
    //  不报红但必须看见的结论：主开关关着 / 每颗键都停用（它们意味着一颗键都不会被接管）。
    val offNote = checks.firstOrNull { !it.ok && it.inSummary }
    val detail =
        when {
            fault != null -> I18n.format("link_check_broken_format", fault.name)
            restart != null -> restartNote
            offNote != null -> offNote.detail
            visible.isNotEmpty() -> visible.first().detail
            else -> I18n.get("link_check_all_normal")
        }
    val overallOk = visible.isEmpty() && offNote == null
    val overallRed = if (showAllBroken) true else fault != null
    val release = UpdateState.pending
    val tick = LocalTick.current
    val statusCards =
        buildList {
            if (release != null) {
                add(
                    StatusCard(
                        key = "update",
                        title = I18n.get("update_title"),
                        summary = I18n.format("update_body", release.displayVersion),
                        icon = PageIcons.Download,
                        red = false,
                        onClick = {
                            tick()
                            UpdateState.reopen()
                        },
                    ),
                )
            }
            add(
                StatusCard(
                    key = "overall",
                    title = I18n.get("link_check_overall_status"),
                    summary = detail,
                    icon = if (overallOk) PageIcons.LinkOk else PageIcons.LinkBroken,
                    red = overallRed,
                ),
            )
            visible.forEach { check ->
                //  字形与副标题一起换成「坏」的那一档；调试档里正常的段也按异常画。
                val bad = showAllBroken || !check.ok
                val restartCheck = check.detail == restartNote
                val summary =
                    when {
                        restartCheck -> restartNote
                        bad -> check.detailBroken
                        else -> check.detail
                    }
                val red = bad && !check.neverRed
                add(
                    StatusCard(
                        //  段名跟着语言档走，但同一份语言里不会重名；增删一张卡时其余卡的
                        //  身份不变，AnimatedContent 才会只过渡变化的那一次。
                        key = "check:${check.name}",
                        title = check.name,
                        summary = summary,
                        icon = if (bad) check.iconBroken else check.icon,
                        red = red,
                    ),
                )
            }
        }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = COUILayoutGrid.CardMarginHorizontal),
    ) {
        //  卡片集合（或任意一张的标题 / 副标题 / 图标 / 颜色）一变就走一次交叉过渡 + 高度补间，
        //  而不是整块硬切；写法与「已保存的命令」那一段同一套（见 `SavedCommandsSection`）。
        AnimatedContent(
            targetState = statusCards,
            transitionSpec = {
                ContentTransform(
                    targetContentEnter =
                        fadeIn(tween(VISIBILITY_ENTER_MS, easing = EASING_EMPHASIZED_DECEL)),
                    initialContentExit =
                        fadeOut(tween(VISIBILITY_EXIT_MS, easing = EASING_EMPHASIZED_ACCEL)),
                    sizeTransform =
                        SizeTransform(
                            clip = true,
                            sizeAnimationSpec = { _, _ ->
                                tween(VISIBILITY_ENTER_MS, easing = EASING_EMPHASIZED_DECEL)
                            },
                        ),
                )
            },
            label = "LinkStatusCards",
        ) { shown ->
            //  **必须自己套一层 `Column`**：AnimatedContent 的内容位是叠放式的，
            //  直接往里发多行网格会让各行叠在同一处。
            Column(modifier = Modifier.fillMaxWidth()) {
                //  总数是二的倍数时全部两两并排；不是时「整体状态」单独占满一行，
                //  剩下的条数必为偶数，仍能两两并排 —— 不会留下半行的孤卡。
                //  有更新卡时它在最前面，所以整体状态不一定排在第 0 位：若它前面还有
                //  更新卡，就先让剩下的卡两两并排，再把整体状态整行放下去。
                val overallIndex = shown.indexOfFirst { it.key == "overall" }
                val pairAll = shown.size % 2 == 0 || overallIndex < 0
                if (pairAll) {
                    StatusEntranceGrid(shown)
                } else {
                    val overall = shown[overallIndex]
                    val rest = shown.filterIndexed { index, _ -> index != overallIndex }
                    if (overallIndex == 0) {
                        StatusEntranceCard(
                            item = overall,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (rest.isNotEmpty()) {
                            Spacer(Modifier.height(SECTION_TITLE_PAD_TOP))
                            StatusEntranceGrid(rest)
                        }
                    } else {
                        if (rest.isNotEmpty()) {
                            StatusEntranceGrid(rest)
                            Spacer(Modifier.height(SECTION_TITLE_PAD_TOP))
                        }
                        StatusEntranceCard(
                            item = overall,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 状态入口卡的一份**展示快照** —— `AnimatedContent` 靠它判「这次变没变」。
 *
 *  [icon] 不参与相等判断：图标是 `PageIcons` 按次取出来的字形对象，引用不一定稳定；
 *  决定颜色的 [red] 与文案都在这里，变化已经能被判出来。
 */
private class StatusCard(
    val key: String,
    val title: String,
    val summary: String,
    val icon: ImageVector,
    val red: Boolean,
    /** 点击动作（目前只有更新卡有）—— 不参与相等判断：lambda 每次组合都是新实例。 */
    val onClick: (() -> Unit)? = null,
) {
    override fun equals(other: Any?): Boolean =
        other is StatusCard &&
            key == other.key &&
            title == other.title &&
            summary == other.summary &&
            red == other.red

    override fun hashCode(): Int {
        var result = key.hashCode()
        result = 31 * result + title.hashCode()
        result = 31 * result + summary.hashCode()
        result = 31 * result + red.hashCode()
        return result
    }
}

/** 两两一行的状态入口卡网格（卡片间距与它离激活卡那一档一致）。 */
@Composable
private fun StatusEntranceGrid(items: List<StatusCard>) {
    items.chunked(2).forEachIndexed { index, pair ->
        if (index > 0) Spacer(Modifier.height(SECTION_TITLE_PAD_TOP))
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(SECTION_TITLE_PAD_TOP),
        ) {
            pair.forEach { item ->
                StatusEntranceCard(
                    item = item,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

/**
 * 状态入口的一张卡 —— 仍由 `CardEntrancePreference` 画排版与字色，外层按 [CARD_CORNER]
 * 统一成大圆角。
 *
 *  两条 COUI 限制要走这里绕开：
 *  - 单个 `Small` 条目会在组件内部再补一个 `weight(1f)` 的空位，卡只占一半宽，文字
 *    放得下也会被挤换行 —— 所以单卡统一按 `Large` 排版渲染（在格子里仍占满该格）；
 *  - 组件把圆角固定成 12dp / 16dp，比页面其它卡片小一档 —— 把组件容器设成透明，
 *    只借它的内容排版与配色，外框用 COUI 交互式 `Card`，与已激活卡片同一套按压手感。
 *
 *  所有状态卡都可点（`Tilt` + 按压指示 + 触觉），只是只有更新卡在 [StatusCard.onClick]
 *  里带真实事件；其余卡按下有反馈、松开不做事。
 */
@Composable
private fun StatusEntranceCard(
    item: StatusCard,
    modifier: Modifier = Modifier,
) {
    val transparentColors =
        CardEntrancePreferenceDefaults.cardEntrancePreferenceColors(
            containerColor = Color.Transparent,
        )
    val tick = LocalTick.current
    val cardItem =
        CardEntranceItem(
            title = item.title,
            summary = item.summary,
            icon =
                if (LocalReduceRowIcons.current) {
                    null
                } else {
                    {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = null,
                            tint =
                                if (item.red) {
                                    COUITheme.colorScheme.error
                                } else {
                                    item.icon.tinted() ?: COUITheme.colorScheme.labelPrimary
                                },
                        )
                    }
                },
        ).copy(type = CardEntranceType.Large)
    Card(
        modifier = modifier,
        insideMargin = PaddingValues(0.dp),
        cornerRadius = CARD_CORNER,
        colors = CardDefaults.defaultColors(color = COUITheme.colorScheme.cardBackground),
        pressFeedbackType = PressFeedbackType.Tilt,
        showIndication = true,
        onClick = {
            tick()
            item.onClick?.invoke()
        },
    ) {
        CardEntrancePreference(
            items = listOf(cardItem),
            modifier = Modifier.fillMaxWidth(),
            colors = transparentColors,
        )
    }
}

/**
 * 「显示更详细的按键设置」那一行**先临时隐藏** —— 配置项（`detailedKeySettings`）与写回逻辑不动，
 * 只是这一行先不摆出来；恢复时改回 `true`。
 */
private const val SHOW_DETAILED_KEY_SETTINGS_ROW = false

/**
 * 「配置」卡（语言 / 切换配置 / 导出 / 导入）。
 *
 *  导出走系统的「保存到」、导入走系统的「打开」，两边都由 hook 侧实现
 * （`SettingsPageHooks`：SAF + `Activity#onActivityResult`），这里只负责派发。
 *
 *  中间两行（切换 / 导出）都是**点开一层菜单**：铺的是同一份「这台机器上有哪几份配置」，
 *  一件事在页面上不该有两种形状 —— 以前切换是 `⋮` 菜单里一项 + 选择器弹窗、导出又一张弹窗。
 */
@Composable
internal fun SettingsPage.ConfigCard(
    currentLang: AppLanguage,
    ui: AboutUiState,
) {
    //  副标题与那层菜单写的是**同一份**「当前是哪份、叫什么」：都从 `list()` 取（它按 id 判身份）。
    //  **读盘放 IO、结果进 state**：`list()` 要逐份读并解码，在组合期做就是把整页第一帧压在
    //  文件系统上（这一页还是盖在宿主 Activity 上的）。
    //  「已满三份」不由这一页判：导入本来支持**覆盖**已有那份（见 `ImportTargetDialog` 的
    //  `ImportTarget.Into`），拿满额把整行灰掉会把这条合法路径一并挡死。满额只挡「新建」，
    //  那道闸在切换菜单里（`AboutMenus`），导入窗自己也会按 `full` 灰掉「新建」那一行。
    var currentDisplay by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(configState.config.value, ui.profiles.size) {
        val listed = withContext(Dispatchers.IO) { ConfigProfiles.list() }
        ui.profiles = listed
        currentDisplay = listed.firstOrNull { it.isCurrent }?.displayName
    }
    //  「切换配置」/「导出配置」两行点开的都是「盘上有哪几份」——`ConfigProfiles.list()` 要
    //  **逐份读文件再解码**。原先是在点击回调里同步调，点一下就在主线程上做（这一页还盖在
    //  宿主 Activity 上），用户看到的是「点了没反应、过一会儿菜单才弹」。
    //  读盘放 IO，拿到之后回主线程填状态再弹菜单 —— 与上面那条副标题同一口径。
    val scope = rememberCoroutineScope()
    val loadProfilesThen: ((Boolean) -> Unit) -> Unit = { open ->
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { ConfigProfiles.list() }
            ui.profiles = loaded
            open(true)
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = COUILayoutGrid.CardMarginHorizontal),
        cornerRadius = CARD_CORNER,
    ) {
        CardListGroup {
            // 第 1 行：显示更详细的按键设置 —— 按键页收不收全部参数。
            //  **这一位还没有读取方**（先把配置键跑通）：拨完只有回执，按键页暂时不变。
            //  与「外观」那几行同一类（页面怎么画），所以不吃总闸。
            //  **先临时隐藏**（配置项与写回逻辑不动）；恢复时把 [SHOW_DETAILED_KEY_SETTINGS_ROW]
            //  改回 `true` 即可。
            if (SHOW_DETAILED_KEY_SETTINGS_ROW) {
                item {
                    SwitchPreference(
                        checked = configState.config.value.global.detailedKeySettings,
                        onCheckedChange = { setDetailedKeySettings(it) },
                        title = I18n.get("more_detailed_key_settings_title"),
                        startAction = rowStartIcon(PageIcons.DetailedKeySettings),
                    )
                }
            }
            // 「语言」：受控下拉行，行尾写当前语言，展开后菜单行首按语言给不同字形
            //  （齿轮 / 汉字「文」/ abc）—— 与「界面颜色」那三档同一套写法：
            //  共用一颗地球的话三行看起来一模一样。
            item {
                var expanded by remember { mutableStateOf(false) }
                val languageItems =
                    AppLanguage.entries.map { lang ->
                        DropdownItem(
                            text = languageLabel(lang),
                            selected = lang == currentLang,
                            icon =
                                dropdownRowIcon(
                                    when (lang) {
                                        AppLanguage.AUTO -> PageIcons.LanguageAuto
                                        AppLanguage.ZH_CN -> PageIcons.LanguageChinese
                                        AppLanguage.EN -> PageIcons.LanguageEnglish
                                    },
                                ),
                            onClick = { if (lang != currentLang) setLanguage(lang.code) },
                        )
                    }
                val splitAt = AppLanguage.entries.indexOf(AppLanguage.AUTO) + 1
                PageDropdownRow(
                    entries =
                        listOf(
                            DropdownEntry(items = languageItems.take(splitAt)),
                            DropdownEntry(items = languageItems.drop(splitAt)),
                        ),
                    title = I18n.get("more_language"),
                    value = languageLabel(currentLang),
                    startAction = rowStartIcon(PageIcons.Language),
                    preciseClickState = ui.langClick,
                    expanded = expanded,
                    onExpandedChange = { expanded = it },
                )
            }
            item {
                PageDropdownRow(
                    entries = profileDropdownEntries(ui),
                    title = I18n.get("profile_switch_title"),
                    //  行尾写**当前配置**的名字 —— 与「语言」那一行写当前语言同一档
                    value = currentDisplay ?: currentProfileName(),
                    startAction = rowStartIcon(PageIcons.Profiles),
                    preciseClickState = ui.profileClick,
                    expanded = ui.showProfileMenu,
                    onExpandedChange = { open ->
                        if (open) {
                            //  列表是盘上扫出来的（每份要读文件取名字）⇒ 在 IO 上读，读到再弹菜单
                            loadProfilesThen { ui.showProfileMenu = true }
                        } else {
                            ui.showProfileMenu = false
                        }
                    },
                    maxHeight = STEP_PICKER_MAX_HEIGHT,
                )
            }
            item {
                val exportable = ui.profiles.filterNot { it.broken }
                var dialogOpen by remember { mutableStateOf(false) }
                OverlayCloser(show = dialogOpen) { dialogOpen = false }
                ArrowPreference(
                    title = I18n.get("more_export_config"),
                    startAction = rowStartIcon(PageIcons.ConfigExport),
                    modifier = Modifier.preciseClickAnchor(ui.exportClick),
                    onClick = { dialogOpen = true },
                )
                //  弹窗由外部 `show` 控制，系统返回收掉时走 COUI 自身的滑出关闭动画
                //  （原 ListPreference 把显隐关在组件内部，只能换 key 重建，没有关闭动画）。
                SinglePickerDialog(
                    show = dialogOpen,
                    title = I18n.get("more_export_config"),
                    options =
                        exportable.map { profile ->
                            PickerOption(
                                label = profile.displayName,
                                summary = if (profile.isCurrent) I18n.get("profile_current_hint") else null,
                            )
                        },
                    selectedIndex = -1,
                    onDismiss = { dialogOpen = false },
                    onPick = { index ->
                        exportable.getOrNull(index)?.let { hooks.onExportConfig?.invoke(it.slot) }
                    },
                )
            }
            item {
                ArrowPreference(
                    title = I18n.get("more_import_config"),
                    startAction = rowStartIcon(PageIcons.ConfigImport),
                    onClick = {
                        hooks.onImportConfig?.invoke()
                    },
                )
            }
        }
    }
}

/**
 * 当前配置在界面上的叫法（「切换配置」那一行行尾、两个重置确认窗的正文）。
 *
 *  **按身份判，不按「名字空不空」判**：名字空的普通配置（位次 ≥ 1，名字被抹过）不是默认那份，
 *  写成「默认配置」会让它与真默认撞名 —— 用户看到的正是「两份默认配置、我这份动不了」。
 */
internal fun SettingsPage.currentProfileName(): String {
    val current = configState.config.value
    return when {
        current.isDefaultProfile -> I18n.get("profile_default")
        current.profileName.isBlank() -> I18n.get("profile_unnamed")
        else -> current.profileName
    }
}

/**
 * 「外观」那张卡 —— 模块页面**自己的样子与手感**：主题、使用 Monet 配色、强调色、界面缩放，
 * 以及随机图标配色 / 减少界面图标 / 使用预测性返回三项偏好开关。
 * 这一卡里没有一项碰「按键怎么执行」，所以它们与总闸无关，主开关关着时照样能改。
 *
 *  行序：**先深浅、后强调色** —— 深浅定的是整页的明暗，强调色是在它上面挑一个点缀；
 *  反过来摆的话，用户会先去挑颜色，再发现整页明暗变了、那一套色在他刚看到的底色上并不好看。
 *  「使用 Monet 配色」是主题下拉最后一组里的开关。
 *
 *  两行都是受控下拉行 `PageDropdownRow`：点开一层菜单、行尾写当前那一档，
 *  与上面「配置」卡里的「语言」完全一致 —— 挑「一共几档里的哪一档」这件事，页面上不该有两种形状。
 *
 *  两处都**没有「保存」这一步**：点一下即写盘、整页当场换（`PageContent` 读配置决定配色与深浅）。
 *  这一卡改的是外观，改错了再点一下就行，不需要一次确认。
 */
@Composable
internal fun SettingsPage.AppearanceCard(
    currentTheme: AppTheme,
    currentPalette: PagePalette,
    ui: AboutUiState,
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = COUILayoutGrid.CardMarginHorizontal),
        cornerRadius = CARD_CORNER,
    ) {
        CardListGroup {
            // 第 1 行：主题 —— 只管深浅（跟随系统 / 浅色 / 深色）；「Monet 配色」那一项在下拉
            //  最后一组。行尾按选中项拼当前值（浅色 / 浅色 + Monet 两行）。
            item {
                var expanded by remember { mutableStateOf(false) }
                val monet = configState.config.value.global.monetColors
                PageDropdownRow(
                    entries =
                        listOf(
                            DropdownEntry(
                                items =
                                    AppTheme.entries.map { theme ->
                                        DropdownItem(
                                            text = themeTitle(theme),
                                            selected = theme == currentTheme,
                                            icon =
                                                dropdownRowIcon(
                                                    when (theme) {
                                                        AppTheme.AUTO -> PageIcons.ThemeAuto
                                                        AppTheme.LIGHT -> PageIcons.ThemeLight
                                                        AppTheme.DARK -> PageIcons.ThemeDark
                                                    },
                                                ),
                                            onClick = {
                                                if (theme !=
                                                    currentTheme
                                                ) {
                                                    setTheme(theme.code)
                                                }
                                            },
                                        )
                                    },
                            ),
                            DropdownEntry(
                                items =
                                    listOf(
                                        DropdownItem(
                                            text = I18n.get("more_monet_colors"),
                                            selected = monet,
                                            icon = dropdownRowIcon(PageIcons.MonetColors),
                                            onClick = { setMonetColors(!monet) },
                                        ),
                                    ),
                            ),
                        ),
                    title = I18n.get("more_theme"),
                    value =
                        buildString {
                            append(themeTitle(currentTheme))
                            if (monet) {
                                append('\n')
                                append(I18n.get("more_monet_colors"))
                            }
                        },
                    startAction = rowStartIcon(PageIcons.Theme),
                    preciseClickState = ui.themeClick,
                    expanded = expanded,
                    onExpandedChange = { expanded = it },
                )
            }
            // 第 2 行：强调色 —— 行尾写的是**当前那一套的名字**，不是「页面强调色」这种说明句：
            //  这一行回答的是「现在是哪一套」，与「语言」那一行同一个口径。
            //  行首直接摆**当前那一套的色块**（与菜单里那五行同一颗字形、同一个种子色）：
            //  这一行回答的就是「现在是什么色」，画一颗调色板图标等于把答案藏起来。
            item {
                var expanded by remember { mutableStateOf(false) }
                val context = LocalContext.current
                val paletteItems =
                    PagePalette.entries.map { palette ->
                        DropdownItem(
                            text = paletteLabel(palette),
                            selected = palette == currentPalette,
                            icon =
                                { iconModifier ->
                                    Icon(
                                        imageVector = PageIcons.accentSwatch(configState.config.value.global.monetColors),
                                        contentDescription = null,
                                        modifier = iconModifier,
                                        tint = palette.seed(context),
                                    )
                                },
                            onClick = { if (palette != currentPalette) setPalette(palette.id) },
                        )
                    }
                val splitAt = PagePalette.entries.indexOf(PagePalette.DEFAULT) + 1
                PageDropdownRow(
                    entries =
                        listOf(
                            DropdownEntry(items = paletteItems.take(splitAt)),
                            DropdownEntry(items = paletteItems.drop(splitAt)),
                        ),
                    title = I18n.get("more_palette"),
                    value = paletteLabel(currentPalette),
                    //  色块按「用不用 Monet 配色」选：开了是四格色阶，关着是**一个整块**（见 `accentSwatch`）。
                    //  它表达当前强调色本身，不参与随机配色；「减少界面图标」开着时收掉。
                    startAction =
                        if (LocalReduceRowIcons.current) {
                            null
                        } else {
                            {
                                Icon(
                                    imageVector = PageIcons.accentSwatch(configState.config.value.global.monetColors),
                                    contentDescription = null,
                                    modifier = Modifier.size(ROW_ICON_SIZE),
                                    tint = currentPalette.seed(LocalContext.current),
                                )
                            }
                        },
                    preciseClickState = ui.paletteClick,
                    expanded = expanded,
                    onExpandedChange = { expanded = it },
                )
            }
            // 第 4 行：界面缩放 —— 页面大小的**唯一**一档（不再跟随系统「显示大小」，
            //  见 `GlobalConfig.pageScale`）。整行另起一支（[PageScaleRow]）：这一卡已经四行了，
            //  再平铺下去就数不清行序。
            item {
                PageScaleRow(LocalCardListPosition.current)
            }
            // 随机图标配色 —— 开的那一下生成一个种子并落盘，之后一直用这一份
            //  （关掉再打开才换一批，见 `setRandomIconTint`）。颜色本身是手挑的色相，
            //  不是随机 RGB（见 `IconTint`）。
            item {
                SwitchPreference(
                    checked = configState.config.value.global.iconTintSeed != 0,
                    onCheckedChange = { setRandomIconTint(it) },
                    title = I18n.get("more_random_icon_tint"),
                    startAction = rowStartIcon(PageIcons.RandomIconTint),
                )
            }
            // 减少界面图标 —— 一个纯显示项，拨完整页当场重画。
            item {
                SwitchPreference(
                    checked = configState.config.value.global.reduceIcons,
                    onCheckedChange = { setReduceIcons(it) },
                    title = I18n.get("more_reduce_icons"),
                    startAction = rowStartIcon(PageIcons.ReduceIcons),
                )
            }
            // 使用悬浮底栏 —— 关掉换成 COUI 非悬浮导航栏，纯显示项，拨完当场重画。
            item {
                SwitchPreference(
                    checked = configState.config.value.global.floatingBottomBar,
                    onCheckedChange = { setFloatingBottomBar(it) },
                    title = I18n.get("more_floating_bottom_bar"),
                    startAction = rowStartIcon(PageIcons.FloatingBottomBar),
                )
            }
            // 使用预测性返回手势 —— 返回时整页跟不跟手。
            //  与上面几行同一类（页面自己的手感），同样不吃总闸；拨完立刻重挂返回回调
            //  （见 `setPredictiveBack`），不需要退出重进。
            item {
                SwitchPreference(
                    checked = configState.config.value.global.predictiveBack,
                    onCheckedChange = { setPredictiveBack(it) },
                    title = I18n.get("more_predictive_back_title"),
                    startAction = rowStartIcon(PageIcons.PredictiveBack),
                )
            }
        }
    }
}

/** 「界面缩放」那一行 —— 从 [SettingsPage.AppearanceCard] 里分出来，让那一卡只留行序。 */
@Composable
private fun SettingsPage.PageScaleRow(position: CardListPosition) {
    SliderRow(
        position = position,
        spec =
            SliderSpec(
                title = I18n.get("more_page_scale"),
                icon = PageIcons.ZoomIn,
                min = GlobalConfig.PAGE_SCALE_MIN,
                max = GlobalConfig.PAGE_SCALE_MAX,
                value = configState.config.value.global.pageScale,
                default = GlobalConfig.DEFAULT_PAGE_SCALE,
                // 5% 一档：75~125 之间 11 档，拖起来细但不至于挪一格要半天
                step = 5,
                // 行尾把当前档写成「100%」—— 这一行问的就是「缩到多少」，不写就看不出来
                valueText = { "$it%" },
            ),
    ) { setPageScale(it) }
}

/**
 * 把主题写进配置。
 *
 *  与滑杆那几行同一档：**不判 `linkReady`**（写的是外观、落盘就生效，不需要注入侧回话）。
 *  写完弹一句「主题 已切换到「深色」」—— 回执带主语，与「强调色」「语言」那两行同一个句式
 *  （只说「已切换到「深色」」时看不出是哪一项变了，见 `switchToNotice`）。
 */
internal fun SettingsPage.setTheme(code: String) {
    val cfg = configState.config.value
    if (cfg.global.theme == code) return
    writeAndNotice(cfg.copy(global = cfg.global.copy(theme = code)), "theme=$code") {
        switchToNotice(
            I18n.get("more_theme"),
            themeTitle(AppTheme.ofCode(code)),
        )
    }
}

/** 把强调色写进配置 —— 与 [setTheme] 同一档，回执「强调色 已切换到「蓝色」」。 */
internal fun SettingsPage.setPalette(id: String) {
    val cfg = configState.config.value
    if (cfg.global.palette == id) return
    writeAndNotice(cfg.copy(global = cfg.global.copy(palette = id)), "palette=$id") {
        switchToNotice(
            I18n.get("more_palette"),
            paletteLabel(PagePalette.ofId(id)),
        )
    }
}
