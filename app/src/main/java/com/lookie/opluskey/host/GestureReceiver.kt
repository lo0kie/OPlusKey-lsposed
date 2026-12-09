package com.lookie.opluskey.host

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import com.lookie.opluskey.bridge.Framework
import com.lookie.opluskey.bridge.host.CommandPlatformImpl
import com.lookie.opluskey.command.ActionRunner
import com.lookie.opluskey.core.ProcClock
import com.lookie.opluskey.core.config.CommandLibrary
import com.lookie.opluskey.core.config.ConfigStore
import com.lookie.opluskey.core.config.VariableStore
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.HostApp
import com.lookie.opluskey.core.reflect.ActivityThreadCompat
import com.lookie.opluskey.core.seal.Seal
import com.lookie.opluskey.core.seal.Verdict
import com.lookie.opluskey.core.wire.ConfigBroadcast
import com.lookie.opluskey.core.wire.LogWire
import com.lookie.opluskey.core.wire.ModuleWire
import com.lookie.opluskey.core.wire.PageWire

/**
 * **宿主进程的入口编排**：取 Application Context → 签名闸 → 建执行器 → 保活 → 收配置 / 报活 →
 * 注册广播（手势 / 查询 / 重进页面 / 导出日志 / 打开设置页）。
 *
 *  「一条手势进来之后发生的事」（过期丢弃、去重、读配置、判两级开关、振动、提示、交给执行器）
 *  全在 [GestureExec] 里 —— 两者原先同在这个单例里，入口编排与业务执行混住，读的人分不清
 *  哪一段是「进程起没起来」、哪一段是「这次按键照不照做」。
 */
internal object GestureReceiver {
    /** 已注册的接收器 —— 永不移除（注册后随宿主主进程一直活着，`install` 里用非空判断挡住重复注册）。 */
    private var receiver: BroadcastReceiver? = null

    /** [ModuleWire.ACTION_OPEN_SETTINGS] 那条广播的接收器（EXPORTED，见 [registerOpener]）。 */
    private var opener: BroadcastReceiver? = null

    /** 主线程 Handler：注册、重试、页面拉起这些「轻且要主线程」的事走它。 */
    private val handler: Handler = Handler(Looper.getMainLooper())

    /**
     * **动作执行**用的那条线程 —— 与主线程分开。
     *
     *  一条手势进来之后要做：读配置（`ConfigStore.read`，stat + 解混淆 + JSON）、
     *  读变量表、`ConditionProbe` 的多次 binder、`ActionNotice` 的 PM 查询、`Settings` 读写。
     *  这些全放在广播回调里（主线程）时，慢磁盘 / 慢 binder 就是宿主 ANR，动作还可能被系统丢掉。
     *
     *  **单线程、串行**：手势是有序的（DOWN/UP、连续触发），并发执行会让「同一条命令两次」
     *  与「谁是最后一次」都失去定义。所以这里是一条线程 + 队列，不是线程池。
     *
     *  取 Context / 注册接收器仍留在主线程：那几件事要碰 Looper 建好的东西，
     *  而且只在进程启动时跑一次。
     */
    private val worker: Handler by lazy {
        val thread = android.os.HandlerThread("opluskey-gesture").apply { start() }
        Handler(thread.looper)
    }

    /**
     * 把「这一下要执行什么」丢到 [worker] 上 —— 广播回调只做取 extra 与投递。
     *
     *  已经在 worker 上时直接跑（`handleCombo` 里由子路径回调进来的情形），免得排到自己后面。
     */
    private fun runOnWorker(block: () -> Unit) {
        if (Looper.myLooper() === worker.looper) {
            block()
            return
        }
        worker.post(block)
    }

    /** 取 Application Context 的重试次数与间隔。 */
    private const val CTX_RETRY = 10
    private const val CTX_RETRY_DELAY_MS = 500L

    /**
     * 签名判不出来（[Verdict.UNKNOWN]）时的重试次数与间隔。
     *
     *  读签名本身可能瞬时失败（PackageManager 还没就绪），所以给它几次机会；用完仍判不出来就按
     *  「不是官方包」处理 —— 这一道闸是**fail-closed** 的（见 [tryGetContext] 里那段）。
     */
    private const val SEAL_RETRY = 3
    private const val SEAL_RETRY_DELAY_MS = 1_000L

