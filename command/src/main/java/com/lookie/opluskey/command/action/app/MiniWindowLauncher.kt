package com.lookie.opluskey.command.action.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.lookie.opluskey.command.CommandFailure
import com.lookie.opluskey.command.CommandPlatform
import com.lookie.opluskey.command.WindowAnimParams
import com.lookie.opluskey.command.action.app.MiniWindowFacts.EXPANDED_CONFIG_BOUNDS
import com.lookie.opluskey.command.action.app.MiniWindowFacts.EXPANDED_SCALE
import com.lookie.opluskey.command.action.app.MiniWindowFacts.HOME_SETTLE_MS
import com.lookie.opluskey.command.action.app.MiniWindowFacts.MINI_ANIM_AFTER_CONVERT_DELAY_MS
import com.lookie.opluskey.command.action.app.MiniWindowFacts.MINI_ANIM_DURATION_MS
import com.lookie.opluskey.command.action.app.MiniWindowFacts.MINI_ANIM_FINISH_ALPHA
import com.lookie.opluskey.command.action.app.MiniWindowFacts.MINI_ANIM_START_ALPHA
import com.lookie.opluskey.command.action.app.MiniWindowFacts.MINI_ANIM_START_SCALE
import com.lookie.opluskey.command.action.app.MiniWindowFacts.MINI_SKIP_UNRESIZEABLE
import com.lookie.opluskey.command.action.app.MiniWindowFacts.MINI_VERIFY_MS
import com.lookie.opluskey.command.action.app.MiniWindowFacts.OPT_LAUNCH_WINDOWING_MODE
import com.lookie.opluskey.command.action.app.MiniWindowFacts.OPT_ZOOM_LAUNCH_FLAGS
import com.lookie.opluskey.command.action.app.MiniWindowFacts.RECENTS_FLEXIBLE_ARGS
import com.lookie.opluskey.command.action.app.MiniWindowFacts.RECENTS_FLEXIBLE_METHOD
import com.lookie.opluskey.command.action.app.MiniWindowFacts.RESIZE_MODE_FIELD
import com.lookie.opluskey.command.action.app.MiniWindowFacts.RESIZE_MODE_UNRESIZEABLE
import com.lookie.opluskey.command.action.app.MiniWindowFacts.ROM
import com.lookie.opluskey.command.action.app.MiniWindowFacts.START_DELIVERED_TO_TOP
import com.lookie.opluskey.command.action.app.MiniWindowFacts.START_RESTART
import com.lookie.opluskey.command.action.app.MiniWindowFacts.START_SUCCESS
import com.lookie.opluskey.command.action.app.MiniWindowFacts.TOP_APP_ACTIVITY_FIELD
import com.lookie.opluskey.command.action.app.MiniWindowFacts.TOP_APP_CLASS_FIELD
import com.lookie.opluskey.command.action.app.MiniWindowFacts.TOP_APP_EXTENSION_FIELD
import com.lookie.opluskey.command.action.app.MiniWindowFacts.TOP_APP_FLEXIBLE_TASK_STATE_KEY
import com.lookie.opluskey.command.action.app.MiniWindowFacts.TOP_APP_TASK_ID_FIELD
import com.lookie.opluskey.command.action.app.MiniWindowFacts.TOP_APP_WINDOWING_MODE_FIELD
import com.lookie.opluskey.command.action.app.MiniWindowFacts.USE_FORGED_ANIMATION_ROUTE
import com.lookie.opluskey.command.action.app.MiniWindowFacts.WINDOWING_MODE_ZOOM
import com.lookie.opluskey.command.action.app.MiniWindowFacts.ZOOM_ARGS
import com.lookie.opluskey.command.action.app.MiniWindowFacts.ZOOM_CONFIG_WIDTH_MIN_RATIO
import com.lookie.opluskey.command.action.app.MiniWindowFacts.ZOOM_EXTRA_WINDOW_MODE
import com.lookie.opluskey.command.action.app.MiniWindowFacts.ZOOM_LAUNCH_FLAG_FULL_TO_MINI
import com.lookie.opluskey.command.action.app.MiniWindowFacts.ZOOM_LAUNCH_FLAG_USER_POSITION
import com.lookie.opluskey.command.action.app.MiniWindowFacts.ZOOM_MANAGER
import com.lookie.opluskey.command.action.app.MiniWindowFacts.ZOOM_TASK_MANAGER
import com.lookie.opluskey.command.appInstalled
import com.lookie.opluskey.command.entryFailure
import com.lookie.opluskey.command.platform.AppCloneCatalog
import com.lookie.opluskey.command.platform.AppClonePackages
import com.lookie.opluskey.command.platform.AppEntry
import com.lookie.opluskey.command.platform.MiniWindowSupport
import com.lookie.opluskey.core.config.ConfigStore
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.AppIdentity
import com.lookie.opluskey.core.model.AppTarget
import com.lookie.opluskey.core.model.MiniWindowGeometry
import com.lookie.opluskey.core.model.ZoomWindowWire
import com.lookie.opluskey.core.reflect.Reflect
import com.lookie.opluskey.core.rom.RomProfile

/**
 * 按目标用户取活动声明。
 *
 *  主用户直接用宿主自己的 PackageManager；分身走 IPackageManager 的 per-user 查询。
 *  拿不到返回 `null`，由调用方按「判不出」处理，绝不退回主用户那份声明。
 */
private fun activityInfoFor(
    ctx: Context,
    component: ComponentName,
    userId: Int,
): ActivityInfo? {
    if (userId == 0) return ctx.packageManager.getActivityInfo(component, 0)
    val pkg =
        AppClonePackages.packageInfoAsUser(component.packageName, PackageManager.GET_ACTIVITIES.toLong(), userId)
            ?: return null
    val wanted = canonicalClassName(component.packageName, component.className)
    return pkg.activities?.firstOrNull {
        it.packageName == component.packageName && canonicalClassName(it.packageName, it.name) == wanted
    }
}

private fun canonicalClassName(
    pkg: String,
    name: String,
): String = if (name.startsWith('.')) pkg + name else name

/**
 * 「小窗」这一族动作的执行器 —— 从 [AppLauncher] 按职责分出来的（原来混在那边，一个类里装了四件事）。
 *
 * 管两条路，共用同一套 ColorOS 小窗反射与几何验收：
 *  · `window:包名`（[launchAppInWindow]）：新起一份小窗，有现成任务就复用；
 *  · `zoom:mini` / `zoom:mini:collapse`（[putForegroundInMiniWindow]）：把**前台**应用收成小窗。
 *
 *  反射面全在这里（`OplusActivityManager` / `OplusActivityTaskManager` / `OplusZoomWindowManager`，
 *  都按**名字**取类，不直接引用宿主框架的私有类型）。它专用的常量在 `MiniWindowFacts` 里 ——
 *  调它们不用改注入侧，`kill` 掉宿主进程即生效。
 */
