package com.lookie.opluskey.ui.hook

import com.highcapable.yukihookapi.hook.param.HookChain
import com.highcapable.yukihookapi.hook.param.PackageParam
import com.lookie.opluskey.bridge.hookGuarded
import com.lookie.opluskey.core.config.ConfigBundle
import com.lookie.opluskey.core.config.ConfigProfiles
import com.lookie.opluskey.core.config.ProfileCommands
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.i18n.Strings
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.Command
import com.lookie.opluskey.core.model.Config
import com.lookie.opluskey.core.model.HostApp
import com.lookie.opluskey.core.reflect.Reflect
import com.lookie.opluskey.ui.PendingImport
import com.lookie.opluskey.ui.feedback.HINT_SLOT_LOG_EXPORT
import com.lookie.opluskey.ui.feedback.hint
import com.lookie.opluskey.ui.feedback.retireHint
import com.lookie.opluskey.ui.model.text.UNKNOWN_CONFIG_FORMAT
import com.lookie.opluskey.ui.screen.configWritable
import com.lookie.opluskey.ui.write.dedupeByName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 配置与日志的导入导出 —— SAF 选择器、请求码、结果回调整套。
 *
 * 结果只能从**宿主的** `Activity#onActivityResult` 收（那个 Activity 不是我们的），
 * 所以 [installFileResultHook] 是这一族唯一的 Hook。
 */
internal object ConfigTransfer {
    /**
     * 导出请求码的高位区。低位携带轮次；系统原样返回请求码，但不保证把请求 Intent 的
     * clipData 带回结果 Intent，所以轮次不能放在那里。
     */
    private const val REQ_EXPORT_BASE = 0x5000
    private const val REQ_EXPORT_SLOT_STEP = 0x1000
    private const val REQ_EXPORT_ROUND_MASK = 0x0FFF

    /** 「导入配置」的请求码 —— 这条是**打开**文件（`ACTION_OPEN_DOCUMENT`），不是保存。 */
    private const val REQ_IMPORT_CONFIG = 0x4943

    /** 导出文件的**内容**时间戳（精确到秒，方便对齐别处的记录）。 */
    private val HEADER_STAMP: java.time.format.DateTimeFormatter =
        java.time.format.DateTimeFormatter
            .ofPattern("yyyy-MM-dd HH:mm:ss")

    /** 导出文件的**文件名**时间戳（精确到分，同分钟再导会由系统给「保留两者」）。 */
    private val FILE_STAMP: java.time.format.DateTimeFormatter =
        java.time.format.DateTimeFormatter
            .ofPattern("yyyyMMdd-HHmm")

    /**
     * 导出包的文件类型 —— 导出交给「保存到」、导入拿来过滤「打开」，两边共用这一个值。
     *
     * 用 `application/octet-stream` 而不是 `application/json`：导出的是混淆过的一层、不是 JSON，
     * 报 json 会让系统建议 `.json` 后缀，别的 App 一开就是一堆解码错误。
     *
     * 注意：**「保存到」对话框按这个 MIME 决定扩展名，会盖掉 title 里写的那个**（真机实测）：
     * title 写 `OPlusKey-<时间戳>.opk` 时，对话框显示的是 `OPlusKey-<时间戳>` + `.bin`
     * —— `application/octet-stream` 对应的就是 `.bin`。所以 [exportConfig] 的 title 直接写 `.bin`，
     * 让对话框显示的名字、盘上的名字、导入时列得出来的名字**三处一致**。
     */
    private const val EXPORT_MIME = "application/octet-stream"

    /**
     * 导入文件的体积上限（字节）—— 配置与命令库本就是几 KB 量级，一份远超它的文件不可能是本模块
     * 导出的，读进来只会让 `:ui` 进程 OOM。
     *
     * 只在 provider 报得出大小时生效（见 [applyImportedConfig]）：拿不到大小就照读，
     * 不为判上限先全量读一遍。
     */
    private const val MAX_IMPORT_BYTES = 1024 * 1024

    /** 平台类 `Activity#onActivityResult` 那个 hook 装没装（进程内只装一次）。 */
    private var exportResultHooked = false

    /**
     * 用户挑的那个位置上的整文件读写走这个作用域。
     *
     *  为什么必须离开调用线程：这一族是从宿主的 `Activity#onActivityResult` **回调里**发起的，
     *  也就是宿主主线程；而 SAF 给的 uri 可能落在云盘 / 别的进程的 provider 上，
     *  `readBytes` / `write` 在那里是**没有上界**的阻塞调用 —— 文件多大、provider 多慢都由用户挑的那个位置决定。
     *
     *  任务都是一次性的，用完不需要回收：作用域随本进程（`:ui`）结束。
     */
    private val fileScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * 回主线程报结果用 —— `Toast.makeText` 要求当前线程有 Looper，
     * 而那两步落盘（[write] / [saveCommands]）也要动页面状态，都在主线程上做。
     */
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    /**
     * 回主线程弹一句提示 —— **一律包住**：页面可能已经销毁、取字典也可能抛，漏出去就是顺主 looper
     * 崩掉 `:ui`。同一族里本来有几处裸着（另外两处自己包了 try），收成一处才不会再漏。
     */
    private fun postHint(hint: () -> Unit) {
        mainHandler.post {
            try {
                hint()
            } catch (e: Throwable) {
                XLog.w("回执没弹出来（已忽略）：${e.javaClass.simpleName}", e)
            }
        }
    }