    /** 宿主自己的侧键服务 —— keepProcessAwake 启动它以抬高进程级别（名字只在 `Framework` 里写一次）。 */
    private val KEY_SERVICE = Framework.HOST_KEY_SERVICE

    fun install(loader: ClassLoader) {
        if (receiver != null) {
            XLog.w("手势接收器已经注册过，跳过")
            return
        }
        // `onPackageReady` 时 Application 未必已经挂上（`currentApplication()` 可能是 null），
        // 所以拿不到就退后重试，而不是直接放弃 —— 否则整条链路静默失效。
        // 首次这条也要包：重试那条（下面）已经包了，首发这次原先露在外面 ——
        //  `currentApplication()` 在安装期抛出来会顺接收器回调外溢。
        XLog.guard("取 Application Context") { tryGetContext(loader, attempt = 0) }
    }

    /**
     * 签名闸：**只有 [Verdict.OFFICIAL] 才放行**。
     *
     *  判据与核心防线同一处（`core/seal/Seal`）；判在这里是因为**此刻才拿得到 Context**
     *  （`KeyModule.onPackageReady` 那一刻 `currentApplication()` 往往还是 null，见那边的说明）。
     *
     *  三档一起判，**判不出来也算不放行**：`UNKNOWN`（读不到本包签名）原先从这条 gate 溜过去
     *  （只拦 `UNOFFICIAL`），一个被改过、又把签名读崩的包于是照常执行动作。读签名可能是瞬时失败，
     *  所以先给 [SEAL_RETRY] 次重试；用完仍判不出来就按「不是本包」处理。
     *
     *  @return `true` = 放行；`false` = 不装（已记账，重试那一档已排好下一次）
     */
    private fun sealPasses(
        ctx: Context,
        loader: ClassLoader,
        attempt: Int,
        sealAttempt: Int,
    ): Boolean =
        when (Seal.verdict(ctx)) {
            Verdict.OFFICIAL -> {
                true
            }

            Verdict.UNOFFICIAL -> {
                XLog.e("本包签名与出厂指纹不符 ⇒ 不装手势接收器（见「关于 → 签名」；换回官方包即恢复）")
                false
            }

            Verdict.UNKNOWN -> {
                if (sealAttempt >= SEAL_RETRY) {
                    XLog.e(
                        "读不到本包签名（已重试 $sealAttempt 次）⇒ 按「不是官方包」处理，不装手势接收器" +
                            "（见「关于 → 签名」）",
                    )
                    false
                } else {
                    XLog.w("读不到本包签名，${SEAL_RETRY_DELAY_MS}ms 后重判（第 ${sealAttempt + 1}/$SEAL_RETRY 次）")
                    handler.postDelayed({
                        XLog.guard("重试签名判定") { tryGetContext(loader, attempt, sealAttempt + 1) }
                    }, SEAL_RETRY_DELAY_MS)
                    false
                }
            }
        }

