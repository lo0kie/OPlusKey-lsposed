package com.lookie.opluskey.ui.screen.about

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.lookie.opluskey.core.config.ConfigProfiles
import com.lookie.opluskey.core.config.ProfileCommands
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.i18n.Strings
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.Config
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.feedback.hint
import com.lookie.opluskey.ui.kit.ConfirmDialog
import com.lookie.opluskey.ui.kit.NameDialog
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.state.command.CommandsSave
import com.lookie.opluskey.ui.state.signal.VarListSignal
import com.lookie.opluskey.ui.style.escapeEmphasis
import com.lookie.opluskey.ui.write.canWriteConfig
import com.lookie.opluskey.ui.write.resetCurrentProfile
import com.lookie.opluskey.ui.write.writeOnIo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// 「配置」那几个**动作**（切换 / 新建 / 重命名 / 重置 / 删除）与命名窗。
//
// 入口都在「切换配置」那一层菜单里（见 `AboutMenus` 的 `ProfileMenu`）：它们只对「配置」这个东西
// 有意义，与列表放在同一层里，卡片上就只剩「切换 / 导出 / 导入」三件事。
// 菜单行的拼装留在 `AboutMenus`，这里只有「点了之后干什么」。

/**
 * 换了一份配置之后的三件事：落盘广播 + 重读命令库 + 让变量页重读清单。
 *
 *  命令库是**跟着配置走**的（见 [ConfigProfiles.switchTo] / [ProfileCommands.swap]），切换把两边
 *  一起换了之后，页面手上这份命令表还是旧的 —— 不重读的话命令页与绑定页列的是上一份的命令。
 *
 *  变量表同样跟着走（[ProfileVars]）：两页变量清单都是 `remember` 住的，不打个记号它们会一直
 *  显示上一份配置的那几颗 —— 而这一位（`VarListSignal`）同时管「改过值」与「换过配置」，
 *  两页各自 `LaunchedEffect` 跟着它重读。
 *
 *  **写失败（含只读态）时不再往下接**：那两份表该留在旧的那份上 —— 接着读盘只会让界面变成
 *  「提示保存失败、内容却换了」。
 *
 *  只读态不动命令表：那时手上这份本来就不是盘上的真相（变量那两页是只读显示的，照读即可）。
 *
 * @return [CommandsSave.Ok] 才说明「换成了」；调用方据此决定要不要报成功
 */
internal suspend fun SettingsPage.applySwitchedConfig(
    next: Config,
    what: String,
): CommandsSave {
    val saved = writeOnIo(next, what)
    if (saved == CommandsSave.Failed) return saved
    val commands =
        withContext(Dispatchers.IO) {
            if (configState.commandsReadOnly) null else ProfileCommands.read(ConfigProfiles.CURRENT_SLOT)
        }
    if (commands != null) {
        configState.commands.value = commands
    }
    VarListSignal.bump()
    return saved
}

/** 切到某一份：写进当前（连同广播），失败就只提示不动界面。 */
internal suspend fun SettingsPage.switchToProfile(item: ConfigProfiles.Item) {
    //  **只读态必须先拦**：`ConfigProfiles.switchTo` 一进去就动盘（把旧当前写进目标槽、
    //  再拿目标内容盖掉当前槽），等下面 `write` 去拒已经晚了 —— 用户看到「未保存」，
    //  而盘上的「当前配置」已经换人，重进页面或重启后配置自己变。
    if (!canWriteConfig("切换配置 → ${item.displayName}")) return
    val next =
        withContext(Dispatchers.IO) { ConfigProfiles.switchTo(item.slot) }
            ?: run {
                hint(I18n.get(Strings.PROFILE_SWITCH_FAILED))
                return
            }
    //  落盘那一步失败时 `write` 已经说过一句（「保存失败」/「只读态」），这里不再盖掉它。
    //  `BroadcastFailed` 同样不补成功提示：配置只在本地生效、注入侧仍是旧的，那条「没收到」
    //  的提示刚由 `finishWrite` 弹出，补一句「已切换」会把它顶掉（与 `BindingActions` 同口径）。
    if (applySwitchedConfig(next, "切换配置 → ${item.displayName}") != CommandsSave.Ok) return
    hint(I18n.format(Strings.PROFILE_SWITCHED, item.displayName))
}

/**
 * 新建一份**空白**配置 [name]，然后**切到它**。
 *
 *  空白是用户口径（「新建配置应该是一份空配置」）：绑定全回默认、没有组合键 / 场景表、命令库
 *  也空 —— 切过去就是一张白纸，从头配。本机的全局设置跟着带过来（见 `ConfigProfiles.createAs`）。
 *
 *  切过去同样是口径（「新建后弹命名、确认后切换到新配置」）：他刚给这份起了名字，就是要用它；
 *  不切的话卡片上写着「当前：原来配置」，看着像没建成。
 *
 *  第二步失败只报「已新建」——新配置确实已经在盘上了，只是没能换上来。
 */