internal class MiniWindowLauncher(
    internal val context: () -> Context?,
    internal val onFailure: (CommandFailure) -> Unit,
    /** 小窗两条通道（收起 / 缩小动画）由接入方发 —— 见 [CommandPlatform]。 */
    internal val platform: CommandPlatform,
    /**
     * 「前台转小窗时使用动画」（`GlobalConfig.miniWindowAnim`）—— 宿主进程执行时现读配置
     * （与 `ActionRunner` 读 `colorOsApi` 同一条口径：拨完开关立刻生效，不必重启）。
     */
    internal val isMiniAnim: () -> Boolean = { ConfigStore.read().global.miniWindowAnim },
) {
    /**
     * 小窗这一族的执行线程 —— **反射 + binder 不占主线程**。
     *
     *  这一族每一步都是跨进程：`getAllTopAppInfos()` / `startZoomWindow` / `startActivityFromRecents-
     *  ForFlexible` 全要过 binder，`Reflect.*` 还要现查方法与字段。侧键那条路本来就在宿主
     *  `opluskey-gesture` 线程上（见 `GestureReceiver.worker`），所以以前没暴露；但**设置页
     *  「测试命令」是在主线程上调进来的**，那条路会把一串 binder 直接压在宿主的 UI 线程上。
     *
     *  单线程：小窗这一族本来就有「先起、再等 700ms 验收、必要时重起」的时序，
     *  多线程会让两次按键的收尾互相踩。
     */
    private val worker: Handler by lazy {
        val thread = android.os.HandlerThread("opluskey-mini").apply { start() }
        Handler(thread.looper)
    }

    /**
     * 「第几次按下」的编号 —— [postDelayedGuarded] 的 `fresh` 那一档靠它认「这一枪还新不新」。
     *
     *  真机症状：连按两下 `window:A`、`window:B`，A 那次排的验收回调还在路上；它读到 A 没成小窗
     *  就去**回桌面重起 A** —— 屏幕上用户刚打开的 B 被顶掉，看起来像「按 B 反而打开了 A」。
     */
    private val requestGen =
        java.util.concurrent.atomic
            .AtomicInteger(0)

    /**
     * 主线程调用时整段挪到 [worker]；已经在后台线程上就地执行（侧键那条路的常态）。
     *
     *  就地执行而不是一律投递：调用方（`GestureReceiver` / `ActionRunner`）本来就串行，
     *  再排一次队只会让「按下 → 起小窗」多绕一圈，还把失败提示推迟到下一次按键之后。
     */
    internal fun offMain(block: () -> Unit) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            block()
            return
        }
        val posted =
            worker.post {
                try {
                    block()
                } catch (e: Throwable) {
                    // 这一下确实什么都没发生（与同步路径同一个出口）
                    XLog.w("小窗动作在后台线程上失败：${e.javaClass.simpleName}: ${e.message}", e)
                    onFailure(CommandFailure.UNKNOWN)
                }
            }
        if (!posted) {
            XLog.w("小窗执行线程已退，这一下没跑")
            onFailure(CommandFailure.UNKNOWN)
        }
    }

    /**
     * `window:包名` —— 用小窗打开，**有现成任务就复用**（原地转小窗），没有才新建一份。
     *
     * 先走 ColorOS 自己的小窗接口 `android.app.OplusActivityManager#startZoomWindow`（在
     * `oplus-framework.jar` 里，属宿主框架的私有类型，所以只能按名字反射）；反射不到就退公开的
     * `ActivityOptions` 自由窗口；两条都不行再退普通打开 —— 宁可开成普通界面，也不能按下去什么都不发生。
     * 宿主持有 `MANAGE_ACTIVITY_TASKS` 与 `oplus.permission.OPLUS_COMPONENT_SAFE`，服务端两道闸门都过得去。
     */
    fun launchAppInWindow(target: String) {
        //  换一个编号（上一次的验收回调就此作废，见 [requestGen]）；主线程调进来的整段挪到
        //  [worker]，侧键那条路本来就在后台线程、就地往下跑（见 [offMain]）。
        requestGen.incrementAndGet()
        if (Looper.myLooper() == Looper.getMainLooper()) {
            offMain { launchAppInWindow(target) }
            return
        }
        val ctx =
            context() ?: run {
                XLog.w("没有 Context，window:$target 跳过")
                return
            }
        val userId = AppTarget.userId(target)
        //  **分身不能退主用户的 PM**：同包名在 0 与 998/999 里各有一份，主用户 PM 解析出来的
        //  是主用户那份 —— 于是绑在分身上的 `window:` 按下去，收成小窗的是**主应用**（真机反馈）。
        //  分身那条路只能走 binder（`createContextAsUser` 在分身用户里必失败，见 `AppClonePackages`）。
        val pm: PackageManager? = if (userId == 0) ctx.packageManager else AppCloneCatalog.packageManagerFor(ctx, userId)
        val pkgName = AppTarget.pkg(target)
        val intent =
            if (pm != null) {
                AppEntry.intentOf(pm, target)
            } else {
                //  显式给了类名就直接拼（同一个应用在两个用户下的组件名一致）；
                //  没给就按 userId 问一次入口 —— `resolveAsUser` 走 `IPackageManager`。
                val act = AppTarget.activity(target)
                if (act != null) {
                    Intent(Intent.ACTION_MAIN).setComponent(ComponentName(pkgName, act))
                } else {
                    AppEntry.resolveAsUser(pkgName, userId)
                }
            }
        if (intent == null) {
            //  分身不问主用户的 PM：同包名在 0 与 998/999 里各有一份，`getApplicationInfo` 必抛，
            //  于是好端端的分身被报成「可能已卸载」（`AppLauncher` 那条路已经踩过这一坑）。
            val installed = appInstalled(pm, pkgName, userId)
            XLog.w("解析不到界面：$target（这个包还在=$installed，user=$userId）")
            onFailure(entryFailure(installed))
            return
        }
        val pkg = intent.component?.packageName ?: AppTarget.pkg(target)
        val app = AppIdentity(pkg, userId)

        //  目标就在前台时**不能起**：这次启动会被栈顶那份实例自己消化（`START_DELIVERED_TO_TOP`），
        //  硬起只会多出一份全屏实例。改成走 recents 那条，把它那份任务**原地**收成小窗。
        //  `window:` 要的是普通小窗（展开档），尺寸档固定给 [ZOOM_LAUNCH_FLAG_USER_POSITION]。
        //
        //  前台匹配必须同时比包名与用户：主用户与分身同包名，只比包名会收错另一份任务。
        val foregroundTask = foregroundTaskFor(app)
        //  前台那一份**已经就是小窗** ⇒ 什么都不做。与 `appshortcut:w:` 那条同一口径
        //  （`AppLauncher` 的「已在小窗，不重起」）：目的状态已经达成，再发一次
        //  `startFlexibleFromRecents` 只会让后面的验收读到「还是 true」，白多一次任务派发。
        if (foregroundTask > 0 && zoomStateOf(foregroundTask) == true) {
            XLog.w("window:$target 已经是小窗（任务 #$foregroundTask），不动它")
            return
        }
        //  「前台转小窗时使用动画」打开时，和 `zoom:mini` 走同一条动画档（原生切换 / 先转换再补播）
        //  —— 目标就在最前面时**不新起实例**，与下面那条 recents 正门收的是同一份任务。
        if (foregroundTask > 0 && animIntoMiniIfEnabled(ctx, foregroundTask)) {
            XLog.w("window:$target 已在前台，按动画档收成小窗（任务 #$foregroundTask）")
            return
        }
        if (foregroundTask > 0 &&
            startFlexibleFromRecents(foregroundTask, ZOOM_LAUNCH_FLAG_USER_POSITION) == RecentsStart.ACCEPTED
        ) {
            XLog.w("window:$target 已在前台，原地收成小窗（不新起实例）")
            postDelayedGuarded("window:$target 的小窗验收", MINI_VERIFY_MS, fresh = true) {
                // 只有**确认没成小窗**才回桌面重起。读不到窗口信息时重起，会把刚刚收好的
                //  小窗顶掉（还多跑一趟「回桌面」，屏幕上就是「闪一下换了一份」）。
                when (zoomStateOf(foregroundTask)) {
                    true -> XLog.w("window:$target 原地收成小窗成功（任务 #$foregroundTask）")
                    null -> XLog.w("window:$target 读不到任务 #$foregroundTask 的窗口信息，不动它")
                    false -> retryAfterHome(ctx, intent, target)
                }
            }
            return
        }

        //  其余情况只加 `NEW_TASK`：目标已有任务会被服务端**复用**并原地转成小窗，没有才新建一份。
        //  别加 `MULTIPLE_TASK` —— 那会强制新建，同一个应用被按几次就多出几份实例。
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val code = startZoomWindowCode(ctx, intent, userId)
        //  **只有 0 / 2 算「进去了」**：1 = 退回给调用方、负数 = 服务端拒了，两者都得往下走兜底。
        //  按 `>= 0` 判会把 1 也当成成功，于是直接 return —— 用户看到的是「按了没反应」，
        //  而日志写着已执行（同文件 `startZoomWindow` 那条判据也是 0/2，两处口径必须一致）。
        if (code == START_SUCCESS || code == START_RESTART) return
        if (code == START_DELIVERED_TO_TOP) {
            //  交给栈顶那个实例消化了，屏幕没变 —— 回桌面再起一份
            retryAfterHome(ctx, intent, target)
            return
        }
        //  **分身不走 freeform**：那条路用的是主用户的 `ctx`，`userId != 0` 时它起的是主用户
        //  那一份实例 —— 屏幕上看着「打开了」，其实开的是另一个人，用户在那份里点的东西全不对。
        //  分身一律落到下面 ATMS 那条能带 `userId` 的路。
        if (userId == 0 && startFreeform(ctx, intent)) return
        //  两条小窗路都没走通：按**普通界面**打开，再不行才报失败 ——
        //  「小窗起不来也不能让侧键按下去没反应」是单独一条纪律。
        XLog.w("window:$target 的小窗两条路都没走通，退成普通打开")
        try {
            // 主用户与分身都走 ATMS（理由同 `AppLauncher.launchApp`：装了分身的应用在主用户下
            //  也会被问「用哪一份」，只有这条路上能挂 skip-chooser 位）。
            if (!AppLaunchAsUser.start(ctx, intent, userId)) error("启动被拒")
        } catch (e: Throwable) {
            XLog.w("小窗与普通打开都失败：$target（user=$userId）", e)
            onFailure(CommandFailure.UNKNOWN)
        }
    }

    /** 这次启动被栈顶那份实例消化了：先把任务挪出栈顶，再起一次（仍是原地转，不新建）。 */
    internal fun retryAfterHome(
        ctx: Context,
        intent: Intent,
        target: String,
    ) {
        XLog.w("window:$target 的界面占着前台，先回桌面再起小窗")
        try {
            ctx.startActivity(homeIntent())
        } catch (e: Throwable) {
            // 回桌面这一步失败（`SecurityException` / `ActivityNotFoundException`）不该带走后面那次重起：
            // 这条路径同步跑在 `launchAppInWindow` 里，漏出去就是崩宿主
            XLog.w("window:$target 回桌面失败：${e.javaClass.simpleName}: ${e.message}")
        }
        postDelayedGuarded("window:$target 的回桌面后重起", HOME_SETTLE_MS, fresh = true) {
            // 注意：这一步的成败**必须看**：回桌面重起没成功时用户看到的是
            //  「按下去先回了桌面、然后什么都没发生」，而日志里一句都没有 —— 只能靠猜。
            if (!startZoomWindow(ctx, intent, AppTarget.userId(target))) {
                XLog.w("window:$target 回桌面后重起小窗也没成功（放弃，不再退）")
                onFailure(CommandFailure.APP_NO_MINI_WINDOW)
            }
        }
    }

    /**
     * 延迟回调的**保护壳** —— 跑在 [worker] 上（不占主线程：下面那几处验收都要过 binder）。
     *
     *  回调体一旦抛出（`startActivity` 的 `SecurityException` / `ActivityNotFoundException` 是最常见
     *  的两种），异常会顺着 Looper 抛出去 ⇒ **那条线程死掉**。同步路径都有 `try/catch` 兜底，
     *  异步路径同样必须有 —— 丢的只是这一下没做成的收尾动作（[what] 会写清是哪一环）。
     *
     * @param fresh true = 这一枪**只在「还是同一次按键」时响**：期间又按了一下
     *   （[requestGen] 变了）就作废。给「会改屏幕」的那几处用 —— 见 [requestGen] 里那个真机症状。
     *   纯粹的读数验收不必带它（过期的日志没有害处，反倒能看清时序）。
     */
    internal fun postDelayedGuarded(
        what: String,
        delayMs: Long,
        fresh: Boolean = false,
        block: () -> Unit,
    ) {
        val gen = requestGen.get()
        val posted =
            worker.postDelayed(
                {
                    try {
                        if (fresh && gen != requestGen.get()) {
                            XLog.w("$what 已过期（期间又按了一下），不做")
                            return@postDelayed
                        }
                        block()
                    } catch (e: Throwable) {
                        XLog.w("$what 失败（延迟回调已忽略）：${e.javaClass.simpleName}: ${e.message}")
                    }
                },
                delayMs,
            )
        //  排不上（线程要退了）：这一下永远不会发生 —— 与「跑失败」同一档，得留一行
        if (!posted) XLog.w("$what 排不上（小窗执行线程已退），跳过")
    }

    /**
     * `zoom:mini` / `zoom:mini:collapse` —— 把**前台**那个应用收成小窗，**原地收**，不另起实例。
     *
     * 尺寸档（[Action.MiniWindow.collapsed]）决定走哪条：
     *
     *  · **展开档**（默认）：**原地收**（应用侧 recents 正门 + `mZoomLaunchFlags = 2`、
     *    **不改显示方向** ⇒ 横屏应用拿到横屏帧的比例）。「前台转小窗时使用动画」打开时，
     *    先走动画档（[animIntoMiniIfEnabled]：框架自己的切换 → 先收再让框架动画器补播），
     *    它没接手才落到 recents 正门。
     *    另有一条「伪造成柔性全屏态 + `switchState`」的路，窗口只是个半成品，默认关着 ——
     *    见 [USE_FORGED_ANIMATION_ROUTE]。
     *  · **收起档**：recents 正门配 `mZoomLaunchFlags = 32`（服务端 `fullToMini` 分支）——
     *    直接开成右上角那条最小化窗。这条**不**走 system_server：`switchState` 只会切成
     *    `setUserPositionInfo` 那档（展开），没有收起档的入口。
     *
     * **收不起来就什么都不做，只弹一条提示**。判据是「服务端没受理」
     * 或「受理了但没出小窗」—— 有些应用（真机实证：`com.heytap.market`）就是收不起来。
     * 注意：**不许再退「按包名另起一份实例」**：那条会先把界面挪出栈顶（回桌面）、再重新起一份，
     * 用户看到的是「一按侧键就回桌面重开」—— 比没反应更糟。另外它还会**重复调一次**
     * `startFlexibleFromRecents`（真机日志里能看到连续两条 `从 recents … 原地收成小窗`）。
     */
    fun putForegroundInMiniWindow(collapsed: Boolean = false) {
        requestGen.incrementAndGet()
        //  同 [launchAppInWindow]：主线程进来的整段挪到 [worker]，后台线程就地跑
        if (Looper.myLooper() == Looper.getMainLooper()) {
            offMain { putForegroundInMiniWindow(collapsed) }
            return
        }
        val ctx =
            context() ?: run {
                XLog.w("没有 Context，zoom:mini 跳过")
                return
            }
        val taskId = foregroundTaskId()
        if (taskId <= 0) {
            // 连前台任务都读不到 ⇒ 无从下手。以前退「按包名另起一份实例」（= 回桌面重开），现在只提示。
            XLog.w("zoom:mini → 取不到前台任务，什么都不做")
            onFailure(CommandFailure.UNKNOWN)
            return
        }
        // 不可调尺寸的应用要不要直接不试 —— 见 [MINI_SKIP_UNRESIZEABLE]。
        if (MINI_SKIP_UNRESIZEABLE && !canEnterMiniWindow(taskId)) {
            XLog.w("zoom:mini → 前台任务 #$taskId 不可调尺寸，按 $MINI_SKIP_UNRESIZEABLE 开关不试")
            //  **跳过也是一种「按下去什么都没发生」**：这一档默认关着，打开它的用户更该知道
            //  这一下是被开关挡掉的（与「服务端拒了」同一个提示，屏幕上都是没出小窗）。
            onFailure(CommandFailure.APP_NO_MINI_WINDOW)
            return
        }
        if (collapsed) {
            //  收起档走 recents 正门（`flags = 32`），动画由 [playCollapsedMiniAnim] 补播。
            //  准入闸与展开档同一把 —— 旧 recents 正门那条「服务端自己拒掉不支持的应用」的
            //  保护对 `flags=32` 并不成立（真机：不支持小窗的应用照样被收起来了）。
            if (!appSupportsMini(taskId)) {
                onFailure(CommandFailure.APP_NO_MINI_WINDOW)
                return
            }
            putInCollapsedMini(taskId)
            return
        }
        if (!USE_FORGED_ANIMATION_ROUTE) {
            // 「前台转小窗时使用动画」打开时走动画档（原生切换 → 先转换再补播，见
            // [animIntoMiniIfEnabled]；准入闸也在那儿）。它没接手（开关关着 / 当前不是竖屏）
            // 就落到下面的原地收 —— 用户至少还能进小窗。
            if (animIntoMiniIfEnabled(ctx, taskId)) return
            // 默认档：**recents 正门原地收**（`startActivityFromRecentsForFlexible` + flags=2）。
            // 这是「进得去小窗」的那条 —— 它不改显示方向，窗口完整，代价只是没有动画。
            // 注意：它有一个已知的几何缺陷：目标本身是全屏任务时，服务端会走
            // `calcDefaultLaunchBounds` 里那条「current is fullscreen task」分支，把全屏那套尺寸
            // 当成小窗配置矩形，横屏应用会因此**撑出屏幕**（`docs/features/zoom-window/api.md` 附十三）。
            // 试过换成「launch 配方」主路来修它：能进、几何也在屏内，但那条要
            // **先回桌面**，而桌面是竖屏 ⇒ 设备被拽回竖屏、横屏应用拿到**竖屏比例**。
            // 两条路的取舍未收敛，见 `docs/features/zoom-window/notes.md` §13.1；**现在按「进得去」优先**。
            XLog.w("zoom:mini → 走 recents 正门（原地收、无动画）")
            retryViaRecents(taskId)
            return
        }
        putInMiniViaForgedAnimation(taskId)
    }

    /**
     * 「前台转小窗时使用动画」那一档：**先真转换、再播框架自己的缩小动画**。
     *
     * 它是 [toggleIntoMini] 的退路 —— 原生切换没受理时才走到这里。
     *
     * 这里**不是「自己画动画」** —— 插值、矩阵、`apply()`、以及那条 spring 全是框架的
     * `FlexibleWindowAnimator` 在跑，我们只交起止参数（`FlexibleWindowBridge.CMD_MINI_ANIM`，
     * 配方与三道坑见 `docs/features/zoom-window/notes.md` §十二）。
     *
     * 为什么顺序只能是「先转换、后动画」：动画器每帧第一句是
     * `isFlexibleTaskAndHasCaption(task)`，普通全屏任务**每帧都被挡回去** ——
     * spring 在跑、画面纹丝不动（§12.3 第 2 条）。
     *
     * 为什么不是「回桌面 + 真启动一次」：那条要先把界面挪出栈顶，而桌面是竖屏 ⇒
     * 设备被拽回竖屏、横屏应用拿到竖屏比例的落点，目标在前台时还常常压根起不来
     * （§13.1）。现行主路原地收、不改显示方向。
     *
     * @return true = 已经接手（转换没成也已在 [retryViaRecents] 里按失败报过，调用方不要再退别的路）
     */
    internal fun animateIntoMini(
        ctx: Context,
        taskId: Int,
    ): Boolean {
        if (!animGeometryMatchesOrientation(ctx)) {
            XLog.w(
                "zoom:mini → 当前不是竖屏，动画的终点几何（竖屏标定值）对不上 —— " +
                    "这一下只做真转换、不播动画",
            )
            return false
        }
        //  **受理 ≠ 转换成功**：不可调尺寸的任务，服务端会受理（返回 2）却不真转。
        //  真机（com.oplus.gesture 的设置页，任务标 `nonResizable`）上这一档补播动画的表现是
        //  「画面缩一下又弹回全屏」—— 看着就像被强制转成了小窗。所以先判尺寸可调性，
        //  不可调就**只尝试转换、不补播**（返回 false，外层继续走无动画的 recents 正门）。
        //  注意这里只用来决定「播不播动画」，不是用来决定「试不试」—— 打开 `MINI_SKIP_UNRESIZEABLE`
        //  才是后者（见那个常量的注释：resizeMode=0 的游戏其实也能进小窗）。
        if (!canEnterMiniWindow(taskId)) {
            XLog.w("zoom:mini → 任务 #$taskId 不可调尺寸，这一下只尝试转换、不补播动画")
            return false
        }
        if (!retryViaRecents(taskId)) return true
        val params =
            WindowAnimParams(
                startRect = fullScreenRect(ctx),
                finishRect = EXPANDED_CONFIG_BOUNDS,
                startScale = MINI_ANIM_START_SCALE,
                finishScale = EXPANDED_SCALE,
                startAlpha = MINI_ANIM_START_ALPHA,
                finishAlpha = MINI_ANIM_FINISH_ALPHA,
                durationMs = MINI_ANIM_DURATION_MS,
            )
        // 转换是同步的 binder 调用，返回时任务已经是柔性任务；而动画器那条 spring 入口
        // **没有** `isInTransition` 过滤，所以可以立刻播，不必先让用户看到一个静止的小窗。
        val delay = MINI_ANIM_AFTER_CONVERT_DELAY_MS
        XLog.w("zoom:mini → 已真转换，${delay}ms 后播框架的缩小动画（起点全屏、终点小窗）")
        if (delay <= 0L) {
            platform.animateToMini(taskId, params)
        } else {
            postDelayedGuarded("动画档：转换后的动画", delay, fresh = true) {
                platform.animateToMini(taskId, params)
            }
        }
        return true
    }

    /**
     * 动画的终点几何是不是和当前方向对得上 —— **只有竖屏（或方屏）才播**。
     *
     * 动画的终点是 [EXPANDED_CONFIG_BOUNDS] / [EXPANDED_SCALE] 这组**竖屏标定值**
     * （PLK110 / 1272×2772 @560dpi）。横屏时系统给小窗的是另一套落点与缩放，而这两个值**不跟着变** ⇒
     * 动画会把 surface 停在一个**与真实小窗不符**的变换上。真机症状（用户报）：
     * **从横屏转过来时小窗尺寸特别大**。
     *
     * 横屏就干脆不播 —— 后面的真转换用的是**系统自己的落点**（`setUserPositionInfo`），与方向无关，
     * 所以不播动画的横屏小窗反而是对的。
     *
     * 想彻底修（横屏也能播对）：终点别用我们的常量，改成取框架自己的
     * `FlexibleTaskController#getAnimationInfo(task, 1)` —— 那是按当前方向算好的。
     * 代价是改注入侧、要重启。记在 `docs/features/zoom-window/notes.md` §12.4。
     */
    internal fun animGeometryMatchesOrientation(ctx: Context): Boolean {
        val cfg = ctx.resources.configuration
        return cfg.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT ||
            cfg.screenWidthDp == cfg.screenHeightDp
    }

    /**
     * 全屏态的任务矩形 —— 动画的**起点**。框架的 `updateAnimationLayer` 只读 `left/top`，
     * 所以这里真正有用的是 `(0,0)`；宽高带上只是不让 Rect 是半个（见 §十二）。
     */
    internal fun fullScreenRect(ctx: Context): android.graphics.Rect {
        val dm = ctx.resources.displayMetrics
        return android.graphics.Rect(0, 0, dm.widthPixels, dm.heightPixels)
    }

    /**
     * 展开档的**伪造态**路：在 `system_server` 里把任务伪装成柔性全屏态，再调框架的 `switchState`。
     *
     * 换来的是原生「全屏 → 小窗」动画（§七），代价是窗口只是个**半成品** —— 真机实测：
     *
     *  · 几何是对的（落点、尺寸都对），也确实是「展开档」而不是右上角那条；
     *  · 但**没有圆角**（直角）、**没有操作条 / 没有 ⋮ 菜单**；
     *  · **点一下会被当成拖动**（整窗跟着手走），而且应用内容叠了两份（同一行标题出现两次）。
     *
     * 这四条指向同一件事：**框架的「柔性任务注册」那一步没做**。操作条视图、圆角、
     * 拖拽与输入处理都是那一步配上去的，而伪造态只捅了三个状态字段 + `switchState` ——
     * 状态位对了，外围那层壳子没人装。所以默认关掉（见 [USE_FORGED_ANIMATION_ROUTE]）。
     *
     * 落点几何一并下发：值在 `core/model/MiniWindowGeometry`（按机型标定），改完 `kill` 掉宿主进程
     * 就生效 —— 注入侧不用重编，也不用整机重启。
     */
    internal fun putInMiniViaForgedAnimation(taskId: Int) {
        platform.collapseToMini(
            taskId,
            bounds = EXPANDED_CONFIG_BOUNDS,
            scale = EXPANDED_SCALE,
        )
        // 验收只看得到两件事，**别越界宣称档位**：
        //    · 是不是小窗（`windowingMode == 100`）—— 光看它会把「落成了右上角一条」当成成功；
        //    · 预置几何有没有被吃住（配置宽占比 ≈ 1.0）。
        //    但「展开 / 收起」是**分不出来的**：两档的配置矩形同为 `1272×2261`，屏幕大小只差在
        //    scale 上（见 [taskZoomConfigRatio]）。所以这里只报事实，档位一律以截图为准 ——
        // 那版在这里宣称了「已是展开档」，实际屏幕上只有 817 宽，白放过一个 bug。
        postDelayedGuarded("zoom:mini 的验收", MINI_VERIFY_MS, fresh = true) {
            when (val ratio = taskZoomConfigRatio(taskId)) {
                null -> {
                    XLog.w("zoom:mini → system_server 那条没走通，退回应用侧 recents 正门")
                    retryViaRecents(taskId)
                }

                in 0f..ZOOM_CONFIG_WIDTH_MIN_RATIO -> {
                    XLog.w(
                        "zoom:mini → 任务 #$taskId 的预置几何没被吃住（配置宽占比 $ratio，应 ≈1.0），" +
                            "用 recents 正门重收一次",
                    )
                    retryViaRecents(taskId)
                }

                else -> {
                    XLog.w(
                        "zoom:mini → 任务 #$taskId 已是小窗、预置几何被吃住（配置宽占比 $ratio）；" +
                            "档位以截图为准",
                    )
                }
            }
        }
    }

    /**
     * 应用侧 recents 正门收一次（原地收、无动画、**不改显示方向**）。
     *
     * 之所以让它当唯一主路：它不动方向，所以横屏应用拿到的是**横屏帧**的几何 —— 比例是对的。
     * 代价是目标本身是全屏任务时几何可能撑出屏幕（`docs/features/zoom-window/api.md` 附十三，用户判定可接受）。
     *
     * **服务端没受理就往回收手**（返回负数）—— 只提示、什么都不做。
     * 以前这里退「按包名另起一份实例」，用户看到的是「一按侧键就回桌面重开」（见 [putForegroundInMiniWindow]）。
     *
     * @return 服务端有没有受理 —— 动画档据此决定要不要接着播；失败已经在这里报过，调用方不必再报一次
     */
    internal fun retryViaRecents(taskId: Int): Boolean {
        when (startFlexibleFromRecents(taskId, ZOOM_LAUNCH_FLAG_USER_POSITION)) {
            RecentsStart.ACCEPTED -> {
                postDelayedGuarded("recents 正门收小窗的验收", MINI_VERIFY_MS, fresh = true) { verifyMiniOrFallback(taskId) }
                return true
            }

            RecentsStart.REJECTED -> {
                XLog.w("zoom:mini → recents 正门没受理（服务端拒了），什么都不做")
                onFailure(CommandFailure.APP_NO_MINI_WINDOW)
            }

            RecentsStart.UNREACHABLE -> {
                //  反射链没走通 ≠ 应用不支持小窗：这一档只能报「没执行成功」
                XLog.w("zoom:mini → recents 正门的反射链没走通，判断不了（不是应用不支持小窗）")
                onFailure(CommandFailure.UNKNOWN)
            }
        }
        return false
    }

    /**
     * 收起档：把任务原地收成右上角那条最小化窗。
     *
     * 转换只有 recents 正门这一条 —— 服务端凭 `mZoomLaunchFlags == 32` 走 `fullToMini` 分支，
     * 用 `getMiniFlexibleTaskInfo` 那套几何（真机约 `Rect(898,168-1203,710)` / scale `0.2397`）。
     * 收不起就报失败 —— **不退回「按包名另起一份实例」**（那会多出一份全屏实例，见 [startFlexibleFromRecents]）。
     *
     * 「前台转小窗时使用动画」打开时，转换完再补播一段框架动画（[playCollapsedMiniAnim]）：
     * 收起这一支在框架里没有对外的「一键 + 动画」入口（最小化的动画挂在拖拽与内部过渡上），
     * 所以只能走和展开档同一套两段式。
     */
    internal fun putInCollapsedMini(taskId: Int) {
        when (startFlexibleFromRecents(taskId, ZOOM_LAUNCH_FLAG_FULL_TO_MINI)) {
            RecentsStart.ACCEPTED -> {
                //  转换是同步 binder 调用，返回时任务已是柔性任务 ⇒ 紧接着就能补播（与展开档同因）。
                //  但「受理 ≠ 真转」：不可调尺寸的任务只受理、不真转，那时补播就是「缩一下又弹回」
                //  —— 所以这里同样先判尺寸可调性（详见 [animateIntoMini] 里的那段说明）。
                if (isMiniAnim() && canEnterMiniWindow(taskId)) playCollapsedMiniAnim(taskId)
                postDelayedGuarded("zoom:mini:collapse 的验收", MINI_VERIFY_MS, fresh = true) {
                    //  收起档**不能**用 `windowingMode == 100` 判成败：minimized 那一态读出来仍是
                    //  全屏模式（窗口的收起由柔性态另算）。真机后果：窗口已经收起了，这里读到 false，
                    //  旧版据此弹「前台应用不支持小窗」，而用户眼前就是那条小窗。
                    //  ⇒ 受理（返回 2）就算成功，这一趟只把读到的事实写进日志，不回退、不报失败。
                    val mode = windowModeOf(taskId)
                    XLog.w(
                        "zoom:mini:collapse → 验收：任务 #$taskId 报的窗口模式=${mode ?: "读不到"}" +
                            "（收起档不一定报 $WINDOWING_MODE_ZOOM，这只是诊断）",
                    )
                }
                return
            }

            RecentsStart.REJECTED -> {
                XLog.w("zoom:mini:collapse → recents 正门没受理，什么都不做")
                onFailure(CommandFailure.APP_NO_MINI_WINDOW)
            }

            RecentsStart.UNREACHABLE -> {
                XLog.w("zoom:mini:collapse → recents 正门的反射链没走通，判断不了（不是应用不支持小窗）")
                onFailure(CommandFailure.UNKNOWN)
            }
        }
    }

    /** 前台那份任务的 taskId —— `getAllTopAppInfos()` 按「最前面」排序，取第 0 项。 */
    internal fun foregroundTaskId(): Int {
        val info = foregroundInfo() ?: return -1
        val id = Reflect.fieldValue(info, info.javaClass, TOP_APP_TASK_ID_FIELD) as? Int ?: return -1
        XLog.d("zoom:mini → 前台任务 #$id")
        return id
    }

    /**
     * `proc:stop:foreground` 要结束的目标 —— **全屏前台应用**的包名与用户。
     *
     *  `getAllTopAppInfos()` 在小窗在场时会同时列出小窗与它后面的全屏应用，小窗可能是第 0 项；
     *  这里跳过小窗，取最前面那条真正的全屏应用，避免把小窗误当成要结束的前台应用。
     *  收起态小窗可能报 `windowingMode = 1`，所以还要看 `extension.flexibleTaskState`
     *  （`1` = 小窗态），不能只看窗口模式。
     *
     *  [AppIdentity] 同时带包名与 `OplusAppInfo.userId`；同包分身是另一个用户，必须一起带上。
     *  任一字段读不到都返回 `null`：调用方要报失败，不能猜一个包名或用户去停。
     */
    internal fun foregroundStopTarget(): AppIdentity? {
        val info = topAppInfos()?.firstOrNull { !isMiniWindowInfo(it) } ?: return null
        return MiniWindowFacts.appIdentityOf(info) ?: run {
            XLog.w("proc：前台 OplusAppInfo 缺少 topActivity 包名或 userId，不猜目标")
            null
        }
    }

    /** 这条任务是不是小窗；收起态可能仍报全屏模式，由扩展里的柔性状态兜底。 */
    private fun isMiniWindowInfo(raw: Any?): Boolean {
        val info = raw ?: return false
        val mode = Reflect.fieldValue(info, info.javaClass, TOP_APP_WINDOWING_MODE_FIELD) as? Int
        if (mode == WINDOWING_MODE_ZOOM) return true
        val extension = Reflect.fieldValue(info, info.javaClass, TOP_APP_EXTENSION_FIELD) as? Bundle ?: return false
        return runCatching { extension.getInt(TOP_APP_FLEXIBLE_TASK_STATE_KEY, 0) }.getOrNull() ==
            MiniWindowFacts.FLEXIBLE_TASK_STATE_MINI
    }

    /**
     * `getAllTopAppInfos()` 里**最前面**那一项（表按前台顺序排，第 0 项就是前台那个）；
     * 读不到返回 `null`。
     *
     *  收成一处的理由：上面两个「前台是谁」的问题都从这一项开始（taskId / 是不是某个包），
     *  各写一遍 `topAppInfos()?.firstOrNull()` 时，换 ROM 改查询方式就要改两处、漏一处就是
     *  「小窗读得到前台、结束前台应用读不到」这种一半坏。
     */
    private fun foregroundInfo(): Any? = topAppInfos()?.firstOrNull()

    /**
     * 这个任务对应的应用**能不能进小窗** —— 不可调尺寸的直接别试。
     *
     * 判据：`ActivityInfo.resizeMode == RESIZE_MODE_UNRESIZEABLE`。
     * 真机实例：`com.heytap.market` —— 任务标着 `nonResizable`，框架在
     * `startFreeFormFromRecent` 里判 `invalid flexibleTaskInfo`（`mResizeMode=0`）**直接不转**
     * （`FlexibleTaskController` 只打一行 `E ... invalid flexibleTaskInfo, pls check`）。
     * 我们白跑一趟不说，还会退到「按包名另起一份实例」再失败一次 —— 用户看到的就是「按了有反应但没小窗」。
     *
     * 注意：**判不出来时返回 `true`（照旧尝试）**：拿不到 ComponentName / 查不到 `ActivityInfo` 时
     * 宁可保持原行为。这是「少做一件本来就不该做的事」，不是「拦住一个本来能做的」——
     * 判错的代价不对称，所以往宽的一边倒。
     */
    internal fun canEnterMiniWindow(taskId: Int): Boolean {
        val ctx = context() ?: return true
        val info = zoomInfoOf(taskId) ?: return true
        val app = MiniWindowFacts.appIdentityOf(info) ?: return true
        val top = Reflect.fieldValue(info, info.javaClass, TOP_APP_ACTIVITY_FIELD) ?: return true
        val component = componentOf(top, top.javaClass) ?: return true
        return try {
            val ai = activityInfoFor(ctx, component, app.userId) ?: return true
            // `ActivityInfo.resizeMode` 不在编译期 stub 里（@UnsupportedAppUsage），只能反射读 —— 与
            // 本仓其它隐藏 API 一样走 Reflect；`Reflect.fieldValue` 会沿父类往上找。
            val mode = Reflect.fieldValue(ai, ai.javaClass, RESIZE_MODE_FIELD) as? Int
            if (mode == null) {
                XLog.d("zoom:mini → 读不到 ${component.flattenToShortString()} 的 $RESIZE_MODE_FIELD（照旧尝试）")
                return true
            }
            val ok = mode != RESIZE_MODE_UNRESIZEABLE
            // 只在 D 级记事实 —— 要不要因此拦住由调用方按 [MINI_SKIP_UNRESIZEABLE] 决定，
            // 这里不能打「不进小窗」那种结论式日志（默认不拦，打了就是骗人的）。
            XLog.d("zoom:mini → ${component.flattenToShortString()} resizeMode=$mode（0 = 不可调尺寸）")
            ok
        } catch (e: Throwable) {
            XLog.d("zoom:mini → 查 ${component.flattenToShortString()} 的 ActivityInfo 失败（照旧尝试）：${e.message}")
            true
        }
    }

    /**
     * `OplusAppInfo.topActivity` → `ComponentName`（`ComponentName` / `ComponentInfo` 两种形状都认）。
     *
     * 与 [MiniWindowFacts.packageOf] 的区别：这里**包名与类名都要**才返回 —— 因为要用它去查 `ActivityInfo.resizeMode`，
     * 只有包名是查不到的（`resizeMode` 是 activity 级的属性）。
     */
    internal fun componentOf(
        top: Any,
        cls: Class<*>,
    ): android.content.ComponentName? {
        (top as? android.content.ComponentName)?.let { return it }
        val pkg = MiniWindowFacts.packageOf(top) ?: return null
        val name =
            Reflect.call(top, "getClassName") as? String
                ?: Reflect.fieldValue(top, cls, TOP_APP_CLASS_FIELD) as? String
                ?: return null
        return android.content.ComponentName(pkg, name)
    }

    /** 前台上如果是这个应用（包名与用户都相同），返回它那份任务的 taskId；不是就 -1。 */
    internal fun foregroundTaskFor(app: AppIdentity): Int {
        val info = foregroundInfo() ?: return -1
        if (MiniWindowFacts.appIdentityOf(info) != app) return -1
        return Reflect.fieldValue(info, info.javaClass, TOP_APP_TASK_ID_FIELD) as? Int ?: -1
    }

    /**
     * 这个包名下的**任一**任务（小窗那份优先），一份都没有才 -1。
     *
     * 与 [foregroundTaskFor] 问的不是同一件事，别合并：
     *  · [foregroundTaskFor] 问「它此刻在最前面吗」—— `window:` 那条「原地收成小窗」靠它决定要不要
     *    新起实例，目标已经在后台时就该走 recents 那条；
     *  · 本函数问「它跑起来没有、在哪一份里」—— 快捷方式的小窗验收要的是后者。
     *
     * **必须扫整张表**：`getAllTopAppInfos()` 在小窗在场时**同时**有小窗那份（`windowingMode=100`）
     * 与全屏那份（`=1`）两条（`docs/features/zoom-window/api.md` §17.6.1），第 0 项是不是目标包取决于此刻
     * 谁在最前面。只认第 0 项时目标落在第二条就会被读成「还没有任务」。
     */
    internal fun taskOfPackage(
        app: AppIdentity,
        exclude: Set<Int> = emptySet(),
    ): Int {
        val hits = topAppInfos().orEmpty().mapNotNull { taskOf(it, app) }.filterNot { it.first in exclude }
        // 小窗那份就是验收要找的；整张表都没有小窗时才退回任意一份（全屏那份）。
        return hits.firstOrNull { it.second == WINDOWING_MODE_ZOOM }?.first
            ?: hits.firstOrNull()?.first
            ?: -1
    }

    /**
     * 这个应用（包名 + 用户）在表里的**全部** taskId —— 快捷方式用它做「起之前 / 起之后」的差集。
     */
    internal fun tasksOfPackage(app: AppIdentity): Set<Int> = topAppInfos().orEmpty().mapNotNull { taskOf(it, app)?.first }.toSet()

    /**
     * 表里的一条 → `(taskId, windowingMode)`；不是这个应用、或读不到身份/taskId 时 `null`。
     *
     *  [taskOfPackage] 与 [tasksOfPackage] 都按它解析一条：反解那几层反射写两遍必然先漂一处。
     */
    private fun taskOf(
        raw: Any?,
        app: AppIdentity,
    ): Pair<Int, Int?>? {
        val info = raw ?: return null
        val taskId = Reflect.fieldValue(info, info.javaClass, TOP_APP_TASK_ID_FIELD) as? Int
        // 身份不符与 taskId 无效是同一档「这条不是我们要的」。
        val mine = taskId != null && taskId > 0 && MiniWindowFacts.appIdentityOf(info) == app
        return if (mine) {
            taskId to (Reflect.fieldValue(info, info.javaClass, TOP_APP_WINDOWING_MODE_FIELD) as? Int)
        } else {
            null
        }
    }

    /**
     * 表里有没有 `taskId` 这一份任务 —— 不看它在前台还是后台、是不是小窗。
     *
     * 快捷方式的「先起再收」只用这一次查询：拿到 ATMS 回的 taskId 之后，只剩「它还在不在」这一个问题。
     * 与 [taskOfPackage] 的区别是**按 id 点名**而不是按包名扫 —— 同一个包可能同时有多份任务
     * （小窗那份 + 全屏那份 + 跳板链正在起的那份），按包名扫会挑错人。
     */
    internal fun hasTask(taskId: Int): Boolean = topAppInfos().orEmpty().any { idOf(it) == taskId }

    /**
     * 一条表项 → 它的 taskId；读不到返回 -1。
     *
     * 只为 [hasTask] 服务：那边只关心「这个 id 还在吗」，不关心包名与窗口模式。
     */
    private fun idOf(raw: Any?): Int {
        val info = raw ?: return -1
        val id = Reflect.fieldValue(info, info.javaClass, TOP_APP_TASK_ID_FIELD) as? Int ?: return -1
        return if (id > 0) id else -1
    }

    /** `OplusActivityManager#getAllTopAppInfos()` 的原始列表；拿不到一律返回 null（调用方据此降级）。 */
    internal fun topAppInfos(): List<*>? =
        //  反射链与「哪一步断了」的话术收在 [MiniWindowFacts.topAppInfos] 一处；
        //  这一层只决定**报几次**（这一条频率低，每次一行就够）。
        MiniWindowFacts.topAppInfos(javaClass.classLoader) { XLog.w(it) }

    /**
     * recents 正门的结果 —— `Boolean` 分不出「服务端拒了」与「反射链根本没走通」。
     *
     * 前者该报「前台应用不支持小窗」，后者只能说「判断不了」（报前者等于拿一个读不到的
     * 事实去怪应用，五、4）。
     */
    internal enum class RecentsStart {
        /** 服务端受理（返回码 0 / 2）。 */
        ACCEPTED,

        /** 反射链走通了、但返回码不是 0 / 2（1 / 3 / 负数）—— 按未受理处理。 */
        REJECTED,

        /** 反射链没走通（类 / 实例 / 方法任一为空）—— 判断不了，不能算「应用不支持小窗」。 */
        UNREACHABLE,
    }

    /**
     * recents 正门：把已有任务原地收成小窗。**只认返回码 0 / 2**，其余一律按未受理。
     *
     * [zoomLaunchFlags] 是尺寸档（见 `docs/features/zoom-window/api.md` §17.6.3 的对照表）——
     * `2` = 展开的普通小窗（`setUserPositionInfo`）、`32` = 收起的最小化窗（`fullToMini`）。
     * 窗口模式那个 key 必须给：服务端的判据是 `getLaunchWindowingMode(options) == 100`，不是 flags。
     */
    internal fun startFlexibleFromRecents(
        taskId: Int,
        zoomLaunchFlags: Int,
    ): RecentsStart {
        val code = startFlexibleFromRecentsCode(taskId, zoomLaunchFlags)
        return when {
            code == null -> {
                //  判据级（`d` 在 release 被编译期消除）：这一档要能与「服务端拒了」分开看
                XLog.w(
                    "$RECENTS_FLEXIBLE_METHOD($taskId, flags=$zoomLaunchFlags) 的反射链没走通 —— " +
                        "判断不了，不是「前台应用不支持小窗」",
                )
                RecentsStart.UNREACHABLE
            }

            code != START_SUCCESS && code != START_RESTART -> {
                XLog.w("$RECENTS_FLEXIBLE_METHOD($taskId, flags=$zoomLaunchFlags) 返回 $code，按未受理处理（只认 0/2）")
                RecentsStart.REJECTED
            }

            else -> {
                XLog.w("zoom:mini → 从 recents 把任务 #$taskId 原地收成小窗（flags=$zoomLaunchFlags，返回 $code）")
                RecentsStart.ACCEPTED
            }
        }
    }

    /**
     * 同 [startFlexibleFromRecents]，但把**原始返回码**交出来 —— `null` = 反射这条路没走通，
     * 负数是服务端拒了，`>= 0` 是受理。
     *
     *  快捷方式的「先起再收」要看这个码：`2` 与 `0` 的服务端语义不同（`2` = 已有任务提到前台、
     *  这次确实是新做的一次转换），而 `-1` 一类的拒绝必须能被单独认出来才有排查价值。
     */
    internal fun startFlexibleFromRecentsCode(
        taskId: Int,
        zoomLaunchFlags: Int,
    ): Int? {
        val cls = Reflect.findClass(javaClass.classLoader, ZOOM_TASK_MANAGER)
        val manager = cls?.let { Reflect.callStatic(it, "getInstance") }
        val method = cls?.let { Reflect.methodByNameAndArity(it, RECENTS_FLEXIBLE_METHOD, RECENTS_FLEXIBLE_ARGS) }
        if (cls == null || manager == null || method == null) {
            XLog.w("$ZOOM_TASK_MANAGER 这条路不通（类/实例/方法：${cls != null}/${manager != null}/${method != null}）")
            return null
        }
        val options =
            Bundle().apply {
                putInt(OPT_LAUNCH_WINDOWING_MODE, WINDOWING_MODE_ZOOM)
                putInt(OPT_ZOOM_LAUNCH_FLAGS, zoomLaunchFlags)
                putInt(ZOOM_EXTRA_WINDOW_MODE, WINDOWING_MODE_ZOOM)
            }
        return Reflect.call(manager, method, taskId, options) as? Int
    }

    /**
     * ColorOS 小窗：`OplusActivityManager#startZoomWindow(Intent, Bundle, int, String)`。
     *
     * Bundle 必须带 `extra_window_mode`（见 [zoomWindowBundle]），否则服务端当普通启动处理。
     */
    internal fun startZoomWindow(
        ctx: Context,
        intent: Intent,
        userId: Int,
    ): Boolean {
        val code = startZoomWindowCode(ctx, intent, userId)
        //  只有 0（起成了）与 2（已有任务提到前台）算「进去了」：
        //  3 = `START_DELIVERED_TO_TOP`，服务端把请求交给了栈顶那个实例、**屏幕没变**；
        //  1 = 退回给调用方；负数才是错误码。按 `>= 0` 判会把 3 报成成功 ——
        //  调用方于是不再走全屏兜底，用户看到的是「按了没反应」。
        return code == 0 || code == 2
    }

    /**
     * 上面那支的原始返回码 —— 是 `ActivityStarter` 的 `START_*`，不是自定义的成功标志：
     * `0` 成功 / `2` 已有任务提到前台 / `3` 交给栈顶那个实例消化（屏幕不变）/ 负数是错误码；
     * `null` = 反射这条路没走通。返回码判不了「有没有真起成小窗」，详见 `docs/features/zoom-window/api.md` §17.6.1。
     */
    internal fun startZoomWindowCode(
        ctx: Context,
        intent: Intent,
        userId: Int,
    ): Int? {
        val cls =
            Reflect.findClass(javaClass.classLoader, ZOOM_MANAGER) ?: run {
                // 判据级（`d` 在 release 被编译期消除）：ROM 上没这个类 = 小窗这条路整条不通，
                //  用 w 才看得见。
                XLog.w("没有 $ZOOM_MANAGER，跳过 ColorOS 小窗接口")
                return null
            }
        val manager =
            Reflect.callStatic(cls, "getInstance") ?: run {
                //  反射链上每一步都要有失败行：这一处静默 return 的话，「小窗没起来」就只能靠猜
                XLog.w("$ZOOM_MANAGER.getInstance() 返回空，跳过 ColorOS 小窗接口")
                return null
            }
        val method =
            Reflect.methodByNameAndArity(cls, ROM.zoomStartMethod, ZOOM_ARGS) ?: run {
                XLog.w("$ZOOM_MANAGER 上没有 startZoomWindow/$ZOOM_ARGS")
                return null
            }
        //  **不要在这条路上现取「当前用户」**：那拿到的是宿主自己的用户（恒 0），而目标带
        //  `999@` 时小窗会开到主用户上，与 `app:` 那条路的分身语义正好相反 ——
        //  userId 由调用方按 `AppTarget.userId(target)` 传进来。
        val result =
            Reflect.call(
                manager,
                method,
                intent,
                zoomWindowBundle(),
                userId,
                ctx.packageName,
            ) as? Int
        if (result == null || result < 0) {
            XLog.w("startZoomWindow 被拒（返回 $result），退下一层")
            return result
        }
        XLog.w("window:${intent.component?.packageName} → startZoomWindow=$result")
        return result
    }

    /** 回桌面：某个界面占着前台时，先把它挪出栈顶，小窗才起得来（见 [launchAppInWindow]）。 */
    internal fun homeIntent(): Intent =
        Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * `startZoomWindow` 的 Bundle —— **必须**带 `extra_window_mode = WINDOWING_MODE_ZOOM`。
     *
     * 空 Bundle 时服务端认不出这次是「起小窗」，`FlexibleTaskController` 直接返回 0（= 没做事），
     * 现象就是按下去什么都不发生。两个常量抄自 SystemUI 里那个能用的调用方
     * （`ScenarioAssistantNavigationImpl.startActivityByZoonWindow`）与 SDK 的常量表
     * （`com.oplus.zoomwindow.OplusZoomWindowManager`）。
     */
    internal fun zoomWindowBundle(): Bundle = Bundle().apply { putInt(ZOOM_EXTRA_WINDOW_MODE, WINDOWING_MODE_ZOOM) }

    /** 公开的退路：`ActivityOptions` 的自由窗口（本机不认它的话就是一次普通打开）。 */
    internal fun startFreeform(
        ctx: Context,
        intent: Intent,
    ): Boolean =
        try {
            val options = android.app.ActivityOptions.makeBasic()
            // 窗口模式那一对也都是隐藏 API：常量按字段取，设值按方法名调。
            //  常量在**两个类里都可能出现**：`ActivityOptions` 上有过一份，而本机 framework 里
            //  它只属于 `WindowConfiguration`（PUBLIC STATIC FINAL，值 5）。只查前者的话，
            //  这台机器上「取不到常量」⇒ 自由窗口这条退路恒不成立。
            //  `android.app.WindowConfiguration` 在 SDK 里引不到（编译期没有这个符号），按名字找。
            val mode =
                Reflect.field(android.app.ActivityOptions::class.java, "WINDOWING_MODE_FREEFORM")?.getInt(null)
                    ?: runCatching { Class.forName("android.app.WindowConfiguration") }
                        .getOrNull()
                        ?.let { Reflect.field(it, "WINDOWING_MODE_FREEFORM") }
                        ?.getInt(null)
            if (mode == null) {
                XLog.w("取不到 WINDOWING_MODE_FREEFORM，放弃自由窗口这条")
                return false
            }
            //  **不要写成 `Reflect.call(...) ?: return false`**：`setLaunchWindowingMode` 返回 void，
            //  `invoke` 对 void 恒返回 null —— 那样这一行永远当失败，自由窗口这条退路实际上不存在。
            //  先按签名取方法，取不到才算「这台机器没有这条路」；取到了只管 invoke 有没有抛。
            val setter =
                Reflect.method(
                    android.app.ActivityOptions::class.java,
                    "setLaunchWindowingMode",
                    java.lang.Integer.TYPE,
                )
            if (setter == null) {
                XLog.w("ActivityOptions 上没有 setLaunchWindowingMode(int)，放弃自由窗口这条")
                return false
            }
            setter.invoke(options, mode)
            ctx.startActivity(intent, options.toBundle())
            XLog.w("window:${intent.component?.packageName} → ActivityOptions 自由窗口（mode=$mode）")
            true
        } catch (e: Throwable) {
            // 判据级：这是「小窗两条路都不通、退成普通打开」的原因行，用 w
            XLog.w("自由窗口起法被拒：${e.javaClass.simpleName}: ${e.message}")
            false
        }
}

