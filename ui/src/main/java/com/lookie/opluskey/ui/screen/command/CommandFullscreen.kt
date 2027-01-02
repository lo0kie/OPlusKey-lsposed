package com.lookie.opluskey.ui.screen.command

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.lookie.opluskey.command.action.shell.RootGrant
import com.lookie.opluskey.command.action.shell.ShizukuHost
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.Config
import com.lookie.opluskey.core.model.KeyId
import com.lookie.opluskey.core.model.SceneRule
import com.lookie.opluskey.core.present.comboLabel
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.kit.codePointLength
import com.lookie.opluskey.ui.state.command.CommandsSave
import com.lookie.opluskey.ui.write.branchKeyNow
import com.lookie.opluskey.ui.write.write
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.overlay.OverlayInputDialog

/**
 * 「命令详情」那一栏的**长输入框弹窗** —— 由小标题点开（`SectionTitleClick.Expand`）。
 *
 *  用 COUI 的 `OverlayInputDialog`（`maxCount` 模式：`InputView` 多行 + 字数计数）编辑，
 *  最多 5 行、上限 [MAX_SINGLE_LENGTH]。打开时从草稿里取一份，**取消就丢掉、确定才写回**
 *  （`commandDraft.draft.single`）—— 与页面那个输入框共用同一份草稿。
 *
 *  `remember(show)` 保证每次打开都从草稿现取：上一次改到一半关掉，再打开不该还挂着那半截。
 *  落盘时的折行 / CRLF 归一归 `CommandForm.single` 的写入口，这里交原文即可。
 *
 * @param show 开着没有
 * @param onDismiss 收起（取消 / 点空白 / 返回，三条路都走它）
 */
@Composable
internal fun SettingsPage.CommandFullscreenDialog(
    show: Boolean,
    onDismiss: () -> Unit,
) {
    val current = commandDraft.draft.single
    var text by remember(show) { mutableStateOf(current) }
    //  弹窗走 COUIPopupUtils，接页面级返回账（系统返回先收这一层）。
    OverlayCloser(show = show, onDismiss = onDismiss)
    OverlayInputDialog(
        show = show,
        value = text,
        onValueChange = { next ->
            //  上限按码点兜：InputView 的 maxCount 按 UTF-16 限制，emoji 不该被拆开
            if (codePointLength(next) <= MAX_SINGLE_LENGTH) text = next
        },
        title = I18n.get("command_detail_title"),
        label = I18n.get("command_cmd_hint"),
        maxCount = MAX_SINGLE_LENGTH,
        negative =
            DialogButtonBarAction(
                text = I18n.get("dialog_cancel"),
                onClick = onDismiss,
            ),
        positive =
            DialogButtonBarAction(
                text = I18n.get("dialog_confirm"),
                recommended = true,
                onClick = {
                    //  折行 / CRLF 归一都归 `CommandForm.single` 的写入口，这里交原文即可
                    commandDraft.draft.single = text
                    onDismiss()
                },
            ),
        onDismissRequest = onDismiss,
    )
}

/**
 * 打开「以 root 执行」时**当场申请一次 root 授权**（「命令设置」那一行）。
 *
 *  为什么不等真正执行：`su` 的授权框是 root 管理器在**第一次执行**时弹的，而那要等到用户去按侧键
 *  —— 授权框会在他看不到前因后果的时刻跳出来（按一下侧键，屏幕上多一个陌生的框）。既然他刚在
 *  这一行说过「这条要 root」，授权就该发生在此刻。
 *
 *  判据与真执行同一条（[RootGrant.request] 走的就是 `ShellRunner.exec`）：这里报「已拿到」，按侧键
 *  时也一定拿得到；这里报没授权，按下去也是同一句失败提示。
 *
 *  开关**关掉**时不申请任何东西 —— 那一档只用 `sh`，没有要 root 的地方。
 *
 * @param onResult 拿到没有（**主线程**回调）—— 那一行拿它决定「这个开关许不许停在开上」。
 */