internal suspend fun SettingsPage.createProfile(name: String) {
    //  **只读态必须先拦**，与 [switchToProfile] 同一条闸：`ConfigProfiles.createAs` 一进去就动盘
    //  （建新槽、把当前那份写进去），等下面 `write` 去拒已经晚了 —— 那时盘上多出一份、当前槽也
    //  可能已经换了人，而用户看到的只是一句「未保存」，重进页面或重启后配置自己变了。
    if (!canWriteConfig("新建配置 → $name")) return
    val slot =
        withContext(Dispatchers.IO) { ConfigProfiles.createAs(name) }
            ?: run {
                //  满额与写盘失败分开报：已经三份时用户该知道的是「到上限了」，不是「失败了」
                //  三种拒绝理由分开报：满了 / 重名 / 真失败 —— 报错要能指导下一步动作
                val reason =
                    withContext(Dispatchers.IO) {
                        when {
                            ConfigProfiles.isFull() -> I18n.get(Strings.PROFILE_FULL)
                            ConfigProfiles.nameTaken(name) -> I18n.get(Strings.PROFILE_NAME_TAKEN)
                            else -> I18n.get(Strings.PROFILE_NEW_FAILED)
                        }
                    }
                hint(reason)
                return
            }
    XLog.w("配置：新建 $name（槽 $slot）")
    val next =
        withContext(Dispatchers.IO) { ConfigProfiles.switchTo(slot) }
            ?: run {
                hint(I18n.format(Strings.PROFILE_CREATED, name))
                return
            }
    //  写失败 / 广播没发出去时 `write` 已经提示过 —— 再报一句「已新建」会把它盖掉，用户以为切过去了
    if (applySwitchedConfig(next, "新建配置并切换 → $name") != CommandsSave.Ok) return
    hint(I18n.format(Strings.PROFILE_CREATED, name))
}

/**
 * 改名：只改**当前配置**（名字跟着内容走，见 [ConfigProfiles.renamed]）。
 *
 *  落盘走通用写入通道（`write`）而不是自己写文件：那条路负责页面状态、配置广播与重问注入侧，
 *  少一样的话卡片上的名字变了、注入侧手上这份却还带着旧名字。
 */
internal suspend fun SettingsPage.renameProfile(name: String) {
    val current = configState.config.value
    //  「默认配置不许改名」不在这里再判一次：判据只有一处（`ConfigProfiles.renamed`，按列表里的
    //  身份判）；菜单那一行同样按它置灰。各处自己再按名字形态兜一遍，两份口径就会分裂。
    val next =
        withContext(Dispatchers.IO) { ConfigProfiles.renamed(current, name) }
            ?: run {
                //  两种拒绝：默认配置（`renamed` 已记日志）与**重名**
                val taken =
                    withContext(Dispatchers.IO) {
                        ConfigProfiles.nameTaken(name, excludeId = current.profileId.ifBlank { null })
                    }
                if (taken) {
                    hint(I18n.get(Strings.PROFILE_NAME_TAKEN))
                }
                return
            }
    //  名字没变就什么都不做：不落盘、也不报「已重命名」
    if (next == current) return
    //  同样只在完全成功时才补一句：广播没发出去时注入侧还是旧名字
    if (writeOnIo(next, "重命名配置 → ${next.profileName}") != CommandsSave.Ok) return
    hint(I18n.format(Strings.PROFILE_RENAMED, next.profileName))
}

/**
 * 删掉一条**读不出来的**配置 —— 它切不过去、也没有名字，列表里点它只剩这一条路。
 *
 *  这一条存在本身就是「自救入口」：文件坏了的那一格占着位置（`isFull` 按槽位算），
 *  不给删的话「新建 / 导入」会永久灰着。
 */
internal suspend fun SettingsPage.deleteBrokenProfile(item: ConfigProfiles.Item) {
    if (!item.broken) return
    val deleted = withContext(Dispatchers.IO) { ConfigProfiles.delete(item.slot) }
    if (!deleted) {
        hint(I18n.get(Strings.PROFILE_DELETE_FAILED))
        return
    }
    hint(I18n.get(Strings.PROFILE_DELETED))
}

/**
 * **删除当前配置**。
 *
 *  当前生效的永远是那个固定槽（执行侧只读它），所以「删掉当前」只能是两步：先换一份上来，
 *  再把原来配置删掉。而换就是**两份内容互换** —— 换完之后要删的配置正好落在退路配置的槽里：
 *
 * ```
 * 换之前：config = 要删的（名字 X）   config-2 = 默认
 * 换之后：config = 默认               config-2 = 要删的（名字 X）   ← 删这一槽
 * ```
 *
 *  退路优先选「默认」配置（升级时落下的退路，删不掉也最该回去）；没有就选最靠前的一份。
 *  当前是「默认」配置时不许删 —— 那就没有地方可以退回去了。
 */
