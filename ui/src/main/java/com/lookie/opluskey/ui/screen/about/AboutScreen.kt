package com.lookie.opluskey.ui.screen.about

import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lookie.opluskey.core.config.ConfigProfiles
import com.lookie.opluskey.core.i18n.AppLanguage
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.seal.SEAL_ENABLED
import com.lookie.opluskey.core.seal.Seal
import com.lookie.opluskey.core.seal.Verdict
import com.lookie.opluskey.ui.Screen
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.chrome.appVersionShort
import com.lookie.opluskey.ui.chrome.updateHost
import com.lookie.opluskey.ui.feedback.hint
import com.lookie.opluskey.ui.feedback.retireHint
import com.lookie.opluskey.ui.kit.SectionTitle
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.model.page.CARD_CORNER
import com.lookie.opluskey.ui.model.page.ROW_TITLE_INSET
import com.lookie.opluskey.ui.model.target.DonateTarget
import com.lookie.opluskey.ui.model.target.FeedbackTarget
import com.lookie.opluskey.ui.model.text.DONATE_LIST_TITLE
import com.lookie.opluskey.ui.model.theme.AppTheme
import com.lookie.opluskey.ui.model.theme.PagePalette
import com.lookie.opluskey.ui.row.PageDropdownRow
import com.lookie.opluskey.ui.screen.home.HomeUiState
import com.lookie.opluskey.ui.state.host.UpdateState
import com.lookie.opluskey.ui.style.dropdownRowIcon
import com.lookie.opluskey.ui.style.rowStartIcon
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.DropdownEntry
import io.github.suqi8.coui.kmp.basic.DropdownItem
import io.github.suqi8.coui.kmp.basic.ExpandableGroupArrow
import io.github.suqi8.coui.kmp.basic.ExpandableGroupContent
import io.github.suqi8.coui.kmp.basic.PreciseClickState
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.basic.ArrowRight
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.StatusSwitchingPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.COUILayoutGrid

// 「更多选项」的内容 —— 原先是一张入口卡后面那一页，现在直接平铺在「设置」一级页里
// （入口卡已撤；见 `SettingsScreen`）。
//
// 这一层只做三件事：**算**那几个进页一次的值（版本 / 签名）、**建**菜单那三个锚点、
// 按顺序把卡铺出来。内容在隔壁几个文件：
//   · `AboutCards.kt`       —— 运行状态卡 / 配置卡；
//   · `AboutMachineCard.kt` —— 「关于」卡；
//   · `AboutMenus.kt`       —— 那三行各自弹出来的菜单。
// 拆之前它是一个 378 行的函数，五段内容 + 三个菜单全平铺在一起。

/**
 * 「设置」页里平铺的「外观」与「配置」两段（原先「更多选项」的两节）。
 *
 *  运行状态与「关于」两段已挪到首页（见 [AboutHomeContent] 与 `HomeScreen`）。
 */
@Composable
internal fun SettingsPage.AppearanceConfigContent() {
    val currentLang = AppLanguage.fromCode(configState.config.value.global.language)
    // 界面颜色那三档（跟随系统 / 浅色 / 深色）—— 与语言同一个读法：配置里存 code，界面认枚举。
    val currentTheme = AppTheme.ofCode(configState.config.value.global.theme)
    // 系统配色同理：配置里存色板 id，界面认枚举（认不出的落回默认档）。
    val currentPalette = PagePalette.ofId(configState.config.value.global.palette)
    // 菜单 / 弹窗的锚点与开关（语言 / 主题 / 配色 / 配置）—— 行与菜单共用一份，见 [AboutUiState]。
    val ui = remember { AboutUiState() }

    SectionTitle(I18n.get("more_section_appearance"))
    AppearanceCard(currentTheme, currentPalette, ui)

    SectionTitle(I18n.get("more_section_config"))
    ConfigCard(currentLang, ui)

    //  **浮层宿主**（本身不占布局）：摆在页面内容之外，否则块间距会在它们前后各留一档空档。
    //  语言 / 主题 / 配色都走受控下拉行 `PageDropdownRow`，浮层由行自己挂，不需要另起宿主。
    // 「配置」卡里「导出配置」走 COUI ListPreference 选择器
    // 新建 / 重命名那个输入窗（入口在「切换配置」菜单的底部）
    ProfileNamingDialog(ui)
    // 删除配置的确认窗（同一个位置点进来，删完才真删）
    ProfileDeleteConfirmDialog(ui)
    // 重置配置的确认窗（入口在「切换配置」菜单里，与删除同一套控件）
    ProfileResetConfirmDialog()
    // 删「读不出来的那一份」的确认窗（那一行点进去只剩这一条路）
    ProfileBrokenDeleteDialog(ui)
    // 导入配置选目标那一窗（文件校验通过后由 hook 侧置位 [SettingsPage.pendingImport]）
    ImportTargetDialog()
    // 覆盖某一份之前的那一次确认（选择器关掉之后才弹，见 `ImportTargetDialog` 的 `onDismissFinished`）
    ImportOverwriteConfirmDialog(ui)
}