    /**
     * 导出的是哪一样 —— 日志与配置**只在这一处分开**（请求码、日志前缀、成功与失败那两条提示）。
     *
     *  原来这三样散在调用点与 [writeExportFile] 里，而提示那两条**从不看导的是什么**：导出日志
     *  也会弹「已导出配置」，`Strings.TOAST_LOG_EXPORTED` 定义了却一直没人用。
     */
    private enum class ExportKind(
        /** 请求码里的类型槽，用于区分同一轮的不同导出。 */
        val requestSlot: Int,
        /** 日志里那一句（沿用原来的说法）。 */
        val what: String,
        val okKey: String,
        val okDefault: String,
        val failKey: String,
        val failDefault: String,
    ) {
        LOG(
            requestSlot = 0,
            what = "导出日志",
            okKey = Strings.TOAST_LOG_EXPORTED,
            okDefault = "已导出日志",
            failKey = Strings.TOAST_LOG_EXPORT_FAILED,
            failDefault = "导出日志失败",
        ),
        CONFIG(
            requestSlot = 1,
            what = "导出配置",
            okKey = Strings.TOAST_CONFIG_EXPORTED,
            okDefault = "已导出配置",
            failKey = Strings.TOAST_CONFIG_EXPORT_FAILED,
            failDefault = "导出配置失败",
        ),
    }

    private data class ExportRequest(
        val kind: ExportKind,
        val round: Int,
    )

    /**
     * 待写盘的导出文本 —— 用户在「保存到」里挑完位置之后由 [writeExportFile] 写进那个 uri。
     *
     * 导出日志与导出配置**共用这一格**：SAF 选择器同一时刻只可能有一个（弹着的时候点不了别处），
     * 结果回来时按请求码就知道这份文本是哪一种。
     */
    private var pendingExport: String? = null

    /** 与 [pendingExport] 配套的轮次；结果回来时和请求码里带的轮次比对。 */
    private var pendingExportRound = 0

    /**
     * 导出是否正等着「保存到」的结果。
     *
     *  没有这道闸时，收集窗口里连点两次会拉起两个选择器：[pendingExport] 被后者覆盖，
     *  先返回的那一次把**另一份**内容写进那个 uri；而结果永远不来时，整份文本（含命令正文）
     *  会一直留在内存里。收尾与失败都要清。
     */
    private var exportInFlight = false

    /**
     * 「保存到」的结果最多等这么久（毫秒）；到点还没回来就**解除占用**。
     *
     *  原先只有「拉不起选择器」那一支会清 [exportInFlight]：用户点完「保存到」直接返回、
     *  或宿主那个 `onActivityResult` 没走到我们这一支时，这一位会一直是 `true` —— 之后每一次
     *  「导出」都只打一行「上一次还没收尾」然后什么都不做，只有重进页面才能恢复。
     */
    private const val EXPORT_TIMEOUT_MS = 120_000L

    /**
     * 给这一轮导出挂一个超时兜底（[EXPORT_TIMEOUT_MS] 后无条件解除占用）。
     *
     *  **必须带轮次**：两轮导出可以重叠（第一轮卡住 → 用户又点了一次并挑好了位置），
     *  旧看门狗到点时不认人，会把**新一轮**的 [exportInFlight] / [pendingExport] 清掉 ——
     *  用户挑好的位置一个字节都没写，界面只有一行「用户取消」的日志。
     */
    private val armExportWatchdog: () -> Int = {
        val round = ++exportRound
        mainHandler.postDelayed(
            {
                if (round != exportRound) {
                    XLog.w("导出：上一轮的看门狗到点（新一轮已经开始），跳过")
                } else if (exportInFlight) {
                    XLog.w("导出：${EXPORT_TIMEOUT_MS}ms 内没等到「保存到」的结果 ⇒ 解除占用（下次可以再点）")
                    abandonExport(round)
                }
            },
            EXPORT_TIMEOUT_MS,
        )
        round
    }

    /** 导出的轮次（见 [armExportWatchdog]）—— 每次挂看门狗 +1，只有最新那一轮能清占用。 */
    private var exportRound = 0

    /**
     * 超时时把这一轮作废，而不只是清占用。
     *
     *  SAF 回调还可能迟到；旧回调必须带着旧轮次被认出来并丢弃，不能拿新一轮的正文写进旧 uri。
     */
    private fun abandonExport(round: Int) {
        if (round != exportRound || !exportInFlight) return
        exportRound++
        exportInFlight = false
        pendingExport = null
        pendingExportRound = 0
    }

    private fun exportRequestCode(
        kind: ExportKind,
        round: Int,
    ): Int =
        REQ_EXPORT_BASE +
            kind.requestSlot * REQ_EXPORT_SLOT_STEP +
            (round and REQ_EXPORT_ROUND_MASK)

