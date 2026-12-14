package com.lookie.opluskey.bridge.host

import android.content.Context
import android.content.Intent
import com.lookie.opluskey.bridge.StatusBarBridge.ACTION_STATUSBAR
import com.lookie.opluskey.bridge.StatusBarBridge.CMD_BRIGHTNESS
import com.lookie.opluskey.bridge.StatusBarBridge.CMD_TIMER
import com.lookie.opluskey.bridge.StatusBarBridge.EXTRA_BRIGHTNESS
import com.lookie.opluskey.bridge.StatusBarBridge.EXTRA_CMD
import com.lookie.opluskey.bridge.StatusBarBridge.EXTRA_TIMER_SECONDS
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.HostApp

/** 宿主进程那半边：只把指令装进限定包名的广播，执行在 `system_server`（见 [com.lookie.opluskey.bridge.inject.StatusBarHandler]）。 */
internal object StatusBarSender {
    /**
     * 宿主进程调：把一条状态栏指令转给注入侧执行。
     *
     * 必须 `setPackage(宿主包名)`：指定包名的广播不算隐式广播，不会被「隐式广播限制」拦掉，
     * 也只有宿主进程里注册的接收器能收到。
     * 任何失败只记日志 —— 最坏是「这一下没反应」，不能影响宿主进程。
     */
    fun send(
        context: Context,
        cmd: String,
    ) {
        try {
            context.sendBroadcast(
                Intent(ACTION_STATUSBAR)
                    .setPackage(HostApp.PACKAGE)
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                    .putExtra(EXTRA_CMD, cmd),
            )
            //  只陈述「请求发出去了」：注入侧没装 Hook、方法签名对不上时这一下不会发生，
            //  这里看不到执行结果（不伪造能力，见 AGENTS 五、4）。
            XLog.w("statusbar:$cmd 请求已发出（执行结果由注入侧决定）")
        } catch (e: Throwable) {
            XLog.w("发 statusbar 广播失败：$cmd", e)
        }
    }

    /**
     * 宿主进程调：把这块屏的背光推到 [raw]（raw 尺度，本机 `2..4095`）。
     *
     *  与 [send] 同一个通道、同一个接收器，区别只是带一个数值。写库**不在这里**，所以这条指令
     *  失败最多是「控制中心没跟着刷新」，亮度本身仍按宿主写下的值生效。
     */
    fun sendBrightness(
        context: Context,
        raw: Int,
    ) {
        try {
            context.sendBroadcast(
                Intent(ACTION_STATUSBAR)
                    .setPackage(HostApp.PACKAGE)
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                    .putExtra(EXTRA_CMD, CMD_BRIGHTNESS)
                    .putExtra(EXTRA_BRIGHTNESS, raw),
            )
            XLog.w("brightness:$raw 已转给 system_server 推背光")
        } catch (e: Throwable) {
            XLog.w("发 brightness 广播失败：$raw", e)
        }
    }

    /**
     * 宿主进程调：请 system_server 起一个 [seconds] 秒的倒计时。
     *
     *  与 [send] 同一个通道、同一个接收器，区别是带一个数值。为什么不在宿主里直接
     *  `startActivity`：那一下会被**后台起活动**静默丢掉（见 [CMD_TIMER] 的注释）。
     *
     *  @return 广播**发出去了**没有（`sendBroadcast` 抛 = false）。它**不表示有人接**：
     *   注入侧没装 / 是老版本不认识这一条时，这里照样是 true —— 那种情况只能靠注入侧的日志认。
     *   调用方要按「false 就得自己兜底」处理，别把 true 当成「倒计时已经跑起来了」。
     */
    fun sendTimer(
        context: Context,
        seconds: Int,
    ): Boolean =
        try {
            context.sendBroadcast(
                Intent(ACTION_STATUSBAR)
                    .setPackage(HostApp.PACKAGE)
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                    .putExtra(EXTRA_CMD, CMD_TIMER)
                    .putExtra(EXTRA_TIMER_SECONDS, seconds),
            )
            XLog.w("timer:$seconds 已转给 system_server 起倒计时")
            true
        } catch (e: Throwable) {
            XLog.w("发 timer 广播失败：$seconds", e)
            false
        }
}
