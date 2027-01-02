package com.lookie.opluskey.ui.screen.about

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.lookie.opluskey.core.config.ConfigProfiles
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.kit.ConfirmDialog
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.screen.home.openUrl
import com.lookie.opluskey.ui.screen.linkSettled
import com.lookie.opluskey.ui.style.dropdownRowIcon
import io.github.suqi8.coui.kmp.basic.DropdownEntry
import io.github.suqi8.coui.kmp.basic.DropdownItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// 「更多选项」页上那些**行内菜单**，一个菜单一个函数。
//
// 它们原来夹在 `AboutScreen` 的卡片之间 —— 三块各四十来行，把「哪张卡、哪一层菜单、哪个锚点」
// 这三件事搅在一起。挪出来之后菜单与它那一行各归各的，页面只剩「铺顺序」。
//
// 「切换配置」那层给 `ValueDropdownMenuRow` 铺 COUI 下拉内容（`DropdownEntry` / `DropdownItem`）；
//  语言 / 主题 / 配色 / 捐赠 / 反馈走受控下拉行 `PageDropdownRow`，菜单内容直接写在各自卡片那一行。

/**
 * 跳浏览器前的确认窗 —— **所有外链都走它**（用户口径）。
 *
 *  反馈菜单里点下去的都是别人给的地址：一下点歪就把人送出应用，
 *  回来还得重新翻到这一页。所以先把地址原样摆出来、问一句「打开网页？」。
 *
 *  正文就是那串地址本身（不另写一句「将离开本应用」）：要确认的正是「去哪」，
 *  而网址是唯一能核对的东西。
 *
 *  退场那一帧 `pendingUrl` 已经清空、正文会变空，所以**记一份最后一次的地址**给退场用
 *  （[lastUrl]）；否则窗在关的那半秒里会先「瘪」成一句标题。
 */
@Composable
internal fun SettingsPage.ExternalLinkDialog(ui: AboutUiState) {
    val url = ui.pendingUrl
    var lastUrl by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(url) {
        if (url != null) lastUrl = url
    }
    ConfirmDialog(
        show = url != null,
        title = I18n.get("more_link_open_title"),
        summary = url ?: lastUrl,
        action = I18n.get("more_link_open_action"),
        //  跳个网页不是破坏性动作 —— 动作项用中性色，不用那档红
        positiveDanger = false,
        onDismiss = { ui.pendingUrl = null },
        onConfirm = {
            val target = url
            ui.pendingUrl = null
            if (target != null) openUrl(target)
        },
    )
}

/**
 * 「切换配置」那一行的下拉菜单内容 —— 上半是配置列表（当前配置打勾），底部压着管理那几行。
 *
 *  管理动作（新建 / 重命名 / 重置 / 删除）**不单独占卡片里的行** —— 它们只对「配置」这东西
 *  有意义，跟着列表一起放进这一层，卡片里就只剩「切换 / 导出 / 导入」三件事。
 *
 *  四行都作用于**当前配置**：新建是「复制当前、起个名字、切过去」，重命名、重置与删除也是当前
 *  这份 —— 菜单里点过的哪一份就是哪一份，不用再选一次（删除也不再开二级菜单）。
 */
@Composable
internal fun SettingsPage.profileDropdownEntries(ui: AboutUiState): List<DropdownEntry> {
    //  到上限了没有 —— 与 `ConfigProfiles.isFull()` **同一把尺子**（`MAX_PROFILES`，按**槽位数**，
    //  不按「有名字的份数」；名字丢过的那几份同样占着槽位）。
    //  但这里**不再调那个函数**：它要扫一遍目录，而 `ui.profiles` 就是刚读出来的那份清单 ——
    //  在组合期扫目录就是一次主线程磁盘 IO，每次打开菜单都来一遍。
    val full = ui.profiles.count { !it.isCurrent } >= ConfigProfiles.MAX_PROFILES
    //  管理那几行里「新建配置」要先数一遍现有份数（`ConfigProfiles.list()` 是扫目录），
    //  那一下放到这个 scope 的 IO 上去（见 [profileManageItems]）。
    val scope = rememberCoroutineScope()
    return listOf(
        DropdownEntry(
            items =
                profileSelectionItems(ui) { item ->
                    ui.showProfileMenu = false
                    //  点当前配置等于没点：不落盘、也不报「已切到」
                    if (!item.isCurrent && !ui.profileBusy) {
                        scope.launch {
                            ui.profileBusy = true
                            try {
                                switchToProfile(item)
                            } finally {
                                ui.profileBusy = false
                            }
                        }
                    }
                },
        ),
        //  两组装进不同的 `DropdownEntry` —— 组间那条分隔线由 COUI 画，隔开「列表」与「对列表动手」
        DropdownEntry(items = profileManageItems(ui, full, scope)),
    )
}

