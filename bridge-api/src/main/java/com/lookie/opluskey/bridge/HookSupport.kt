package com.lookie.opluskey.bridge

import android.os.Binder
import com.highcapable.yukihookapi.hook.core.YukiHookCreator
import com.highcapable.yukihookapi.hook.core.api.priority.YukiHookPriority
import com.highcapable.yukihookapi.hook.param.HookChain
import com.highcapable.yukihookapi.hook.param.PackageParam
import com.lookie.opluskey.core.log.XLog
import java.lang.reflect.Executable
import java.lang.reflect.Member

/**
 * 以 **system_server 自己的身份**（uid 1000）执行 [block] —— 注入侧那几条系统服务调用共用这一份。
 *
 * ## 为什么需要换身份
 *
 *  这些反射调用跑在 AMS 的广播 / 按键回调里。整条链路若是从宿主进程的 Binder 事务进来的，
 *  `Binder.getCallingUid()` 拿到的是**宿主的 uid** —— 目标服务一旦按调用方判权限就抛
 *  `SecurityException`，表现是「通知中心 / 控制中心 / 电源菜单按了没反应」。
 *  换成本进程（system_server）的身份之后，目标看到的就是 uid 1000。
 *
 * ## 换完必须还原
 *
 *  `clearCallingIdentity` 改的是**当前线程**的调用方身份，不还原会把 system 身份泄漏给同一线程
 *  后面的调用 —— 那一段代码会以 1000 的身份去访问别人的东西。所以 [block] 用 `try/finally` 包着，
 *  抛异常也照样还原。
 *
 * ## 为什么收成一处
 *
 *  这段原来是 `StatusBarBridge` 与 `VoiceAssistBridge` 各自一份 private 实现，两份逐字相同 ——
 *  而「必须还原」这件事只写在各自的注释里。以后要改（比如加一层日志、或者改成按线程缓存 token），
 *  改一处漏一处就是身份泄漏。
 */
internal inline fun <T> asSystem(block: () -> T): T {
    val token = Binder.clearCallingIdentity()
    return try {
        block()
    } finally {
        Binder.restoreCallingIdentity(token)
    }
}

/** Hook 安装的统一收口，失败只记日志、逐项降级。 */
fun PackageParam.hookGuarded(
    origin: Executable?,
    hooker: (HookChain) -> Any?,
): YukiHookCreator.ChainMemberHooker.Handle? {
    if (origin == null) {
        XLog.w("Hook 目标为 null，本次跳过（调用方应已打过更具体的原因）")
        return null
    }
    return try {
        val member: Member = origin
        member
            .intercept(YukiHookPriority.DEFAULT) { hooker(this) }
            .onCallbackFailure { _, error ->
                XLog.w(
                    "Hook 回调失败（已跳过本次调用，后续调用继续）：" +
                        "${origin.declaringClass.name}#${origin.name}",
                    error,
                )
            }
    } catch (e: Throwable) {
        // Throwable 而非 Exception：框架侧失败有可能是 Error 系，一并吞掉只降级不扩散
        XLog.w("装 Hook 失败（已跳过，后续 Hook 继续）：${origin.declaringClass.name}#${origin.name}", e)
        null
    }
}
