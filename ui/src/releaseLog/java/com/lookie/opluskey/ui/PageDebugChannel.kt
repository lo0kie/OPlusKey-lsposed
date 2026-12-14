package com.lookie.opluskey.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * releaseLog 源集：与 release 相同 —— 带日志的发布形态也不注册调试接收器。
 */
object PageDebugChannel {
    @Suppress("FunctionOnlyReturningConstant", "UnusedParameter")
    fun register(
        context: Context,
        onCommand: (Intent) -> Unit,
    ): BroadcastReceiver? = null
}