/**
 * 首页的「关于」那一段（版本 / 捐赠打赏 / 签名 / 反馈），原先在「更多选项」页。
 *
 *  整体状态卡（`LinkStatusCard`）同样搬到首页，由 `HomeScreen` 直接铺在激活卡下面。
 */
@Composable
internal fun SettingsPage.AboutHomeContent(homeUi: HomeUiState) {
    // 取版本号要过 PackageManager（见 [moduleVersionName]），本页每次重组都算一遍纯属白花。
    // 「运行状态」那张卡是 `@Composable` 读状态、会频繁重组，而版本号在整个进程生命里不变。
    //  这一页走 [appVersionShort]（`1.5.0`）：这一行只回答「这是第几版」，三档显示同一串。
    //  首页那条副标题走 [appVersionLabel]，仍按构建类型决定带不带构建时刻。
    val version = remember { appVersionShort() }
    // 「签名」那一行：也要跨进程问 PMS，同样进页算一次。
    //  判据读的是**本包**（`ModuleInfo.PACKAGE`）而不是当前进程所属的宿主，见 `core/seal/Seal`。
    val context = LocalContext.current
    //  **实际生效的语言档**才是这两行的缓存键：`signatureNote` / `signatureTitle` 里都嵌着
    //  字典文案（「签名」/「调试版本（不校验签名）」），只按 `context` 记的话切档不会重算。
    //  用配置档（`currentLang`）不够：AUTO 档下系统语言变了、生效语言跟着变，配置档仍是 AUTO。
    //  指纹本身与语言无关，切档时多算一次的代价只是一次 PackageManager 查询。
    val effectiveLang = I18n.effectiveLanguage
    //  指纹与语言无关（一次 PackageManager 查询），单独算一次；那一行直接显示下面那句结论与指纹。
    val fingerprint = remember(context) { Seal.ownFingerprint(context) }
    val signatureNote = remember(context, effectiveLang) { signatureNote(context) }
    // 标题平时是「签名」；签名与本包不符时**标题自己改口**（结论上移，摘要只剩指纹）
    val signatureTitle = remember(context, effectiveLang) { signatureTitle(context) }
    // 这只是个布尔（与语言无关），不必跟着语言重算
    val signatureOfficial = remember(context) { Seal.verdict(context) == Verdict.OFFICIAL }
    // 行内菜单的锚点与开关（版本 / 反馈问题）—— 行与菜单共用一份，见 [AboutUiState]。
    val ui = remember { AboutUiState() }

    //  「检查更新」点下去就跑一趟（绕过「每进程一次」的闸）：查的过程中挂全屏 loading
    //  （见 `PageContent` 那条页面级 loading），查完收掉；有新版时由 `UpdateDialog` 弹窗。
    //  跑在 `LaunchedEffect` 里是因为它要等回包。
    //
    //  **不能用 `checkUpdateNow` 当 effect 的 key**：里面会把这一位改回 false，等于在检查跑到
    //  一半时把 effect 自己取消重启 —— `checkManually` 之后的收尾永远执行不到。所以 key 用
    //  `Unit`，改用 `snapshotFlow` 盯这个触发位。
    LaunchedEffect(Unit) {
        snapshotFlow { ui.checkUpdateNow }
            .collect { want ->
                if (!want) return@collect
                ui.checkUpdateNow = false
                updateCheckLoading = true
                try {
                    //  「正在检查」用长兜底撑住整趟检查，真正的收场是查完那句回执顶上来；图标转圈。
                    hint(I18n.get("update_checking"), holdMs = 11_000L, loading = true)
                    val outcome = UpdateState.checkManually(this@AboutHomeContent.updateHost())
                    val text =
                        when (outcome) {
                            UpdateState.CheckOutcome.LATEST -> I18n.get("update_latest")
                            else -> I18n.get("update_failed")
                        }
                    //  有新版时已经弹窗了，不再叠提示，并把「正在检查」立刻收掉。
                    if (outcome != UpdateState.CheckOutcome.OFFERED) hint(text) else retireHint()
                } finally {
                    updateCheckLoading = false
                }
            }
    }

    SectionTitle(I18n.get("more_section_about"))
    MachineCard(
        version,
        SignatureInfo(signatureTitle, signatureNote, fingerprint, signatureOfficial),
        ui,
        homeUi,
    )

    // 外链的确认窗（反馈那几行跳浏览器前先问一句）
    ExternalLinkDialog(ui)
}