    private fun decodeExportRequest(requestCode: Int): ExportRequest? {
        val offset = requestCode - REQ_EXPORT_BASE
        if (offset < 0 || offset >= REQ_EXPORT_SLOT_STEP * 2) return null
        val kind =
            when (offset / REQ_EXPORT_SLOT_STEP) {
                0 -> ExportKind.LOG
                1 -> ExportKind.CONFIG
                else -> return null
            }
        return ExportRequest(kind, offset and REQ_EXPORT_ROUND_MASK)
    }

    /**
     * “导出日志”：弹系统的“保存到”选择器（SAF），用户挑完位置再把文本写进那个 uri。
     *
     *  结果只能从宿主的 `Activity#onActivityResult` 收（宿主 Activity 不是我们的），
     * 所以那条路要挂 hook（见 [installFileResultHook]）；文本先存 [pendingExport]。
     */
    internal fun exportLog(activity: android.app.Activity) {
        // 先把另外两个进程的缓冲收上来（最多等 `LogPull.WAIT_MS`），再落盘：
        //  以前只导本进程，用户交回来的日志里连一条按键行都没有（见 `LogPull` 的说明）。
        //  收的过程要等广播，不能在主线程上做，所以整条导出挪到 IO 作用域，拼好再回主线程弹选择器。
        //
        //  **收之前先在页面上挂一条 loading**：跨进程等广播这段时间屏幕上什么都不动，
        //  用户会以为没点上。收完（成 / 败 / 空）立刻收掉，结论接着顶上来；5 秒只是防它赖着不走。
        HostSession.page?.hint(
            I18n.get(Strings.TOAST_LOG_COLLECTING),
            slot = HINT_SLOT_LOG_EXPORT,
            loading = true,
            holdMs = 5_000L,
        )
        val ctx = activity.applicationContext ?: activity
        fileScope.launch {
            //  这一段必须自己包一层：`collect` 里要跨进程收日志、还要拼文本，
            //  抛出去就是「点了没反应」且协程异常直接崩 `:ui` 进程（本文件末尾那条纪律）。
            try {
                val remote = LogPull.collect(ctx, HostApp.PACKAGE)
                mainHandler.post {
                    //  **收集结束就收 loading**（不管下面成不成）：其后由「已导出 / 失败 / 暂无日志」
                    //  接话，两条同时挂会让提示条自己往下推一格。
                    HostSession.page?.retireHint(HINT_SLOT_LOG_EXPORT)
                    try {
                        //  **头部在收集之后拼**：它要写三个进程各回没回包、各几行，
                        //  还要写本进程被裁掉多少条 —— 那都是这次收集之后才有的事实。
                        val now = java.time.LocalDateTime.now()
                        val head = HostSession.page?.logHeader(remote, now.format(HEADER_STAMP)).orEmpty()
                        val body = LogPull.compose(XLog.snapshot(), remote.text)
                        //  异常栈附在正文之后：缓冲里那一行只有「类型 + message」，
                        //  完整栈是另存的一格（见 `XLog.lastStack`）
                        val stack =
                            XLog
                                .lastStack()
                                ?.let {
                                    """
                                |
                                |==== 最近一次异常 ====
                                |$it
                                |
                                    """.trimMargin()
                                }.orEmpty()
                        openExportPicker(activity, head + body + stack, now)
                    } catch (e: Throwable) {
                        XLog.w("导出日志：拼文本 / 弹选择器失败（已忽略）：${e.javaClass.simpleName}", e)
                    }
                }
            } catch (e: Throwable) {
                mainHandler.post { HostSession.page?.retireHint(HINT_SLOT_LOG_EXPORT) }
                XLog.w("导出日志：收日志失败（已忽略）：${e.javaClass.simpleName}", e)
            }
        }
    }