// 「小窗」那一族的**验收与几何** —— 与上面的起法同属一个执行器，挂在类外面走扩展函数。
// 它们只回答「窗口成没成 / 落在屏幕内没有 / 现在是什么档」，不参与起窗口那条流程。

/**
 * 等 transition 跑完核一眼：**只报事实，不换路**。
 *
 *  没变成小窗时**不退「按包名另起一份实例」**（用户口径：那会回桌面 + 重开一份，
 *  比没反应更糟），只记一行 W 并报 `APP_NO_MINI_WINDOW`；几何越界同样只记日志。
 *  判据是**窗口的屏幕矩形有没有落在屏幕内**，不是「配置宽占比」——
 * 后者在横屏下会**给出假绿灯**：分母 `Resources.getSystem().displayMetrics.widthPixels`
 * 不随旋转变（恒 1272），而横屏应用的配置矩形宽是 **2240**（= 横屏全屏任务的宽），
 * 比值读到 `1.76`，落在「≥0.95 就算好」那一边。
 *
 * 真机症状（用户报「横屏小窗尺寸大」）：屏幕矩形 `1316 × 741`，
 * **宽 1316 > 屏宽 1272、右侧溢出 185px**。取证与根因见 `docs/features/zoom-window/api.md` 附十三。
 */