    private fun tryGetContext(
        loader: ClassLoader,
        attempt: Int,
        sealAttempt: Int = 0,
    ) {
        val ctx = ActivityThreadCompat.currentApplication(loader)
        if (ctx == null) {
            if (attempt >= CTX_RETRY) {
                XLog.w(
                    "拿不到 Application Context（重试 $attempt 次）—— 手势接收器没装上，" +
                        "侧键会「拦下来但什么都不做」",
                )
                return
            }
            handler.postDelayed({
                XLog.guard("重试取 Application Context") { tryGetContext(loader, attempt + 1, sealAttempt) }
            }, CTX_RETRY_DELAY_MS)
            return
        }

        // 签名闸：**只有判成官方包才装接收器**（判不出也算不放行），见 [sealPasses]。
        if (!sealPasses(ctx, loader, attempt, sealAttempt)) return

        // 执行那一段交给 [GestureExec]：它拿到执行器与 Context，执行完再回来叫我们补发一条报活。
        GestureExec.attach(ActionRunner(context = ctx, handler = handler, platform = CommandPlatformImpl { ctx }), ctx) { config ->
            sendAlive(ctx, config.global.enabled)
        }

        // 变量：**这台机器重启过**就把带「重启后重置」的那几颗拉回初始值。判据是开机的 wall clock
        //  变了（`VariableStore.applyBootResets`）；同一次开机里反复起进程不会重复重置。
        //  放在执行器装好之后 —— 再早的话这条链路上别的东西都还没就绪。
        XLog.guard("变量开机重置") { VariableStore.applyBootResets() }

        keepProcessAwake(ctx)

        // 宿主一起来就把当前完整配置广播给注入侧（system_server）。配置在 DE 里 ⇒
        // 解锁前这一次读到的也是真值，侧键从开机起就按配置接管（详见 [publishConfigState]）。
        registerUnlockListener(ctx)
        publishConfigState(ctx)
        // 场景状态机：常驻算「此刻哪些键要整键交还」并推给注入侧（见 `SceneWatch`）。
        //  放在配置广播之后：它自己读一遍配置，与刚发出去的是同一份。
        SceneWatch.start(ctx)
        // 报活放在配置之后：这一条要带上「读到的 enabled」，先发就读不到真值
        reportAlive(ctx)

        val r =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context?,
                    intent: Intent?,
                ) {
                    // 设置页问「宿主侧的模块在不在」——回一条报活（见 [ModuleWire.ACTION_HOST_SERVICE_QUERY]）。
                    //  要这一问是因为报活广播是**一次性**的：我们发出时设置页可能还没起来。
                    //  **投到 worker**：报活要读一遍配置（`ConfigStore.read` 是 stat + 指纹比对），
                    //  留在广播回调里就是给主线程塞一次磁盘 IO —— 这一层只该做「取 extra + 投递」。
                    if (intent?.action == ModuleWire.ACTION_HOST_SERVICE_QUERY) {
                        XLog.w("设置页问宿主模块在不在 —— 回一条报活")
                        val ctx = context ?: return
                        runOnWorker { reportAlive(ctx) }
                        return
                    }
                    // 设置页按了「重启服务」：那边马上要杀自己，由我们（宿主主进程）等一下把页面拉回来，
                    //  拉起之后本进程也重来一遍（见 [PageRelaunch]）。
                    // 设置页要导出日志：把本进程（宿主主进程）那份缓冲回给它 —— 拼片发广播是几十次
                    //  跨进程调用，同样丢给 worker（缓冲自己有锁，不必在主线程上手）。
                    //  与本文件其他分支同一纪律：这块回调里只做广播与取 extra，不碰配置、不改状态。
                    if (intent?.action == ModuleWire.ACTION_LOG_PULL) {
                        val ctx = context ?: return
                        runOnWorker { LogWire.reply(ctx, HostApp.PACKAGE, "host") }
                        return
                    }
                    if (intent?.action == ModuleWire.ACTION_PAGE_RELAUNCH) {
                        XLog.w("设置页请求重启服务 —— 由本进程稍后把页面拉回来")
                        context?.let { PageRelaunch.schedule(it) }
                        return
                    }
                    // 设置页刚把配置广播给注入侧（同一条广播也落在本包）：状态机按新表重算交还位。
                    //  只叫醒、不在这条回调里读盘 —— 重算在 `SceneWatch` 自己的线程上。
                    if (intent?.action == ConfigBroadcast.ACTION_CONFIG) {
                        SceneWatch.refresh()
                        return
                    }
                    // 注意：取 extra 与派发**同在一个 guard 里**：三句
                    //  `getXxxExtra` 露在 guard 外面，一旦抛出就是宿主主进程的未捕获异常。
                    XLog.guard("处理转来的手势") {
                        val key = intent?.getStringExtra(ModuleWire.EXTRA_KEY)
                        val combo = intent?.getStringExtra(ModuleWire.EXTRA_COMBO)
                        val phase = intent?.getStringExtra(ModuleWire.EXTRA_PHASE)
                        val repeat = intent?.getBooleanExtra(ModuleWire.EXTRA_REPEAT, false) ?: false
                        val sentAt = intent?.getLongExtra(ModuleWire.EXTRA_SENT_AT, 0L) ?: 0L
                        //  **场景快照请求**：不是手势、不执行动作 —— 只是「某个时刻到了」，
                        //  让宿主把那一刻的条件定下来（见 `GestureExec.handleComboScene`）。
                        val sceneStage = intent?.getStringExtra(ModuleWire.EXTRA_SCENE_STAGE)
                        if (!sceneStage.isNullOrEmpty()) {
                            XLog.w("收到 system_server 转来的场景快照：$sceneStage=$combo")
                            runOnWorker {
                                XLog.guard("记录组合场景快照") {
                                    GestureExec.handleComboScene(combo.orEmpty(), sceneStage)
                                }
                            }
                        } else if (!combo.isNullOrEmpty()) {
                            // 组合键走独立一条：动作在 `ComboKey` 上，没有单键的 `KeyConfig`
                            //  （见 `ModuleWire.EXTRA_COMBO`）。
                            XLog.w("收到 system_server 转来的组合键：combo=$combo phase=$phase repeat=$repeat")
                            //  整键交还已经挪到注入侧：要交还的那一下根本不会转到这里（它连
                            //  模块都不认领）。走到这里的都是「这一下归模块」。
                            //  **「这一下归模块」就在这一刻记**（见 [PressTrace]）：再往后的执行排在那条
                            //  串行队列上，前一条动作慢时会晚到几秒 —— 那期间下一次按压的原生派发
                            //  会被补投回去，一次按压出两个动作。
                            PressTrace.noteArrival(sentAt)
                            //  **执行丢给 worker**：广播回调留在主线程只做「取 extra + 投递」，
                            //  否则一次读盘 + 多次 binder 全压在宿主 UI 线程上（见 [worker] 的注释）。
                            runOnWorker {
                                XLog.guard("执行组合键动作") {
                                    GestureExec.handleCombo(combo, phase, sentAt, repeat)
                                }
                            }
                        } else {
                            XLog.w("收到 system_server 转来的手势：key=$key phase=$phase repeat=$repeat")
                            //  与上面那一条同一笔账（见 [PressTrace]）
                            PressTrace.noteArrival(sentAt)
                            runOnWorker {
                                XLog.guard("执行侧键动作") {
                                    GestureExec.handle(key, phase, repeat, sentAt)
                                }
                            }
                        }
                    }
                }
            }
        try {
            // Android 14（API 34）起动态注册必须显式声明导出性。发送方是 system_server（uid 1000，
            // 经 GestureForwarder 发出），不是宿主自己 —— 系统身份对 NOT_EXPORTED 接收器照样可达，
            // 而普通 App 即便发同名广播也进不来（别按「同 uid 宿主」去改成 EXPORTED，那是伪造口子）。
            ctx.registerReceiver(
                r,
                IntentFilter(ModuleWire.ACTION_GESTURE).apply {
                    // 同一个接收器兼收设置页那句「在不在」（见上面那个 action 分支）
                    addAction(ModuleWire.ACTION_HOST_SERVICE_QUERY)
                    // 以及「重启服务」那句「请你把页面拉回来」（同上）
                    addAction(ModuleWire.ACTION_PAGE_RELAUNCH)
                    // 以及「导出日志」那句「把你这边的缓冲交出来」—— 漏了这一条，
                    //  onReceive 里那个分支永远进不来，导出的日志里永远缺宿主主进程这一段。
                    addAction(ModuleWire.ACTION_LOG_PULL)
                    // 以及设置页每次落盘后发给注入侧的那条配置广播（同一条也发到本包）——
                    //  场景状态机靠它立刻按新配置重算交还位，不必等下一秒那一拍。
                    addAction(ConfigBroadcast.ACTION_CONFIG)
                },
                Context.RECEIVER_NOT_EXPORTED,
            )
            receiver = r
            XLog.w("手势接收器已注册（宿主进程）—— 侧键动作执行都在这里")
        } catch (e: Throwable) {
            XLog.w("注册手势接收器失败", e)
        }

        registerOpener(ctx)
    }

    /**
     * 「把侧键设置页拉到前台」那条广播的接收器 —— **必须是 EXPORTED**。
     *
     *  发送方是模块自己的包（`EntryActivity`，另一个 uid），不是设置页那个同 uid 进程，
     *  所以 [ModuleWire.ACTION_HOST_SERVICE_QUERY] 那几条的 `RECEIVER_NOT_EXPORTED` 收不到它。
     *  它只做一件事：起宿主自己的设置页（[Framework.HOST_SETTINGS_ACTIVITY]）；不读配置、不改状态 ——
     *  任何应用发这条，最多把设置页调到前台一次。这是「管理器那颗按钮不依赖 root」的代价。
     *
     *  注意：发起方用的是**有序广播**：起页成败写进 `resultCode`，那边据此决定要不要提示。
     */
    private fun registerOpener(ctx: Context) {
        if (opener != null) return
        val o =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context?,
                    intent: Intent?,
                ) {
                    if (intent?.action != ModuleWire.ACTION_OPEN_SETTINGS) return
                    val ok = openSettingsPage(context ?: ctx)
                    runCatching { setResultCode(if (ok) Activity.RESULT_OK else Activity.RESULT_CANCELED) }
                }
            }
        runCatching {
            ctx.registerReceiver(o, IntentFilter(ModuleWire.ACTION_OPEN_SETTINGS), Context.RECEIVER_EXPORTED)
            opener = o
            XLog.w("模块入口接收器已注册（可被模块自己的包唤醒）")
        }.onFailure { XLog.w("注册模块入口接收器失败", it) }
    }

    /**
     * 起**宿主自己的**侧键设置页。
     *
     *  同包起自己的 Activity 不走 `android:permission` 那道跨应用检查，所以这里不需要
     *  `OPLUS_COMPONENT_SAFE` —— 这就是「为什么绕宿主一趟」的全部理由（见
     *  [ModuleWire.ACTION_OPEN_SETTINGS]）。
     *
     *  `CLEAR_TOP | SINGLE_TOP` 是页面堆栈的判据：宿主那一页是 `singleInstance`，不带 `CLEAR_TOP`
     *  时这次 `startActivity` 只是把用户**已经在看的那一页**重新走一遍 `onCreate`，页面里那摞
     *  自己管的子页（命令详情、抽屉 …）全部退回第一页，看起来就是「页面被重开了一次」。
     *  带上之后：这一页本来就在栈顶 ⇒ 什么都不做（`onNewIntent`，堆栈原样保留）；
     *  被别的东西压着 ⇒ 把它上面的清掉再提上来（那才是「打开设置页」该有的样子）。
     */
    private fun openSettingsPage(ctx: Context): Boolean =
        runCatching {
            ctx.startActivity(
                Intent()
                    .setComponent(ComponentName(ctx.packageName, Framework.HOST_SETTINGS_ACTIVITY))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
            XLog.w("模块入口：已把侧键设置页拉到前台")
            true
        }.getOrElse {
            XLog.w("模块入口：打开侧键设置页失败（${it.javaClass.simpleName}: ${it.message}）")
            false
        }

    /**
     * 把宿主进程从「缓存」提到「持有已启动服务」的级别 —— 防冻结。
     *
     * 缓存进程会被系统冻结（ColorOS 冻得更狠），冻结期间发给它的广播被压住、解冻瞬间一次性灌入，
     * 动作就会积压后连环执行。启动宿主自己的 ActionButtonKeyService（只有 `onBind`，
     * `onStartCommand` 走平台默认空实现）后进程属 service 级而非缓存级、不在可冻结范围里，广播从此实时送达。
     */
    private fun keepProcessAwake(ctx: Context) {
        try {
            ctx.startService(
                Intent().setComponent(
                    android.content.ComponentName(ctx.packageName, KEY_SERVICE),
                ),
            )
            XLog.w("已启动宿主的 $KEY_SERVICE（防进程冻结，见 keepProcessAwake 注释）")
        } catch (e: Throwable) {
            // 兜底在 `handle` 的过期丢弃：冻结顶多让动作晚执行/被丢，不会集体炸出
            XLog.w("启动宿主服务失败（进程可能仍会被冻结）：${e.message}")
        }
    }

    /**
     * 给设置页报活：**宿主侧的模块加载好了**（这一步只有模块注入成功才跑得到）。
     *
     *  首页据此把「模块未生效」的提示收掉、解除整页禁用。设置页与宿主同包，
     * `setPackage` 指定包名就能送到它注册的接收器（不必轮询）。
     *
     * 顺带带上三个诊断字段，让首页能判「读到的配置是不是真值」「这份文件到底读不读得懂」与
     * 「这个键执行过没有」—— 光说一句「我在」判不出那三种（配置没到 / 读不懂 / 从来没按过）
     * 的真实故障，见 `ui/wire/LinkCheck.kt`。
     */
    private fun reportAlive(ctx: Context) = sendAlive(ctx, ConfigStore.read().global.enabled)

    /**
     * 报活的发送本身。`enabled` 由调用方给。
     *
     *  为什么要把这一位拆出来：每执行一次动作都会补发一条报活（见 [runAction]），而那一层
     *  手上**已经有一份刚读出来的配置**了 —— 再让它自己去读一遍是白费一次剥外皮 + JSON 解析。
     *  「现读」这条语义没有变：同一串同步调用里没有别人会去写那份文件。
     */
    private fun sendAlive(
        ctx: Context,
        enabled: Boolean,
    ) {
        // 「这份配置读得懂吗」—— 必须单独问一句 `load()` 的三态：`enabled` 由调用方给，
        //  而读不懂时它给的是 `Config.DEFAULT` 的 false，与「用户关了主开关」同形（见
        //  `EXTRA_HOST_CONFIG_READABLE` 的说明）。
        //  代价只有一次 `stat`：`load()` 带指纹缓存，同一串调用里刚读过的内容必然命中，
        //  不会重做剥外皮 + JSON 解析 —— 所以与上面那条「别白读一遍」的理由不冲突。
        val readable = ConfigStore.load() !is ConfigStore.Load.Unreadable
        PageWire.send(
            ctx,
            HostApp.PACKAGE,
            Intent(ModuleWire.ACTION_HOST_SERVICE_UP)
                .putExtra(ModuleWire.EXTRA_HOST_ENABLED, enabled)
                .putExtra(ModuleWire.EXTRA_HOST_CONFIG_READABLE, readable)
                .putExtra(ModuleWire.EXTRA_HOST_LAST_ACTION_AT, GestureExec.lastActionAt)
                // 「宿主进程是什么时候起来的」—— 页面拿它与安装包更新时间比，
                //  判「这一侧是不是还跑着旧版」；宿主是普通应用进程，重开就换新代码，不必重启手机。
                .putExtra(ModuleWire.EXTRA_HOST_PROC_START, ProcClock.startWall()),
        )
    }

    /**
     * 把当前完整配置广播给注入侧（那边挂的是 AMS 的广播入口）。
     *
     * 配置放在宿主私有 **DE** 目录（`/data/user_de/0/com.oplus.gesture/files/`），与设备加密同源、
     * **开机即可读** —— 所以进程启动时这一次广播带的就是真值，解锁前也接管。
     * 解锁那一刻再发一次是三个时机之一（启动 / 解锁 / 写盘），保证注入侧那份不会落后。
     */
    private fun publishConfigState(ctx: Context) {
        XLog.guard("广播配置给注入侧") {
            val config = ConfigStore.read()
            if (PageWire.send(
                    ctx,
                    HostApp.PACKAGE,
                    ConfigBroadcast.intent(config, {
                        CommandLibrary.longIsSerial(config, it)
                    }, { CommandLibrary.clickThenLongIsSerial(config, it) }, { CommandLibrary.memberChainIsSerial(it) }),
                )
            ) {
                XLog.w("已广播配置给注入侧（用户已解锁=${isUserUnlocked(ctx)}）")
            }
        }
    }

    /**
     * 只在当前还没解锁时注册 —— 已解锁挂它纯属白挂。
     * 两条 action 互为兜底：`ACTION_USER_UNLOCKED` 是正主，`ACTION_BOOT_COMPLETED`
     * 防「解锁早于本进程启动、错过前一条」；都是受保护系统广播，`RECEIVER_NOT_EXPORTED` 照样收得到。
     *
     * 解锁时再广播一次配置 —— 「启动 / 解锁 / 写盘」三个时机之一（`AGENTS.md` 五之二、9）。
     */
    private fun registerUnlockListener(ctx: Context) {
        if (isUserUnlocked(ctx)) return
        val r =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context?,
                    intent: Intent?,
                ) {
                    XLog.w("用户已解锁（action=${intent?.action}）—— 重读配置并广播给注入侧")
                    context?.let { publishConfigState(it) }
                }
            }
        try {
            val filter = IntentFilter()
            filter.addAction(Intent.ACTION_USER_UNLOCKED)
            filter.addAction(Intent.ACTION_BOOT_COMPLETED)
            ctx.registerReceiver(r, filter, Context.RECEIVER_NOT_EXPORTED)
            XLog.w("尚未解锁：已挂解锁监听，解锁后重读配置再广播一次（CE 存储在此之前读不了）")
        } catch (e: Throwable) {
            // 最坏情况是「主开关停在开机时的默认值」—— 打开快捷键页面仍可手动同步
            XLog.w("注册解锁监听失败：${e.message}")
        }
    }

    private fun isUserUnlocked(ctx: Context): Boolean =
        try {
            ctx.getSystemService(android.os.UserManager::class.java)?.isUserUnlocked ?: true
        } catch (e: Throwable) {
            //  查不到就按「已解锁」继续（发布决策不该被这一下卡住），但要留一行：
            //  静默返 true 的话，日志里就只剩「按解锁处理」这个结论、看不出它是猜的
            XLog.w("读解锁状态失败：${e.javaClass.simpleName}，按已解锁继续")
            true
        }
}

