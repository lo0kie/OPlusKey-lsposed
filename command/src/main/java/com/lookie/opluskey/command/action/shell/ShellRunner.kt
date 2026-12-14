package com.lookie.opluskey.command.action.shell

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.lookie.opluskey.command.CommandFailure
import com.lookie.opluskey.command.CommandPlatform
import com.lookie.opluskey.command.platform.AppClonePackages
import com.lookie.opluskey.command.shizuku.ShizukuExec
import com.lookie.opluskey.command.shizuku.ShizukuShellService
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.Action
import com.lookie.opluskey.core.model.AppIdentity
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** 执行一条 shell 命令（`shell:` 动作）。 */
internal object ShellRunner {
    /**
     * 跑一条命令。
     *
     * 起进程用哪个解释器见 [startProcess] —— 只试**这一个**（`su` 或 `sh`），不降级；
     * 调用方可以按**每条命令自己的开关**要求「只用 `sh`」（[preferRoot] = false）。
     *
     * 本函数**立刻返回**：占坑、起进程、等结束全在 [runnerPool] 上做（理由见 [execBlocking]）。
     *
     * @param onFailure 失败回调（后台线程里调 —— 实现方自己负责切线程）。
     *   两类时机：`ProcessBuilder.start()` 直接失败；子进程退出码非 0；等待超时。
     * @param preferRoot false ⇒ **只试 `sh`**，不再申请 root（命令库里「以 root 执行」关掉的那一档）。
     *   注意这台机器的宿主域没有 `/system/bin/sh` 的执行权，关掉之后多数命令会起不来 ——
     *   那是用户的选择，失败按「这条命令没开『以 root 执行』」报（见 [classifyFailure]）；
     *   只有**勾了** root 却起不了 `su` 时才报「root 要授给宿主」（[CommandFailure.SHELL_NO_ROOT]）。
     * @param onLine 每一行标准输出的回调（**后台线程**）。只在「要把输出拿回来给界面看」的
     *   调用点传（此刻是进程控制页读 `ps` 那一条）；动作执行那一族不传 —— 它们的输出只进日志。
     *
     * ## 为什么参数到 6 个（`@Suppress("LongParameterList")`）
     *
     *  这六样是**平级的执行参数**：命令本身、三种回执、是否走 root、跑完之后做什么；
     *  而 `onLine` / `onDone` 只有个别调用点给。收成 options 对象的话，二十多个调用点都要多包
     *  一层壳，读起来反而更绕（与 `PageSheet` 那张 6 参的同一档理由）。
     */
    fun exec(
        command: String,
        onFailure: (CommandFailure) -> Unit = {},
        preferRoot: Boolean = true,
        onLine: ((String) -> Unit)? = null,
        /**
         * 这一条**跑完之后**做什么（成功失败都调，跑在池线程上）。
         *
         *  给「必须排在写盘之后」的收尾用：`exec` 是排队的、立刻返回，调用方紧接着做的那一步
         *  读到的还是旧值（见 `BrightnessAction` 的刷新口令）。
         */
        onDone: (() -> Unit)? = null,
        /**
         * 走 Shizuku 时用的宿主 Context（`null` = 不是那一路）。
         *
         *  只有 Shizuku 通道需要它：那一路要先在**本进程**把 binder 弄到手（Sui 那档靠
         *  `Sui.init(包名)`），拿不到才转交模块进程（见 [ShizukuHost]）—— 而 `ProcessBuilder`
         *  那一支不需要任何 Context，所以可空、只在 [viaShizuku] 为真时读。
         */
        ctx: android.content.Context? = null,
        /**
         * 是否经 Shizuku 执行 —— 每条 `shell:` 命令自己的开关（`Command.viaShizuku`）。
         *
         *  打开时**不再**试 `su` / `sh`：直接交给 Shizuku 跑（先本进程、再模块进程，见 [ShizukuHost]）。
         */
        viaShizuku: Boolean = false,
    ) {
        if (command.isBlank()) {
            //  空命令不该走到这里（`shell:` 那一支解析时已经掉空值）；真走到就是配置里有条空的，
            //  留一行而不是无声无息地什么都不做
            XLog.w("shell：命令为空，跳过")
            //  **空命令也算「这一条结束了」**：`onDone` 的约定是「跑完之后」（成功失败都算），
            //  漏掉它，等多步命令的回执时那条链会停在半路（见 [exec] 的 `onDone` 说明）。
            onDone?.invoke()
            return
        }
        //  整条命令都挪进池子：`acquireSlot` 是文件锁 + 目录 IO，`startProcess` 是 fork/exec
        //  （首次 `su` 会停在等授权，可能几秒）。这两步原先在**调用线程**上同步做，而调用链是
        //  宿主主线程的广播回调（`GestureReceiver` 的 Handler 建在主 Looper）—— 一条慢命令
        //  就能把整个宿主卡住。
        //
        //  **队列有界**：排队中的任务既没占槽、也不会过期，连按几十下（长按连发 100ms 一条）
        //  就是几十条十几秒后才执行的命令 —— 那时用户早就忘了自己按过。满了直接拒，
        //  用户看到「上一条还没跑完」，比「按了半分钟后突然动了」诚实。
        try {
            runnerPool.execute {
                //  `onDone` 包在**最外层**：`execBlocking` 内部有多个出口（占不到槽、起进程失败、
                //  正常结束），只有包在这里才一种不漏。拒绝入队那一支不算「跑完」，不调它。
                try {
                    execBlocking(command, onFailure, preferRoot, onLine, ctx, viaShizuku)
                } finally {
                    onDone?.invoke()
                }
            }
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            XLog.w(
                "shell 排队已满（在跑 $SHELL_MAX_CONCURRENT 条、排队 $SHELL_QUEUE_MAX 条），拒绝：" +
                    "${XLog.redactCommand(command)}（${e.javaClass.simpleName}）",
            )
            onFailure(CommandFailure.OVERLOADED)
            //  **被拒也是「这一条结束了」**：`onDone` 的约定是「跑完之后」（成功失败都算），而
            //  「等回执再排下一步」那一档（多条命令的步骤间隔）拿不到回执就永远不往下走。
            //  精确的边界只有「压根没入队」这一种，它也必须回执 —— 否则链停在半路。
            onDone?.invoke()
        }
    }