internal fun MiniWindowLauncher.verifyMiniOrFallback(taskId: Int) {
    //  注意：「读不到任务信息」**不是**「没变成小窗」—— 折成后者就等于把「不知道」说成
    //  「服务端受理了但没收起来」，弹一句「这个应用不支持小窗」，把一个读不到的事实说成应用的锅。
    //  三态见 [zoomStateOf]。
    //  三态见 [zoomStateOf]：`null`（读不到）与 `false`（真不是小窗）必须分开处理。
    when (zoomStateOf(taskId)) {
        null -> {
            XLog.w("zoom:mini → 读不到任务 #$taskId 的信息，无法验收（不报「不支持小窗」）")
            return
        }

        false -> {
            // **什么都不做**：服务端受理了（返回 `2`）却没收出窗口，
            // 就是「这个应用不支持小窗」（真机：`com.heytap.market`）。以前这里退
            // 「按包名另起一份实例」⇒ 回桌面 + 重新起一份，用户看到「一按侧键就回桌面重开」，
            // 比没反应更糟。而且那条还会**重复调一次** `startFlexibleFromRecents`。
            XLog.w("zoom:mini → 任务 #$taskId 没变成小窗（服务端受理了但没收起来），什么都不做")
            onFailure(CommandFailure.APP_NO_MINI_WINDOW)
            return
        }

        true -> {
            logZoomGeometry(taskId)
        }
    }
}