/**
 * 「重启服务」的最后一环，跑在**宿主主进程**里（设置页那边发出 [ModuleWire.ACTION_PAGE_RELAUNCH] 后
 * 就杀自己，见 `ui/PageControl`）。
 *
 *  为什么必须由这里来做：杀了自己的进程没法再把自己叫回来，而「从进程外叫」那条路在真机上走不通
 * —— 闹钟挂 `PendingIntent` 拉起 Activity 会被后台启动策略拦掉，判据是
 * `ActivityTaskManager: Background activity launch blocked!`。宿主主进程自己 `startActivity` 则放行
 *（本包拿着 `START_ACTIVITIES_FROM_BACKGROUND`，见 `docs/features/zoom-window/api-extra.md` 附十三之五）。
 *  它本来就活着：[GestureReceiver] 收手势的接收器与设置页那句「在不在」都在它身上，
 * 而「重启服务」的前置条件正是「宿主主进程在跑」（不在时页面直接报失败，不杀自己）。
 *
 *  顺带它也把宿主主进程自己重来一遍 —— 宿主侧的代码同样需要重新加载。
 */
internal object PageRelaunch {
    /**
     * 等页面进程**死透**再叫它。
     *
     *  早于它死就拉起：宿主 Activity 是 `singleInstance`，再 start 只会把**旧进程**里那一个拿到前台，
     * 页面看着回来了，其实一行新代码都没加载。
     */
    private const val START_DELAY_MS = 900L