internal fun SettingsPage.requestRootGrant(onResult: (Boolean) -> Unit = {}) {
    // 结果回在 shell 线程上 ⇒ 回主线程再报。
    val main = Handler(Looper.getMainLooper())
    try {
        RootGrant.request { failure ->
            main.post {
                onResult(failure == null)
            }
        }
    } catch (e: Throwable) {
        // 页面动作绝不外抛（与 `testCommand` 同一条纪律）：抛出去会落到 Compose 的点击处理里
        XLog.w("申请 root 失败（已忽略）：${e.message}")
        onResult(false)
    }
}

/**
 * 打开「以 Shizuku 执行」时**当场申请一次授权**（「命令设置」那一行）。
 *
 *  与 [requestRootGrant] 是同一件事的另一种说法：那条通道的授权框本该在第一次执行时弹，
 *  而那时用户正在按侧键、看不到前因后果。既然他刚在这一行说了「这条走 Shizuku」，授权就该
 *  发生在这一刻。
 *
 *  「在哪申请」由 [ShizukuHost] 决定（本进程 Sui / 模块进程真 Shizuku，见它的类注释）——
 *  授权按 uid 记，申请的那个进程必须就是将来执行的那个进程。
 *
 *  结果**异步**回（用户可能要在授权框上想几秒），回调已切回主线程，所以这里能直接写提示条。
 *  **把框关掉不算失败**：那时一个字都不报，开关自己停在「关」上；只有「这台机器没有可用的
 *  Shizuku」才弹那句失败提示。
 *
 * @param onResult 拿到没有（**主线程**回调）—— 那一行拿它决定「这个开关许不许停在开上」。
 */
internal fun SettingsPage.requestShizukuGrant(onResult: (Boolean) -> Unit = {}) {
    try {
        //  给它一个**足够长的兜底**（不是默认那 3 秒）：这条的意思是「还在问」，收场只该由结果决定 ——
        //  到点自己消失就会在「框还没弹 / 框还开着」的时候先跑掉，看着像「检查完了、什么也没说」。
        //
        //  **Sui 那一档换成另一句**：它会在授权成功的那一刻 force-stop 本进程（见
        //  `ShizukuHost.grantRestartsProcess`），这一页连同草稿一起没掉，等不到任何回执 ——
        //  能提前说的只有「回来重新打开这个开关」，而不是让用户以为模块崩了。
        ShizukuHost.requestGrant(context) { outcome ->
            //  同一件事只有一处文案：失败那句直接用 `CommandFailure` 表里那句，与按侧键执行失败时
            //  一字不差；拒绝 / 关掉框**不是故障**，一个字都不报（开关自己停在「关」上）。
            onResult(outcome == ShizukuHost.GrantOutcome.GRANTED)
        }
    } catch (e: Throwable) {
        XLog.w("申请 Shizuku 授权失败（已忽略）：${e.message}")
        onResult(false)
    }
}

// 「这张场景表往哪儿写」的两条路 —— 整表（「系统场景」页那颗「确认」）与单块（「场景动作」页那颗）。
//
//  两条路共用同一段落盘（[writeScenes]）：找「在编的那一份」、换掉它的 `scenes`、写盘、打日志。
//  差别在两处**写哪张表、写表里的哪些字段**：整表写的是屏幕上那份草稿（条件 + 三档）；
//  单块写的是配置那份表里的一格，且只换那**动作那几格**（[saveSceneBlock]）——
//  条件与停用位归「系统场景」页，那一页没按「确认」就不该落盘。

/** 单块落盘的三种结果（见 [saveSceneBlock]）。 */
internal enum class SceneBlockSave {
    /** 写成了 —— 草稿快照已经跟上，调用方可以退页。 */
    Saved,

    /** 没写：这一块还没有配置槽位，或配置在别处变过。改动留在草稿里，上一页那颗「确认」会写。 */
    DraftOnly,

    /** 写盘失败（什么都没变）—— 调用方**不要**退页。 */
    Failed,
}