/**
 * 只报事实：小窗在**屏幕上**的矩形、以及它有没有超出屏幕。
 *
 * 注意：「超出屏幕」这一档**只记日志、不换路**（定的）：横屏应用走 recents 正门时
 * 比例是对的、几何偏大；换路（launch 配方）会变成竖屏比例但进屏 —— 两者取舍还没收敛，
 * 自动换路会让屏幕上变成「横屏比例一闪 → 竖屏比例」，反而看不出比例对不对。
 * 要顺着这条路继续调时，把这里的 `false` 分支接到降级上即可。
 *
 * **几何的归属要说清**：`getCurrentZoomWindowState()` 给的是「**此刻屏幕上那个小窗**」，
 * 不是「taskId 那一份」（那是个全局单例状态）。所以下面先读状态自带的 taskId：
 *  · 读得到且等于 [taskId] ⇒ 这一行确实是它在说；
 *  · 读得到但不等于 ⇒ 屏幕上那个小窗是**别人**，这一行不作数（会明说）；
 *  · 读不到 ⇒ 只能说「屏幕上那个小窗」，不能替 [taskId] 认领（原先就是直接按 taskId 报的，
 *    同时开两个小窗时会给出「#A 超出屏幕」而屏幕上是 B）。
 */
internal fun MiniWindowLauncher.logZoomGeometry(taskId: Int) {
    val state = zoomState()
    val rect = zoomRectOf(state)
    val display = displaySize()
    val who = geometryOwner(state, taskId)
    when (zoomFitsOnScreen(rect, display)) {
        false -> {
            XLog.w(
                "zoom:mini → $who 的窗口**超出屏幕**：屏幕矩形 $rect > 显示 $display" +
                    "（横屏应用走 recents 正门时会这样，见 docs/features/zoom-window/api.md 附十三）",
            )
        }

        true -> {
            XLog.w("zoom:mini → $who 的窗口落在屏幕内（屏幕矩形 $rect）")
        }

        null -> {
            XLog.w("zoom:mini → $who 已是小窗，但读不到屏幕矩形 / 显示尺寸，跳过几何验收")
        }
    }
}

