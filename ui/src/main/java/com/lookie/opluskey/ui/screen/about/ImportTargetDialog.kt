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
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.ui.ImportOverwrite
import com.lookie.opluskey.ui.PendingImport
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.dialog.PickerDialogSetup
import com.lookie.opluskey.ui.kit.ConfirmDialog
import com.lookie.opluskey.ui.kit.DismissibleChoiceDialog
import com.lookie.opluskey.ui.kit.rememberLastShown
import com.lookie.opluskey.ui.state.command.CommandsSave
import com.lookie.opluskey.ui.style.escapeEmphasis
import com.lookie.opluskey.ui.write.canWriteConfig
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.ListDialogItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 导入配置**选目标**那一窗 —— 导入文件校验通过后弹出，列出已有配置（含「默认」），
 * 点一行选中、点「确定」把导入的内容盖到那一份；最后一行是「新增配置」，选它则像以前一样
 * 插在最末。
 *
 * ## 为什么是「单选 + 确定」而不是「点一行就作数」
 *
 *  覆盖是一整份配置被换掉（连同命令库），代价与「删除配置」同档 —— 点一下就走太轻。
 *  先选中、再点确定，中间还能反悔（点别的行 / 点取消）。
 *
 * ## 「新增配置」到顶时那行置灰
 *
 *  主标题仍是「新增配置」，上限说明放在副标题里并置灰 —— 这句回执直接写在行上。
 */
@Composable
internal fun SettingsPage.ImportTargetDialog() {
    val pending = pendingImport
    val state = rememberImportTargetState(pending)
    val show = pending != null && state.loadedFor === pending
    val title = I18n.get("profile_import_overwrite_title")
    val profiles = state.profiles
    val items =
        buildList {
            profiles.forEach { item -> add(ListDialogItem(text = item.displayName)) }
            add(
                ListDialogItem(
                    text = I18n.get("profile_import_new"),
                    summary = if (state.full) I18n.get("profile_full") else null,
                    enabled = !state.full,
                ),
            )
        }
    val selectedIndex =
        when (val selected = state.selected) {
            null -> -1
            ImportTarget.New -> profiles.size
            is ImportTarget.Into -> profiles.indexOfFirst { it.slot == selected.slot }
        }
    PickerDialogSetup(show = show, title = title, onDismiss = { pendingImport = null })
    DismissibleChoiceDialog(
        show = show,
        title = title,
        items = items,
        checked = { it == selectedIndex },
        multiChoice = false,
        onItemClick = { index ->
            state.selected =
                if (index < profiles.size) {
                    ImportTarget.Into(profiles[index].slot)
                } else {
                    ImportTarget.New
                }
        },
        negative =
            DialogButtonBarAction(
                text = I18n.get("dialog_cancel"),
                onClick = { pendingImport = null },
            ),
        positive =
            DialogButtonBarAction(
                text = I18n.get("dialog_confirm"),
                enabled = state.selected != null,
                recommended = true,
                onClick = {
                    val target = state.selected
                    //  **先清再判**：窗要从这一刻开始退场，确认窗排在收场之后（见 onDismissFinished）。
                    //  `pending` 是这一帧的快照，清掉 pendingImport 不影响它。
                    pendingImport = null
                    if (target != null && pending != null) {
                        when (target) {
                            //  新建一份没有可确认的（不动任何已有内容）：直接写
                            ImportTarget.New -> {
                                createImportedProfile(pending)
                            }

                            //  覆盖：先记下要弹的那张窗，等这一窗收场再开
                            is ImportTarget.Into -> {
                                state.nextOverwrite =
                                    ImportOverwrite(
                                        content = pending,
                                        slot = target.slot,
                                        displayName =
                                            state.profiles
                                                .firstOrNull { it.slot == target.slot }
                                                ?.displayName
                                                .orEmpty(),
                                    )
                            }
                        }
                    }
                },
            ),
        onDismissRequest = { pendingImport = null },
        onDismissFinished = {
            //  这一窗真的收场了再弹确认窗（同帧开两个会叠在一起）
            state.nextOverwrite?.let { pendingImportOverwrite = it }
            state.nextOverwrite = null
        },
    )
}

