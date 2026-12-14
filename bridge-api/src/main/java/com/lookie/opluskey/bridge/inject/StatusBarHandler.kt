package com.lookie.opluskey.bridge.inject

import android.content.Intent
import android.provider.AlarmClock
import com.lookie.opluskey.bridge.Framework
import com.lookie.opluskey.bridge.ProcessBridge
import com.lookie.opluskey.bridge.SettingBridge
import com.lookie.opluskey.bridge.StatusBarBridge.ACTION_STATUSBAR
import com.lookie.opluskey.bridge.StatusBarBridge.CMD_BRIGHTNESS
import com.lookie.opluskey.bridge.StatusBarBridge.CMD_CONTROL_CENTER
import com.lookie.opluskey.bridge.StatusBarBridge.CMD_NOTIFICATIONS
import com.lookie.opluskey.bridge.StatusBarBridge.CMD_POWER_MENU
import com.lookie.opluskey.bridge.StatusBarBridge.CMD_RECENTS
import com.lookie.opluskey.bridge.StatusBarBridge.CMD_SETTING
import com.lookie.opluskey.bridge.StatusBarBridge.CMD_STOP_PACKAGE
import com.lookie.opluskey.bridge.StatusBarBridge.CMD_TIMER
import com.lookie.opluskey.bridge.StatusBarBridge.CMD_VOICE_ASSIST
import com.lookie.opluskey.bridge.StatusBarBridge.EXTRA_BRIGHTNESS
import com.lookie.opluskey.bridge.StatusBarBridge.EXTRA_CMD
import com.lookie.opluskey.bridge.StatusBarBridge.EXTRA_TIMER_SECONDS
import com.lookie.opluskey.bridge.asSystem
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.reflect.Reflect
import java.lang.reflect.InvocationTargetException

/** 注入侧那半边：跑在 `system_server` 的 AMS 广播入口里。协议常量与宿主发的那一半在 [com.lookie.opluskey.bridge.StatusBarBridge]。 */
internal object StatusBarHandler {
    /**
     * 调用点在 AMS 广播入口的 hooker 里（热路径 + system_server），
     * 整体再包一层 catch：漏一个异常出去就是系统崩。
     *
     * @param loader system_server 的 ClassLoader（本机反射用；null 则只记日志不执行）
     */
    fun handle(
        intent: Intent,
        loader: ClassLoader?,
    ): Boolean {
        if (intent.action != ACTION_STATUSBAR) return false
        val cmd =
            try {
                intent.getStringExtra(EXTRA_CMD).orEmpty()
            } catch (e: Throwable) {
                XLog.w("读状态栏指令 extra 失败：${e.message}")
                ""
            }
        try {
            when (cmd) {
                CMD_NOTIFICATIONS -> {
                    toggleNotificationsLocal(loader)
                }

                CMD_CONTROL_CENTER -> {
                    expandControlCenterLocal(loader)
                }

                CMD_RECENTS -> {
                    toggleRecentsLocal(loader)
                }

                CMD_POWER_MENU -> {
                    showPowerMenuLocal(loader)
                }

                CMD_VOICE_ASSIST -> {
                    VoiceAssistBridge.start(loader)
                }

                CMD_SETTING -> {
                    SettingBridge.handle(intent, loader)
                }

                CMD_STOP_PACKAGE -> {
                    ProcessBridge.handle(intent, loader)
                }

                CMD_BRIGHTNESS -> {
                    BrightnessBridge.apply(loader, intent.getIntExtra(EXTRA_BRIGHTNESS, -1))
                }

                CMD_TIMER -> {
                    startTimerLocal(intent, loader)
                }

                else -> {
                    XLog.w("不认识的状态栏指令：$cmd")
                }
            }
        } catch (e: Throwable) {
            XLog.w("执行状态栏指令失败（忽略）：$cmd", e)
        }
        return true
    }