/**
 * 这块几何到底属于哪一份任务 —— 日志里那句话的主语。
 *
 *  `getCurrentZoomWindowState()` 那个状态**不一定带 taskId 字段**（没在真机上验过，按名字读，
 *  读不到就是 -1）。读不到时**不替调用方认领**：只写「屏幕上那个小窗」，并说明读不到 id。
 *  不猜的理由与全仓那条一致 —— 把「不知道」说成「#A 超出屏幕」，排查时会被带到别的任务上。
 */
internal fun MiniWindowLauncher.geometryOwner(
    state: Any?,
    taskId: Int,
): String {
    val owner =
        try {
            (state?.let { Reflect.fieldValue(it, it.javaClass, ZOOM_STATE_TASK_ID_FIELD) } as? Int) ?: -1
        } catch (e: Throwable) {
            XLog.d("读小窗状态的 taskId 失败（按读不到处理）：${e.message}")
            -1
        }
    return when {
        owner <= 0 -> "屏幕上当前那个小窗（这块状态里读不到 taskId，无法确认是不是 #$taskId）"
        owner == taskId -> "任务 #$taskId"
        else -> "任务 #$owner（**不是**这次验收的 #$taskId，这一行不作数）"
    }
}

/**
 * `OplusZoomWindowInfo` 上那个 taskId 字段名 —— 按惯例是 `taskId`。
 *
 *  与 `MiniWindowFacts` 里那几个**验证过**的字段名不同：这一个**没在真机上验过**
 *  （读不到就是读不到，不影响任何判定，只影响日志能不能点名），所以留在本文件而不进事实表。
 */
private const val ZOOM_STATE_TASK_ID_FIELD = "taskId"

/**
 * 「此刻屏幕上那个小窗」的原始状态对象 —— 框架
 * `com.oplus.zoomwindow.OplusZoomWindowManager#getCurrentZoomWindowState()` 的返回。
 *
 *  **它是全局单例状态，不带「我要哪一份」的入参**：读到的永远是**当前显示着的那个**小窗。
 *  要把它和某个 taskId 对上，只能看状态自己有没有 taskId 字段（见 [geometryOwner]）。
 *  读不到 / 抛异常都返回 `null`（调用方据此跳过验收，不猜）。
 */
internal fun MiniWindowLauncher.zoomState(): Any? =
    try {
        val cls = Reflect.findClass(javaClass.classLoader, MiniWindowSupport.MANAGER)
        val manager = cls?.let { Reflect.callStatic(it, "getInstance") }
        val method = cls?.let { Reflect.methodByNameAndArity(it, MiniWindowFacts.CURRENT_ZOOM_STATE_METHOD, 0) }
        if (manager != null && method != null) Reflect.call(manager, method) else null
    } catch (e: Throwable) {
        XLog.d("读小窗状态失败：${e.message}")
        null
    }

/**
 * 小窗**在屏幕上的**矩形 —— 取自上面那个状态的 `zoomRect`。
 *
 * 注意：它和 [taskZoomConfigRatio] 读的 `OplusAppInfo.appBounds` **不是一回事**：
 * `appBounds` 是**配置矩形**（不含显示缩放），这个才是**乘过 scale 的屏幕矩形** ——
 * 判「窗口多大 / 装不装得下」只能用它。
 *
 * 用**截图像素级边缘检测**核对过它就是屏幕上那块矩形：真机左边界 `x=141`、
 * 下边界 `y=1006`，与日志里的 `zoomRect = Rect(141, 266 - 1457, 1007)` 对得上。
 */
internal fun MiniWindowLauncher.zoomRectOf(state: Any?): android.graphics.Rect? =
    try {
        state?.let { Reflect.fieldValue(it, it.javaClass, MiniWindowFacts.ZOOM_STATE_RECT_FIELD) as? android.graphics.Rect }
    } catch (e: Throwable) {
        XLog.d("读小窗屏幕矩形失败：${e.message}")
        null
    }

/**
 * 当前显示的**真实像素尺寸**（**随旋转变**）。
 *
 * 不拿 `Resources.getSystem().displayMetrics` —— 那套**不跟旋转**，横屏下仍是竖屏值，
 * 正是上面那个假绿灯的来源。
 *
 * 取 `maximumWindowMetrics`（API 30+，本项目 minSdk 33 ⇒ 恒可用）而不是旧的
 * `defaultDisplay.getRealSize`（编译期 deprecated）：在**非 Activity 的 Context** 上，
 * 前者给的正是「默认显示的最大窗口区域」，与后者（默认显示的真实尺寸）是同一个东西，
 * 而且**不受当前窗口大小影响** —— 用 `currentWindowMetrics` 会被分屏 / 小窗裁小，
 * 那会把「小窗有没有超出屏幕」这个验收项误判成超出。取不到就返回 null（跳过验收），不猜。
 */
internal fun MiniWindowLauncher.displaySize(): android.graphics.Point? =
    try {
        val wm = context()?.getSystemService(Context.WINDOW_SERVICE) as? android.view.WindowManager
        val bounds = wm?.maximumWindowMetrics?.bounds
        if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
            android.graphics.Point(bounds.width(), bounds.height())
        } else {
            null
        }
    } catch (e: Throwable) {
        XLog.d("读显示尺寸失败：${e.message}")
        null
    }

/** 小窗的屏幕矩形有没有落在屏幕内。`null` = 读不到（跳过验收）。 */
internal fun MiniWindowLauncher.zoomFitsOnScreen(
    rect: android.graphics.Rect?,
    display: android.graphics.Point?,
): Boolean? {
    if (rect == null || display == null) return null
    return rect.left >= 0 && rect.top >= 0 &&
        rect.right <= display.x && rect.bottom <= display.y
}

