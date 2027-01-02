package com.lookie.opluskey.bridge.host

import android.content.Context
import android.content.Intent
import com.lookie.opluskey.bridge.FlexibleWindowBridge.ACTION
import com.lookie.opluskey.bridge.FlexibleWindowBridge.CMD_MINI_ANIM
import com.lookie.opluskey.bridge.FlexibleWindowBridge.EXTRA_CMD
import com.lookie.opluskey.bridge.FlexibleWindowBridge.EXTRA_DURATION
import com.lookie.opluskey.bridge.FlexibleWindowBridge.EXTRA_FINISH_ALPHA
import com.lookie.opluskey.bridge.FlexibleWindowBridge.EXTRA_FINISH_BOTTOM
import com.lookie.opluskey.bridge.FlexibleWindowBridge.EXTRA_FINISH_LEFT
import com.lookie.opluskey.bridge.FlexibleWindowBridge.EXTRA_FINISH_RIGHT
import com.lookie.opluskey.bridge.FlexibleWindowBridge.EXTRA_FINISH_SCALE
import com.lookie.opluskey.bridge.FlexibleWindowBridge.EXTRA_FINISH_TOP
import com.lookie.opluskey.bridge.FlexibleWindowBridge.EXTRA_START_ALPHA
import com.lookie.opluskey.bridge.FlexibleWindowBridge.EXTRA_START_BOTTOM
import com.lookie.opluskey.bridge.FlexibleWindowBridge.EXTRA_START_LEFT
import com.lookie.opluskey.bridge.FlexibleWindowBridge.EXTRA_START_RIGHT
import com.lookie.opluskey.bridge.FlexibleWindowBridge.EXTRA_START_SCALE
import com.lookie.opluskey.bridge.FlexibleWindowBridge.EXTRA_START_TOP
import com.lookie.opluskey.bridge.FlexibleWindowBridge.EXTRA_TASK_ID
import com.lookie.opluskey.bridge.FlexibleWindowBridge.MiniAnimParams
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.HostApp

/** 宿主进程那半边：只把动画参数装进广播（执行在 `system_server`，见 [com.lookie.opluskey.bridge.inject.FlexibleWindowHandler]）。 */
internal object FlexibleWindowSender {
    /** 宿主进程调：让注入侧用框架自己的动画器把任务从「全屏外观」缩到「小窗外观」。 */
    fun sendMiniAnim(
        context: Context,
        taskId: Int,
        p: MiniAnimParams,
    ) {
        try {
            val intent =
                Intent(ACTION)
                    .setPackage(HostApp.PACKAGE)
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                    .putExtra(EXTRA_CMD, CMD_MINI_ANIM)
                    .putExtra(EXTRA_TASK_ID, taskId)
                    .putExtra(EXTRA_START_LEFT, p.startRect.left)
                    .putExtra(EXTRA_START_TOP, p.startRect.top)
                    .putExtra(EXTRA_START_RIGHT, p.startRect.right)
                    .putExtra(EXTRA_START_BOTTOM, p.startRect.bottom)
                    .putExtra(EXTRA_FINISH_LEFT, p.finishRect.left)
                    .putExtra(EXTRA_FINISH_TOP, p.finishRect.top)
                    .putExtra(EXTRA_FINISH_RIGHT, p.finishRect.right)
                    .putExtra(EXTRA_FINISH_BOTTOM, p.finishRect.bottom)
                    .putExtra(EXTRA_START_SCALE, p.startScale)
                    .putExtra(EXTRA_FINISH_SCALE, p.finishScale)
                    .putExtra(EXTRA_START_ALPHA, p.startAlpha)
                    .putExtra(EXTRA_FINISH_ALPHA, p.finishAlpha)
                    .putExtra(EXTRA_DURATION, p.durationMs)
            context.sendBroadcast(intent)
            XLog.w(
                "flexible:$CMD_MINI_ANIM(#$taskId) 已转给 system_server" +
                    "（start=${p.startRect}@${p.startScale}a${p.startAlpha}" +
                    " → finish=${p.finishRect}@${p.finishScale}a${p.finishAlpha}）",
            )
        } catch (e: Throwable) {
            XLog.w("发 flexible 广播失败：$CMD_MINI_ANIM", e)
        }
    }
}