/**
 * 把 [scenes] 写进「在编的那一份」（这颗键 / 这一档组合键）—— 两条落盘路唯一共用的那一段。
 *
 *  别的键 / 别的组合键一个字节都不动，那一段仍按原样带过去。
 *
 * @return 调用方只在 [CommandsSave.Failed] 时按「什么都没变」处理（广播失败时盘上已经是新样子）
 */
internal fun SettingsPage.writeScenes(scenes: List<SceneRule>): CommandsSave {
    val cfg = configState.config.value
    val comboId = branchDraft.comboId
    if (comboId != null) {
        val combo = cfg.combos.firstOrNull { it.id == comboId }
        if (combo == null) {
            //  在别处把这一组删了：不能再往一个不存在的 id 上写（那等于凭空造一档组合键）
            XLog.w("系统场景：组合键 $comboId 已经不在了，本次不保存")
            return CommandsSave.Failed
        }
        val label = comboLabel(cfg, combo)
        val next = cfg.copy(combos = cfg.combos.map { if (it.id != comboId) it else it.copy(scenes = scenes) })
        val result = write(next, "系统场景：$label（${scenes.size} 块）")
        if (result != CommandsSave.Failed) XLog.w("系统场景已保存：$label ${scenes.size} 块")
        return result
    }
    val key = branchKeyNow()
    val next =
        cfg.copy(
            keys =
                cfg.keys.mapValues { (id, keyConfig) ->
                    if (id != key) keyConfig else keyConfig.copy(scenes = scenes)
                },
        )
    val result = write(next, "系统场景：${key.label}（${scenes.size} 块）")
    if (result != CommandsSave.Failed) XLog.w("系统场景已保存：${key.label} ${scenes.size} 块")
    return result
}

/**
 * 配置里「在编的那一份」现在的场景表（`null` = 那一份已经不在了）。
 *
 *  收成**纯函数**而不是 `SettingsPage` 扩展：它只读配置，唯一调用点就是下面那颗「确认」的落盘口，
 *  不需要页面上的任何东西。页面扩展成员数是棘轮判据 3（`tools/ratchet.txt`），
 *  凡是「拿得到 cfg 就能算」的都不该再往那个计数器上加一格。
 */
private fun scenesNowOf(
    cfg: Config,
    comboId: String?,
    key: KeyId,
): List<SceneRule>? =
    if (comboId != null) {
        cfg.combos.firstOrNull { it.id == comboId }?.scenes
    } else {
        cfg.key(key).scenes
    }

/**
 * 只把草稿里第 [at] 块的**动作那几格**写回配置 —— 「场景动作」页那颗「确认」的唯一落盘口。
 *
 * 「动作那几格」= 三档手势 + 松手那一族（`releaseOn` / `release`）：它们回答的都是「这一档做什么」。
 *
 * ## 为什么不整表写回
 *
 *  「场景动作」页与「系统场景」页是**两件独立的事**（这一页改「这一档做什么」，上一页改
 *  「这一块在什么时候生效」）。整表写回会把上一页还没确认的条件改动一起落盘 —— 等于替用户
 *  按了那颗「确认」，那正是这一页不该做的事。
 *
 * ## 也不整块写回
 *
 *  只换一格还不够：草稿里那一块是**同一个 `SceneRule`**，上一页改了还没确认的 `conditions` /
 *  `enabled` 就挂在它身上。整块写下去等于把「这一块在什么时候生效」也一并确认了 —— 连
 *  「条件还没选完」那种半成品都会被写进配置（上一页那颗「确认」本来会拦住它）。
 *
 *  所以写下去的那一块是「**配置里的条件 + 草稿里的动作那几格**」：这一页只认动作，另外两个字段
 *  原样取配置那份。条件改动仍留在草稿里，退回上一页那颗「确认」还亮着，由它自己决定什么时候写。
 *
 * ## 凭什么能只写一块
 *
 *  草稿每一行记着自己在配置里的**槽位**（`BranchDraft.slots`，载入时按位置对齐、加块时为
 *  `null`），删块 / 挪块都跟着行自己走。所以「草稿第 N 块」能落到「配置第 M 格」，而不用
 *  按内容去猜对应关系（`scenesToWrite` 那条注释说的就是为什么不能猜）。
 *
 *  两道闸，过不去就**不写**（改动留在草稿里，上一页那颗「确认」照样能整表写下去）：
 *   · 这一块是新加的（没有槽位）—— 配置里还没有它的位置；
 *   · 槽位上那一块已经不是载入时那一块 —— 配置在别处变过（导入 / 别的入口写过），
 *     这时按旧下标写会把别的一块盖掉。
 */