/**
 * 那个任务现在是不是小窗 —— 只看 `windowingMode`（返回码和截图都会骗人）。
 *
 *  **三态**：`true` / `false` / `null` = **读不到**（任务信息取不到、或者那个字段名在这个 ROM
 *  上对不上）。调用方必须把 `null` 与 `false` 分开处理 —— 折成 `false` 就把「不知道」说成了
 *  「不是小窗」，于是一条已经收好的小窗会被当成失败：重起一次全屏把它顶掉（
 *  `verifyMiniOrFallback` 的注释里记着这个坑，AppShortcut / 收起档 / 原地收三处也同一个道理）。
 */
internal fun MiniWindowLauncher.zoomStateOf(taskId: Int): Boolean? {
    val mode = windowModeOf(taskId) ?: return null
    return mode == WINDOWING_MODE_ZOOM
}

/**
 * 那个任务现在报的 `windowingMode` 原始值；`null` = 读不到。
 *
 * 单列出来是给**收起档**用的：收起（minimized）那一态读出来**不是** `100`
 * （真机读到的仍是全屏模式，窗口的收起由柔性态另算），所以 `zoomStateOf` 对它恒为 `false` ——
 * 拿它判收起档的成败会把「已经收起了」报成「不支持小窗」。
 */
internal fun MiniWindowLauncher.windowModeOf(taskId: Int): Int? {
    val info = zoomInfoOf(taskId) ?: return null
    return Reflect.fieldValue(info, info.javaClass, MiniWindowFacts.TOP_APP_WINDOWING_MODE_FIELD) as? Int
}

/**
 * 那个任务小窗的**应用配置矩形宽 / 屏宽**（`null` = 它不是小窗 / 读不到）。
 *
 * 注意：这个比值**分不出「展开 / 收起」两档**，别拿它当档位判据 —— 那版就是把它
 * 当成档位判据用的，结果给了假绿灯：小窗两档的**配置矩形是同一个** `1272×2261`
 * （屏幕上的大小再由 scale 决定：展开 `0.8017` → `1020×1812`、收起 `0.2397` → `305×542`），
 * 所以两档读出来都是 `1272/1272 ≈ 1.0`，谁也分不出来。
 *
 * 它能验的是另一件事：**system_server 有没有把我们预置的几何吃住**。配置宽应当 ≈ 满屏宽
 * （见 [MiniWindowFacts.ZOOM_CONFIG_WIDTH_MIN_RATIO]）—— 若读到明显偏小，就是「屏幕矩形被当成配置矩形喂进去、
 * 又被多缩一次」那个 bug 的签名（真机读到过 `1020`，对应屏幕上只剩 `817`）。
 *
 * 读不到时返回 `null` 而**不是**猜一个值 —— 调用方据此走「没走通」那条降级。
 */
internal fun MiniWindowLauncher.taskZoomConfigRatio(taskId: Int): Float? {
    val info = zoomInfoOf(taskId) ?: return null
    val mode = Reflect.fieldValue(info, info.javaClass, MiniWindowFacts.TOP_APP_WINDOWING_MODE_FIELD) as? Int
    if (mode != MiniWindowFacts.WINDOWING_MODE_ZOOM) return null
    val bounds =
        Reflect.fieldValue(info, info.javaClass, MiniWindowFacts.TOP_APP_BOUNDS_FIELD)
            as? android.graphics.Rect ?: return null
    val screen =
        android.content.res.Resources
            .getSystem()
            .displayMetrics.widthPixels
    if (screen <= 0 || bounds.width() <= 0) return null
    return bounds.width().toFloat() / screen
}

/** `getAllTopAppInfos()` 里那个 taskId 对应的 `OplusAppInfo`；没有就 null。 */
internal fun MiniWindowLauncher.zoomInfoOf(taskId: Int): Any? {
    val infos = topAppInfos() ?: return null
    for (item in infos) {
        val info = item ?: continue
        val id = Reflect.fieldValue(info, info.javaClass, MiniWindowFacts.TOP_APP_TASK_ID_FIELD) as? Int ?: continue
        if (id == taskId) return info
    }
    return null
}

/**
 * 小窗拉起要用的反射面与常量 —— 从 [MiniWindowLauncher] 的 companion 拆出来。
 *
 *  理由只有一条：那是两百多行纯事实（类名 / 方法名 / 字段名 / 时序常量），与「怎么拉起」的
 *  逻辑混在一个文件里时，找一条时序常量要先翻过一整套反射调用。取值来源没有变
 *  （`RomProfile` 与 `MiniWindowGeometry`）。
 */
internal object MiniWindowFacts {
    /** 本机这一档 ROM 的反射面 —— 未适配的 ROM 照最后一档试（见 [RomProfile]）。 */
    val ROM = RomProfile.effective.reflection

    /** ColorOS 小窗接口的类名 —— 按名字反射，不直接引用（注入侧不许碰宿主框架的私有类型）。 */
    val ZOOM_MANAGER = ROM.zoomManager

    /**
     * `com.oplus.flexiblewindow.FlexibleWindowManager` —— 应用侧的「全屏 ↔ 小窗」切换门面。
     *
     *  与 [ZOOM_MANAGER]（`OplusActivityManager`）不是一族：这一支是计算器首页那颗按钮用的，
     *  服务端自己算落点、自己播切换动画（见 [MiniWindowLauncher.toggleIntoMini]）。
     */
    val FLEXIBLE_APP_MANAGER = ROM.flexibleAppManager

    /** `toggleFlexibleWindow(Activity, int, boolean, boolean)` 的方法名。 */
    val FLEXIBLE_TOGGLE_METHOD = ROM.flexibleToggleMethod

    /** 上面那个方法的形参个数。 */
    const val FLEXIBLE_TOGGLE_ARGS = 4

    /** `OplusZoomWindowManager#getCurrentZoomWindowState()` → `OplusZoomWindowInfo`。 */
    val CURRENT_ZOOM_STATE_METHOD = ROM.zoomStateMethod

    /** `OplusZoomWindowInfo` 上那个**屏幕矩形**字段（乘过 scale 的；不是 `appBounds`）。 */
    val ZOOM_STATE_RECT_FIELD = ROM.zoomStateRectField

    /** `startZoomWindow` 的形参个数：`Intent, Bundle, int, String`。 */
    const val ZOOM_ARGS = 4

    /**
     * Bundle 里指定窗口模式的 key —— `OplusZoomWindowManager.EXTRA_WINDOW_MODE`。
     *
     *  取值收在 `core/model/ZoomWindowWire` 一处：同一个 key 还在诊断探针（`inject/ProbeChannel`）
     *  与状态门面（[MiniWindowSupport]）里用，各写一遍时改一处漏一处只会表现为「探针试出来能行、
     *  真正执行时不行」。
     */
    const val ZOOM_EXTRA_WINDOW_MODE = ZoomWindowWire.EXTRA_WINDOW_MODE_KEY

    /** 上面那个 key 取这个值才是小窗 —— `OplusZoomWindowManager.WINDOWING_MODE_ZOOM`。 */
    const val WINDOWING_MODE_ZOOM = ZoomWindowWire.WINDOWING_MODE_ZOOM

    /** 取各屏前台应用信息：`OplusActivityManager#getAllTopAppInfos()` → `List<OplusAppInfo>`。 */
    val TOP_APP_INFOS_METHOD = ROM.zoomTopAppInfosMethod

    /** `OplusAppInfo` 的字段名（按名字取，不引宿主框架的类）。 */
    const val TOP_APP_ACTIVITY_FIELD = "topActivity"

    const val TOP_APP_TASK_ID_FIELD = "taskId"

    const val TOP_APP_WINDOWING_MODE_FIELD = "windowingMode"

    const val TOP_APP_PACKAGE_FIELD = "packageName"

    /** `OplusAppInfo.userId` —— 这个任务属于主用户还是哪个分身用户。 */
    const val TOP_APP_USER_ID_FIELD = "userId"

    /** `OplusAppInfo.extension` —— 框架附带的窗口扩展状态。 */
    const val TOP_APP_EXTENSION_FIELD = "extension"

    /** `extension` 里的柔性窗口状态：`1` = 小窗态、`2` = 柔性任务在全屏态。 */
    const val TOP_APP_FLEXIBLE_TASK_STATE_KEY = "flexibleTaskState"

    /** [TOP_APP_FLEXIBLE_TASK_STATE_KEY] 的小窗态取值。 */
    const val FLEXIBLE_TASK_STATE_MINI = 1

    /**
     * `OplusAppInfo.topActivity` 若是 `ComponentInfo` 形状，类名在这个字段里。
     * 只有拿得到类名才查得到 `ActivityInfo.resizeMode`（那是 activity 级属性），见 [componentOf]。
     */
    const val TOP_APP_CLASS_FIELD = "className"

    /** `ActivityInfo` 上的尺寸可调性字段 —— 编译期 stub 里没有，只能按名字反射读。 */
    val RESIZE_MODE_FIELD = ROM.resizeModeField

    /**
     * `ActivityInfo.RESIZE_MODE_UNRESIZEABLE` 的值（= 0）。不引常量是因为它和 [RESIZE_MODE_FIELD]
     * 一样不在编译期 stub 里；真机上 `com.heytap.market` 读出来的就是这个值。
     */
    const val RESIZE_MODE_UNRESIZEABLE = 0

    /**
     * 「不可调尺寸（`resizeMode == 0`）的应用**直接不进小窗**」开关 —— **默认关**。
     *
     * 注意：真机教训：这条判据**太宽**，`resizeMode == 0` 不只命中
     * 「转换会失败的 app」，它把**所有游戏**都命中了：
     *
     * ```
     * com.tencent.tmgp.supercell.clashofclans/…GameAppTencent **不可调尺寸**（resizeMode=0）
     * com.happyelements.AndroidAnimal/…SplashActivity      **不可调尺寸**（resizeMode=0）
     * ```
     *
     * 真机上游戏**是能进小窗的**（只是横屏时尺寸会偏大，见 [animGeometryMatchesOrientation]），
     * 所以打开这个开关会导致「横屏的游戏一按下去什么都不发生」。
     *
     * 想开它的人要清楚代价：**它拦的是"所有 resizeMode=0"，不是"转换会失败的那些"** ——
     * 后者只能靠「转换完 350ms 复查 `windowingMode`」那条事后判据（[verifyMiniOrFallback]），
     * 或者把判据换成框架自己的 `FlexibleTaskController` 结论（要改注入侧、要重启）。
     */
    const val MINI_SKIP_UNRESIZEABLE = false

    /**
     * `OplusAppInfo.appBounds` —— 小窗的**应用配置矩形**（不含显示缩放）。
     *
     * 两档小窗都是 `1272×2261`，所以它**分不出档位**；它验的是「预置几何有没有被吃住」，
     * 见 [taskZoomConfigRatio]。
     */
    const val TOP_APP_BOUNDS_FIELD = "appBounds"

    /**
     * 配置宽低于它 × 屏宽，就认为预置几何**没被吃住**（配置矩形被喂小了）。
     *
     * 正常值 ≈ `1.0`（配置宽 = 满屏宽 1272）；那个多缩一次的 bug 读到 `0.80`。
     * 留 5% 余量，免得机型/边距差异误报。
     */
    const val ZOOM_CONFIG_WIDTH_MIN_RATIO = 0.95f

