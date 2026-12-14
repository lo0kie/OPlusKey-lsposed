package com.lookie.opluskey.bridge

import android.content.Context
import android.content.Intent
import com.lookie.opluskey.bridge.host.ProcessSender
import com.lookie.opluskey.bridge.inject.ProcessHandler
import com.lookie.opluskey.core.ModuleInfo
import com.lookie.opluskey.core.model.HostApp

/**
 * 「结束应用」（`proc:stop:包名`）的执行侧 —— 宿主发一条广播，`system_server` 用自己的身份去停。
 *
 * ## 为什么不在宿主里停
 *
 *  宿主跑在 `platform_app` 域：别的应用的进程它既看不见也停不掉。`am force-stop` 这条命令对系统
 *  应用还不成立 —— 真机实测 `am force-stop com.android.systemui` **退出码 0**、那一行进程一动
 *  不动（见 `docs/runtime/app-control.md`）。
 *
 *  而模块本来就注入在 `system_server` 里 —— 那个身份（uid 1000）才停得动**任意**应用，系统应用与
 *  常驻应用一样，这正是这条通道比 `am force-stop`（含 Shizuku 那条 uid 2000 的路）强的地方。
 *
 * ## 为什么不需要 root
 *
 *  停应用要的是「能杀别人 uid 的进程」这一件事，`system_server` 本来就有；`su` 只是绕路去借同一个
 *  能力，还要多一份授权。`forceStopPackage` 是 AMS 自己的入口，`am` 走的也是它 —— 区别只在调用方
 *  是谁：`am` 是 uid 2000，`system_server` 是 uid 1000，后者才被当作「系统自己发起」。
 *
 * ## 判据是「这几个 pid 还在不在」
 *
 *  常驻应用被真杀掉之后系统会**立刻**把它重新拉起来（新 pid），所以「这个包没有进程了」不能当成功
 *  判据；这里看的是「我停的那一刻它有没有退出」。判据只落日志 —— 广播是单向的，宿主那一侧收不到
 *  结果，也不会假装收到（见 `ProcessAction`）。
 *
 *  分两半：宿主侧发（[ProcessSender]），`system_server` 里执行在 [ProcessHandler]。
 */
object ProcessBridge {
    /** 系统自己的包名（uid 1000 名下就是它）。 */
    private const val SYSTEM_PACKAGE = "android"

    /**
     * 这几样**停不得** —— 判据只有一条：停了等于把模块或系统自己弄死。
     *
     *  宿主与注入侧调**同一个函数**（[isForbidden]）：宿主那一侧是为了按一下就给出提示（不必等一条
     *  日志），注入侧是权威一道闸（广播的载荷不能当可信输入）。
     */
    private val FORBIDDEN =
        setOf(
            //  `system_server` 自己 —— 这一次执行就在它里面跑，停它等于整机重启
            SYSTEM_PACKAGE,
            //  宿主与设置页进程：模块的界面都在那儿（后一个是进程名 —— 停宿主时它一并没了，
            //  列在这里只是让「什么不该停」一眼看得全）
            HostApp.PACKAGE,
            HostApp.PAGE_PROCESS,
            //  模块自己（链路自检、日志页、Shizuku 执行服务都在这儿）
            ModuleInfo.PACKAGE,
        )

    /** 这个包是不是「停不得」的那几个之一。 */
    fun isForbidden(pkg: String): Boolean = pkg in FORBIDDEN

    /**
     * 宿主进程调：请 `system_server` 停掉 [userId] 下的 [pkg]（实现在 [ProcessSender]）。
     *
     * 包名动作固定传 `0`（主用户）；`proc:stop:foreground` 传前台任务所属用户。
     */
    fun send(
        context: Context,
        pkg: String,
        userId: Int,
    ): Boolean = ProcessSender.send(context, pkg, userId)

    /** 注入侧（`system_server`）调：从广播里取包名再核一次（实现在 [ProcessHandler]）。 */
    fun handle(
        intent: Intent,
        loader: ClassLoader?,
    ) = ProcessHandler.handle(intent, loader)
}