/**
 * 菜单底部那几行**管理动作**（新建 / 重命名 / 重置配置 / 删除配置）—— 从 [profileDropdownEntries] 里分出来。
 *
 *  四行都作用于**当前这份配置**，顺序按代价从小到大排：新建（复制当前、切过去）→ 改名 →
 *  重置（内容清空、按默认重建）→ 删除（整份消失）。重置与删除都吃危险色，但**不另起分隔带** ——
 *  它们与上面两行是同一类动作（对这份配置动手），隔开反而读成两件事。
 *
 * @param full 除「默认」之外已经三份了 ⇒ 「新建配置」灰掉
 * @param scope 「新建配置」数现有份数用的 —— 那一下要扫目录，不能占着主线程（见下）
 */
@Composable
private fun SettingsPage.profileManageItems(
    ui: AboutUiState,
    full: Boolean,
    scope: CoroutineScope,
): List<DropdownItem> {
    //  「重置配置」原来挂在首页 `⋮` 菜单上（那会儿叫「清空配置」），闸还是同一个：链路没通、
    //  或这次配置读不出来时不放出来点 —— 只读态下点它，正好会把「读不懂的那份」当成用户的意图覆盖掉
    //  （见 `resetCurrentProfile`）。
    //  主开关关着也要能点（重置之后要能重开）—— 见 `linkSettled`
    val canReset = linkSettled
    //  默认配置是升级时落下的退路，**不许改名、不许删除**（用户口径）。这两行直接灰掉并说明，
    //  而不是点了再被拒 —— 拦在门口比事后报错省一轮。
    //  **判据取列表里那一项的身份**（`Item.isDefault`，按 id），不按名字形态：两份都「名字空 +
    //  位次 0」时（名字被抹过两次）形态判据会把当前那份也当成默认 —— 它明明显示成「未命名」，
    //  却既不能改名也不能删，那一格就再也动不了。
    val isDefault = ui.profiles.firstOrNull { it.isCurrent }?.isDefault == true
    return listOf(
        DropdownItem(
            text = I18n.get("profile_new"),
            icon = dropdownRowIcon(PageIcons.ProfileAdd), //  除「默认」之外最多三份：到顶之后这一行灰掉并说明
            enabled = !full && !ui.profileBusy,
            summary = if (full) I18n.get("profile_full") else null,
            onClick = {
                ui.showProfileMenu = false
                //  名字的起点要在点这一刻算好：只数**自定义**的份数（「默认」不占号，第一份就是「配置 1」）。
                //  `ConfigProfiles.list()` 是扫目录 + 逐份解码，原来就在这个点击回调里同步跑；挪到 IO 上，
                //  取回页面状态（`ui.naming`）那一步仍回主线程。
                scope.launch {
                    val named =
                        withContext(Dispatchers.IO) {
                            ConfigProfiles.list().count { !it.isDefault }
                        }
                    ui.naming = ProfileNaming(ProfileNaming.Kind.NEW, I18n.format("profile_new_name", named + 1))
                }
            },
        ),
        DropdownItem(
            text = I18n.get("common_commands_rename"),
            //  与「重命名按键」「常用命令改名」同一颗（全项目所有改名共用一个记号）
            icon = dropdownRowIcon(PageIcons.MenuRename), //  默认配置的名字空着就是它的身份（见 `Config.isDefaultProfile`）：改了名之后
            //  「升级时落下的退路」在列表里就认不出来了 —— 所以这一行在默认配置上直接灰掉。
            //  置灰行必须带自己的说法，不能让用户看着灰着却不知道为什么。
            enabled = !isDefault && !ui.profileBusy,
            summary = if (isDefault) I18n.get("profile_default_rename_locked") else null,
            onClick = {
                ui.showProfileMenu = false
                val now = configState.config.value.profileName
                ui.naming = ProfileNaming(ProfileNaming.Kind.RENAME, now)
            },
        ),
        //  夹在「重命名」与「删除」中间：这三行都是**对当前这份配置动手**，按代价从小到大排
        //  （改名 → 清空内容 → 删掉整份）。它清的是主配置 + 命令库两份文件（见 `resetCurrentProfile`），
        //  所以 `alert` 照给 —— 名字叫「重置」，代价由确认窗那句话交代（`ProfileClearConfirmDialog`）。
        DropdownItem(
            text = I18n.get("menu_reset_config"),
            icon = dropdownRowIcon(PageIcons.ProfileReset),
            alert = true,
            enabled = canReset && !ui.profileBusy,
            summary = if (canReset) null else I18n.get("menu_reset_config_off"),
            onClick = {
                ui.showProfileMenu = false
                overlays.confirmReset = true
            },
        ),
        DropdownItem(
            text = I18n.get("profile_delete"),
            icon = dropdownRowIcon(PageIcons.ProfileDelete),
            alert = true,
            //  删的是**当前配置**：先换一份上来，再把原来配置删掉（见 `deleteCurrentProfile`）。
            //  闸两道：还有别的配置能退回去；以及当前这份**不是默认配置**（退路不许删）。
            //  原因是「默认配置」时才给这一行自己的说法（同上一行）；「只剩一份」不另写文案。
            enabled = ui.profiles.size > 1 && !isDefault && !ui.profileBusy,
            summary = if (isDefault) I18n.get("profile_default_delete_locked") else null,
            onClick = {
                ui.showProfileMenu = false
                ui.showDeleteConfirm = true
            },
        ),
    )
}