    /** 页面起来之后本进程再重来一遍（自杀，由系统重新拉起）。 */
    private const val EXIT_DELAY_MS = 500L

    /**
     * `startPage` 最多试几次（含第一次）。
     *
     *  回执在排这一轮之前就发出去了，设置页此刻**已经**自杀 —— 只试一次的话，那一下
     *  失败就是「页面没了、也没人再把它叫回来」。3 次覆盖「系统正忙 / 后台起活动被瞬时拦下」。
     */
    private const val START_TRIES = 3

    /** 两次尝试之间隔多久（够系统把上一次的拒绝理由处理完，又不至于让人等太久）。 */
    private const val START_RETRY_MS = 400L

    private val handler = Handler(Looper.getMainLooper())

    /**
     * 一次重启只排一次。
     *
     *  刷新出来的新页面若又发一条（用户连点两下），这里挡掉：那条请求要的是「再重启一遍」，
     * 而本进程马上就死了，接了也执行不完 —— 让它死过一遍、由系统拉起的新进程去服务那次请求。
     *
     * 注意：拉起失败时这一位会**复位**（见 [schedule]）：那时本进程不自杀，得让下一次请求还能进来。
     */
    private var scheduled = false

    /** [GestureReceiver] 收到 [ModuleWire.ACTION_PAGE_RELAUNCH] 后调这里（主线程）。 */
    fun schedule(ctx: Context) {
        if (scheduled) {
            XLog.w("页面重启：这一轮已经排过，忽略重复请求")
            return
        }
        scheduled = true
        //  **先回执、再排拉起** —— 顺序不能反，这条是硬约束：
        //  · 设置页收到回执才杀自己（见 `ui/PageControl`），而 `START_DELAY_MS` 存在的意义
        //    正是「等页面进程死透再叫它」（宿主 Activity 是 `singleInstance`，早于它死就拉起，
        //    只会把**旧进程**里那一个拿到前台 —— 页面看着回来了，一行新代码都没加载）；
        //  · 反过来（拉起成功再回执）会出现：此刻页面还活着 ⇒ `startPage` 命中旧实例 ⇒
        //    页面随后自杀 ⇒ 宿主再看「页面进程没起来」⇒ 不重启 —— 设置页直接没了。
        //    这个顺序 2026-11-15 试过一次，真机现象就是「重启服务之后页面不见了」。
        //  · 接收器没装上时这一条根本走不到（`schedule` 不会被调），页面照样按超时报失败。
        ack(ctx)
        XLog.w("页面重启：${START_DELAY_MS}ms 后拉起设置页，再过 ${EXIT_DELAY_MS}ms 本进程重来一遍")
        handler.postDelayed({ startAttempt(ctx, START_TRIES) }, START_DELAY_MS)
    }

