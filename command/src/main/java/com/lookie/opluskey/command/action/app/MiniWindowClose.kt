package com.lookie.opluskey.command.action.app

import android.os.Bundle
import com.lookie.opluskey.command.action.app.MiniWindowFacts.FLEXIBLE_APP_MANAGER
import com.lookie.opluskey.command.action.app.MiniWindowFacts.FLEXIBLE_CLOSE_EVENT
import com.lookie.opluskey.command.action.app.MiniWindowFacts.FLEXIBLE_NOTIFY_METHOD
import com.lookie.opluskey.command.action.app.MiniWindowFacts.NOTIFY_EVENT_ASYNC
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.reflect.Reflect

/**
 * 关闭当前所有小窗。
 *
 * 先按宿主的小窗任务表枚举全部任务，再对每一个 taskId 调应用侧
 * `FlexibleWindowManager#notifyFlexibleTaskEvent(taskId, 2003, Bundle)`。
 * ColorOS 17 同时允许两个小窗，所以这里不能只取第 0 项或只取当前前台那一份；
 * 枚举出几个就逐个发几条关闭请求，重复 taskId 只发一次。
 */
internal fun MiniWindowLauncher.closeAllMiniWindows() {
    val taskIds = miniWindowTaskIds()
    if (taskIds.isEmpty()) {
        XLog.w("关闭小窗：当前没有小窗任务")
        return
    }
    val cls =
        Reflect.findClass(javaClass.classLoader, FLEXIBLE_APP_MANAGER) ?: run {
            XLog.w("关闭小窗：找不到 $FLEXIBLE_APP_MANAGER")
            return
        }
    val manager =
        Reflect.callStatic(cls, "getInstance") ?: run {
            XLog.w("关闭小窗：$FLEXIBLE_APP_MANAGER.getInstance() 返回空")
            return
        }
    val method =
        Reflect.method(
            cls,
            FLEXIBLE_NOTIFY_METHOD,
            java.lang.Integer.TYPE,
            java.lang.Integer.TYPE,
            Bundle::class.java,
        ) ?: run {
            XLog.w("关闭小窗：$FLEXIBLE_APP_MANAGER 上没有 $FLEXIBLE_NOTIFY_METHOD(int, int, Bundle)")
            return
        }
    var sent = 0
    taskIds.forEach { taskId ->
        val event =
            Bundle().apply {
                putBoolean(NOTIFY_EVENT_ASYNC, true)
            }
        when (val result = Reflect.invoke(manager, method, taskId, FLEXIBLE_CLOSE_EVENT, event)) {
            is Reflect.InvokeResult.Ok -> {
                sent++
                XLog.w("关闭小窗：已请求关闭任务 #$taskId")
            }

            is Reflect.InvokeResult.Failed -> {
                XLog.w("关闭小窗：任务 #$taskId 的关闭请求失败", result.error)
            }
        }
    }
    XLog.w("关闭小窗：已发出 $sent/${taskIds.size} 条关闭请求（任务 $taskIds）")
}