    /**
     * 展开档小窗的**应用配置矩形**与显示缩放 —— 随小窗指令下发给注入侧，供**伪造态**那条路用。
     *
     * 注意：默认路径（recents 正门）**不看这两个值** —— 它的落点由 `setUserPositionInfo` 沿用
     * **系统记住的位置**（= 用户上次的落点）。所以别以为改这里能挪默认路径的窗口。
     *
     *
     * 注意：**要调几何去改 `core/model/MiniWindowGeometry`**（按机型标定那张表，宿主与注入两侧
     * 都从它取）—— 宿主侧改完 `kill` 掉 `com.oplus.gesture` 就生效、**不需要整机重启**，
     * 这正是把它们从注入侧搬出来的原因（见 `FlexibleWindowBridge.EXTRA_LEFT` 一段的说明）。
     *
     * 语义（真机实测，`docs/features/zoom-window/api.md` 附七）：
     * 这是**配置矩形**不是屏幕矩形，`屏幕尺寸 = Rect.size × scale`：
     * `1272 × 2261 × 0.8017 = 1020 × 1812`；`left/top` 不参与缩放、直接照搬屏幕坐标。
     * 值随机型走（表里一台机器一个 `Slot`），加机型要在真机上重新量。
     */
    val EXPANDED_CONFIG_BOUNDS: android.graphics.Rect get() = MiniWindowGeometry.effective.bounds

    val EXPANDED_SCALE: Float get() = MiniWindowGeometry.effective.scale

    /**
     * 收起档（右上角那条）动画的**终点**：屏幕矩形与缩放，同样按机型走。
     *
     * 只给「先收、再补播」那一段用 —— 收起本身照旧是 `startActivityFromRecentsForFlexible(…, 32)`，
     * 这两个值只决定补播动画停在哪儿。缩放为 0 表示这台机器没量过收起档，那就只收不播。
     */
    val COLLAPSED_BOUNDS: android.graphics.Rect get() = MiniWindowGeometry.effective.collapsedBounds

    val COLLAPSED_SCALE: Float get() = MiniWindowGeometry.effective.collapsedScale

    /**
     * 动画起点：**全屏外观** —— `startScale=1.0` 配 `startRect` 的 `(0,0)` 就是恒等变换，
     * 起来那一帧和用户按下去前看到的画面完全一致。
     *
     * 真机确认（用户亲眼所见）：动画可见且**可用** —— 全屏应用向屏幕中心缩成小窗。
     * 之所以能确定每帧 transform 真的作用在画面那层 surface 上，靠的是一次诊断：
     * 把这里临时改成 `0.2f`，窗口就从**左上角**冒出来再移到中间 ——
     * 缩放绕的是 surface 自己的原点，所以缩小版停在左上角，正好证明改的就是画面那块
     * （⇒ 不需要 `Builder.setAnimationLeash` 自己建 leash）。
     */
    const val MINI_ANIM_START_SCALE = 1.0f

    const val MINI_ANIM_START_ALPHA = 1.0f

    /**
     * 动画终点的不透明度。设成 0 就是「边缩边淡出」；现行给 1.0（不淡出）——
     * 落点精确（先真转换再播），收尾没有跳变要盖。
     */
    const val MINI_ANIM_FINISH_ALPHA = 1.0f

    /**
     * 交给框架的时长。注意：spring 档位的实际收敛时长由**阻尼比 / 刚度**决定
     * （框架写死 `0.86 / 250`），这个值主要进日志。
     */
    const val MINI_ANIM_DURATION_MS = 400L

    /**
     * 真转换之后等多久再启动动画。**0 = 立刻**。
     *
     * 现在用的那条入口（`startFlexibleSpringAnimation`）**没有** `isInTransition` 过滤，所以
     * 转换完立刻播是安全的；留这个旋钮只是给「真机上观感不对」时一个不用改注入侧的退路。
     */
    const val MINI_ANIM_AFTER_CONVERT_DELAY_MS = 0L

    /**
     * 展开档走哪条路：`false`（默认）= 应用侧 **recents 正门**；`true` = `system_server` 伪造态。
     *
     * 为什么默认 `false` —— 真机实测，伪造态那条开出来的窗口是**半成品**：
     * 几何对、档位对，但**没有圆角、没有操作条 / ⋮ 菜单、点一下会被当成拖动**，应用内容还叠两份。
     * 根因是框架的「柔性任务注册」那一步没做（操作条视图 / 圆角 / 拖拽与输入都配在那里），
     * 而伪造态只捅了三个状态字段 + `switchState`。
     *
     * 留着它是因为它是目前唯一能「看起来」拿到**原生动画**的路 —— 但复测把它也判死了，
     * 见下面那段。**不要**在没有新证据前打开它。
     *
     * 注意：复测结论（`docs/features/zoom-window/api.md` 附十一 / 附十二）：**这条也走不通，而且不是
     * 「缺几个调用」——它压根没真转换任务**。真机日志：`switchState` 之后
     * `onTaskInfoChanged taskid 125 … mWindowingMode=fullscreen` **自始至终是全屏**，
     * 只是把 surface 缩到 `scale=0.8014` 又画了一条操作条 —— 一个「穿着小窗外衣的全屏任务」。
     * 后果就是历史记录里那三条，且都有根因：
     *  · `handleButtonRegion = Rect(0,0-0,0)`（柔性任务注册那步没做）→ 框架退化成
     *    「**整个窗口都是拖拽把手**」→ 点一下就成拖动，一拖就 `exitFlexibleTaskWindowInnerLocked
     *    exitTo:6` 把小窗甩掉、任务退回全屏；`updateTouchRegion()` 补不上它。
     *  · 没圆角 / 没菜单，也同源。
     * 补壳子（`corner` / 操作条）能改善观感，但改不了「它不是真小窗」这个事实。
     */
    const val USE_FORGED_ANIMATION_ROUTE = false

    /** 「原地收成小窗」那支挂在 AIDL 门面 `OplusActivityTaskManager` 上，不在 `OplusActivityManager`。 */
    val ZOOM_TASK_MANAGER = ROM.zoomTaskManager

    /** `startActivityFromRecentsForFlexible(int taskId, Bundle options)` 及其形参个数。 */
    val RECENTS_FLEXIBLE_METHOD = ROM.zoomRecentsMethod

    val RECENTS_FLEXIBLE_ARGS = ROM.zoomRecentsArgs

    /** `ActivityOptions#fromBundle` 认的窗口模式 key —— **点号**，与 `extra_window_mode` 不同。 */
    const val OPT_LAUNCH_WINDOWING_MODE = ZoomWindowWire.LAUNCH_WINDOWING_MODE_KEY

    /** `mZoomLaunchFlags` 在 options 里的 key。 */
    const val OPT_ZOOM_LAUNCH_FLAGS = ZoomWindowWire.ZOOM_LAUNCH_FLAGS_KEY

    /** `mZoomLaunchFlags = 2`（服务端 `setUserPositionInfo`）：展开的普通小窗，沿用上次的位置与尺寸。 */
    const val ZOOM_LAUNCH_FLAG_USER_POSITION = ZoomWindowWire.LAUNCH_FLAG_EXPANDED

    /**
     * `mZoomLaunchFlags = 32`（服务端 `fullToMini` → `getMiniFlexibleTaskInfo`）：
     * 收起的最小化窗（右上角一条）。取值见 `docs/features/zoom-window/api.md` §17.6.3 的尺寸档对照表。
     */
    const val ZOOM_LAUNCH_FLAG_FULL_TO_MINI = ZoomWindowWire.LAUNCH_FLAG_COLLAPSED

    /**
     * 起完等多久再核「有没有真变成小窗」+「窗口落在屏幕内」。
     *
     * 注意：**不能太早**（真机踩过）：收小窗那一下会先落一个**过渡帧**，约 600ms 后
     * 才定成最终几何。横屏 bilibili 实测：
     *
     * ```
     * +0ms    Rect(119, 730 - 1152, 1311)   scale=0.46116072   ← 过渡帧，1033×581，在屏幕内
     * +591ms  Rect(141, 266 - 1457, 1007)   scale=0.5875       ← 最终态，1316×741，右侧溢出
     * ```
     *
     * 按 350ms 去核会读到过渡帧，把「最后会溢出」的窗口报成「落在屏幕内」—— 又是一条假绿灯。
     */
    const val MINI_VERIFY_MS = 700L

    /**
     * 「等它进表」最多再等几轮（每轮 [MINI_VERIFY_MS]）。
     *
     *  判据是「整张表里有没有这个包的任务」（`MiniWindowLauncher.taskOfPackage` 读到 -1）——
     *  最近任务里没这个包，说明它还在冷启动，不是「起不来」。两轮（合计 ≈2.1s）够一个应用
     *  冷启动起界面；再多就是「真的不会成」了，继续等只是拖时间。
     *
     *  **判据必须扫整张表**：`getAllTopAppInfos()` 在小窗在场时同时有「小窗那份」与「全屏那份」两条，
     *  而按下那一刻最前面的往往是别的应用（比如模块自己的设置页）。只认第 0 项就会把「有任务、
     *  但不在最前面」误读成「还没有任务」（见 `docs/features/zoom-window/notes.md` 的「快捷方式以小窗打开」一节）。
     */
    const val SHORTCUT_VERIFY_RETRIES = 2

    /** `START_DELIVERED_TO_TOP`：intent 被交给栈顶那个活动消化，屏幕不会有任何变化。 */
    const val START_DELIVERED_TO_TOP = 3

    /** `START_SUCCESS` / `START_RESTART`：服务端真的把这一份起成（或重起成）了小窗。 */
    const val START_SUCCESS = 0
    const val START_RESTART = 2

    /** 上面那档时先回桌面，等桌面过渡铺开再起小窗（毫秒）。 */
    const val HOME_SETTLE_MS = 400L

    /**
     * 「最近任务」那张原始表（`OplusAppInfo` 列表）；取不到返回 `null`。
     *
     *  **两个调用点原来各写一遍同一条反射链**（前台应用判定 / 小窗那一族）：换 ROM 时一处改了
     *  另一处没改，表现就是「小窗说读得到前台、分叉却判不出」这类漂移 —— 只在特定机器上出现。
     *
     *  **这一层不打日志**：告警策略两边不一样（前台判定会被每个手势打到，必须只报一次；
     *  小窗那条频率低，每次一行就够），所以 `warn` 由调用方给，这里只负责反射与「哪一步断了」。
     */
    fun topAppInfos(
        loader: ClassLoader?,
        warn: (String) -> Unit,
    ): List<*>? {
        val cls =
            Reflect.findClass(loader, ZOOM_MANAGER) ?: run {
                warn("没有 $ZOOM_MANAGER，取不到最近任务表")
                return null
            }
        val manager =
            Reflect.callStatic(cls, "getInstance") ?: run {
                warn("$ZOOM_MANAGER#getInstance 返回 null，取不到最近任务表")
                return null
            }
        val method =
            Reflect.methodByNameAndArity(cls, TOP_APP_INFOS_METHOD, 0) ?: run {
                warn("$ZOOM_MANAGER 上没有 $TOP_APP_INFOS_METHOD/0")
                return null
            }
        return Reflect.call(manager, method) as? List<*>
    }

    /**
     * `OplusAppInfo` → 它的应用身份。
     *
     *  包名取 `topActivity`（`ComponentName` / `ComponentInfo` 两种形状都认），用户取同一项上的
     *  `userId`。任一字段读不到都返回 `null`：调用方据此不匹配，不能把未知用户猜成主用户。
     */
    fun appIdentityOf(info: Any?): AppIdentity? {
        val raw = info ?: return null
        val top = Reflect.fieldValue(raw, raw.javaClass, TOP_APP_ACTIVITY_FIELD) ?: return null
        val pkg = packageOf(top) ?: return null
        val userId = Reflect.fieldValue(raw, raw.javaClass, TOP_APP_USER_ID_FIELD) as? Int ?: return null
        return AppIdentity(pkg, userId)
    }

    /** `topActivity` 的包名 —— `ComponentName` 与 `ComponentInfo` 两种形状都认。 */
    fun packageOf(top: Any?): String? =
        when (top) {
            null -> {
                null
            }

            is ComponentName -> {
                top.packageName
            }

            else -> {
                Reflect.call(top, "getPackageName") as? String
                    ?: Reflect.fieldValue(top, top.javaClass, TOP_APP_PACKAGE_FIELD) as? String
            }
        }
}