    /**
     * 在 system_server 里起一个倒计时 —— 时钟那条 `ACTION_SET_TIMER` + `EXTRA_SKIP_UI`。
     *
     *  为什么这一下必须在本机（见 [CMD_TIMER]）：宿主是普通应用 uid，不在前台时
     *  `startActivity` 会被后台起活动那道闸**静默丢掉**（不抛异常，所以我们那边看不出失败）。
     *  本机这一下是 system_server 自己在起，那道闸不适用。
     *
     *  载荷照 AOSP 标准写：`EXTRA_LENGTH` 是**秒**，`EXTRA_SKIP_UI = true` 让时钟别停在拨盘页
     *  —— 少了它，秒数填好却不走（用户口径「不是打开界面，我要的是开始计时」）。
     */
    private fun startTimerLocal(
        intent: Intent,
        loader: ClassLoader?,
    ) {
        val seconds = intent.getIntExtra(EXTRA_TIMER_SECONDS, -1)
        if (seconds <= 0) {
            XLog.w("倒计时：秒数没带过来（$seconds），跳过")
            return
        }
        val ctx =
            loader?.let { SystemContext.get(it) } ?: run {
                XLog.w("倒计时：还拿不到 system_server 的 Context，跳过")
                return
            }
        ctx.startActivity(
            Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        XLog.w("倒计时：已请 system_server 起 $seconds 秒的倒计时")
    }

    /**
     * 展开 / 收起通知中心 —— 调 `IStatusBarService.togglePanel()`。
     */
    private fun toggleNotificationsLocal(loader: ClassLoader?) {
        if (loader == null) {
            XLog.w("还没有 system_server 的 ClassLoader，通知中心跳过")
            return
        }
        try {
            val svc =
                Reflect
                    .findClass(loader, Framework.Calls.SERVICE_MANAGER)
                    ?.let { Reflect.callStatic(it, Framework.Calls.GET_SERVICE, Framework.Calls.SERVICE_STATUS_BAR) } ?: run {
                    XLog.w("拿不到 statusbar 服务对象，通知中心跳过")
                    return
                }
            val m =
                Reflect.methodByNameAndArity(svc.javaClass, Framework.Calls.TOGGLE_PANEL, 0) ?: run {
                    XLog.w("statusbar 服务（${svc.javaClass.name}）上没有 togglePanel()，通知中心跳过")
                    return
                }
            // 按 system_server 自己的身份去调：这条链路可能是从宿主进程的 Binder 事务进来的，
            //  带着宿主的 uid 一旦撞上权限检查就是 SecurityException（见 [asSystem]）。
            asSystem { Reflect.invokeOrThrow(svc, m) }
            XLog.w("已在本机调 IStatusBarService.togglePanel（notifications）")
        } catch (e: java.lang.reflect.InvocationTargetException) {
            // 服务端抛的异常包在 InvocationTargetException 里 —— 只打外层等于没打
            XLog.w(
                "togglePanel 被拒：${e.cause?.javaClass?.name}: ${e.cause?.message}",
            )
        } catch (e: Throwable) {
            XLog.w("调 togglePanel 失败：${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /**
     * 拉下控制中心（快捷设置那一块）。
     *
     * 注意：**候选表，不是照抄来的结论**：系统侧键动作表里没有 `control_center` 这一行，调用目标是本机试的。
     * 两条候选按「有没有权限闸门」排序：
     *  1. **经 `mBar`** 调 `IStatusBar.animateExpandSettingsPanel(String)` —— 这一层自己不做权限检查
     *     （上面 `togglePanel()` 能通也是同一个原因），真机已定死就是它，别删；
     *  2. `svc.expandSettingsPanel(...)` —— 服务那层，AOSP 在那里有 `enforceExpandStatusBar()`，只当兜底。
     * 两条都落空时把带 `Expand` / `Panel` 的方法名打进日志，照实测补下一轮候选。
     */
    private fun expandControlCenterLocal(loader: ClassLoader?) {
        if (loader == null) {
            XLog.w("还没有 system_server 的 ClassLoader，控制中心跳过")
            return
        }
        try {
            val svc =
                Reflect
                    .findClass(loader, Framework.Calls.SERVICE_MANAGER)
                    ?.let { Reflect.callStatic(it, Framework.Calls.GET_SERVICE, Framework.Calls.SERVICE_STATUS_BAR) } ?: run {
                    XLog.w("拿不到 statusbar 服务对象，控制中心跳过")
                    return
                }

            // —— 候选 1：mBar（SystemUI 的 IStatusBar），无权限闸门 ——
            val bar = Reflect.fieldValue(svc, svc.javaClass, Framework.Calls.FIELD_M_BAR)
            if (expandViaBar(bar)) return
            XLog.w(
                "控制中心候选 1 落空（mBar=${bar?.javaClass?.name ?: "取不到"}）；" +
                    "试候选 2（服务那层可能有 EXPAND_STATUS_BAR 闸门）",
            )

            // —— 候选 2：服务那一层 ——
            val byService =
                listOf(1, 0).firstNotNullOfOrNull { arity ->
                    Reflect.methodByNameAndArity(svc.javaClass, Framework.Calls.EXPAND_SETTINGS_PANEL, arity)
                }
            if (byService != null) {
                asSystem {
                    if (byService.parameterCount == 1) {
                        Reflect.invokeOrThrow(svc, byService, null)
                    } else {
                        Reflect.invokeOrThrow(svc, byService)
                    }
                }
                XLog.w("已在本机调 IStatusBarService.expandSettingsPanel/${byService.parameterCount}（控制中心）")
                return
            }

            // —— 全落空：把可用的名字打出来，下一轮照它补候选 ——
            XLog.w("控制中心两条候选全落空 —— 下面这份方法名清单就是下一轮的候选来源")
            dumpPanelMethods("statusbar 服务", svc.javaClass)
            bar?.let { dumpPanelMethods("mBar（${it.javaClass.name}）", it.javaClass) }
        } catch (e: java.lang.reflect.InvocationTargetException) {
            XLog.w(
                "控制中心被拒：${e.cause?.javaClass?.name}: ${e.cause?.message}",
            )
        } catch (e: Throwable) {
            XLog.w("拉控制中心失败：${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /**
     * 候选 1：直接调 SystemUI 的 `IStatusBar.animateExpandSettingsPanel`。
     *
     *  **异常自己收住**：漏到外层 catch 会把「试候选 2」整条截断（`InvocationTargetException`
     *  那条只记一句「被拒」就返回了），于是一条候选失败等于两条都没试。
     *
     * @return true = 已调通（调用方直接返回）
     */
    private fun expandViaBar(bar: Any?): Boolean {
        val b = bar ?: return false
        val m = Reflect.methodByNameAndArity(b.javaClass, Framework.Calls.ANIMATE_EXPAND_SETTINGS_PANEL, 1) ?: return false
        val ok = runCatching { asSystem { Reflect.invokeOrThrow(b, m, null) } }.isSuccess
        if (ok) {
            XLog.w("已在本机调 IStatusBar.animateExpandSettingsPanel（控制中心）")
        } else {
            XLog.w("控制中心候选 1 调不通，继续试候选 2")
        }
        return ok
    }

    /** 把所有带 `Expand` / `Panel` 的方法名 + 参数个数打进日志（上面那条兜底用的）。 */
    private fun dumpPanelMethods(
        where: String,
        cls: Class<*>,
    ) {
        try {
            val names =
                cls.methods
                    .filter { it.name.contains("Expand", ignoreCase = true) || it.name.contains("Panel", ignoreCase = true) }
                    .map { "${it.name}/${it.parameterCount}" }
                    .distinct()
            XLog.w("$where 上与面板有关的方法（${names.size} 个）：$names")
        } catch (e: Throwable) {
            XLog.w("列 $where 的方法失败：${e.javaClass.simpleName}")
        }
    }

    /**
     * 开 / 关最近任务 —— 走 `LocalServices.getService(StatusBarManagerInternal).toggleRecentApps()`。
     */
    private fun toggleRecentsLocal(loader: ClassLoader?) {
        if (loader == null) {
            XLog.w("还没有 system_server 的 ClassLoader，最近任务跳过")
            return
        }
        try {
            val internalCls =
                Reflect.findClass(
                    loader,
                    Framework.Calls.STATUS_BAR_INTERNAL,
                ) ?: run {
                    XLog.w("找不到 StatusBarManagerInternal，最近任务跳过")
                    return
                }
            val localServices =
                Reflect.findClass(loader, Framework.Calls.LOCAL_SERVICES)
                    ?: run {
                        XLog.w("找不到 LocalServices，最近任务跳过")
                        return
                    }
            val svc =
                Reflect.callStatic(localServices, Framework.Calls.GET_SERVICE, internalCls) ?: run {
                    XLog.w("LocalServices 里没有 StatusBarManagerInternal（statusbar 服务没起来？）")
                    return
                }
            val m =
                Reflect.methodByNameAndArity(svc.javaClass, Framework.Calls.TOGGLE_RECENT_APPS, 0) ?: run {
                    XLog.w("${svc.javaClass.name} 上没有 toggleRecentApps()，最近任务跳过")
                    return
                }
            //  **不能走 `Reflect.call`**：它把 invoke 的异常吞掉、返回 null，于是这一行「已调」
            //  在调用失败时照样打出来（最近任务没反应，日志却说调过了）。直接 invoke，
            //  成功才记账、失败落进下面的 catch。
            asSystem { Reflect.invokeOrThrow(svc, m) }
            XLog.w("已在本机调 StatusBarManagerInternal.toggleRecentApps（recents）")
        } catch (e: Throwable) {
            XLog.w("切换最近任务失败：${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /**
     * 弹系统电源菜单 —— 在 system_server 里调 `PhoneWindowManager.showGlobalActions()`。
     *
     * 不能走 `WindowManagerService.showGlobalActions()`：它先 `checkCallingPermission`，
     * 而 `ContextImpl.checkCallingPermission` 对同进程调用直接判 DENIED，必抛 SecurityException。
     * PWM 那层没有权限检查，只往自己的 handler 发一条消息，内部再懒建 `LegacyGlobalActions` 弹窗。
     */
    private fun showPowerMenuLocal(loader: ClassLoader?) {
        if (loader == null) {
            XLog.w("还没有 system_server 的 ClassLoader，电源菜单跳过")
            return
        }
        try {
            // 服务注册进去的就是 WindowManagerService 实例本身（不是代理），可以直接读它的字段
            val wms =
                Reflect
                    .findClass(loader, Framework.Calls.SERVICE_MANAGER)
                    ?.let { Reflect.callStatic(it, Framework.Calls.GET_SERVICE, Framework.Calls.SERVICE_WINDOW) } ?: run {
                    XLog.w("拿不到 window 服务对象，电源菜单跳过")
                    return
                }
            val policy =
                Reflect.fieldValue(wms, wms.javaClass, Framework.Calls.FIELD_M_POLICY) ?: run {
                    XLog.w("window 服务（${wms.javaClass.name}）上没有 mPolicy 字段，电源菜单跳过")
                    return
                }
            val m =
                Reflect.methodByNameAndArity(policy.javaClass, Framework.Calls.SHOW_GLOBAL_ACTIONS, 0) ?: run {
                    XLog.w("${policy.javaClass.name} 上没有 showGlobalActions()，电源菜单跳过")
                    return
                }
            asSystem { Reflect.invokeOrThrow(policy, m) }
            XLog.w("已在本机调 PhoneWindowManager.showGlobalActions（电源菜单）")
        } catch (e: java.lang.reflect.InvocationTargetException) {
            // 服务端抛的异常包在 InvocationTargetException 里 —— 只打外层等于没打
            XLog.w("showGlobalActions 被拒：${e.cause?.javaClass?.name}: ${e.cause?.message}")
        } catch (e: Throwable) {
            XLog.w("弹电源菜单失败：${e.javaClass.simpleName}: ${e.message}")
        }
    }
}