    /**
     * 文本拼好了，弹「保存到」选择器（必须在主线程上）。
     *
     *  与导出配置共用 [pendingExport]：结果回来时按请求码分辨是哪一份。
     */
    private fun openExportPicker(
        activity: android.app.Activity,
        body: String,
        now: java.time.LocalDateTime,
    ) {
        if (body.isEmpty()) {
            HostSession.page?.hint(I18n.get(Strings.TOAST_LOG_EMPTY))
            return
        }
        if (exportInFlight) {
            XLog.w("导出日志：上一次导出还没收尾（保存位置选择器还开着？），这次点击忽略")
            return
        }
        //  **全文由调用方拼好**（头部 + 正文 + 异常栈），时间戳也由它给：文件头里那个时刻
        //  与文件名必须对得上，这一层各取一次会差几百毫秒。
        //  后缀要跟下面那个 `type` 对得上：「保存到」按 MIME 决定扩展名，`text/plain` 对应 `.txt`
        // —— 写 `.log` 也会被对话框换成 `.txt`（同 [EXPORT_MIME] 注释里那条实测）。
        val name = "OPlusKey-" + now.format(FILE_STAMP) + ".txt"
        val round = armExportWatchdog.invoke()
        pendingExport = body
        pendingExportRound = round
        exportInFlight = true
        val intent =
            android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(android.content.Intent.CATEGORY_OPENABLE)
                type = "text/plain"
                putExtra(android.content.Intent.EXTRA_TITLE, name)
            }
        try {
            FileResultHook.arm(activity) { chain -> handleFileResult(chain) }
            activity.startActivityForResult(intent, exportRequestCode(ExportKind.LOG, round))
            XLog.w("导出日志：已弹出保存位置选择器（${body.length} 字符）")
        } catch (e: Throwable) {
            pendingExport = null
            pendingExportRound = 0
            exportInFlight = false
            XLog.w("导出日志：拉不起选择器：${e.message}")
            HostSession.page?.hint(
                I18n.getOr(ExportKind.LOG.failKey, ExportKind.LOG.failDefault),
            )
        }
    }

    /**
     * 「导出配置」：弹系统的「保存到」选择器（SAF），把**这份配置 + 它的命令库**写成一份文件。
     *
     * 内容由 [ConfigBundle] 合成（JSON 信封，见它的注释）；写盘与导出日志同一条路 ——
     * 结果同样只能从宿主的 `onActivityResult` 收，文本先存 [pendingExport]。
     *
     * @param slot 导出哪一份（[ConfigProfiles.CURRENT_SLOT] = 当前生效的配置）。多份配置时
     *   由界面先让用户选一份（见 `AboutCards` 的「导出配置」那一行）。
     */
    internal fun exportConfig(
        activity: android.app.Activity,
        slot: String = ConfigProfiles.CURRENT_SLOT,
    ) {
        val page = HostSession.page
        if (page == null) {
            XLog.w("导出配置：页面没了，放弃")
            return
        }
        //  **命令库读不懂时不许导**：那时页面手上那张表是空的（见 `ConfigState.commandsReadOnly`），
        //  导出来的备份里一条命令都没有，而提示照样是「已导出配置」—— 用户拿它恢复时才发现
        //  命令全没了，而且已经不知道原先是哪些。宁可明确失败，让他先去看那条「库读不懂」的提示。
        if (page.configState.commandsReadOnly) {
            XLog.w("导出配置：命令库读不懂（只读态），导出的备份会缺全部命令 ⇒ 放弃")
            page.hint(I18n.getOr(ExportKind.CONFIG.failKey, ExportKind.CONFIG.failDefault))
            return
        }
        // 导出**当前这份**就用页面手上这份（= 用户看到的），不是重读一遍文件：两边正常时等价。
        //  **只读态例外**：那时 `configState.config.value` 是默认值 + 空命令表（建页那次没读成功），
        //  导出来是一份「默认配置」还报「已导出」—— 那种情况走下面那条从盘上读的路，
        //  读得出来就导盘上那份，读不懂就明确失败。
        if (slot == ConfigProfiles.CURRENT_SLOT && page.configWritable) {
            openConfigExport(activity, page.configState.config.value, page.configState.commands.value)
            return
        }
        //  别的配置只能从盘上读（页面手上没有它）。几 KB，但仍是 IO —— 与这一族别处一样离开主线程。
        //  退回用的命令库在主线程上先取好：协程里读页面状态（Compose 状态）不是它的用法。
        val fallbackCommands = page.configState.commands.value
        fileScope.launch {
            //  **整段兜住**：同文件其余三条入口（导入 / 日志导出 / 保存）都包了 catch，只这一条裸着 ——
            //  协程里的未捕获异常会顺着 `fileScope` 冒到默认处理器，也就是「点一下导出，页面没了」。
            try {
                val config = ConfigProfiles.readOf(slot)
                //  命令库要分清三档（见 `ProfileCommands.load`）：老配置**没有**自己的库才退回当前这份，
                //  「库读不懂」则整趟放弃 —— 拿当前这份顶上去，导出来的备份里就是别人的命令，
                //  用户恢复时才发现对不上（而且他不会知道这份备份是错的）。
                val lib = ProfileCommands.load(slot)
                if (lib is ProfileCommands.Load.Unreadable) XLog.w("导出配置：$slot 的命令库读不懂，放弃导出")
                val commands = if (lib is ProfileCommands.Load.Ok) lib.commands else fallbackCommands
                mainHandler.post {
                    try {
                        if (config == null || lib is ProfileCommands.Load.Unreadable) {
                            XLog.w("导出配置：$slot 读不出来，放弃")
                            page.hint(I18n.getOr(ExportKind.CONFIG.failKey, ExportKind.CONFIG.failDefault))
                        } else {
                            openConfigExport(activity, config, commands)
                        }
                    } catch (e: Throwable) {
                        XLog.w("导出配置：收尾失败（已忽略）：${e.javaClass.simpleName}", e)
                    }
                }
            } catch (e: Throwable) {
                XLog.w("导出配置：读盘失败（已忽略）：${e.javaClass.simpleName}", e)
                postHint { page.hint(I18n.getOr(ExportKind.CONFIG.failKey, ExportKind.CONFIG.failDefault)) }
            }
        }
    }

    /** 合成导出包并弹「保存到」—— 配置那条的收尾（日志那条走 [openExportPicker]）。 */
    private fun openConfigExport(
        activity: android.app.Activity,
        config: Config,
        commands: List<Command>,
    ) {
        val page = HostSession.page ?: return
        if (exportInFlight) {
            XLog.w("导出配置：上一次导出还没收尾（保存位置选择器还开着？），这次点击忽略")
            return
        }
        val text = ConfigBundle.export(config, commands)
        if (text.isEmpty()) {
            page.hint(I18n.get(Strings.TOAST_CONFIG_EXPORT_FAILED))
            return
        }
        val now = java.time.LocalDateTime.now()
        val round = armExportWatchdog.invoke()
        pendingExport = text
        pendingExportRound = round
        exportInFlight = true
        val intent =
            android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(android.content.Intent.CATEGORY_OPENABLE)
                type = EXPORT_MIME
                putExtra(
                    android.content.Intent.EXTRA_TITLE,
                    "OPlusKey-" + now.format(FILE_STAMP) + ".bin",
                )
            }
        try {
            FileResultHook.arm(activity) { chain -> handleFileResult(chain) }
            activity.startActivityForResult(intent, exportRequestCode(ExportKind.CONFIG, round))
            XLog.w("导出配置：已弹出保存位置选择器（${text.length} 字符）")
        } catch (e: Throwable) {
            pendingExport = null
            pendingExportRound = 0
            exportInFlight = false
            XLog.w("导出配置：拉不起选择器：${e.message}")
            page.hint(I18n.getOr(ExportKind.CONFIG.failKey, ExportKind.CONFIG.failDefault))
        }
    }

    /**
     * 「导入配置」：弹系统的「打开」选择器（SAF），读回文件后写进配置与命令库。
     *
     * 写盘走页面那两条既有出口（`write` / `saveCommands`）—— 不自己碰文件：
     * 只读态拒绝、写盘失败回滚、写完广播给注入侧，这一整套纪律都在那两处。
     * 读回来的内容在结果回调里处理（见 [applyImportedConfig]）。
     */
    internal fun importConfig(activity: android.app.Activity) {
        if (HostSession.page == null) {
            XLog.w("导入配置：页面没了，放弃")
            return
        }
        val intent =
            android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(android.content.Intent.CATEGORY_OPENABLE)
                //  按导出包的类型过滤（[EXPORT_MIME]）：类型对不上系统直接不显示。
                //  这一档能收窄到「二进制」这一族，但收不到「只有我们自己导的」——
                //  `.bin` / `.data` 之类在系统眼里是同一个类型，而 SAF 不支持按扩展名或文件名过滤。
                //  以前收 `*/*`，等于让用户在一整块存储里翻。
                //  内容那一层的闸不动：`ConfigBundle.parse` 认不出仍然一个字节都不写。
                type = EXPORT_MIME
            }
        try {
            FileResultHook.arm(activity) { chain -> handleFileResult(chain) }
            activity.startActivityForResult(intent, REQ_IMPORT_CONFIG)
            XLog.w("导入配置：已弹出文件选择器")
        } catch (e: Throwable) {
            XLog.w("导入配置：拉不起选择器：${e.message}")
            HostSession.page?.hint(I18n.get(Strings.TOAST_CONFIG_IMPORT_FAILED))
        }
    }

    /**
     * 把用户挑中的文件读进来，**暂存**到页面状态，等用户挑「覆盖哪一份 / 新建一份」。
     *
     * 注意：**全量校验通过才落盘**：整份文件在 [ConfigBundle] 里过一遍，
     * 认不出 / 有任一段读不懂就**一个字节都不写**，只报一句 [UNKNOWN_CONFIG_FORMAT]。
     * 用户界面上不解释「哪一段坏了」——那是日志的事（见 [XLog]）。
     *
     * 注意：**目标由用户挑**（见 `ImportTargetDialog.confirmImportTarget`）：可以覆盖任意一份，
     * **包括当前生效的那份**（覆盖结果与「切换配置」同一条收尾：写盘 + 刷新页面 + 广播）。
     * 所以这条路上「把当前配置写坏」是**可能**的 —— 靠的是全量校验、只读态闸与写盘失败回滚
     * 这三道，而不是「反正不会碰当前那份」。
     *
     * 读 + 解析在 [fileScope] 上（那一整份文件多大由用户挑，见 [fileScope]），
     * 落盘那一步回到主线程做（与别处每一次写盘同一条路：要弹提示、要动页面状态）。
     */
    private fun applyImportedConfig(uri: android.net.Uri) {
        val page = HostSession.page ?: return
        // resolver 在主线程上取好再进协程（[HostSession] 那两个引用本就只在主线程上换）
        val resolver = page.context.contentResolver
        fileScope.launch {
            //  整段包住：协程里未捕获的异常会交给默认处理器，**直接崩 :ui**（导出那条同理）。
            try {
                // 体积上限：读之前先按 provider 报的字节数挡一道（拿不到大小就照读，见 [blockedByImportSize]）
                if (blockedByImportSize(resolver, uri)) return@launch
                val text =
                    try {
                        resolver.openInputStream(uri)?.use {
                            it.readBytes().toString(Charsets.UTF_8)
                        }
                    } catch (e: Throwable) {
                        XLog.w("导入配置：读文件失败：${e.message}")
                        null
                    }
                val parsed = text?.let { ConfigBundle.parse(it) }
                mainHandler.post {
                    //  读盘期间宿主可能已经换页：结果写进旧页等于静默丢失，只留一行账。
                    if (HostSession.page !== page) {
                        XLog.w("导入配置：读完时页面已换，放弃这次导入")
                        return@post
                    }
                    try {
                        if (parsed == null) {
                            XLog.w("导入配置：校验没过，未改动任何配置（${text?.length ?: 0} 字符）")
                            page.hint(UNKNOWN_CONFIG_FORMAT)
                            return@post
                        }
                        //  文件里那套开关**不替这台机器做决定**，本机此刻的值要留住 —— 这一步与以前一样。
                        val previousConfig = page.configState.config.value
                        //  合并与组合归一都交给这一处（判据见 `mergeImportedConfig`）。
                        val normalized = mergeImportedConfig(parsed.config, previousConfig)
                        //  **导入分两段**：读进来的内容先按本机状态合并好，暂存到页面级状态，弹出选择器
                        //  让用户挑「盖到哪一份 / 新建一份」—— 不再像以前那样直接「插在最末」。
                        //  真正写盘在用户点了选择器里的目标之后（见 `ImportTargetDialog.confirmImportTarget`）。
                        val name =
                            parsed.config.profileName
                                .trim()
                                .ifEmpty { I18n.get(Strings.MORE_IMPORT_CONFIG) }
                        //  命令名去重这条闸原本在 `saveCommands` 里，导入不经过它，所以自己过一遍
                        //  （同理：`cmd:<名字>` 只命中第一条）
                        val commands = dedupeByName(parsed.commands)
                        //  **条数上限也要在这里过**：导入直接把命令库写进盘，绕开了 `saveCommands`
                        //  那道出口。放进去一份超限的库之后，之后**任何一次保存**都会被那道闸拒
                        //  —— 用户只会看到「保存不了」，而原因在导入那一刻就已经发生。
                        //  这一档**整份拒绝**（不截断）：悄悄丢掉几条命令，多步命令里那些
                        //  `cmd:<名字>` 步骤会变成永久 NOT_FOUND，比一句「导入失败」难查得多。
                        if (Command.overLimit(commands) != null) {
                            XLog.w(
                                "导入配置：文件里的命令超过每类 ${Command.MAX_COMMANDS} 条（${commands.size} 条），" +
                                    "整份拒绝（截断会让 cmd: 引用永久失效）",
                            )
                            page.hint(I18n.format(Strings.COMMAND_LIMIT, Command.MAX_COMMANDS))
                            return@post
                        }
                        page.pendingImport = PendingImport(normalized, commands, name)
                        XLog.w("导入配置：校验通过，等用户挑目标（${commands.size} 条命令）")
                    } catch (e: Throwable) {
                        //  主线程上的收尾：漏出去就是顺主 looper 崩 :ui
                        XLog.w("导入配置：收尾失败（已忽略）：${e.javaClass.simpleName}", e)
                    }
                }
            } catch (e: Throwable) {
                XLog.w("导入配置：读盘/解析失败（已忽略）：${e.javaClass.simpleName}", e)
                postHint { page.hint(UNKNOWN_CONFIG_FORMAT) }
            }
        }
    }

    /**
     * 导入文件的体积闸：问 provider 要「显示名 + 字节数」，把来源报进日志，再按 [MAX_IMPORT_BYTES]
     * 判上限。
     *
     *  名字进日志是因为导入这条链路本身不看文件名，排查时要能对上「用户到底挑了哪个文件」。
     *  字节数只在 provider 报得出时才有：拿不到就跳过上限判断、照读 —— **不为判上限先全量读一遍**，
     *  那是为了省一次读反而多做一次读，且 provider 两次打开还可能读到不同内容。
     *
     * @return true = 文件太大、已弹过提示，调用方不要再读
     */
    private fun blockedByImportSize(
        resolver: android.content.ContentResolver,
        uri: android.net.Uri,
    ): Boolean {
        val (name, size) = readOpenableInfo(resolver, uri)
        val sizeText = size?.let { "$it 字节" } ?: "大小未知"
        XLog.w("导入配置：来源「${name ?: "未知"}」，$sizeText")
        val bytes = size ?: return false
        if (bytes <= MAX_IMPORT_BYTES) return false
        XLog.w("导入配置：这个文件太大（$bytes 字节 > $MAX_IMPORT_BYTES），不像是本模块导出的配置")
        //  提示要和原因对上：报「未知的配置格式」会让用户去检查格式，而该换的是文件。
        val tooLarge = I18n.get(Strings.CONFIG_TOO_LARGE)
        postHint { HostSession.page?.hint(tooLarge) }
        return true
    }

    /** 收「保存到 / 打开」的结果 —— 平台 `Activity#onActivityResult`，进程内只装一次。 */
    internal fun installFileResultHook(hookApi: PackageParam) {
        FileResultHook.install(hookApi)
        if (exportResultHooked) return
        val origin =
            Reflect.method(
                android.app.Activity::class.java,
                "onActivityResult",
                Int::class.javaPrimitiveType!!,
                Int::class.javaPrimitiveType!!,
                android.content.Intent::class.java,
            ) ?: run {
                XLog.w("文件选择：找不到 Activity#onActivityResult")
                null
            } ?: return
        exportResultHooked = hookApi.hookGuarded(origin) { chain -> handleFileResult(chain) } != null
        XLog.w("文件选择：结果回调 hook=$exportResultHooked")
    }

    /**
     * 收「保存到 / 打开」的结果 —— 两份 hook（平台类那份 + 宿主自己重写的那份）共用这一支。
     *
     *  返回 `null` = 把这次回调**吞掉**（我们的请求码不再往下传）。
     *  只认宿主的那个 Activity（口径同 BackInterception / SettingsPageHooks）：别的 Activity 撞上
     *  我们的请求码（导出请求码区段 / 0x4943）时原样放行 —— 否则它的回调被静默吃掉，
     *  `REQ_IMPORT_CONFIG` 还会拿它的 uri 去导入。
     *  取舍：SAF 打开期间宿主 Activity 若被重建、而 `HostSession.activity` 还没指向新实例，
     *  这一次会放行给宿主 —— 宁可不导入，也不误吞宿主回调。
     */
    private fun handleFileResult(chain: HookChain): Any? {
        if (chain.instanceOrNull !== HostSession.activity) return chain.proceed()
        val requestCode = chain.args.getOrNull(0) as? Int
        val resultCode = chain.args.getOrNull(1) as? Int
        val resultIntent = chain.args.getOrNull(2) as? android.content.Intent
        val exportRequest = requestCode?.let(::decodeExportRequest)
        if (exportRequest != null) {
            writeExportFile(
                uri = resultIntent?.data,
                ok = resultCode == android.app.Activity.RESULT_OK,
                kind = exportRequest.kind,
                round = exportRequest.round,
            )
            return null
        }

        return when (requestCode) {
            REQ_IMPORT_CONFIG -> {
                if (resultCode == android.app.Activity.RESULT_OK && resultIntent?.data != null) {
                    applyImportedConfig(resultIntent.data!!)
                } else {
                    XLog.w("导入配置：用户取消")
                }
                null
            }

            else -> {
                chain.proceed()
            }
        }
    }

    /** 把 [pendingExport] 写进用户挑的位置 —— 整份文本的写盘在 [fileScope] 上，结果回主线程报。 */
    private fun writeExportFile(
        uri: android.net.Uri?,
        ok: Boolean,
        kind: ExportKind,
        round: Int,
    ) {
        if (round != pendingExportRound) {
            XLog.w("${kind.what}：旧轮次的迟到结果（$round / 当前 $pendingExportRound），忽略")
            return
        }
        val text = pendingExport
        pendingExport = null
        pendingExportRound = 0
        exportInFlight = false
        if (!ok || uri == null || text == null) {
            XLog.w("${kind.what}：用户取消")
            return
        }
        // resolver 在主线程上取好再进协程（[HostSession] 那两个引用本就只在主线程上换）
        val resolver = HostSession.activity?.contentResolver
        if (resolver == null) {
            //  页面在挑文件那一步被关了 ⇒ 后面既写不了也弹不出提示。说出来，
            //  否则用户只看到「导出点了没反应」，日志里一句都没有。
            XLog.w("${kind.what}：拿不到页面（它已经关了），这次不写盘")
            mainHandler.post {
                try {
                    HostSession.page?.hint(I18n.getOr(kind.failKey, kind.failDefault))
                } catch (e: Throwable) {
                    XLog.w("${kind.what}：回执没弹出来（已忽略）：${e.javaClass.simpleName}", e)
                }
            }
            return
        }
        fileScope.launch {
            //  同一笔账：写盘那一段有自己的 try，但回主线程那次 `hint` 原先裸着 ——
            //  页面正好在这一刻销毁、或取字典抛异常，都会顺主 looper 崩掉 `:ui`。
            try {
                val written =
                    try {
                        val out = resolver.openOutputStream(uri, "wt")
                        out?.use { it.write(text.toByteArray()) }
                        out != null
                    } catch (e: Throwable) {
                        XLog.w("${kind.what}：写入失败：${e.message}")
                        false
                    }
                if (written) XLog.w("${kind.what}：已写入（${text.length} 字符）")
                mainHandler.post {
                    try {
                        HostSession.page?.hint(
                            if (written) {
                                I18n.getOr(kind.okKey, kind.okDefault)
                            } else {
                                I18n.getOr(kind.failKey, kind.failDefault)
                            },
                        )
                    } catch (e: Throwable) {
                        XLog.w("${kind.what}：回执没弹出来（已忽略）：${e.javaClass.simpleName}", e)
                    }
                }
            } catch (e: Throwable) {
                XLog.w("${kind.what}：收尾失败（已忽略）：${e.javaClass.simpleName}", e)
            }
        }
    }
}

