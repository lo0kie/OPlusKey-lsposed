package com.lookie.opluskey.bridge.inject

import android.content.Intent
import android.os.Process
import com.lookie.opluskey.bridge.ProcessBridge.isForbidden
import com.lookie.opluskey.bridge.ServiceCalls
import com.lookie.opluskey.bridge.StatusBarBridge
import com.lookie.opluskey.bridge.asSystem
import com.lookie.opluskey.core.log.XLog
import java.io.File

/** 注入侧那半边：广播落地后在本机把包停掉；「停不得」的判据与宿主共用 [com.lookie.opluskey.bridge.ProcessBridge.isForbidden]。 */
internal object ProcessHandler {
    /**
     * 注入侧（`system_server`）调：从广播里取包名与用户，再核一次该不该停。
     *
     *  跑在 `KeyHooks` 的 `worker` 线程上（不是 AMS 的广播线程），所以下面那次停人可以就地阻塞。
     *
     * @param loader `system_server` 的 ClassLoader（取 AMS 用）；null 时只记日志
     */
    fun handle(
        intent: Intent,
        loader: ClassLoader?,
    ) {
        val pkg =
            try {
                intent.getStringExtra(StatusBarBridge.EXTRA_STOP_PACKAGE).orEmpty()
            } catch (e: Throwable) {
                XLog.w("结束应用：读包名失败：${e.message}")
                ""
            }
        if (pkg.isEmpty()) {
            XLog.w("结束应用：广播没带包名，跳过")
            return
        }
        val userId =
            try {
                intent.getIntExtra(StatusBarBridge.EXTRA_STOP_USER, USER_SYSTEM)
            } catch (e: Throwable) {
                XLog.w("结束应用：读目标用户失败：${e.message}")
                return
            }
        if (userId < 0) {
            XLog.w("结束应用：目标用户无效（$pkg，user=$userId），跳过")
            return
        }
        if (isForbidden(pkg)) {
            //  说清是「拒绝」而不是「没停成」：这一行不是故障，是挑错了应用
            XLog.w("结束应用：$pkg 是本模块 / 系统自身，拒绝执行")
            return
        }
        if (loader == null) {
            XLog.w("结束应用：还没有 system_server 的 ClassLoader，$pkg 没停")
            return
        }
        stop(loader, pkg, userId)
    }

    /**
     * 真去停：调 AMS 的 `forceStopPackage(包名, userId)`。
     *
     * ## 为什么先清调用方身份
     *
     *  这条链路是从宿主的广播进来的，`Binder.getCallingUid()` 在那条事务里是**宿主的 uid** ——
     *  AMS 那一层按调用方判 `FORCE_STOP_PACKAGES` 与「是不是系统自己发起」（后者决定它肯不肯停
     *  系统应用）。换成本进程身份之后，两样才是 uid 1000 该有的样子（与 `StatusBarBridge` 同一口径，
     *  见 [asSystem]）。
     *
     * ## 按用户停
     *
     *  同一个包在主用户与分身用户里各有一份，进程名完全相同。`forceStopPackage` 的第二个参数
     *  就是目标用户；后面的补刀也必须按 `/proc/<pid>/status` 的 UID 再筛一次，否则 `/proc`
     *  按进程名扫会把另一个用户的同包进程一起杀掉。
     *
     * ## 为什么还要自己补一刀
     *
     *  `forceStopPackage` 对**普通应用**就够（真机：微信被杀，`OPM` 记了一条 `FORCE STOP` 的
     *  `handleAppExit`）。但它对**常驻应用**不落地：`com.android.systemui` 的 `pkgFlags` 带
     *  `PERSISTENT`，真机上 AMS 已经打印 `Force stopping com.android.systemui … (system)`、进程却
     *  一动没动 —— 判据是「那几个 pid 还在不在」，所以这一档必须再补一刀。
     *
     *  补的这一刀就是 AMS 自己收进程用的那个 syscall（[Process.killProcess] → `kill(pid, SIGKILL)`）：
     *  `system_server` 的 `CapEff` 带 `CAP_KILL`，杀别的 uid 与它平时干的事没有区别。
     *  **先按名字与用户复核再杀**：`/proc/<pid>/cmdline` 现在是本包（或本包子进程）、
     *  `/proc/<pid>/status` 的用户也匹配才动手 —— pid 会被回收再分配给别的进程，拿着旧清单直接杀
     *  就是杀无关进程。
     */
    private fun stop(
        loader: ClassLoader,
        pkg: String,
        userId: Int,
    ) {
        val ams =
            ServiceCalls.service(loader, SERVICE_ACTIVITY, IFACE_ACTIVITY_MANAGER) ?: run {
                XLog.w("结束应用：取不到 activity 服务，$pkg（user=$userId）没停")
                return
            }
        //  两代签名都试（新版本在前）：这一层只按「名字 + 参数个数」匹配，命不中就退下一个候选
        val called =
            asSystem {
                if (userId == USER_SYSTEM) {
                    ServiceCalls.call(ams, METHOD_FORCE_STOP, listOf(pkg, userId), listOf(pkg))
                } else {
                    //  单参版本只作用于调用方当前用户，分身不能退到它 —— 那会停错主用户。
                    ServiceCalls.call(ams, METHOD_FORCE_STOP, listOf(pkg, userId))
                }
            }
        if (called == null) {
            XLog.w("结束应用：$pkg（user=$userId）没停成 —— activity 服务拒了（上一行是原因）")
            return
        }
        var left: List<Int> =
            pidsOf(pkg, userId) ?: run {
                XLog.w("结束应用：$pkg（user=$userId）进程表读不到，不做补刀（避免误杀）")
                return
            }
        if (left.isEmpty()) {
            XLog.w("结束应用：$pkg（user=$userId）已停（系统那一刀就够了）")
            return
        }
        var killed = 0
        repeat(MAX_KILL_ROUNDS) {
            killed += killAll(pkg, userId, left)
            val still: List<Int> =
                pidsOf(pkg, userId) ?: run {
                    XLog.w("结束应用：$pkg（user=$userId）进程表读不到，停止补刀（已杀 $killed 个）")
                    return
                }
            if (still.isEmpty()) {
                XLog.w("结束应用：$pkg（user=$userId）已停（系统下发了 ${left.size} 个，补刀杀掉 $killed 个）")
                return
            }
            if (still == left) {
                XLog.w(
                    "结束应用：$pkg（user=$userId）还有 ${still.size} 个进程（$still）—— 补刀杀了 $killed 个，" +
                        "剩下的要么没杀掉（上一行有原因），要么已被系统重新拉起",
                )
                return
            }
            XLog.w("结束应用：$pkg（user=$userId）进程表在补刀期间变了（${left.size} → ${still.size}），复核后再补一轮")
            left = still
        }
        XLog.w("结束应用：$pkg（user=$userId）补刀 $MAX_KILL_ROUNDS 轮后进程表仍在变，停止避免无限循环（已杀 $killed 个）")
    }