/**
 * 「关于」卡里「签名」那一行要显示的四样 —— 标题 / 一句结论 / 指纹 / 是不是官方。
 *
 *  打成一个类，顺带把「这四样是同一行的事」写明。
 *
 * @param title 平时是「签名」，不符时改口成结论（见 [signatureTitle]）
 * @param note 收起时那一行（官方版是空串）
 * @param fingerprint 展开后列出的子行；读不到是 `null`
 * @param official 只决定行首图标的颜色
 */
internal class SignatureInfo(
    val title: String,
    val note: String,
    val fingerprint: String?,
    val official: Boolean,
)

/**
 * 「关于」卡里「签名」那一行的**标题** —— 平时就是「签名」，签名与本包不符时改口。
 *
 *  不符时把结论放到标题上（`签名不符`）：那一行只剩指纹，扫一眼标题就知道这包不是原版。
 *  而「是不是官方」这层结论**平时不占一行** —— 标题已经叫「签名」、指纹就摆在下面，
 *  再补一句「官方正版」只是把同一件事说两遍。
 */
private fun signatureTitle(context: Context): String =
    when (Seal.verdict(context)) {
        Verdict.UNOFFICIAL -> I18n.get("more_signature_mismatch")
        else -> I18n.get("more_about_signature")
    }

/**
 * 「关于」卡里「签名」那一行**收起时**显示的那一行 —— 一句结论，没有结论就是空串。
 *
 *  为什么这一行存在：封存那一层（`core/seal/Seal`）能挡住「换图重打包」，但**挡不住**
 *  「把比对与派生一起 patch 掉」的人；而**签名指纹他改不了** —— 改包必然重签，指纹就变。
 *  所以「一眼分真假」靠的是这一行：指纹展开就能拿去与发布页上那串对一遍。
 *
 *  三档各去哪儿：**官方**不给结论（标题已经叫「签名」）；**不符**的结论上了标题；
 *  **读不到**（PMS 拒绝 / 包不在）既不是「官方」也不是「被改过」，仍要说一句 ——
 *  混进任何一边都会误导（见 `Verdict`）。
 */
private fun signatureNote(context: Context): String =
    when (Seal.verdict(context)) {
        // 结论已上标题，这一行只留指纹（展开后看）
        Verdict.UNOFFICIAL -> {
            ""
        }

        Verdict.UNKNOWN -> {
            I18n.get("more_signature_unknown")
        }

        // debug 包的结论也是 OFFICIAL，但那一侧**根本没校验**（`SealPin` 那份里 SEAL_ENABLED=false），
        //  必须说明 —— 否则调试包看起来像「已验过的正版」。
        Verdict.OFFICIAL -> {
            if (SEAL_ENABLED) "" else I18n.get("more_signature_debug")
        }
    }

/**
 * 首页「关于」卡上那几个**行内菜单**的锚点与开关（语言 / 版本 / 反馈等）。
 *
 *  以前是好几对 `remember { }` 摊在页面开头 —— 谁和谁是一对只能靠变量名认；
 *  收成一个对象之后，`ui.langClick` 这类锚点天然成组，
 *  菜单那几个 composable 也只需要一个参数。
 *
 *  注意：锚点必须**跟着那一行**（`preciseClickAnchor` 挂在行上），所以它建在这里、由行与菜单
 *  两边共用一份 —— 各建一份的话菜单会弹在别处。
 */
internal class AboutUiState {
    /** 「语言」那一行。 */
    val langClick = PreciseClickState()

    /** 「反馈问题」那一行。 */
    val feedbackClick = PreciseClickState()

    /** 「签名」那一行的指纹展开了没有 —— 收起时只留结论，点一下才列出指纹。 */
    var signatureExpanded by mutableStateOf(false)

    /**
     * 等用户点头才跳的**外部地址**（`null` = 没有待确认的）—— 见 `ExternalLinkDialog`。
     *
     *  跳浏览器这件事一律先问一句：地址是别人给的（仓库 / 群 / 频道），点错一下就把人送出应用。
     */
    var pendingUrl by mutableStateOf<String?>(null)