/**
 * 导入选择器那几样临时状态。
 *
 * ## 为什么**不能**用 `remember(pending)`
 *
 *  点「确定」那一下会先把 [SettingsPage.pendingImport] 清掉（窗要从这一刻开始退场）。状态若挂在
 *  `remember(pending)` 上，那一帧重组会把它们**全部重建** —— 刚写进去的「接下来要弹哪张确认窗」
 *  当场变回 `null`，而 `onDismissFinished` 读到的正是这个新值。真机表现就是这个 bug：
 *  选了、点确定、什么也没发生，窗直接关了。
 *
 *  （`remember` 的 key 一变就丢值。这里恰恰要在 `pending` 变 `null` **之后**还读得到它。）
 *
 *  改成不带 key 的 `remember` 就稳了 —— 页面在这一整段时间里只组合一次这一支，对象不会重建；
 *  「每次打开要重读列表、清掉上次的选中」交给 [rememberImportTargetState] 里那个 `LaunchedEffect`。
 */
private class ImportTargetState {
    /**
     * 打开那一刻扫的配置列表 —— 已有配置（含「默认」），**「读不出来」的那份已滤掉**：
     * 它没有可保留的名字与位次（`ConfigProfiles.importInto` 按 `readOf` 拒绝覆盖），
     * 列进来只会让用户选中之后得到一句「导入失败」。清理它走「切换配置」菜单里那条删除。
     */
    var profiles by mutableStateOf<List<ConfigProfiles.Item>>(emptyList())

    /** 「新增配置」还能不能选（除「默认」之外是否已有三份）。 */
    var full by mutableStateOf(false)

    /** 这一份 `pending` 的列表与「已满」是否已从盘上读完 —— 没读完不弹窗。 */
    var loadedFor by mutableStateOf<PendingImport?>(null)

    /** 选中的目标：`null` = 还没选；[ImportTarget.Into] 带槽名，[ImportTarget.New] = 另起一份。 */
    var selected by mutableStateOf<ImportTarget?>(null)

    /**
     * 点了「确定」之后要接着弹的那张确认窗 —— **等这一窗收场了才置给页面**
     * （两层窗不叠着开，见 COUI 列表对话框的 `onDismissFinished`）。
     */
    var nextOverwrite by mutableStateOf<ImportOverwrite?>(null)
}

/**
 * 取（并维护）选择器的那几样状态 —— 抽成函数只为让 [ImportTargetDialog] 留在 `LongMethod` 线内。
 *
 *  列表与「已满」在**每次打开**时重读一遍（盘上扫的，几份小文件）：上一次进来之后用户可能
 *  新建 / 删除过配置。`pending` 变 `null`（窗在退场）时什么都不做 —— 那一帧手上的列表还要
 *  接着画完退场动画，清空会闪一下白。
 */
@Composable
private fun rememberImportTargetState(pending: PendingImport?): ImportTargetState {
    val state = remember { ImportTargetState() }
    LaunchedEffect(pending) {
        if (pending == null) return@LaunchedEffect
        //  **读盘放 IO**：`list()` 逐份读文件 + 反混淆 + 解码，`isFull()` 又列一次目录；
        //  这个 LaunchedEffect 默认跑在主线程上，弱机上打开这个窗会整段卡住。
        val loaded =
            withContext(Dispatchers.IO) {
                ConfigProfiles.list().filterNot { it.broken } to ConfigProfiles.isFull()
            }
        state.profiles = loaded.first
        state.full = loaded.second
        state.selected = null
        state.nextOverwrite = null
        state.loadedFor = pending
    }
    return state
}

