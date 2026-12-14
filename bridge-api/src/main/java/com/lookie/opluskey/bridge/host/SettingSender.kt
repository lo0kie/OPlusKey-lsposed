package com.lookie.opluskey.bridge.host

import android.content.Context
import android.content.Intent
import com.lookie.opluskey.bridge.StatusBarBridge
import com.lookie.opluskey.core.log.XLog

/** 宿主进程那半边：把「切这个开关」装进状态栏通道（执行在 `system_server`，见 [com.lookie.opluskey.bridge.inject.SettingHandler]）。 */
internal object SettingSender {
    /** 宿主进程调：把「切这个开关」转给 system_server（与状态栏指令同一条广播通道）。 */
    fun send(
        context: Context,
        id: String,
        on: Boolean?,
    ) {
        try {
            val intent =
                Intent(StatusBarBridge.ACTION_STATUSBAR)
                    .setPackage(com.lookie.opluskey.core.model.HostApp.PACKAGE)
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                    .putExtra(StatusBarBridge.EXTRA_CMD, StatusBarBridge.CMD_SETTING)
                    .putExtra(StatusBarBridge.EXTRA_SETTING_ID, id)
            if (on != null) intent.putExtra(StatusBarBridge.EXTRA_SETTING_ON, on)
            context.sendBroadcast(intent)
        } catch (e: Throwable) {
            XLog.w("发系统开关广播失败：$id", e)
        }
    }
}