/**
 * 导入时把「跟着本机走」的那几样换回来，再把组合的启用与成员键的实际状态对齐。
 *
 *  **开关与「已确认免责协议」都跟着本机走，不跟着文件走**：文件里那几位一律是「关 / 未确认」
 *  （见 `ConfigBundle`：不该让别人的文件替这台机器做决定）。但**本机此刻的状态**没有必要因为
 *  一次导入被抹掉 —— 用户早就在这台机器上开过、确认过了（用户口径「导入配置还是把主开关给关了」
 *  「已经是确认免责协议就不需要再清除这个状态了」）。所以写入前把这几样换回本机此刻的值。
 *  「开关」现在是两位：**模块总闸**（`global.enabled`）与**每颗键**（`key.enabled`）。本地认得的
 *  那颗键就用本机的值；文件里新带来的键（本机配置里没有）才用文件里那份 —— `ConfigBundle` 已经把它们统一置开。
 *
 *  **组合的「启用」还得与成员键的实际状态对齐**：上面那段只合并了键的开关，文件里带着的
 *  「这一组启用、成员键在本机是关的」于是原样进来了。不归一的话这一组会显示成停用，却在别的键
 *  被开回来时自己活过来（判定侧 `comboOff` 要求两者同时成立）。
 *
 *  放在**文件顶部**而不是 `ConfigTransfer` 里：它只吃两份配置、与那个对象的状态无关。
 */
