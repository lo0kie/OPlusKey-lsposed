package com.lookie.opluskey.bridge

import android.content.Context
import android.content.Intent
import com.lookie.opluskey.bridge.host.FlexibleWindowSender
import com.lookie.opluskey.bridge.inject.FlexibleWindowHandler
import com.lookie.opluskey.core.model.MiniWindowGeometry
import com.lookie.opluskey.core.rom.RomProfile

/**
 * 小窗动画指令的跨进程桥：用框架自己的动画器播放「全屏外观 → 小窗外观」只能在 `system_server` 里做 ——
 * 只有那边拿得到 `FlexibleTaskController` 与它的动画器。
 *
 * 与 [StatusBarBridge] 同一套：宿主发一条限定包名的广播，注入侧在 AMS 广播入口接住、在本机执行。
 *
 *  分两半：宿主侧构造广播（[FlexibleWindowSender]），`system_server` 里执行在 [FlexibleWindowHandler]。
 */
object FlexibleWindowBridge {
    /** 小窗动画指令的转交广播 —— 宿主发，注入侧接住并在本机执行。 */
    const val ACTION = "com.lookie.opluskey.FLEXIBLE"

    /**
     * 指令：**用框架自己的动画器**把任务从「全屏外观」缩到「小窗外观」。
     *
     * 它只动**画面**（对 surface 做 `setPosition/setMatrix/setAlpha`），不动窗口模式；
     * 调用方必须先把任务切到带标题栏的柔性小窗态 —— 动画器每帧的守卫要求任务已经是
     * 「带标题栏的柔性任务」，普通全屏任务**每帧都被挡回去**（先动画后转换那条已证伪，
     * 见 `docs/features/zoom-window/notes.md` §12.3）。
     */
    const val CMD_MINI_ANIM = "mini_anim"

    /** 上面那条广播里带指令名 / 任务号的 extra。 */
    const val EXTRA_CMD = "cmd"
    const val EXTRA_TASK_ID = "task_id"

    /**
     * [CMD_MINI_ANIM] 的起止状态，全部由宿主下发 —— 改参数不用重启。
     *
     * 只有 `left/top` 参与动画（框架 `updateAnimationLayer` 只读 rect 的 left/top，
     * 尺寸走 scale），但这里仍然四边都带：`FlexibleAnimationInfo` 的 rect 在别处也会被读到，
     * 缺一项就是给框架喂半个 Rect。alpha 用来试「收尾淡出盖住跳变」。
     */
    const val EXTRA_START_LEFT = "start_left"
    const val EXTRA_START_TOP = "start_top"
    const val EXTRA_START_RIGHT = "start_right"
    const val EXTRA_START_BOTTOM = "start_bottom"
    const val EXTRA_START_SCALE = "start_scale"
    const val EXTRA_START_ALPHA = "start_alpha"
    const val EXTRA_FINISH_LEFT = "finish_left"
    const val EXTRA_FINISH_TOP = "finish_top"
    const val EXTRA_FINISH_RIGHT = "finish_right"
    const val EXTRA_FINISH_BOTTOM = "finish_bottom"
    const val EXTRA_FINISH_SCALE = "finish_scale"
    const val EXTRA_FINISH_ALPHA = "finish_alpha"

    /** 动画时长（毫秒）。 */
    const val EXTRA_DURATION = "duration"

    /**
     * [CMD_MINI_ANIM] 的起止状态 —— 宿主侧构造。**这些就是要反复试的参数**，
     * 所以它们走广播下发（与几何同理），改它们不用重启注入侧。
     */
    class MiniAnimParams(
        val startRect: android.graphics.Rect,
        val finishRect: android.graphics.Rect,
        val startScale: Float,
        val finishScale: Float,
        val startAlpha: Float,
        val finishAlpha: Float,
        val durationMs: Long,
    )

    /** 宿主进程调：用框架自己的动画器播放「缩到小窗」（实现在 [FlexibleWindowSender]）。 */
    fun sendMiniAnim(
        context: Context,
        taskId: Int,
        p: MiniAnimParams,
    ) = FlexibleWindowSender.sendMiniAnim(context, taskId, p)

    /** 注入侧（`system_server`）调：接住广播并执行（实现在 [FlexibleWindowHandler]）。 */
    fun handle(
        intent: Intent,
        loader: ClassLoader?,
    ): Boolean = FlexibleWindowHandler.handle(intent, loader)

    /** 本机这一档 ROM 的反射面 —— 未适配的 ROM 照最后一档试（见 [RomProfile]）。 */
    internal val ROM = RomProfile.effective.reflection

    /** 动画器 / 参数对象的类名与常量 —— 全部来自 `oplus-services.jar` 的离线反编译（§十二）。 */
    internal val METHOD_MINI_ANIM = ROM.miniAnimMethod

    /**
     * 首选入口：`startFlexibleSpringAnimation(info, Rect, Task, Handler, Transaction, callback, String)`。
     *
     * 比 [METHOD_MINI_ANIM] 好在**没有 `isInTransition` 过滤**（真机实测：转换刚做完时任务正好还在
     * 过渡里，[METHOD_MINI_ANIM] 会把任务静默剔掉，日志只有 `current task is in transition`）——
     * 于是可以「转换完立刻播」，不会先露出一个静止的小窗。它自带的 spring 是 `0.87 / 261`
     * （[METHOD_MINI_ANIM] 是 `0.86 / 250`）。
     */
    internal val METHOD_SPRING_ANIM = ROM.springAnimMethod