/**
 * 配置列表的菜单行 —— 「切换配置」那一层用。
 *
 *  行首按**第几份**取数字牌面（`number-1` / `number-2` / `number-3`），与列表顺序一致；
 *  「默认」不参与编号，仍用「一叠纸」—— 它是升级时落下的退路，不是用户建的第 N 份。
 *
 *  **读不出来的那一份**（`broken`）按危险色画、点了直接弹删除确认 —— 它切不过去、
 *  也没有名字可改，留着只是占一个槽位（`isFull` 按槽位算）。
 *
 * @param onPick 点中某一项之后的动作（由上层决定切不切、忙不忙）
 */
@Composable
private fun SettingsPage.profileSelectionItems(
    ui: AboutUiState,
    onPick: (ConfigProfiles.Item) -> Unit,
): List<DropdownItem> {
    //  只给自定义的那几份编号（默认那份排在首行，跳过后序号从 1 开始）
    val numbered = ui.profiles.filter { !it.isDefault }
    return ui.profiles.mapNotNull { item ->
        if (item.broken) {
            return@mapNotNull DropdownItem(
                text = item.displayName,
                icon = dropdownRowIcon(PageIcons.ProfileDelete),
                alert = true,
                onClick = {
                    //  这一行唯一的动作是「删掉这个坏掉的槽」，不问切换。
                    ui.showProfileMenu = false
                    ui.brokenToDelete = item
                },
            )
        }
        DropdownItem(
            text = item.displayName,
            //  默认那一行补一句小字：它是升级时落下的退路（改不了名、删不掉），光看名字读不出这回事 ——
            //  「为什么这两行灰着」原来只在点下去之后才说。其余几份是用户自己起的名字，没有要解释的。
            summary =
                if (item.isDefault) {
                    I18n.get("profile_default_summary")
                } else {
                    null
                },
            icon =
                dropdownRowIcon(
                    if (item.isDefault) {
                        PageIcons.Profiles
                    } else {
                        PageIcons.menuKeyNumber(numbered.indexOf(item))
                    },
                ),
            selected = item.isCurrent,
            onClick = { onPick(item) },
        )
    }
}