    /**
     * 拉起设置页，失败就**有限次重试** —— 回执已经发出去了，页面进程此刻已经退出，
     * 这里放弃就等于「页面没了、也没人再把它叫回来」。原来的实现只试一次，正是那个空档。
     *
     * @param left 还能再试几次（含这一次）
     */
    private fun startAttempt(
        ctx: Context,
        left: Int,
    ) {
        if (startPage(ctx)) {
            afterStarted(ctx)
            return
        }
        if (left <= 1) {
            XLog.w(
                "页面重启：连着 $START_TRIES 次都没拉起设置页 —— 页面进程已经退出，" +
                    "只能等用户手动重开一次（本进程留着，不再自杀）",
            )
            scheduled = false
            return
        }
        XLog.w("页面重启：拉起失败，${START_RETRY_MS}ms 后重试（还剩 ${left - 1} 次）")
        handler.postDelayed({ startAttempt(ctx, left - 1) }, START_RETRY_MS)
    }

    /** 页面已经拉起（请求进了系统）—— 再确认一次它真的在跑，然后本进程自杀重来。 */
    private fun afterStarted(ctx: Context) {
        handler.postDelayed({
            //  `startActivity` 没抛只说明请求进了系统，**不说明页面真的起来了**。
            //  本进程一死就没人再把它叫回来，所以自杀之前再确认一次页面进程在跑；
            //  判不出来（拿不到进程表）就跳过自杀 —— 与「拉起失败」同一档处理。
            when (pageProcessAlive(ctx)) {
                true -> {
                    val pid = android.os.Process.myPid()
                    XLog.w("页面重启：宿主主进程自杀重来 pid=$pid")
                    android.os.Process.killProcess(pid)
                }

                false -> {
                    XLog.w("页面重启：页面进程没起来 —— 本进程不自杀（留着服务下一次请求）")
                    scheduled = false
                }

                null -> {
                    XLog.w("页面重启：拿不到页面进程的判据 —— 跳过自杀（避免页面没了又没人叫回来）")
                    scheduled = false
                }
            }
        }, EXIT_DELAY_MS)
    }

