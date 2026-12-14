package com.lookie.opluskey.bridge.host

import android.content.Context
import android.content.Intent
import com.lookie.opluskey.bridge.StatusBarBridge
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.HostApp

/** 宿主进程那半边：把「停这个包」转给 `system_server`（见 [com.lookie.opluskey.bridge.inject.ProcessHandler]）。 */
internal object ProcessSender {
    /**
     * 宿主进程调：请 `system_server` 停掉 [userId] 下的 [pkg]。
     *
     * @return 广播**发出去了**没有（`sendBroadcast` 抛 = false）。它**不表示有人接**：注入侧没装 /
     *   是老版本不认识这一条时这里照样是 true —— 那种情况只能靠注入侧的日志认。
     */
    fun send(
        context: Context,
        pkg: String,
        userId: Int,
    ): Boolean =
        try {
            context.sendBroadcast(
                Intent(StatusBarBridge.ACTION_STATUSBAR)
                    .setPackage(HostApp.PACKAGE)
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                    .putExtra(StatusBarBridge.EXTRA_CMD, StatusBarBridge.CMD_STOP_PACKAGE)
                    .putExtra(StatusBarBridge.EXTRA_STOP_PACKAGE, pkg)
                    .putExtra(StatusBarBridge.EXTRA_STOP_USER, userId),
            )
            true
        } catch (e: Throwable) {
            XLog.w("结束应用：广播发不出去（$pkg，user=$userId）", e)
            false
        }
}