    /** 「界面颜色」那一行。 */
    val themeClick = PreciseClickState()

    /** 「系统配色」那一行。 */
    val paletteClick = PreciseClickState()

    /**
     * 「切换配置」那一行 —— 点开的是一层**菜单**（先列配置，底部是管理那三行）。
     *
     *  与其他几行同一个形状（语言 / 配色）：一行一档、点一下即作数。配置的**全部**管理动作
     *  （切换 / 新建 / 重命名 / 删除）都收在这一层菜单里 —— 首页 `⋮` 恢复原样，不再有配置相关项。
     */
    val profileClick = PreciseClickState()
    var showProfileMenu by mutableStateOf(false)

    /**
     * 「新建 / 重命名」那个输入窗：`null` = 关着。
     *
     *  两条路只在**标题**与**确认之后干什么**上不同，所以共用一个窗、一个状态（见 [ProfileNaming]）。
     *  起点（输入框的初值）也在里面 —— 新建是「配置 N」（要读一次盘上现在有几份），重命名是当前名字；
     *  两者都在**点那一行的那一刻**算好，不在组合期读盘。
     */
    var naming by mutableStateOf<ProfileNaming?>(null)

    /**
     * 「删除配置」的确认窗开着没有。
     *
     *  删掉一整份配置（连同它自己的命令库）不可恢复，与「重置配置」「删除命令」同一档代价：
     *  点一下就走太轻，所以先问一句。
     */
    var showDeleteConfirm by mutableStateOf(false)

    /**
     * 「读不出来的那一份」的删除确认 —— `null` = 关着。
     *
     *  那一份切不过去、也没有名字可改，列表里点它只剩「删掉」这一条路；删掉之后那个槽才腾出来
     *  （`isFull` 按槽位算，不删的话「新建 / 导入」会永久灰着）。
     */
    var brokenToDelete by mutableStateOf<ConfigProfiles.Item?>(null)

    /** 配置切换 / 新建 / 删除等磁盘动作在途，确认窗按钮据此防连点。 */
    var profileBusy by mutableStateOf(false)

    /** 「导出配置」那一行—— COUI `ListPreference` 自带选择器弹窗，不再另设开关。 */
    val exportClick = PreciseClickState()

    /**
     * 那几层菜单共用的那一份**配置列表** —— 点哪一行时读一次（盘上扫出来的，要读文件）。
     *
     *  同一时刻只可能开着一层，所以共用一格；关着时是上一次的结果（只用来铺行、数「有几份能删」）。
     */
    var profiles by mutableStateOf<List<ConfigProfiles.Item>>(emptyList())

    /** 「检查更新」那一行被点了 —— 由页面级副作用去跑一趟（见 `AboutHomeContent`）。 */
    var checkUpdateNow by mutableStateOf(false)
}

/**
 * 「新建 / 重命名」那个输入窗这一次要做什么。
 *
 * @param kind 新建一份，还是给当前配置改名
 * @param initial 输入框的起点（新建给「配置 N」，重命名给当前配置的名字）
 */
internal data class ProfileNaming(
    val kind: Kind,
    val initial: String,
) {
    enum class Kind { NEW, RENAME }
}

/**
 * 「关于」卡 —— 版本 / 捐赠打赏 / 签名 / 反馈与交流，四行固定。
 *
 *  放在整页**最下面**：上面几张答的是「怎么用、现在什么状态」，这一张是自述，看过一次就够。
 *
 *  @param version 只有版本号（`1.5.0`，三档同一串），见 `appVersionShort`
 *  @param signature 签名那一行的四样（标题 / 结论 / 指纹 / 是否官方），见 [SignatureInfo]
 */