    internal val CALLBACK_CLS = ROM.animCallbackClass
    internal val INFO_BUILDER_CLS = ROM.animInfoBuilderClass

    /** `FlexibleAnimationInfo.type` 要等于这个值，`endAnimation(205)` 才会走「结束上一段」分支。 */
    internal val ANIM_TYPE_TRANSIT_IME = ROM.animTypeTransitIme

    /**
     * `reason` 用框架自己那个字符串 —— 动画器开头用它选
     * `isInTransition(task, reason.equals("maySwitchStateToMini"))` 这一档过滤。
     */
    internal val REASON_MINI_ANIM = ROM.reasonMiniAnim

    /** 动画时长兜底（宿主会下发；spring 的实际收敛时长由阻尼/刚度决定，这个值主要用于日志与 A 档的排期）。 */
    internal const val DEFAULT_ANIM_DURATION = 400L

    /** 按名字反射，不直接引用（注入侧不许碰宿主框架的私有类型）。 */
    internal val SERVICE = ROM.flexibleWindowService
    internal const val FIELD_ATMS = "mAtms"
    internal const val FIELD_ROOT = "mRootWindowContainer"

    //  `anyTaskForId(taskId, matchMode)` 的档位由框架定义，进的是宿主框架的私有方法，
    //  不来自任何配置 —— 所以就地给名字，别让裸数字散在流程里；换 ROM 时按下面对应的名字回查。

    /**
     * `anyTaskForId(taskId, matchMode)` 的**允许档位**，依次放宽：`0` 只找已 attach 的、
     * `1` 再加 recents（只读）。**顺序是语义的一部分**：从最窄的一档开始试，先命中先返回。
     *
     * ## 为什么不含 `2`
     *
     *  `2` 是 `MATCH_TASK_IN_STACKS_OR_RECENT_TASKS_AND_RESTORE` —— 那个 `AND_RESTORE` 是**真恢复**：
     *  任务已被销毁、只剩 recents 里一条记录时，它会把任务**重新建出来**。这是一次状态改变，
     *  而调用方（`CMD_MINI_ANIM`，还有跟着一起走的探针）以为只是在**查**一个任务 ——
     *  语义上「查」变成「顺手把它拉起来」。
     *
     *  真机上的后果：宿主刚看到前台任务、发命令，命令执行时任务已被销毁（用户按了返回 / 应用崩了），
     *  带 `2` 的查找会把这个已经关掉的应用**从 recents 恢复出来再收成小窗** —— 用户看到的是
     *  「按一下侧键，一个我刚关掉的应用以小窗弹出来」。宁可「找不到 ⇒ 命令落空」，也不要凭空复活。
     *
     *  探针跟生产**同一份**（本文件的整个理由，见 `FlexibleWindowLookup.kt` 头注释）：探针要问的是
     *  「生产路径会看到什么」，两边档位不一致时日志给出的就是与事实相反的结论。
     */
    internal val TASK_MATCH_MODES = intArrayOf(0, 1)

    /**
     * 展开档小窗的**兜底默认**几何与缩放 —— PLK110（1272×2772 @560dpi）的真机实测值。
     *
     * 正常路径下由宿主在动画参数里下发，这里只是「宿主没带」时的兜底，避免退化成没有几何。
     * 要调几何请改 `core/model/MiniWindowGeometry`（按机型标定的那张表，两侧都从它取）——
     * 宿主侧改完不用重启。
     *
     * 注意：[EXPANDED_BOUNDS] 是**应用配置矩形**，不是屏幕矩形：系统会把它的尺寸
     * **再乘一次 [EXPANDED_SCALE]** 才是屏幕上的实际大小，即
     *
     * ```
     * 屏幕尺寸 = Rect.size × scale
     * 1272 × 2261  ×  0.8017  =  1020 × 1812   与真机一致
     * ```
     *
     * 踩过的坑：这里曾经直接填**屏幕矩形** `Rect(126,319-1146,2131)`（1020×1812），
     * 结果被系统又缩了一次 —— `1020 × 0.8017 = 817`，窗口整整齐齐小了 0.8017 倍（真机实测
     * 817×1452，宽占比 0.6423 而不是 0.8019），表现为「小窗是对的，但比 ColorOS 原生的小一圈」。
     * 正确值是拿真机「原生小窗」的 `dumpsys activity activities` → `Task.mBounds` 反查出来的
     * （= `Rect(126,319 - 1398,2580)`），见 `docs/features/zoom-window/api.md` 附七。
     *
     * 落点（left/top）则是**直接照搬到屏幕坐标**的，不含缩放 —— 所以 (126,319) 两头都是这个数。
     *
     * **不要**拿 `getMiniFlexibleTaskInfo` 的值代替 —— 那是收起档的几何
     * （约 `Rect(898,168-1203,710)` / `0.2397`），会把窗口缩成右上角一条。
     * 这几个数与适配清单绑定：加机型要连同它们重测（见 `docs/features/zoom-window/notes.md` §五）。
     */
    internal val EXPANDED_BOUNDS: android.graphics.Rect get() = MiniWindowGeometry.effective.bounds
    internal val EXPANDED_SCALE: Float get() = MiniWindowGeometry.effective.scale
}
