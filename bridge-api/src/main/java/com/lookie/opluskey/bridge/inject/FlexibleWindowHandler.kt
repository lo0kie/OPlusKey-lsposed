package com.lookie.opluskey.bridge.inject

import android.content.Intent
import com.lookie.opluskey.bridge.FlexibleWindowBridge
import com.lookie.opluskey.bridge.FlexibleWindowBridge.ACTION
import com.lookie.opluskey.bridge.FlexibleWindowBridge.CMD_MINI
import com.lookie.opluskey.bridge.FlexibleWindowBridge.CMD_MINI_ANIM
import com.lookie.opluskey.bridge.FlexibleWindowBridge.EXPANDED_SCALE
import com.lookie.opluskey.bridge.FlexibleWindowBridge.EXTRA_CMD
import com.lookie.opluskey.bridge.FlexibleWindowBridge.EXTRA_SCALE
import com.lookie.opluskey.bridge.FlexibleWindowBridge.EXTRA_TASK_ID
import com.lookie.opluskey.bridge.FlexibleWindowBridge.readBounds
import com.lookie.opluskey.core.log.XLog

/** 注入侧那半边：跑在 `system_server` 的 AMS 广播入口里；指令名与落点常量在 [com.lookie.opluskey.bridge.FlexibleWindowBridge]。 */
internal object FlexibleWindowHandler {
    /**
     * 调用点在 AMS 广播入口的 hooker 里（热路径 + system_server），整体再包一层 catch：
     * 漏一个异常出去就是系统崩。
     *
     * @param loader system_server 的 ClassLoader（本机反射用；null 则只记日志不执行）
     */
    fun handle(
        intent: Intent,
        loader: ClassLoader?,
    ): Boolean {
        if (intent.action != ACTION) return false
        val cmd =
            try {
                intent.getStringExtra(EXTRA_CMD).orEmpty()
            } catch (e: Throwable) {
                XLog.w("读小窗指令 extra 失败：${e.message}")
                ""
            }
        val taskId =
            try {
                intent.getIntExtra(EXTRA_TASK_ID, -1)
            } catch (e: Throwable) {
                -1
            }
        // 落点几何随指令一起来（宿主侧下发）。读不到就走注入侧的兜底默认值 ——
        // 这样「宿主是新版、注入侧是旧版」时也不会退化成没有几何。
        val bounds = readBounds(intent)
        val scale =
            try {
                if (intent.hasExtra(EXTRA_SCALE)) intent.getFloatExtra(EXTRA_SCALE, EXPANDED_SCALE) else null
            } catch (e: Throwable) {
                null
            }
        try {
            when (cmd) {
                CMD_MINI -> FlexibleWindowBridge.switchToMiniLocal(loader, taskId, bounds, scale)
                CMD_MINI_ANIM -> FlexibleWindowBridge.miniAnimLocal(loader, taskId, intent)
                else -> XLog.w("不认识的小窗指令：$cmd")
            }
        } catch (e: Throwable) {
            XLog.w("执行小窗指令失败（忽略）：$cmd", e)
        }
        return true
    }
}