/** 导入的目标 —— 「盖到哪一份」或「新增一份」。 */
private sealed interface ImportTarget {
    /** 覆盖到 [slot] 那一份（含「默认」与当前生效的那份）。 */
    data class Into(
        val slot: String,
    ) : ImportTarget

    /** 新增一份、插在最末。 */
    data object New : ImportTarget
}

/** 新建一份（插在最末）—— 与旧版「导入时插到最末」完全一致。 */
private fun SettingsPage.createImportedProfile(pending: PendingImport) {
    val slot = ConfigProfiles.importAs(pending.config, pending.commands, pending.name)
    if (slot == null) {
        XLog.w("导入配置：没写成（存储不可写？）")
        return
    }
}

/**
 * 确认窗点了「覆盖」之后的真正写盘 —— 覆盖那一份；若覆盖的是**当前生效**的（`CURRENT_SLOT`），
 * 还要把页面状态与命令库刷新、并广播给注入侧（与「切换配置」后同一条收尾）。
 */
internal suspend fun SettingsPage.overwriteProfile(overwrite: ImportOverwrite) {
    //  **覆盖当前那份之前也要先过只读闸**：`importInto` 一进去就把文件换成导入的内容，
    //  而后面 `write` 可能因为只读态直接拒 —— 那时磁盘是新配置、界面与注入侧还是旧的，
    //  三方不一致。拦在动盘之前。
    if (overwrite.slot == ConfigProfiles.CURRENT_SLOT &&
        !canWriteConfig("导入覆盖当前配置")
    ) {
        return
    }
    val ordered = ConfigProfiles.importInto(overwrite.slot, overwrite.content.config, overwrite.content.commands)
    if (ordered == null) {
        XLog.w("导入配置：覆盖 ${overwrite.slot} 没写成")
        return
    }
    //  覆盖的是当前生效那份：文件已经换成新的，但页面状态、命令库、注入侧还都是旧的 ——
    //  走通用写入通道（`write`）刷新并广播（与「切换配置」同一条收尾，见 applySwitchedConfig）。
    //  广播没发出去（`BroadcastFailed`）时不补「已覆盖」：注入侧手上仍是旧配置。
    if (overwrite.slot == ConfigProfiles.CURRENT_SLOT) {
        if (applySwitchedConfig(ordered, "导入覆盖当前配置") != CommandsSave.Ok) return
    }
    //  **名字用选择器带过来的那份**（`Item.displayName`）：空名的普通配置该叫「未命名」，
    //  在这里再算一遍「空名 = 默认」就是第三份实现（前两份是 `Item.displayName` 与
    //  `currentProfileName`），三份迟早各答一套。
}

/**
 * 覆盖确认窗 —— 在选择器点「确定」之后弹（选择器先关，两窗不叠着开）。
 *
 *  正文点名要覆盖哪一份，并说清「那一份的内容会被换掉」：这是没有回收站的操作。
 */
@Composable
internal fun SettingsPage.ImportOverwriteConfirmDialog(ui: AboutUiState) {
    val overwrite = pendingImportOverwrite
    val shown = rememberLastShown(overwrite != null) { overwrite }
    val scope = rememberCoroutineScope()
    ConfirmDialog(
        show = overwrite != null,
        title = I18n.get("profile_import_overwrite_title"),
        summary =
            I18n.format(
                "profile_import_overwrite_message",
                escapeEmphasis(shown?.displayName.orEmpty()),
            ),
        action = I18n.get("profile_import_overwrite_action"),
        positiveEnabled = !ui.profileBusy,
        onDismiss = {
            pendingImportOverwrite = null
            ui.profileBusy = false
        },
        onConfirm = {
            if (ui.profileBusy) return@ConfirmDialog
            pendingImportOverwrite = null
            if (overwrite != null) {
                scope.launch {
                    ui.profileBusy = true
                    try {
                        overwriteProfile(overwrite)
                    } finally {
                        ui.profileBusy = false
                    }
                }
            }
        },
    )
}
