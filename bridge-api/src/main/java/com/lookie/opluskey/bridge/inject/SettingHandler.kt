package com.lookie.opluskey.bridge.inject

import android.content.Intent
import com.lookie.opluskey.bridge.StatusBarBridge
import com.lookie.opluskey.bridge.asSystem
import com.lookie.opluskey.core.log.XLog

/** 注入侧那半边：广播落地后在 `system_server` 里切开关。 */
internal object SettingHandler {
    /** 注入侧（system_server）调：从广播里取 id 与目标值，交给 [SettingCalls]。 */
    fun handle(
        intent: Intent,
        loader: ClassLoader?,
    ) {
        val id =
            try {
                intent.getStringExtra(StatusBarBridge.EXTRA_SETTING_ID).orEmpty()
            } catch (e: Throwable) {
                XLog.w("读系统开关 id 失败：${e.message}")
                ""
            }
        if (id.isEmpty()) return
        // 没有 `setting_on` = 「由你自己读当前状态」（目前只有自动旋转走这条）
        val on =
            if (intent.hasExtra(StatusBarBridge.EXTRA_SETTING_ON)) {
                intent.getBooleanExtra(StatusBarBridge.EXTRA_SETTING_ON, false)
            } else {
                null
            }
        apply(loader, id, on)
    }

    /** 真正执行：切一下 [id]。会话身份在系统进程里跑，先清掉调用方身份再调。 */
    fun apply(
        loader: ClassLoader?,
        id: String,
        on: Boolean?,
    ) {
        if (loader == null) {
            XLog.w("系统开关 $id：还没有 system_server 的 ClassLoader，跳过")
            return
        }
        val ok =
            asSystem {
                try {
                    SettingCalls.run(loader, id, on)
                } catch (e: Throwable) {
                    XLog.w("系统开关 $id 执行失败：${e.javaClass.simpleName}: ${e.message}")
                    false
                }
            }
        if (ok) {
            XLog.w("系统开关 $id → ${on?.let { if (it) "开" else "关" } ?: "取反"}")
        } else {
            XLog.w("系统开关 $id：没命中（这个 ROM 的方法名 / 签名与候选都对不上）")
        }
    }
}