    /** [exec] 的实现体 —— 跑在 [runnerPool] 上，所以这里允许阻塞。 */
    private fun execBlocking(
        command: String,
        onFailure: (CommandFailure) -> Unit,
        preferRoot: Boolean,
        onLine: ((String) -> Unit)?,
        ctx: android.content.Context?,
        viaShizuku: Boolean,
    ) {
        // 先占坑再起进程。`if (running.get() >= MAX) …` 那种**先查后加**在并发下会一起放行：两条
        //  会同时看到「没满」一起放行。占坑本身见 [acquireSlot]。
        val slot = acquireSlot()
        // 判据只能是 [NO_SLOT]：退回本进程计数时给的是 [LOCAL_SLOT]（-2），
        //  拿 `< 0` 去判会把它当成「已满」—— 于是锁文件建不出来的机器上所有 shell 全被拒，
        //  而且那一次 `running` 已经加过、走不到释放（连续三次之后彻底不再放行）。
        if (slot == NO_SLOT) {
            XLog.w("已有 $SHELL_MAX_CONCURRENT 条 shell 在跑（上限 $SHELL_MAX_CONCURRENT），拒绝：${XLog.redactCommand(command)}")
            onFailure(CommandFailure.OVERLOADED)
            return
        }

        try {
            //  **Shizuku 那一路先分出去**：它不是本进程 fork/exec，而是交给 [ShizukuHost] 决定
            //  「本进程（Sui）还是模块进程（真 Shizuku）」，拿回的是**退出码**而不是一个
            //  `Process` —— 所以不能落到下面 `startProcess` / `awaitProcess` 那一套里。
            //  槽位由 finally 照常归还（这里 return 不会跳过它）。
            if (viaShizuku) {
                val code = ShizukuHost.exec(ctx, command, onLine)
                XLog.w("shell 已交给 Shizuku（exit=$code）：${XLog.redactCommand(command)}")
                if (code != 0) onFailure(classifyShizukuFailure(code))
                return
            }
            val (proc, via) = startProcess(command, preferRoot)
            // 不给子进程留 stdin：我们从不用它，而有些命令会**等 stdin 到 EOF** 才肯退出
            // （`sh -c "cat"` 之类）—— 管道一直开着就是一条挂到超时的 shell，每次还漏一对管道。
            runCatching { proc.outputStream.close() }
            // 判据级：这条是「动作到底有没有发出去」的唯一凭证，用 w（i/d 在 release 被编译期消除）。
            //  必须在等结束**之前**打：命令挂到超时的那一档，用户要知道它确实起过。
            XLog.w("shell 命令已在后台启动（走的是 $via）：${XLog.redactCommand(command)}")

            awaitProcess(proc, via, command, ShellSinks(onFailure, onLine))
        } catch (e: Throwable) {
            // 起进程这一步就失败：槽位由下面的 finally 还（只此一处释放，避免两条路径各记一次）
            XLog.w("执行 shell 失败：${XLog.redactCommand(command)}", e)
            // 选定的那个解释器起不来时按 errno 分档（`ProcessBuilder.start()` 抛的 `error=N`）：
            //  · 2  = ENOENT —— 没有 root：KernelSU 对未授权应用直接让 `/system/bin/su` **不可见**
            //  · 13 = EACCES —— `platform_app` 域没有 `/system/bin/sh` 的执行权
            // 两种都是「这台机器上现在没有可用的 shell」，该提示去授权 root，而不是「系统不让执行
            // 这条命令」那种把人往 SELinux 方向带的话。
            val errno =
                ERRNO
                    .find(e.message.orEmpty())
                    ?.groupValues
                    ?.getOrNull(1)
                    ?.toIntOrNull()
            onFailure(
                when {
                    // 没勾「以 root 执行」⇒ 这次走的是 `sh`：先让用户去把那条命令的开关打开，
                    //  别一上来就怀疑机器没 root（顺序见 [classifyFailure]）
                    !preferRoot -> CommandFailure.SHELL_ROOT_OFF

                    // 勾了却连 `su` 都起不来 ⇒ 这台机器没给宿主授权
                    errno == 2 || errno == 13 -> CommandFailure.SHELL_NO_ROOT

                    else -> CommandFailure.SHELL_REJECTED
                },
            )
        } finally {
            // 唯一的释放点：占坑成功之后，无论从哪条出口离开都还回去。
            //  （原先在「起进程失败」与「等待结束」两处各释放一次，任何一条新出口漏写就是永久少一格。）
            releaseSlot(slot)
        }
    }