private fun mergeImportedConfig(
    imported: Config,
    local: Config,
): Config {
    val merged =
        imported.copy(
            global = imported.global.copy(enabled = local.global.enabled),
            keys =
                imported.keys.mapValues { (id, key) ->
                    val localKey = local.keys[id] ?: return@mapValues key
                    key.copy(enabled = localKey.enabled)
                },
            disclaimerAccepted = local.disclaimerAccepted,
            commandDisclaimerAccepted = local.commandDisclaimerAccepted,
        )
    return merged.copy(
        combos =
            merged.combos.map { combo ->
                if (combo.enabled && merged.comboOff(combo)) combo.copy(enabled = false) else combo
            },
    )
}

/**
 * 问 provider 要「显示名 + 字节数」——取不到的那一项给 `null`（调用方据此跳过上限判断）。
 *
 *  拿不到大小**不**为了判上限先全量读一遍：那是为了省一次读反而多做一次读，且 provider 两次打开
 *  还可能读到不同内容。
 *
 *  放在**文件顶部**而不是 `ConfigTransfer` 里：它与那个对象的状态无关（只吃 resolver + uri）。
 */
private fun readOpenableInfo(
    resolver: android.content.ContentResolver,
    uri: android.net.Uri,
): Pair<String?, Long?> {
    val projection =
        arrayOf(
            android.provider.OpenableColumns.DISPLAY_NAME,
            android.provider.OpenableColumns.SIZE,
        )
    val cursor =
        try {
            resolver.query(uri, projection, null, null, null)
        } catch (e: Throwable) {
            // 问不出来就跳过上限判断（照读），不因为「拿不到大小」把导入整个挡掉
            XLog.w("导入配置：查文件信息失败（照读，不判上限）：${e.message}")
            return null to null
        } ?: return null to null
    //  查询成功不等于**读**成功：`moveToFirst` / `getString` 仍旧会和 provider 通信，
    //  provider 中途死掉时抛的是运行期异常。这里在 IO 协程里、外面只有 SupervisorJob
    //  —— 漏出去就是 `:ui` 进程崩，所以读取这一段自己兜住（拿不到就当「大小未知」）。
    return cursor.use { c ->
        try {
            if (c.moveToFirst()) {
                c.stringOrNull(android.provider.OpenableColumns.DISPLAY_NAME) to
                    c.longOrNull(android.provider.OpenableColumns.SIZE)
            } else {
                null to null
            }
        } catch (e: Throwable) {
            XLog.w("导入配置：读文件信息失败（照读，不判上限）：${e.javaClass.simpleName}")
            null to null
        }
    }
}

/**
 * 从 SAF 的 Cursor 里取一位字符串 —— **列不存在**或该列为 `null` 都算「没有」。
 *
 *  一律先拿列索引再取值（不硬编码索引）；拿不到就是 `null`，由调用方决定怎么兜底。
 */
private fun android.database.Cursor.stringOrNull(column: String): String? {
    val at = getColumnIndex(column)
    return if (at >= 0 && !isNull(at)) getString(at) else null
}

/** 同上，取一位长整数（列不存在 / 该列是 `null` / 类型不对都返回 `null`）。 */
private fun android.database.Cursor.longOrNull(column: String): Long? {
    val at = getColumnIndex(column)
    return if (at >= 0 && !isNull(at)) getLong(at) else null
}