internal fun SettingsPage.saveSceneBlock(at: Int): SceneBlockSave {
    val draft = branchDraftNow()
    val block = draft.scenes.getOrNull(at) ?: return SceneBlockSave.DraftOnly
    val slot = draft.slotOf(at)
    val base = scenesNowOf(configState.config.value, branchDraft.comboId, branchKeyNow())
    val write = blockWrite(base, slot, draft.loadedAt(slot), block)
    return when {
        write == null -> {
            XLog.w("场景动作：第 ${at + 1} 块没有可写的配置槽位，本次只留在草稿里")
            SceneBlockSave.DraftOnly
        }

        writeScenes(write.scenes) == CommandsSave.Failed -> {
            SceneBlockSave.Failed
        }

        else -> {
            //  快照换成**写下去的那一块**（不是草稿那一块）：条件改动没跟着走，这一块就还是脏的
            draft.noteBlockSaved(at, write.block)
            XLog.w("场景动作：第 ${at + 1} 块的动作已写回配置")
            SceneBlockSave.Saved
        }
    }
}

/**
 * 停用 / 启用**一块场景** —— 菜单与确认窗的唯一落盘点，**直接写盘**，不等右下角那颗「确认」。
 *
 *  与 [saveSceneBlock] 同一条做法：只把这一块的 `enabled` 合进配置那一格，条件与动作原样取配置
 *  那份 —— 这一页上**别的**未确认改动（包括同一块的条件）仍留在草稿里，不会被这一下顺手落盘。
 *
 *  新加的块还没有配置槽位、或配置在别处变过时写不了单块：改成只动草稿，等整表写回
 *  （与 [saveSceneBlock] 的 [SceneBlockSave.DraftOnly] 同一档）。
 */
internal fun SettingsPage.setSceneEnabled(
    at: Int,
    enabled: Boolean,
): SceneBlockSave {
    val draft = branchDraftNow()
    val block = draft.scenes.getOrNull(at) ?: return SceneBlockSave.DraftOnly
    val base = scenesNowOf(configState.config.value, branchDraft.comboId, branchKeyNow())
    val write = enabledWrite(base, draft.slotOf(at), draft.loadedAt(draft.slotOf(at)), enabled)
    if (write == null) {
        //  写不了盘也得让开关行当场翻过去：草稿才是界面读的那一份，上一页那颗「确认」会写它
        draft.update(at, block.copy(enabled = enabled))
        XLog.w("系统场景：第 ${at + 1} 块没有可写的配置槽位，停用位只留在草稿里")
        return SceneBlockSave.DraftOnly
    }
    if (writeScenes(write.scenes) == CommandsSave.Failed) return SceneBlockSave.Failed
    draft.update(at, block.copy(enabled = enabled))
    //  快照换成写下去的那一块：条件 / 动作若还有未确认改动，这一块仍是脏的
    draft.noteBlockSaved(at, write.block)
    XLog.w("系统场景：第 ${at + 1} 块已${if (enabled) "启用" else "停用"}")
    return SceneBlockSave.Saved
}

/**
 * 删除**一块场景** —— 确认窗里点「删除」后的唯一落盘点，**直接写盘**，不等右下角那颗「确认」。
 *
 *  与 [setSceneEnabled] 同一条做法：只把这一块从配置那份表里摘掉，别的未确认改动（别块的条件）
 *  仍留在草稿里 —— 写成之后草稿整表 `rebase` 到写下去的那张表，槽位与快照一起对齐。
 *
 *  新加的块还没有配置槽位、或配置在别处变过时写不了单块：只动草稿，等整表写回
 *  （与 [saveSceneBlock] 的 [SceneBlockSave.DraftOnly] 同一档）。
 */