    /**
     * 等一个已起来的子进程结束，并把输出收干净。
     *
     * **不释放槽位** —— 那条账归 [execBlocking] 的 `finally` 一处记。
     */
    private fun awaitProcess(
        proc: Process,
        via: String,
        command: String,
        sinks: ShellSinks,
    ) {
        // 读输出必须另起一条线程与等待**并行**：`forEachLine` 要读到 EOF 才返回，
        // 而 logcat 不带 -d / 常驻进程 / `tail -f` 这类命令根本不关 stdout ——
        // 一旦先读后等，这个线程就永久卡在 read 上，下面的 waitFor(超时) 与收尾都到不了：
        // 累计 SHELL_MAX_CONCURRENT 条之后所有 shell 动作永久 OVERLOADED，每挂一条还泄一个线程 + 一对管道。
        //
        // 顺带**边读边认**权限拒绝：`am` 被拒时那句 `Permission Denial: …` 在第 4 行，
        // 后面跟着十几行 `at android.…` 栈帧 —— 事后扫「输出尾巴」会把它顶掉（真机踩过：
        // 留 12 行时正好全是栈帧，判据落空，仍然报「命令没跑成功」）。
        val denied =
            java.util.concurrent.atomic
                .AtomicReference<String>()
        // 输出的**尾部**（最多 [SHELL_TAIL_LINES] 行）：只在失败时以 `w` 回放，
        //  理由见那个常量的注释。读写都在读线程里，主线程在 `reader.get` 之后才拿。
        val tail = java.util.Collections.synchronizedList(ArrayDeque<String>())
        val reader = startOutputReader(proc, denied, tail, sinks.onLine)

        try {
            // 必须带超时：有些命令在这个身份下会直接挂住（真机实测 `cmd audio set-ringer-mode` 就是）；
            // 无超时的 `waitFor()` 每按一次就永久泄一个线程 + 一对管道，反复按也拦不住。
            val done =
                try {
                    proc.waitFor(SHELL_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
                } catch (e: Throwable) {
                    // 这条路直接 `return` 的话**不 destroy 子进程**：进程漏在后台、读线程还挂着
                    //  那对管道。与超时那条一样收掉（destroy 关管道 ⇒ 读到 EOF），并报一句给用户。
                    //  **强杀也要走**：`destroy()` 只是 SIGTERM，不理会的子进程会把管道连带留着。
                    XLog.w("等 shell 结束失败，杀掉它：${e.message}")
                    killForcibly(proc, SHELL_KILL_GRACE_MS)
                    logOutputTail(tail)
                    sinks.onFailure(CommandFailure.UNKNOWN)
                    return
                }
            if (!done) {
                XLog.w("shell 超过 ${SHELL_TIMEOUT_MS}ms 没结束，杀掉它：${XLog.redactCommand(command)}")
                killForcibly(proc, SHELL_KILL_GRACE_MS)
                logOutputTail(tail)
                sinks.onFailure(CommandFailure.SHELL_TIMEOUT)
                return
            }
            // 进程已退出，但 stdout 可能被子进程继承后仍开着（`sh -c "... &"`）：
            // 只给读线程一个有限宽限把剩余输出收完，不用它来判定成败。
            runCatching { reader.get(SHELL_DRAIN_JOIN_MS, TimeUnit.MILLISECONDS) }
            // 合并成一条 `a; b` 的步骤取的是最后一条的退出码（`sh` 的规矩）。
            val code = proc.exitValue()
            //  **只在退出码非 0 时才看 [FAILURE_HINTS]**：退出码 0 是这条命令自己给出的结论，
            //  输出里出现 "Permission denied" 也可能只是它在打印别人的日志 / 自己已经处理掉了。
            //  原先这一档连退出码 0 也判失败 —— `cmd; echo 'tip: …'` 这种脚本的结尾 `echo`
            //  会让整条的退出码恒为 0，那条规则实际是把「成功」的判据交给了输出里的字面匹配。
            if (code != 0) {
                XLog.w("shell 没成功（退出码 $code，走的是 $via）：${XLog.redactCommand(command)}")
                logOutputTail(tail)
                sinks.onFailure(classifyFailure(code, via, denied.get()))
                return
            }
        } finally {
            // 收尾时**强关管道**：脚本派生的常驻子进程（`cmd &` / 没有 `nohup` 解除 stdout）
            //  会继承写端，`destroy()` 之后 `inputStream` 未必 EOF —— 读线程就一直卡在 read 上
            //  （daemon 线程同样算泄漏，且占着一对 FD）。close 会让那次 read 抛 IOException 退出。
            //  正常路径上 `use` 已经关过，重复关无害。
            runCatching { proc.inputStream.close() }
            runCatching { proc.errorStream.close() }
        }
    }

    /**
     * 收掉一个可能不讲道理的子进程：先 SIGTERM，宽限期过了再 SIGKILL。
     *
     *  两条「等不到结果」的路径（超时 / `waitFor` 抛异常）共用这一份 —— 只 `destroy()` 不跟进时，
     *  不理会 SIGTERM 的子进程会连管道一起留着，读线程也就永远读不到 EOF。
     */
    private fun killForcibly(
        proc: Process,
        graceMs: Long,
    ) {
        try {
            proc.destroy()
        } catch (e: Throwable) {
            XLog.d("杀 shell 进程失败（忽略）：${e.message}")
        }
        val gone =
            runCatching {
                proc.waitFor(graceMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            }.getOrDefault(false)
        if (!gone) {
            runCatching { proc.destroyForcibly() }
                .onFailure { XLog.d("强杀 shell 进程失败（忽略）：${it.message}") }
        }
    }

    /**
     * 起一个执行 [command] 的子进程，返回「进程 + 用的解释器」。
     *
     * **解释器由这条命令自己的开关选定，不降级**：允许升权就只试 `su -c`，否则只试 `sh -c`。
     *  `su` 起不来（没 root / 拒绝授权）就是这一次执行失败，**不会**偷偷退回 `sh` ——
     *  「以 root 执行」是用户勾上的，退回普通身份等于换了执行条件还不告诉他。
     *
     * 注意：为什么这条路必须走 `su`：宿主跑在 `platform_app` 域，那个域**没有
     * `/system/bin/sh` 的执行权**（`system_app` 域同样没有），`ProcessBuilder("sh","-c",…)` 必然
     * `EACCES`。真机实测：`runcon u:r:platform_app:s0 /system/bin/sh` → `Permission denied`。
     * 而 `/system/bin/su` 不受这条限制 —— KernelSU 的 `su_compat` 在 `execve` 上就接管了，
     * 不看域；拿到 uid 0 之后 `am` / `cmd` / `settings` 才跑得起来（真机实测
     * `am start -a VIEW -d weixin://dl/scan` 退出码 0）。
     * 所以把「以 root 执行」关掉之后，多数命令在这台机器上会直接起不来 —— 那是用户的选择，
     * 失败按「这条命令要 root」报（见 [classifyFailure]）。
     *
     * 注意：走 `su` 时每次调用都会经 KernelSU 授权一次：如果装了「授权提示」那类模块，每条命令会弹一次
     * toast —— 那是 root 管理器侧的行为，不是本模块的。
     */
    private fun startProcess(
        command: String,
        preferRoot: Boolean,
    ): Pair<Process, String> {
        val binary = if (preferRoot) SU else SH
        try {
            val proc =
                ProcessBuilder(binary, "-c", command)
                    .redirectErrorStream(true)
                    .start()
            return proc to binary
        } catch (e: Throwable) {
            //  分档靠调用方看 errno（2 / 13 = 这个身份起不来，见 `execBlocking` 的 catch）
            XLog.w("用 $binary 起进程失败（${e.javaClass.simpleName}: ${e.message}）")
            throw e
        }
    }

    /**
     * 失败时把输出尾部以 `w` 回放一遍（**只在这条路径**打，正常退出一个字都不多）。
     *
     *  为什么必须有：`sh: …` 逐行日志是 `d` 级、release 里被编译期消除，于是用户交回来的
     *  release 日志只剩「命令没跑成功 / 这条命令要 root」这一句结论 —— 分不清是组件不存在、
     *  Permission Denial，还是命令拼错。这一句就是给「用户反馈」那张日志用的。
     *
     *  内容**不脱敏**：它已经是命令自己的输出，脱敏会把 `Intent { cmp=… }` 这类判据抹掉
     *  （命令本身在别处已过 `redactCommand`）。
     */
    private fun logOutputTail(tail: List<String>) {
        val lines = synchronized(tail) { tail.toList() }
        if (lines.isEmpty()) return
        XLog.w("shell 输出（尾 ${lines.size} 行）：\n" + lines.joinToString("\n"))
    }

    /** 读输出并逐行匹配权限拒绝提示，顺带把原始行交给调用方。 */
    private fun startOutputReader(
        proc: Process,
        denied: java.util.concurrent.atomic.AtomicReference<String>,
        tail: MutableList<String>,
        onLine: ((String) -> Unit)?,
    ): Future<*> =
        readerPool.submit {
            runCatching {
                // `use`：进程退出后那对管道要真正关掉（`sh -c "... &"` 这类会把 stdout
                //  留给子进程继承，EOF 可能来得很晚）—— 不关就是每挂一条泄一个 FD。
                proc.inputStream.bufferedReader().use { r ->
                    r.forEachLine { line ->
                        XLog.d("sh: $line")
                        //  调用方要原始输出的那一档（进程控制页读 `ps`）：与下面几档同一线程、
                        //  同一顺序 —— 于是「提示行」到来时，前面的行一定都已经交出去了。
                        onLine?.let { sink -> runCatching { sink(line) } }
                        // 尾部环形保留（同步块在 [logOutputTail] 读的那一头）
                        synchronized(tail) {
                            if (tail.size >= SHELL_TAIL_LINES) tail.removeAt(0)
                            tail.add(line)
                        }
                        if (denied.get() == null) {
                            FAILURE_HINTS
                                .firstOrNull { line.contains(it, ignoreCase = true) }
                                ?.let { denied.compareAndSet(null, it) }
                        }
                    }
                }
            }.onFailure { XLog.d("读 shell 输出失败：${it.message}") }
        }

    /**
     * Shizuku 通道的退出码 → 失败档。
     *
     *  两条特殊码单独报：**没有可用 Shizuku**（没装 / 没起 / 没授权）与**连不上模块进程**
     *  （模块被停用）—— 这两种该做的事都不是「改命令」。超时与普通非 0 走原有那两档，
     *  退出码 126 / 127 仍按「命令本身不存在 / 没有执行位」精确报。
     */
    private fun classifyShizukuFailure(code: Int): CommandFailure =
        when (code) {
            //  模块进程自己回的「这个进程没有可用的 Shizuku」—— 该去装 / 重新授权。
            ShizukuShellService.NO_SHIZUKU -> CommandFailure.SHELL_NO_SHIZUKU

            //  连不上模块进程 —— 它没在跑（后台通道没常驻）。与上一档分开：该做的事是
            //  「打开一次 OPlusKey」，不是去重装 Shizuku（见 `docs/device/lsposed.md` 四十二）。
            ShizukuShellClient.CONNECT_FAIL -> CommandFailure.SHELL_CHANNEL_OFF

            ShizukuExec.TIMEOUT_CODE, ShizukuShellClient.TIMEOUT -> CommandFailure.SHELL_TIMEOUT

            else -> CommandFailure.ofShellExit(code)
        }

    /**
     * 失败分档 —— **顺序是「先看命令的开关，再看机器有没有 root」**。
     *
     * 注意：**优先看输出，不只看退出码**：`am` / `cmd` 这类在 App uid 下被系统拒时打的是
     * `Permission Denial: …` / `SecurityException`，而退出码只是 255 —— 按退出码分档会报成
     * 「命令没跑成功，检查一下内容」，把「权限不够」说成「内容写错了」。
     *
     * @param via 这次用的解释器（`su` / `sh`）—— 它就是「命令有没有勾『以 root 执行』」的凭证：
     *   走 `sh` 说明那条命令自己关掉了 root，此时该说的是「去把开关打开」（[CommandFailure.SHELL_ROOT_OFF]），
     *   而不是「root 要授给宿主」（那是勾了 root、但机器上没授权的情形，见 [CommandFailure.SHELL_NO_ROOT]）。
     * @param deniedHint 读输出时**逐行**认出来的那句失败签名（见读线程），`null` = 没认出来。
     *   不在事后扫输出尾巴：`Permission Denial` 后面还有十几行栈帧，尾巴一裁就没了。
     */
    private fun classifyFailure(
        code: Int,
        via: String,
        deniedHint: String?,
    ): CommandFailure {
        if (deniedHint != null) {
            // 走的是 `sh` ⇒ 这条命令自己关掉了「以 root 执行」⇒ 报「把开关打开」；
            // 走的是 `su` 还被拒 ⇒ 那就是这条命令自己没有权限。
            XLog.w("shell 输出里认出失败签名（$deniedHint），按「权限不够」报（走的是 $via）")
            return if (via == SU) CommandFailure.SHELL_NO_PERMISSION else CommandFailure.SHELL_ROOT_OFF
        }
        val byCode = CommandFailure.ofShellExit(code)
        // 退出码落在「泛型失败」那一档、而这次**没升权**（命令自己关掉了「以 root 执行」）：
        //   报「命令没跑成功，检查一下内容」等于让用户去改一条本来就是对的命令。
        //   `am` / `cmd` / `settings` 这类没有 root 基本都失败，所以这一档按「把开关打开」报。
        //   126 / 127 不在这里改口 —— 那两档说的是命令本身（不存在 / 没有执行位），比「要 root」更准。
        if (via != SU && byCode == CommandFailure.SHELL_FAILED) {
            XLog.w("shell 退出码 $code、且走的是 sh（这条命令没勾「以 root 执行」）⇒ 按「要 root」报")
            return CommandFailure.SHELL_ROOT_OFF
        }
        return byCode
    }

    /**
     * 占一个并发槽位。
     *
     * **优先走共享目录里的锁文件**：模块同时活在宿主主进程与设置页 `:ui` 两个进程里，各存一份
     * 计数器的话上限实际是两倍（两个进程各占一半额度 ⇒ 全机上限翻倍）。锁文件在
     * 两个进程共同的宿主私有目录里，`FileLock` 由内核持有 —— 进程死了锁自动释放，不会留死锁。
     *
     * 锁机制本身出问题时（目录建不出来 / 锁文件开不出来）退回**本进程计数**：绝不因为「锁坏了」
     * 把 shell 全拒掉，那比并发多几条严重得多。
     *
     * @return 槽位号；`-1` = 已满（调用方报 OVERLOADED）
     */
    private fun acquireSlot(): Int =
        //  **进程内也要互斥**：两条线程同时申请时，A 占住槽 0，B 也去开槽 0 —— B 的
        //  `tryLock` 失败、`close()` 那一下会按 POSIX 语义把**本进程在该 inode 上的锁全放掉**，
        //  于是 A 的锁被内核悄悄抹掉、全机上限当场失效。`heldSlots` 的读写也一并被这把锁护住。
        synchronized(slotLock) {
            val dir =
                runCatching {
                    com.lookie.opluskey.core.config.ConfigStore
                        .filesDir()
                }.getOrNull()
            if (dir == null || (!dir.isDirectory && !dir.mkdirs())) return@synchronized acquireLocalSlot()
            var opened = 0
            for (i in 0 until SHELL_MAX_CONCURRENT) {
                // 本进程已经占着这一格就**别再去开它**：Linux 的 fcntl 锁是「按 (进程, inode)」记的，
                //  同一个进程关掉指向该文件的**任意** fd，内核会把这一 inode 上的锁**全部**放掉 ——
                //  再开一次、`tryLock` 抛 `OverlappingFileLockException`、然后 `close()` 那一下，
                //  就把另一个线程正持有的锁悄悄抹了（跨进程上限当场失效）。
                if (heldSlots.containsKey(i)) continue
                val raf =
                    runCatching {
                        java.io.RandomAccessFile(java.io.File(dir, "$SLOT_PREFIX$i"), "rw")
                    }.getOrNull() ?: continue
                opened++
                // 本进程已经占着这个文件时 `tryLock` 会抛 `OverlappingFileLockException`（吞掉、试下一个）
                val locked = runCatching { raf.channel.tryLock() }.getOrNull()
                if (locked == null) {
                    runCatching { raf.close() }
                    continue
                }
                heldSlots[i] = raf
                return i
            }
            // 只有「一格都没占、且一个文件都没打开」才是锁机制坏了 ⇒ 退回本进程计数。
            //  注意不能只看 `opened == 0`：本进程已经占满三格时循环全被 `continue` 跳过，
            //  `opened` 同样是 0 —— 那是「满」，再退本进程计数等于把上限翻倍（3 + 3）。
            if (opened == 0 && heldSlots.isEmpty()) acquireLocalSlot() else NO_SLOT
        }

    /** 退回本进程计数时用的哨位（不是真槽号，见 [releaseSlot]）。 */
    private fun acquireLocalSlot(): Int {
        if (running.incrementAndGet() > SHELL_MAX_CONCURRENT) {
            running.decrementAndGet()
            return -1
        }
        return LOCAL_SLOT
    }

    /** 放掉一个槽位（[slot] 为 [LOCAL_SLOT] 时放的是本进程计数）。 */
    private fun releaseSlot(slot: Int) {
        synchronized(slotLock) {
            if (slot == LOCAL_SLOT) {
                running.decrementAndGet()
                return
            }
            heldSlots.remove(slot)?.let { runCatching { it.close() } }
        }
    }

    /** 一条 shell 命令的等待上限（毫秒）—— 超时就杀掉并报失败。 */
    private const val SHELL_TIMEOUT_MS = 10_000L

    /** destroy() 之后留给子进程退出（并让读到 EOF）的宽限期，过了就 destroyForcibly()。 */
    private const val SHELL_KILL_GRACE_MS = 500L

    /** 子进程已退出后，等读线程收完剩余输出的上限 —— 只影响日志完整度，不判定成败。 */
    private const val SHELL_DRAIN_JOIN_MS = 500L

    /**
     * 失败时回放多少行输出 —— 只留尾部，且**只在失败路径**打。
     *
     *  逐行的 `sh: …` 是 `d` 级，release 里被 `VERBOSE_LOG=false` 编译期消除 ⇒ 用户交回来的
     *  release 日志里只剩「命令没跑成功 / 这条命令要 root」这一句结论，看不出到底是
     *  「组件不存在」「Permission Denial」还是「命令拼错」。失败是低频路径，回放一次不刷屏。
     *
     *  取 12 行：`am` 报错往往先打 `Starting: Intent …`、再 `Error type 3` / `Error: …`，
     *  几行就到；而 `Permission Denial` 那段后面跟着十几行 `at android.…` 栈帧 ——
     *  判据另有逐行匹配（见 `startOutputReader` 的 `denied`），这里只负责给人看。
     */
    private const val SHELL_TAIL_LINES = 12

    /**
     * 跑 shell 的两条线程池 —— **执行**与**读输出**各一条，各自 [SHELL_MAX_CONCURRENT] 个线程。
     *
     * ## 为什么不共用一个池
     *
     *  执行那条会 `get()` 等读线程结束。共用池时「三条执行线程都在等、读任务还排在队列里」
     *  就是死锁：队列里的任务永远轮不到线程。两个池各有上限，互不相等。
     *
     * ## 为什么核心线程也允许回收
     *
     *  按键是低频动作（长按连发最密 100ms 一条），池不该常驻。`allowCoreThreadTimeOut` 让空闲
     *  线程 60 秒后自己退出 —— 早先是每条命令 `Thread {}` 硬建两条、用完即毁，连发时就是反复
     *  创建 / 销毁 Java 线程。
     *
     * ## 为什么队列**有界**
     *
     *  无界队列在并发上限之外再吸收任意多任务：连按几十下就是几十条命令排在后面，最长的要等
     *  十几秒才执行 —— 用户早已忘了那一下，看到的却是「手机过了一会儿自己动了」。排队上限取
     *  [SHELL_QUEUE_MAX]，超出直接拒（[CommandFailure.OVERLOADED]，与「并发已满」同一句提示）。
     *
     *  读线程仍用无界队列：它只在执行侧占着槽位时提交，数量天然受 [SHELL_MAX_CONCURRENT] 约束。
     */
    private val runnerPool =
        ThreadPoolExecutor(
            SHELL_MAX_CONCURRENT,
            SHELL_MAX_CONCURRENT,
            SHELL_THREAD_IDLE_SECONDS,
            TimeUnit.SECONDS,
            LinkedBlockingQueue(SHELL_QUEUE_MAX),
        ) { r ->
            Thread(r, "opluskey-shell-run").apply { isDaemon = true }
        }.apply { allowCoreThreadTimeOut(true) }

    private val readerPool =
        ThreadPoolExecutor(
            SHELL_MAX_CONCURRENT,
            SHELL_MAX_CONCURRENT,
            SHELL_THREAD_IDLE_SECONDS,
            TimeUnit.SECONDS,
            LinkedBlockingQueue(),
        ) { r ->
            Thread(r, "opluskey-shell-read").apply { isDaemon = true }
        }.apply { allowCoreThreadTimeOut(true) }

    /** 并发槽位锁文件的前缀（放在宿主私有目录里，两个进程共用）。 */
    private const val SLOT_PREFIX = "opluskey_shell_slot_"

    /** [acquireLocalSlot] 的哨位 —— 与真槽号（0..MAX-1）区分开。 */
    private const val LOCAL_SLOT = -2

    /** [acquireSlot] 的「一个都没占上、且不是锁坏了」—— 调用方据此报 OVERLOADED。 */
    private const val NO_SLOT = -1

    /** `su` 这个解释器的名字 —— [startProcess] 与 [classifyFailure] 共用，别各写一份字面量。 */
    private const val SU = "su"

    /** 不提权那个解释器 —— 「以 root 执行」关掉的命令只试它。 */
    private const val SH = "sh"

    /**
     * 输出里出现这几句 = 这条命令**大概率是权限那一档失败**，用来给失败**分档**。
     *
     *  · `Permission Denial` / `SecurityException` / `Permission denied` / `Operation not permitted`
     *    是权限那一档（`am` 在 App uid 下就是第一句）；
     *  · `Exception occurred while executing` 是 `settings` / `cmd` 自己的错误横幅（真机：`settings get`
     *    在 AppOps 里抛 NPE 时打的就是它，后面跟一串栈帧）。
     *
     *  **只在退出码非 0 时参考**（见 [awaitProcess] 与 [classifyFailure]）：退出码 0 是命令自己的
     *  结论，此时输出里出现这些话也可能只是它在打印别人的日志。原先连退出码 0 也拿它判失败，
     *  于是 `cmd; echo 'tip: …'` 这类脚本永远走不进成功分支。
     */
    private val FAILURE_HINTS =
        listOf(
            "Permission Denial",
            "SecurityException",
            "Permission denied",
            "Operation not permitted",
            "Exception occurred while executing",
        )

    /** 从 `ProcessBuilder.start()` 的异常里抠 errno（`Cannot run program "su": error=2, …`）。 */
    private val ERRNO = Regex("error=(\\d+)")

    /** 退回本进程计数时用的计数器（见 [acquireLocalSlot]）。 */
    private val running =
        java.util.concurrent.atomic
            .AtomicInteger(0)

    /** 已占住的槽位：槽号 → 那个被锁住的锁文件句柄（关掉它 = 释放 `FileLock`）。 */
    private val heldSlots = java.util.concurrent.ConcurrentHashMap<Int, java.io.RandomAccessFile>()

    /**
     * 槽位申请 / 释放的**进程内**互斥。
     *
     *  没有它的时候，「检查 `heldSlots` → 开文件 → `tryLock` → 写 `heldSlots`」这一段是可交错的；
     *  更糟的是交错那一支会 `close()` 自己刚开的 fd，而 POSIX 规定这会把**本进程在该 inode 上
     *  的锁全部释放** —— 另一条线程正持有的锁就这么没了。叶子锁：只包本地状态与文件操作，
     *  里面不调任何外部代码。
     */
    private val slotLock = Any()
}

/**
 * 一条 shell 的两种回调 —— 打成一个包只是为了让 [ShellRunner.awaitProcess] 的形参不超上限。
 *
 *  @param onFailure 失败回调
 *  @param onLine 每一行标准输出；不传就只进日志
 */
private class ShellSinks(
    val onFailure: (CommandFailure) -> Unit,
    val onLine: ((String) -> Unit)?,
)

// shell 执行的**并发与线程寿命**参数 —— 与 `ui/model/PageMetrics` 同一类东西
//  （性能参数集中处），但**不能放在那边**：`PageMetrics` 在 `ui/`，而 `host/` 不许依赖 `ui/`
//  （`docs/architecture/decoupling.md` 动作 1、2，`tools/audit-coupling.py` 会当场报错）。
//  同包里已有先例：`MiniWindowFacts.kt` 也是把一族的常量从执行类里拎出来单独放。

/**
 * 同时挂着的 shell 子进程上限 —— **全机**（不是每进程，见 `ShellRunner.acquireSlot`）。
 *
 * 长按连续触发最密 100ms 一条，不设限会堆上百个进程 / 线程。槽位本身由 `FileLock` 跨进程守，
 * 所以这个数说的是「两个宿主进程加起来最多几条」，不是「每条最多几个」。
 *
 * `ShellRunner` 的**两条线程池上限也跟着它走**：池里多出来的线程没有槽位可用，
 * 两个数必须一起改，否则要么白占线程、要么池先被占满（见那边的 KDoc）。
 */
internal const val SHELL_MAX_CONCURRENT = 3

/**
 * 在跑的之外还能**排队**几条 —— 超出即拒（[CommandFailure.OVERLOADED]）。
 *
 *  取 4：一条命令最长 10 秒（`SHELL_TIMEOUT_MS`），3 条并发 + 4 条排队 ≈ 最坏 20 秒内清空，
 *  正好是「用户还记得刚才按过」的边界。再大就变成「过了一会儿手机自己动了」。
 *
 *  无界队列试过：长按连发 100ms 一条时，队列净增 30 倍，动作排到几十秒后才执行，而且执行前
 *  不再做任何过期判断 —— 那不是延迟，是错乱。
 */
internal const val SHELL_QUEUE_MAX = 4

/**
 * 池内空闲线程多久回收（秒）。
 *
 * 按键是低频动作（连发最密 100ms 一条），池不该常驻：60 秒没有活就让它退出，
 * 下次按键再按需创建。取 60 而不是几秒，是为了让「连按几下然后停一会儿再按」
 * 这一串落在同一个池里，不至于每段间隔都重建一轮线程。
 */
internal const val SHELL_THREAD_IDLE_SECONDS = 60L

/**
 * 「申请一次 root 授权」—— 「以 root 执行」那个开关**打开的那一刻**由界面调。
 *
 *  为什么要有它：`su` 的授权是 root 管理器在**第一次执行**时弹的，而一条命令要等到用户真去按侧键
 *  才会被执行 —— 于是授权框出现在用户看不到前因后果的时刻（按一下侧键，屏幕上多一个陌生的框）。
 *  在开关上先跑一次，授权就发生在「他刚刚说过这条要 root」的那一刻。
 *
 *  **与真执行走同一条链路**（[ShellRunner.exec]）：解释器、并发槽位、失败分档全同一套 ——
 *  这里说「拿到了」，按侧键时也一定拿得到；这里报没授权，按下去也是同一句提示。
 *
 *  成功怎么认：**看退出码**（`ShellRunner` 只在非 0 时回调 `onFailure`，`onDone` 到时仍是「没人
 *  报失败」就是成了）。探测命令因此只要一句 `id -u | grep -qx 0` —— 拿到 uid 0 才返回 0，
 *  与「真执行能不能跑」同一个判据。
 */
object RootGrant {
    /**
     * 申请一次；结果经 [onResult] 回（**后台线程**）。
     *
     * @param onResult `null` = 已拿到 root；否则是这次失败的分档（`SHELL_NO_ROOT` 就是没授权），
     *   文案交给调用方 —— 界面报的是它自己那一页的提示条，不是宿主进程的 Toast。
     */
    fun request(onResult: (CommandFailure?) -> Unit) {
        XLog.w("申请 root：以 su 跑一次探测命令（$PROBE）")
        //  只回一次：`onFailure` 与 `onDone` 会先后都到（失败那一条也是「跑完了」）
        val replied =
            java.util.concurrent.atomic
                .AtomicBoolean(false)
        val reply: (CommandFailure?) -> Unit = { failure ->
            if (replied.compareAndSet(false, true)) onResult(failure)
        }
        ShellRunner.exec(
            command = PROBE,
            onFailure = { failure -> reply(failure) },
            onDone = { reply(null) },
        )
    }

    /**
     * 探测命令：`id -u` 的输出**必须正好是 `0`** 才算拿到 root。
     *
     *  不能只写 `id -u`：它对任何身份都成功（普通应用打自己的 uid、shell 打 2000 也一样返回 0
     *  退出）—— 那样「su 没给 root、只是起了个普通 shell」这一档也会报「已拿到 root」。
     *  `grep -qx 0` 判的是**输出本身**：uid 不是 0 时 grep 退出 1，整条命令就算失败。
     */
    private const val PROBE = "id -u | grep -qx 0"
}

/**
 * `proc:stop:[userId@]包名` / `proc:stop:foreground` 的执行器 —— 把「应用控制」那一格选出来的东西做成按键动作。
 *
 *  真正停人的那一侧在 `system_server`（[ProcessBridge]）：宿主这个身份既看不见别的应用的进程、
 *  也停不掉系统应用。这一层只做两件事 —— 先判这一次该不该停（[ProcessBridge.isForbidden]，
 *  按下去就给出提示），再把包名转过去。
 *
 *  **不等结果**：广播是单向的，停没停成由注入侧落日志（`结束应用：…` 那几行）。所以这里
 *  不报「已执行」—— 那是它并不知道的事（AGENTS 五、4）。
 */
internal object ProcessAction {
    /** `proc:stop:<包名>` —— 停一个**挑出来的**应用（「应用控制 → 结束应用」那一档）。 */
    fun run(
        context: Context?,
        act: Action.Process,
        platform: CommandPlatform,
        onFailure: (CommandFailure) -> Unit,
    ) = stop(context, act.token, act.pkg, act.userId, platform, onFailure)

    /**
     * `proc:stop:foreground` —— 停**按下那一刻的全屏前台应用**（「应用控制 → 结束前台应用」）。
     *
     *  与 [run] 只差「目标从哪来」：这一档配置里没有包名，只能现问前台是谁（含 userId）。
     *  问不到就报失败 —— **不猜一个包名或用户**去停（猜错就是停了别人）。
     *
     * @param foreground 读全屏前台应用的身份；读不到返回 `null`。实现在 `MiniWindowLauncher.foregroundStopTarget`
     *   （宿主进程里反射 `getAllTopAppInfos()`，与 `zoom:mini` 问的是同一份表）。
     */
    fun runForeground(
        context: Context?,
        act: Action.ProcessForeground,
        platform: CommandPlatform,
        onFailure: (CommandFailure) -> Unit,
        foreground: () -> AppIdentity?,
    ) {
        val target = foreground()
        if (target == null || target.pkg.isBlank()) {
            //  读不到 ≠ 没有前台应用：反射链断了也是这一档。只能报「没执行成功」，别编一个包名。
            XLog.w("proc：${act.token} 读不到前台应用，这一下不停任何东西")
            onFailure(CommandFailure.UNKNOWN)
            return
        }
        val pkg = target.pkg
        val userId = target.userId
        //  桌面上按这一颗没有「正在用的应用」可结束：停桌面只会让屏幕空一下、系统再把它拉回来，
        //  所以报「此刻没有对象」，别真去停（用户按错了键时最该看到的就是这句）。
        if (context != null && isHome(context, target)) {
            XLog.w("proc：${act.token} 前台是桌面（$pkg），没有可结束的应用")
            onFailure(CommandFailure.NO_FOREGROUND_APP)
            return
        }
        XLog.w("proc：${act.token} 前台应用是 $pkg（user=$userId）")
        stop(context, act.token, pkg, userId, platform, onFailure)
    }

    /**
     * 两条路共用的尾巴：先判「停不得」，再把包名与用户转给 `system_server`。
     *
     * @param token 日志主语（配置里那一串原始写法）
     */
    private fun stop(
        context: Context?,
        token: String,
        pkg: String,
        userId: Int,
        platform: CommandPlatform,
        onFailure: (CommandFailure) -> Unit,
    ) {
        if (userId < 0) {
            XLog.w("proc：$token 的目标用户无效（$pkg，user=$userId），不执行")
            onFailure(CommandFailure.UNKNOWN)
            return
        }
        if (platform.isStopForbidden(pkg)) {
            //  挑错了应用（宿主 / 模块 / 系统自身）—— 说清是「拒绝」，别让人去查日志
            XLog.w("proc：$token 指向本模块 / 系统自身（$pkg），拒绝执行")
            onFailure(CommandFailure.SELF_TARGET)
            return
        }
        if (context == null) {
            XLog.w("proc：没有 Context，结束应用跳过（$pkg）")
            onFailure(CommandFailure.UNKNOWN)
            return
        }
        if (!platform.stopPackage(pkg, userId)) {
            onFailure(CommandFailure.UNKNOWN)
            return
        }
        //  判据级：这条是「请求有没有发出去」的凭证（成败在注入侧），用 w。
        XLog.w("proc：$token 已转给 system_server（$pkg，user=$userId，成败看注入侧的「结束应用」那几行）")
    }

    /**
     * [app] 是不是它所在用户下的**桌面**（默认 HOME 应用）。
     *
     *  判据用系统自己的解析结果（`ACTION_MAIN` + `CATEGORY_HOME` 的默认处理者），不写死包名：
     *  桌面在不同 ROM / 不同用户上换过包，写死一份只会「在这台机器上拦不住」。
     *  解析不到 / 抛异常一律按「不是桌面」处理 —— 那只是少拦一下，不影响正常结束应用。
     */
    private fun isHome(
        ctx: Context,
        app: AppIdentity,
    ): Boolean =
        try {
            val intent =
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
            val home =
                if (app.userId == 0) {
                    ctx.packageManager
                        .resolveActivity(
                            intent,
                            PackageManager.MATCH_DEFAULT_ONLY,
                        )?.activityInfo
                        ?.packageName
                } else {
                    AppClonePackages
                        .queryLaunchablesAsUser(
                            intent,
                            app.userId,
                            PackageManager.MATCH_DEFAULT_ONLY.toLong(),
                        )?.firstOrNull()
                        ?.activityInfo
                        ?.packageName
                }
            home != null && home == app.pkg
        } catch (e: Throwable) {
            XLog.d("proc：解析桌面应用失败（按「不是桌面」处理）：${e.javaClass.simpleName}")
            false
        }
}