    /**
     * 逐个 `SIGKILL`；跳过本进程（杀它等于把 `system_server` 弄死）。
     *
     * @return 真正发出去了几个
     */
    private fun killAll(
        pkg: String,
        userId: Int,
        pids: List<Int>,
    ): Int =
        pids.count { pid ->
            if (pid == Process.myPid()) {
                XLog.w("结束应用：跳过本进程 pid=$pid（那是 system_server 自己）")
                false
            } else if (!belongsTo(pid, pkg, userId)) {
                XLog.w("结束应用：pid=$pid 已不属于 $pkg（user=$userId），跳过")
                false
            } else {
                runCatching { Process.killProcess(pid) }
                    .onFailure { XLog.w("结束应用：kill pid=$pid 失败：${it.javaClass.simpleName}: ${it.message}") }
                    .isSuccess
            }
        }

    /** [pkg] 在 [userId] 下现在还有哪几个 pid（进程名等于包名，或以 `包名:` 开头 —— 子进程一并算）。 */
    private fun pidsOf(
        pkg: String,
        userId: Int,
    ): List<Int>? {
        val entries =
            runCatching { File(PROC).list() }.getOrNull()
                ?: run {
                    XLog.w("结束应用：读 $PROC 失败，无法核对 $pkg（user=$userId）的进程")
                    return null
                }
        return entries.mapNotNull { it.toIntOrNull() }.filter { belongsTo(it, pkg, userId) }
    }

    /**
     * 这个 pid 是不是 [userId] 下 [pkg] 的进程。
     *
     *  读 `/proc/<pid>/cmdline` 核进程名，再读 `/proc/<pid>/status` 的 Uid 核用户：多开不是
     *  同用户第二份包，而是另一个 Android 用户，进程名完全相同，只按名字会把主应用与分身一起停。
     *  任一文件读不到（进程已退出 / 内核刚收尸）都算「不是」—— 那正是「已经停干净」这一支
     *  要的结论。
     */
    private fun belongsTo(
        pid: Int,
        pkg: String,
        userId: Int,
    ): Boolean {
        val name =
            runCatching { File("$PROC/$pid/cmdline").readText().trim('\u0000') }
                .getOrNull() ?: return false
        if (name != pkg && !name.startsWith("$pkg:")) return false
        val uid =
            uidOf(pid) ?: run {
                XLog.w("结束应用：pid=$pid 读不到 UID，无法确认属于 $pkg（user=$userId），不补刀")
                return false
            }
        return uid / UID_PER_USER == userId
    }

    /** `/proc/<pid>/status` 里 `Uid:` 行的首个值（real uid）；读不到返回 `null`。 */
    private fun uidOf(pid: Int): Int? {
        val lines = runCatching { File("$PROC/$pid/status").readLines() }.getOrNull() ?: return null
        val line = lines.firstOrNull { it.startsWith("Uid:") } ?: return null
        return line
            .substringAfter("Uid:")
            .trim()
            .split(' ', '\t')
            .firstOrNull { it.isNotEmpty() }
            ?.toIntOrNull()
    }

    /** AMS 在 `ServiceManager` 里登记的名字。 */
    private const val SERVICE_ACTIVITY = "activity"

    /** AMS 那一层 AIDL 接口的全名 —— 本地服务对象要拿它过一遍 `asInterface`。 */
    private const val IFACE_ACTIVITY_MANAGER = "android.app.IActivityManager"

    /** 停一个应用的那个方法（`am force-stop` 走的也是它）。 */
    private const val METHOD_FORCE_STOP = "forceStopPackage"

    /** 主用户；也是旧宿主不带 [StatusBarBridge.EXTRA_STOP_USER] 时的兼容值。 */
    private const val USER_SYSTEM = 0

    /** Android 的 uid = `userId * 100000 + appId`；分身与主用户靠这一段区分。 */
    private const val UID_PER_USER = 100_000

    /** 补刀最多三轮：进程表持续变化的极端情况下也不能在 system_server 里无限循环。 */
    private const val MAX_KILL_ROUNDS = 3

    /** 进程表的根。 */
    private const val PROC = "/proc"
}