@Composable
internal fun SettingsPage.MachineCard(
    version: String,
    signature: SignatureInfo,
    ui: AboutUiState,
    homeUi: HomeUiState,
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = COUILayoutGrid.CardMarginHorizontal),
        cornerRadius = CARD_CORNER,
    ) {
        CardListGroup {
            // 版本那一行 —— 行尾显示当前版本，点一下直接检查更新；检查期间尾部切到加载动画。
            item {
                StatusSwitchingPreference(
                    title = I18n.get("more_about_version"),
                    status = I18n.format("update_current_version", version),
                    switching = updateCheckLoading,
                    startAction = rowStartIcon(PageIcons.Versions),
                    onClick = {
                        if (!updateCheckLoading && !ui.checkUpdateNow) ui.checkUpdateNow = true
                    },
                )
            }
            // 帮助 —— 进入模块自带的帮助页（正文见 `HelpScreen`）。
            item {
                ArrowPreference(
                    title = I18n.get("more_about_help"),
                    startAction = rowStartIcon(PageIcons.Help),
                    onClick = { navTo(Screen.HELP) },
                )
            }
            // 捐赠打赏 —— 在签名上面：三行是「怎么给」，再加一行「谢谢谁」，用分隔线分开。
            item {
                var expanded by remember { mutableStateOf(false) }
                val donateItems =
                    DonateTarget.entries.map { target ->
                        DropdownItem(
                            text = target.label,
                            icon = dropdownRowIcon(target.icon),
                            onClick = { homeUi.donateTarget = target },
                        )
                    }
                PageDropdownRow(
                    entries =
                        listOf(
                            DropdownEntry(items = donateItems),
                            DropdownEntry(
                                items =
                                    listOf(
                                        DropdownItem(
                                            text = DONATE_LIST_TITLE,
                                            stateIcon = COUIIcons.Basic.ArrowRight,
                                            icon = dropdownRowIcon(PageIcons.DonateList),
                                            onClick = { navTo(Screen.DONATE_LIST) },
                                        ),
                                    ),
                            ),
                        ),
                    title = I18n.get("home_donate"),
                    value = "",
                    startAction = rowStartIcon(PageIcons.Donate),
                    preciseClickState = homeUi.donateClick,
                    expanded = expanded,
                    onExpandedChange = { expanded = it },
                )
            }
            // 签名那一行自己是一整行（结论在标题上，指纹折叠在下面）
            item {
                SignatureRow(signature, ui)
            }
            // 反馈与交流那一行 —— 同样是一层菜单；不给副标题（渠道名在菜单里逐条列着）。
            item {
                var expanded by remember { mutableStateOf(false) }
                PageDropdownRow(
                    entries =
                        listOf(
                            DropdownEntry(
                                items =
                                    FeedbackTarget.entries.map { target ->
                                        DropdownItem(
                                            text = target.label,
                                            icon = dropdownRowIcon(target.icon),
                                            onClick = {
                                                ui.pendingUrl =
                                                    target.url
                                            },
                                        )
                                    },
                            ),
                        ),
                    title = I18n.get("more_about_feedback"),
                    value = "",
                    startAction = rowStartIcon(PageIcons.Feedback),
                    preciseClickState = ui.feedbackClick,
                    expanded = expanded,
                    onExpandedChange = { expanded = it },
                )
            }
        }
    }
}

/**
 * 签名那一行 —— 结论在标题上（见 `signatureTitle`），一句结论贴在行尾，指纹用 COUI 的
 * `ExpandableGroup` 那套展开收起收着：收起只显示标题，点开才列出指纹。
 */
@Composable
private fun SettingsPage.SignatureRow(
    signature: SignatureInfo,
    ui: AboutUiState,
) {
    val expandable = !signature.fingerprint.isNullOrEmpty()
    BasicComponent(
        title = signature.title,
        onClick =
            if (expandable) {
                { ui.signatureExpanded = !ui.signatureExpanded }
            } else {
                null
            },
        // 与「关于本机」同一套色：官方用常规色、「不是这包」用 error
        startAction =
            rowStartIcon(
                PageIcons.Signature,
                fallback =
                    if (signature.official) {
                        COUITheme.colorScheme.labelPrimary
                    } else {
                        COUITheme.colorScheme.error
                    },
            ),
        endActions =
            if (signature.note.isNotEmpty() || expandable) {
                {
                    if (signature.note.isNotEmpty()) {
                        Text(
                            text = signature.note,
                            modifier =
                                Modifier
                                    .weight(1f, fill = false)
                                    .align(Alignment.CenterVertically)
                                    .padding(end = 4.dp),
                            style = COUITheme.textStyles.bodyS,
                            color = COUITheme.colorScheme.labelSecondary,
                            textAlign = TextAlign.End,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (expandable) {
                        ExpandableGroupArrow(expanded = ui.signatureExpanded)
                    }
                }
            } else {
                null
            },
    )
    ExpandableGroupContent(expanded = expandable && ui.signatureExpanded) {
        if (expandable) {
            Text(
                text = signature.fingerprint.orEmpty(),
                modifier = Modifier.fillMaxWidth().padding(start = ROW_TITLE_INSET, end = 16.dp, bottom = 12.dp),
                style = COUITheme.textStyles.bodyS,
                color = COUITheme.colorScheme.labelSecondary,
            )
        }
    }
}