internal fun SettingsPage.deleteScene(at: Int): SceneBlockSave {
    val draft = branchDraftNow()
    val base = scenesNowOf(configState.config.value, branchDraft.comboId, branchKeyNow())
    val slot = draft.slotOf(at)
    if (base == null || slot == null || base.getOrNull(slot) != draft.loadedAt(slot)) {
        //  这块还没落过盘（新加的）/ 配置在别处变过：删掉的只是草稿里那一行
        draft.remove(at)
        XLog.w("系统场景：第 ${at + 1} 块没有可写的配置槽位，删除只留在草稿里")
        return SceneBlockSave.DraftOnly
    }
    val next = base.toMutableList().also { it.removeAt(slot) }
    if (writeScenes(next) == CommandsSave.Failed) return SceneBlockSave.Failed
    //  `.rebase` 会重新 load 整表，抹掉其它块未确认的改动与新增块；删这一块只从草稿里摘这一行，
    //  快照同步到刚好写下去的那一张表，其余草稿改动原样保留。
    draft.removeWithoutRebase(at, next)
    XLog.w("系统场景：第 ${at + 1} 块已删除")
    return SceneBlockSave.Saved
}

/** 单块写回要落下去的那一份：写进配置的那一块 + 换掉这一格之后的整表。 */
private class BlockWrite(
    val block: SceneRule,
    val scenes: List<SceneRule>,
)

/**
 * 单块写回的两道闸 —— 槽位在、配置那一格还是载入时那一块。
 *
 *  过不去答 `null`：这一块写不了单块（新加的块 / 配置在别处变过），只能等整表写回。
 */
private fun writableSlot(
    base: List<SceneRule>?,
    slot: Int?,
    loaded: SceneRule?,
): Pair<List<SceneRule>, Int>? {
    if (slot == null || base == null) return null
    if (slot !in base.indices) return null
    if (base[slot] != loaded) return null
    return base to slot
}

/** 「只换这一块的停用位」要落下去的那一份 —— 与 [blockWrite] 同一道闸。 */
private fun enabledWrite(
    base: List<SceneRule>?,
    slot: Int?,
    loaded: SceneRule?,
    enabled: Boolean,
): BlockWrite? {
    val (table, index) = writableSlot(base, slot, loaded) ?: return null
    val written = table[index].copy(enabled = enabled)
    return BlockWrite(written, table.toMutableList().also { it[index] = written })
}

/**
 * 算出「配置里那一格 + 草稿里那一块的动作那几格」—— [saveSceneBlock] 说的两道闸过不去就答 `null`。
 *
 * @param loaded 载入时那一格的样子，用来判断配置有没有在别处变过
 */
private fun blockWrite(
    base: List<SceneRule>?,
    slot: Int?,
    loaded: SceneRule?,
    block: SceneRule,
): BlockWrite? {
    val (table, index) = writableSlot(base, slot, loaded) ?: return null
    val old = table[index]
    //  这一页的东西：各档动作 + **两族松手**（长按的 `release*` 与「单击后长按」的 `chainRelease*`）
    //  + 它们共用的「沿用按下时的场景」+ 卡顶那颗「整键交还系统」；
    //  `conditions` / `enabled` 归上一页，原样留着。
    //
    //  `chainRelease*` 原先漏在这里：那一页能编它、草稿里也改了，写回时却没带上 ——
    //  点「确认」之后那一档悄悄回到旧值。松手沿用那一格同理，一并写。
    //  `handBack` 是动作卡顶部的开关，漏了它同样会在「确认」之后悄悄弹回旧值。
    val written =
        old.copy(
            actions = block.actions,
            releaseOn = block.releaseOn,
            release = block.release,
            chainReleaseOn = block.chainReleaseOn,
            chainRelease = block.chainRelease,
            handBack = block.handBack,
        )
    return BlockWrite(written, table.toMutableList().also { it[index] = written })
}