internal suspend fun SettingsPage.deleteCurrentProfile() {
    //  与切换 / 新建同一条闸：`ConfigProfiles.switchTo` 一进去就互换两份配置的内容，
    //  等下面 `write` 去拒已经晚了 —— 只读态下盘上当前配置已经被换掉。
    if (!canWriteConfig("删除当前配置")) return
    //  「当前这份是不是默认」按**列表里那一项的身份**判（`Item.isDefault`，按 id）——
    //  与菜单置灰、`ConfigProfiles.delete` 同一口径，不按名字形态（两份都「名字空 + 位次 0」时
    //  形态判据会把当前那份也锁死，见 `ConfigProfiles` 里 `isDefaultSlot` 的说明）。
    val all = withContext(Dispatchers.IO) { ConfigProfiles.list() }
    if (all.firstOrNull { it.isCurrent }?.isDefault == true) {
        XLog.w("配置删除：默认配置不许删")
        return
    }

    val others = all.filter { !it.isCurrent }
    val fallback = others.firstOrNull { it.isDefault } ?: others.firstOrNull()
    if (fallback == null) {
        XLog.w("配置删除：没有可以退回去的配置（只剩当前这一份带名字的），不动")
        hint(I18n.get(Strings.PROFILE_DELETE_FAILED))
        return
    }
    //  **切换之前先记下被删那份的名字**：`switchTo` 一落盘，`currentProfileName()` 读到的
    //  已经是退路那一份，回执会变成「已删除「默认配置」，切到「默认配置」」。
    val deletedName = currentProfileName()
    val next =
        withContext(Dispatchers.IO) { ConfigProfiles.switchTo(fallback.slot) }
            ?: run {
                hint(I18n.get(Strings.PROFILE_SWITCH_FAILED))
                return
            }
    val switched = applySwitchedConfig(next, "删除当前配置 → 先切到 ${fallback.displayName}")
    //  **没落盘就不能接着删**：那一步删的是 `fallback.slot`，而切换没成时那一槽里还是退路配置本身
    //  —— 接着删就是「本来只想删当前，结果把退路删了」。
    val deleted = switched != CommandsSave.Failed && withContext(Dispatchers.IO) { ConfigProfiles.delete(fallback.slot) }
    //  切换本身没成时 `write` 已经说过一句（保存失败 / 只读态），这里不再盖掉它；
    //  广播没通知到注入侧时那条提示也占着底部那一行，同样不补「已删除」。
    if (switched != CommandsSave.Failed && !deleted) {
        hint(I18n.get(Strings.PROFILE_DELETE_FAILED))
    } else if (deleted && switched == CommandsSave.Ok) {
        //  名字可能空着（名字被抹过的那一份）—— 走同一个取名口径，别留一对空书名号
        hint(I18n.format(Strings.PROFILE_DELETED_SWITCHED, deletedName, fallback.displayName))
    }
}

/**
 * 「删除配置」的确认窗 —— 删的是**当前配置**，正文里点名是哪一份。
 *
 *  与「删除命令」「重置配置」同一套控件（取消中性色 + 动作项红）：一整份配置连同它的命令库
 *  一起消失，且没有回收站，点一下就走太轻。
 */
@Composable
internal fun SettingsPage.ProfileDeleteConfirmDialog(ui: AboutUiState) {
    val scope = rememberCoroutineScope()
    ConfirmDialog(
        show = ui.showDeleteConfirm,
        title = I18n.get(Strings.DIALOG_DELETE_PROFILE_TITLE),
        summary =
            I18n.format(
                Strings.DIALOG_DELETE_PROFILE_MESSAGE,
                //  「默认」配置没有名字（这时菜单里那一行本来就是灰的，走不到这里）——
                //  仍然给一个能读的说法，免得万一出现一个空书名号
                //  按身份取名（默认 / 未命名 / 真名），不按「名字空不空」判 —— 见 `currentProfileName`
                escapeEmphasis(currentProfileName()),
            ),
        action = I18n.get(Strings.COMMON_DELETE),
        positiveEnabled = !ui.profileBusy,
        onDismiss = { ui.showDeleteConfirm = false },
        onConfirm = {
            if (ui.profileBusy) return@ConfirmDialog
            ui.showDeleteConfirm = false
            scope.launch {
                ui.profileBusy = true
                try {
                    deleteCurrentProfile()
                } finally {
                    ui.profileBusy = false
                }
            }
        },
    )
}