    /**
     * 设置页进程还在不在 —— `null` = 判断不了（拿不到 `ActivityManager` 或进程表）。
     *
     *  `runningAppProcesses` 要 `REAL_GET_TASKS`；宿主持有它（权限清单见 `AppCloneCatalog` 类注释）。
     *  读不到时**不猜**：这一枪决定本进程要不要自杀，猜错就是「页面没了、也没人再把它叫回来」。
     */
    private fun pageProcessAlive(ctx: Context): Boolean? {
        return try {
            val am = ctx.getSystemService(android.app.ActivityManager::class.java) ?: return null
            val procs = am.runningAppProcesses ?: return null
            procs.any { it.processName == HostApp.PAGE_PROCESS }
        } catch (e: Throwable) {
            XLog.w("页面重启：读进程表失败（按「判断不了」处理）：${e.javaClass.simpleName}: ${e.message}")
            null
        }
    }

    /**
     * 回一条「请求收到了」给设置页进程（[ModuleWire.ACTION_PAGE_RELAUNCH_ACK]）。
     *
     *  不导出（`RECEIVER_NOT_EXPORTED` 的接收器只收同包广播），定向到本包即可 ——
     *  注册它的是 `:ui` 那一侧，同一次广播别的进程没有接收器，收不到也无副作用。
     */
    private fun ack(ctx: Context) {
        runCatching {
            ctx.sendBroadcast(
                Intent(ModuleWire.ACTION_PAGE_RELAUNCH_ACK).setPackage(HostApp.PACKAGE),
            )
        }.onFailure { XLog.w("页面重启：回执没发出去（设置页会按「没人接」处理）：${it.javaClass.simpleName}", it) }
    }

    /** @return 拉起请求有没有被系统受理（**不代表页面已经起来**，见 [schedule] 里的二次确认）。 */
    private fun startPage(ctx: Context): Boolean =
        try {
            ctx.startActivity(
                Intent()
                    .setComponent(
                        ComponentName(HostApp.PACKAGE, Framework.HOST_SETTINGS_ACTIVITY),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            XLog.w("页面重启：已请求拉起设置页（${Framework.HOST_SETTINGS_ACTIVITY}）")
            true
        } catch (e: Throwable) {
            XLog.w("页面重启：拉起设置页失败（${e.javaClass.simpleName}: ${e.message}）")
            false
        }
}