/**
 * 「重置配置」的确认窗 —— 与 [ProfileDeleteConfirmDialog] 同一套控件（取消中性色 + 动作项红）。
 *
 *  重置的**只有当前选中的那一份**：主配置按 `DEFAULT` 重建、它自己的命令库清空，别的配置
 *  一个字节都不动（`ConfigStore.write` 与 `CommandLibrary.save` 都只认当前槽，见 `resetCurrentProfile`）。
 *  所以正文里点名是哪一份 —— 不点名的话，「重置」很容易被读成「把所有配置都重置了」。
 *
 *  菜单里它夹在「重命名」与「删除配置」中间、与那几行同属一块（见 `AboutMenus.profileManageRows`）。
 */
@Composable
internal fun SettingsPage.ProfileResetConfirmDialog() {
    //  重置要重写主配置与命令库两份文件（`.prev` 快照 + 原子写），落盘走 `resetCurrentProfile`
    //  里那趟 IO；这里只负责在确认之后把它发出去，窗当场收。
    val scope = rememberCoroutineScope()
    ConfirmDialog(
        show = overlays.confirmReset,
        title = I18n.get(Strings.DIALOG_CLEAR_CONFIG_TITLE),
        summary =
            I18n.format(
                Strings.DIALOG_CLEAR_CONFIG_MESSAGE,
                //  「默认」配置没有名字 —— 仍然给一个能读的说法，免得正文出现一对空书名号
                //  按身份取名（默认 / 未命名 / 真名），不按「名字空不空」判 —— 见 `currentProfileName`
                escapeEmphasis(currentProfileName()),
            ),
        action = I18n.get(Strings.COMMON_RESET),
        onDismiss = { overlays.confirmReset = false },
        onConfirm = {
            overlays.confirmReset = false
            scope.launch { resetCurrentProfile() }
        },
    )
}

/**
 * 「读不出来的那一份」的删除确认 —— 与 [ProfileDeleteConfirmDialog] 同一套控件（取消中性色 +
 * 动作项红），但删的是**指定那一槽**，不是当前配置：那一份已经读不出来了，删掉不会影响当前这份。
 */
@Composable
internal fun SettingsPage.ProfileBrokenDeleteDialog(ui: AboutUiState) {
    val item = ui.brokenToDelete
    val scope = rememberCoroutineScope()
    ConfirmDialog(
        show = item != null,
        title = I18n.get(Strings.DIALOG_DELETE_PROFILE_TITLE),
        summary = I18n.get(Strings.PROFILE_BROKEN_DELETE),
        action = I18n.get(Strings.COMMON_DELETE),
        positiveEnabled = !ui.profileBusy,
        onDismiss = { ui.brokenToDelete = null },
        onConfirm = {
            if (ui.profileBusy) return@ConfirmDialog
            ui.brokenToDelete = null
            scope.launch {
                ui.profileBusy = true
                try {
                    item?.let { deleteBrokenProfile(it) }
                    //  删完重读一遍：那一行要从菜单里消失（下次点开时是新的列表）
                    ui.profiles = withContext(Dispatchers.IO) { ConfigProfiles.list() }
                } finally {
                    ui.profileBusy = false
                }
            }
        },
    )
}

/**
 * 命名的输入窗 —— 新建与重命名共用一个（「填一个名字」这一类弹窗与添加按键同一个 [NameDialog]）。
 *
 *  两条路只差**标题**与**确认之后干什么**（见 [ProfileNaming]）；起点由点那一行时算好放进来，
 *  所以这里不读盘。
 */
@Composable
internal fun SettingsPage.ProfileNamingDialog(ui: AboutUiState) {
    val naming = ui.naming
    val scope = rememberCoroutineScope()
    NameDialog(
        show = naming != null,
        title =
            when (naming?.kind) {
                ProfileNaming.Kind.NEW -> I18n.get(Strings.PROFILE_NEW)
                else -> I18n.get(Strings.COMMON_COMMANDS_RENAME)
            },
        label = I18n.get(Strings.PROFILE_NAME),
        //  行首取**配置那一块**的图标（与「更多选项」里那一行同一个记号）：
        //  改名 / 新建都是这一块的事，不用一颗「名字」的标签替它说话
        icon = PageIcons.Profiles,
        initial = naming?.initial.orEmpty(),
        onDismiss = {
            ui.naming = null
            ui.profileBusy = false
        },
        onConfirm = { name ->
            if (ui.profileBusy) return@NameDialog
            ui.naming = null
            scope.launch {
                ui.profileBusy = true
                try {
                    when (naming?.kind) {
                        ProfileNaming.Kind.NEW -> createProfile(name)
                        ProfileNaming.Kind.RENAME -> renameProfile(name)
                        null -> Unit
                    }
                } finally {
                    ui.profileBusy = false
                }
            }
        },
    )
}
