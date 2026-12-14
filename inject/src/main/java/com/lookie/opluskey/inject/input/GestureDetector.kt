package com.lookie.opluskey.inject.input

import android.os.Handler
import android.os.SystemClock
import com.lookie.opluskey.core.judge.ChainStep
import com.lookie.opluskey.core.judge.PressEntry
import com.lookie.opluskey.core.judge.ReleaseStep
import com.lookie.opluskey.core.judge.chainStep
import com.lookie.opluskey.core.judge.fireCount
import com.lookie.opluskey.core.judge.longShotIsChained
import com.lookie.opluskey.core.judge.longShotStillWaiting
import com.lookie.opluskey.core.judge.pressEntry
import com.lookie.opluskey.core.judge.releaseStep
import com.lookie.opluskey.core.judge.settleClicks
import com.lookie.opluskey.core.log.XLog
import java.util.concurrent.ConcurrentHashMap

/**
 * 「长按连续触发」的外部终止上限（毫秒）：距按下超过它仍未见抬手，视为 UP 已丢
 * （锁屏打断 / 非FLAG_CANCELED 的丢弃），强制停掉自循环派发链。
 */
private const val REPEAT_MAX_MS = 30_000L

/**
 * 「松手才触发」的**兜底等待**（毫秒）：长按到点之后再等这么久还没见到抬手，就按「UP 已丢」处理 ——
 * 就地执行一次，并把这一次按压封掉（见 `Pending.closedWithoutUp`）。
 *
 *  为什么必需：这一档把**唯一一次**执行押在抬手事件上。默认时序没有这个问题（到点已经执行过），
 *  而这里 UP 一丢就什么都不执行，表现和「这颗键坏了」一模一样 —— 与连续触发那条同一个失败面
 *  （那边有 `REPEAT_MAX_MS` 兜底，这边原本一条都没有）。
 *
 *  为什么是 15s：正常抬手在几十～几百毫秒内到；15s 之外还按着只有两种可能 —— UP 真丢了，
 *  或者用户刻意按住超过 15s。后者提前执行一次也远好过**什么都不做**，所以宁可这样划界。
 */
private const val RELEASE_FALLBACK_MS = 15_000L

/**
 * 唤醒锁比双击窗口多留的余量（毫秒）。
 *
 *  窗口那一枪要等 `postDelayed` 到点才会跑主 looper 上的回调，末段那几毫秒落在余量里，
 *  否则窗口走完、枪还没响的那一瞬设备就能睡着，窗口又白等。
 */
private const val AWAKE_MARGIN_MS = 500L

/**
 * 按键的手势判定状态机 —— 本模块的核心逻辑。
 *
 * 线程归属：`interceptKeyBeforeQueueing` 由 InputReader / Dispatcher 线程调，计时器走调用方
 * 给的 `handler`（main looper）—— `Pending` 的字段被这两条线程**都写也都读**（输入线程写
 * `sawFirstRelease` / `pressAt`，主 looper 那一枪写 `longPressAt` / `longPressFired`）。所以：
 *  · 跨线程的字段一律 `@Volatile`，**没有例外**：`doubleFired` 的写者除了输入线程，
 *    还有 [reset] 的两条外部调用路径 —— 主 looper 的连发任务、以及配置广播线程
 *    （`SideKeyInterceptor.cancelPending`）。它不参与「先判长按还是先判双击」那种读改写竞态，
 *    但清零必须让输入线程看得见，否则上一按的标记会漏到下一按。
 *  · 抬手时**摘掉**长按那一枪（[cancelLongPressShot]）：到点读一眼 `sawFirstRelease` 是「再看一眼」，
 *    摘枪是「到点之前就没了」，后者与线程调度无关；
 *  · 但 `check → act` 那几段仍无锁，极端竞态下「既判长按又判单击」只是变小、没消失 ——
 *    彻底收口要把状态机归到一个线程上。也不能改用 `handler.post`（`onIntercept` 须同步返回是否接管）。
 *
 * ## 时间基准一律 `elapsedRealtime()`
 *
 *  不用 `uptimeMillis()`：它在**深度睡眠里不走**。熄屏按一下、抬手之后设备立刻睡着时，
 *  「双击窗口」那一枪（`postDelayed`，按 uptime 排）根本不会到点，而窗口的截止时刻却还停在
 *  「刚刚」—— 下一次按下（真实过了几秒）会被判成双击、并把前一下的单击吞掉。真机日志：
 *  熄屏按一下没有单击，4.6 秒后再按一下却判成「双击」。
 *  `elapsedRealtime()` 含睡眠，窗口按真实时间走，两处口径也就一致了（转发给宿主的
 *  `sent_at` 用的也是它）。
 *
 * ## 熄屏也判双击（窗口那一段把 CPU 顶醒）
 *
 *  熄屏后设备很快进深睡，`postDelayed` 按 uptime 排、深睡里不走 ⇒ 窗口那一枪不到点。
 *  所以排窗时先请装配方顶住 CPU（[holdAwake]，屏幕亮着时它什么都不做），让 CPU 在这一个
 *  窗口里继续走：熄屏也能判双击，代价是熄屏单击要晚一个窗口（`doubleClickMs`）才执行。
 *  这是取舍 —— 当初「熄屏抬手就当单击」是为了熄屏即时响应，但它把双击整档废掉了。
 *
 *  成员数贴着 `TooManyFunctions` 的阈值：单击 / 双击 / 长按 / 连续触发各有一套计时与取消，
 *  拆文件就得把 `Pending` 与那三个 `Runnable` 一起搬出去 —— 状态机被切成两半更难跟。
 */
internal class GestureDetector(
    private val handler: Handler,
    /**
     * 每判出一个手势回调一次（链路自检记「最后一次判出手势的时刻」）。
     *
     * 由装配方注入（`KeyHooks` 装配时传 `noteGesture`），判定器自己不认识 `KeyHooks` ——
     * 直接回写那个单例会形成 `inject.input` 与 `inject` 的包级环。
     */
    private val onGestureNoted: () -> Unit,
    /**
     * 判定出一个手势就回调一次。
     *
     * 第四个参数是「长按连续触发」的重复派发标记：只有长按会重复，
     * 重复那几次不能当新的一次按键（据此跳过振动反馈）。
     *
     * 前两个参数都是**判定层自己的**类型（[KeyRef] / [Gesture]）：判定器不认识配置、不认识动作，
     * 也不认识哪颗键绑了什么 —— 那套翻译在装配方（见 `inject/key/GestureBridge`）。
     */
    private val onGesture: (KeyRef, Gesture, ChainSpec, Boolean) -> Unit,
    /**
     * 「屏幕黑着的话，这段时间里别让 CPU 睡」—— 熄屏排双击窗口时用（见类注释「熄屏也判双击」）。
     *
     *  亮着时实现里什么都不做：判定器于是不需要单独知道屏幕状态 —— **「熄屏才顶」是唤醒锁
     *  自己的前置条件**，那件事归装配方（它才拿得到 `PowerManager`）。
     *  由装配方注入（拿借来的 Context 取服务，见 `KeyHooks.holdAwake`）：判定器不碰 Context，
     *  注入侧也不许拿系统进程自己的 Context 取服务。实现必须是「带超时、不主动放」的那种 ——
     *  漏放一次就是 CPU 再也不睡，比多醒几百毫秒严重得多。
     */
    private val holdAwake: (Long) -> Unit,
) {
    /**
     * 一个键的待定状态 —— 字段被两条线程读写，跨线程的一律 `@Volatile`（见类注释）。
     *
     *  `@Suppress("LongParameterList")`：这不是「参数太多、该拆对象」那种函数，而是一份**状态表**
     *  ——每一格都是独立的一个状态位 / 一个待摘的定时器句柄，拆成子对象只是把它们挪个地方，
     *  判定处还得一层层解引用。参数个数就是状态位数。
     */
    private class Pending(
        @Volatile var longPressAt: Long = 0L,
        /**
         * 这一枪长按是在第几击排的（1 = 第一按的长按，2/3/4 = 「某击后长按」）。
         *
         *  到点时拿它与当前击数比：击数超过它就说明用户还在连击，这一枪作废
         *  （见 `ClickChainMath.longShotStillWaiting`）。**必须与 `longPressAt` 一起定格**，
         *  否则连击链往前走了之后，旧那一枪拿到的是新击数 —— 判据永远成立，第 N 击按住会在
         *  第 N+1 击期间凭空判一次长按。
         */
        @Volatile var longShotClicks: Int = 1,
        @Volatile var doubleWindowAt: Long = 0L,
        /**
         * 这一枪双击窗口的长度（`onKeyUp` 排窗时按当时的配置写死）。
         *
         * 必须在排窗那一刻**定格**：`doubleClickMs` 是 volatile，排窗时读一次、到点再读一次，
         * 中途用户改了「单击延迟」就会让两处口径不一致 —— 判定用的窗口与排出的窗口不是同一个，
         * 300ms 内的合法新单击可能被误吞。
         */
        @Volatile var doubleWindowMs: Long = 0L,
        @Volatile var sawFirstRelease: Boolean = false,
        /**
         * 本次按下已经判过长按。
         *
         * 必须单独一个字段：长按定时器触发时会清零 `longPressAt`，用 `longPressAt == 0L` 当判据，
         * 抬手时那个判断恒为假，一次按键会既判长按又判单击。
         */
        @Volatile var longPressFired: Boolean = false,
        /**
         * 本次按下已经判过双击。
         *
         * 与 longPressFired 同理、也是必须的：判双击发生在第二次按下那一刻，而第二次抬手照样会走
         * `onKeyUp`，没有这个标记就会再开一个单击窗口、把双击变成「双击 + 单击」。
         */
        @Volatile var doubleFired: Boolean = false,
        /**
         * 这一次连击链已经数到第几击（`reset` 清零）。
         *
         *  「双击」是它的第 2 档特例：`clicks == 2` 时行为与原先完全一致。第 3 击起的档位来自
         *  配置里开着那几档多击（「按键绑定」页的三击 / 四击那两页，也可以手改配置），
         *  数到第几击算够由装配方算好放在 `ChainSpec.judgeCap` 里（= 这一档真的判得到的最高击数）。
         */
        @Volatile var clicks: Int = 0,
        /**
         * 本次按下的时刻（`onKeyDown` 里写、`reset` 里清）。
         *
         * 用来判「这一下是不是已经被直判过了」—— 直判与 DOWN/UP 是同一次按压的两种形态。
         * 必须是时刻、不能只用一个布尔：布尔会被上一次按压的直判污染。
         */
        @Volatile var pressAt: Long = 0L,
        /** 「长按连续触发」正在跑的重复任务（抬手 / 重置时取消）。 */
        @Volatile var repeatRunnable: Runnable? = null,
        /**
         * 「松手才触发」的兜底那一枪（见 [RELEASE_FALLBACK_MS]），抬手 / 重置时取消。
         */
        @Volatile var releaseFallbackRunnable: Runnable? = null,
        /**
         * 这一次按压已经**替系统补过抬手**（UP 丢了，兜底执行过）。
         *
         *  置上之后，那个**迟到**的 UP 只做清理、不再派发 —— 否则这一按会执行两次。
         *  它只与 `longPressFired` 一起读（都在 `synchronized(p)` 里），见 [finishLong]。
         */
        @Volatile var closedWithoutUp: Boolean = false,
        /**
         * 长按那一枪本身（`postDelayed` 的那个 Runnable），抬手 / 重置时摘掉（[cancelLongPressShot]）。
         *
         * 为什么要把 Runnable 存下来：原来只在到点时读一眼 `sawFirstRelease` 决定响不响，而那次读
         * 跨线程 —— 读到陈旧值就是「明明抬手了还判长按」。摘枪是确定的，不依赖那次读。
         */
        @Volatile var longPressRunnable: Runnable? = null,
        /**
         * 双击窗口那一枪（`postDelayed` 的那个 Runnable），抬手 / 重置 / 排新枪时摘掉。
         *
         * 与 [longPressRunnable] 同一个道理，原来它**没存**（只在到点时读状态），于是
         *  `reset()` 摘不掉它、也没法判「这一枪属于哪一次按压」—— 迟到的旧窗口会读到后来那次
         *  按压的 `sawFirstRelease` / `doubleWindowAt`，抢先补一次单击并把标志清掉。
         */
        @Volatile var doubleWindowRunnable: Runnable? = null,
    )

    private val pendingByKey = ConcurrentHashMap<KeyRef, Pending>()

    /**
     * 判定器的**串行闸** —— 所有公开入口都过它。
     *
     *  正常按压来自输入线程，但 `HeldPresses` 的「到点补发」跑在 main looper 上：两条线程可能
     *  同时进同一个键的 `Pending`（前一次按压还在窗口里、后一次已经按下来），`synchronized(p)`
     *  只盖住其中两小段，中间那些读改写会交叉。表现是快速连按时「偶尔少判一次 / 多判一次」。
     *  入口处串起来就够：内部不再阻塞（没有 IO、没有等待），不会把输入线程钉住。
     */
    private val lock = Any()

    /**
     * 取（必要时建）某个键的待定状态。
     *
     * 用 `computeIfAbsent` 而不是 Kotlin 的 `getOrPut`：后者是「先取后写」，
     * 并发首按（两条线程同时进）会各建一个 `Pending`、先写进去的那份状态被丢掉。
     */
    private fun pending(id: KeyRef): Pending = pendingByKey.computeIfAbsent(id) { Pending() }

    /**
     * ROM **已经把手势判好**的那一档（压感拍照键的 767 短按 / 768 长按 / 769 双击）——
     * 直接派发，不进时长判定。
     *
     *  为什么不能喂 [onKeyDown] / [onKeyUp]：ROM 判成双击时**只发 769 这一个码**（不会先发
     *  两次 767），靠「两次按下落在 doubleClickMs 内」永远等不到第二次 —— 喂进来只会被判成
     *  单击。反过来，把 769 当一次普通按压、又按「双击窗口」等下去，就变成「双击绑的动作
     *  永远不执行、单击绑的动作被双击触发」。
     *
     *  先 [reset]：同一颗键上一次按压可能还挂着长按枪 / 双击窗（例如按住途中被 ROM 判成
     *  双击），不清的话那两枪会在这次派发之后再响一次，一次按压执行两个动作。
     */
    fun onRomGesture(
        id: KeyRef,
        gesture: Gesture,
        config: ChainSpec,
    ) = synchronized(lock) { onRomGestureLocked(id, gesture, config) }

    private fun onRomGestureLocked(
        id: KeyRef,
        gesture: Gesture,
        config: ChainSpec,
    ) {
        reset(id)
        // 判据级（与「双击」「长按」那几行同一档）：这条是「ROM 换了码 / 码的含义变了」时
        //  唯一能看出来的凭据 —— 只有它会把「按这个码等于这个手势」写进日志。
        XLog.w("${id.name}：${gesture.label}（ROM 已判好的手势码）")
        dispatch(id, gesture, config, repeat = false)
    }

    /** 一次按键按下。 */
    fun onKeyDown(
        id: KeyRef,
        config: ChainSpec,
        now: Long = SystemClock.elapsedRealtime(),
    ) = synchronized(lock) { onKeyDownLocked(id, config, now) }

    private fun onKeyDownLocked(
        id: KeyRef,
        config: ChainSpec,
        now: Long,
    ) {
        val p = pending(id)

        //  这一次按下走哪一支 —— 窗口内接着数 / 上一次的窗口过期没跑到 / 全新一轮。
        //  判据收在 `core/judge/ClickChainMath.pressEntry`：`:core:test` 里钉着「差 1ms」那种边界。
        val entry = pressEntry(now, p.sawFirstRelease, p.doubleWindowAt)

        // 窗口内又来一次按下 → 连击链 +1；数到这颗键配的最高档就地派发（双击就是这一档的 n=2）
        if (entry == PressEntry.CONTINUE) {
            val maxClicks = config.judgeCap
            p.clicks += 1
            //  每一击都要刷新按下时刻：`onKeyUp` 那条「按住 Xms」判据（与「立即触发单击」的
            //  同一次按压认领）都读它，只记第一击会把累计时长报成单次按住时长。
            p.pressAt = now
            //  ——「单击后长按」：第 2 击这一按下要能变成长按 ——
            //  这一档与双击**互斥**：第 2 击快速抬起 ⇒ 双击（下面那两条分支照常收尾），
            //  按住超过长按阈值 ⇒ 派发 `ClickThenLong`（见 scheduleLongPress 里那一支）。
            //  所以两条路都要保留：既排长按枪，又按原样让抬手能派发双击。
            //  判据用 **`clickThenLongOn`（开关）**，不是「有动作」：
            //  动作设成无操作时这一档**仍然要认**、第二击按住照样归它，只是不执行任何命令。
            //  按「有动作」判的话，第二击会落到下面「数到封顶」那一支 ⇒ 报 `Click(2)` ⇒
            //  执行侧对没有动作的档逐级回退 ⇒ **退成单击命令**（用户口径：
            //  「单击后长按为无操作后，执行手势会触发单击命令」，2026-11-15）。
            //  第几击之后该收哪一支，判据收在 `core/judge/ClickChainMath.chainStep`
            when (chainStep(p.clicks, maxClicks, config.thenLongClicks)) {
                ChainStep.CHAINED_WAITING -> {
                    //  后面还有档位要等（多击 / 更长的后长按）：照原样继续等，只是顺手把长按枪排上。
                    //  到点时若仍停在那一击 ⇒ 判「第 ${p.clicks - 1} 击后长按」；已经数到下一击 ⇒
                    //  那一枪自己作废（判据见 `longShotStillWaiting` 的 `clicks <= shotClicks`）。
                    XLog.w("${id.name}：第 ${p.clicks} 击（这颗键配到第 $maxClicks 击，也可以按住变长按）")
                    p.sawFirstRelease = false
                    p.doubleWindowAt = 0L
                    p.longPressAt = now + (config.thenLong[p.clicks]?.pressMs ?: config.clickThenLongPressMs).toLong()
                    scheduleLongPress(id, config)
                }

                ChainStep.CHAINED_FINAL -> {
                    //  这一击就是链的最后一击（后面没有更高档）：抬手 ⇒ 普通连击，按住 ⇒ 后长按。
                    //  **不能 reset**（会摘掉刚排上的长按枪），状态自己手工收：`doubleFired` 让抬手
                    //  派发 `Click(clicks)`，`longPressFired` 由那一枪到点置上后抬手走 finishLong。
                    XLog.w("${id.name}：第 ${p.clicks} 击（也可以按住变长按）")
                    p.sawFirstRelease = false
                    p.doubleWindowAt = 0L
                    p.doubleFired = true
                    p.longPressAt = now + (config.thenLong[p.clicks]?.pressMs ?: config.clickThenLongPressMs).toLong()
                    scheduleLongPress(id, config)
                }

                ChainStep.KEEP_WAITING -> {
                    //  还没到最高档：继续等下一击。**不 reset、也不再排长按枪**（连击中不会变长按）。
                    //  两种判定时机在这一步的差别：收集多击的窗口从**首击按下**起算、不因这一下
                    //  而延长（所以保留 `doubleWindowAt`）；逐次等则由抬手重新起算（先清掉，
                    //  抬手那一刻再排）。
                    XLog.w("${id.name}：第 ${p.clicks} 击（这颗键配到第 $maxClicks 击）")
                    p.sawFirstRelease = false
                    if (!config.fixedWindowStart) p.doubleWindowAt = 0L
                }

                ChainStep.FIRE -> {
                    //  **数到这一档的最大多击手势就当场判**，两种判定时机**都是**这个行为
                    //  （用户口径：「窗口内收集到视为触发」关着时也一样）。
                    //  已经收够档位了，再等窗口不会多出任何东西 —— 窗口里只可能是第 N+1 下，
                    //  而它已经超出这颗键配的档位（`judgeCap` 之外那几下本来就要夹回去）。
                    // 「判出手势」这几行是验收判据链的第二环（见 AGENTS.md 二、1.2）——
                    // 必须是 W：注入侧的 i/d 在 LSPosed 日志页里看不到。
                    XLog.w(if (p.clicks == 2) "${id.name}：双击" else "${id.name}：${p.clicks} 击")
                    val firedClicks = settle(id, p.clicks, config)
                    reset(id)
                    // reset 会把这个标记与击数一起清掉，所以在 reset 之后再置位：
                    // 这一下的抬手属于连击链的最后一击，`onKeyUp` 要据此**派发**（而不是再开窗口）。
                    p.doubleFired = true
                    p.clicks = firedClicks
                    //  **派发挪到抬手**（见 onKeyUp 的 doubleFired 那一支）。原来在这里当场派发，
                    //  真机踩到两条：
                    //   · ROM 的组合键窗口：电源键按着的时候注入音量键，`PhoneWindowManager` 会把它当
                    //     「电源 + 音量」那一手（真机日志 `handleKeyGestureEvent: gestureType=56`
                    //     紧跟 `mIsPowerKeyDown = true`）整条吞掉 —— 表现就是「自定义电源键双击绑定
                    //     系统按键，一点反应都没有」；
                    //   · 触发键自己还按着就注入，本身就容易和这对键的组合语义打架。
                    //  代价只是把这一下推迟到抬手（几十毫秒），手感上看不出来。
                }
            }
            return
        }

        //  上一次那一下的窗口**已经过期、那一枪却还没跑到**（主 looper 忙，或排在长按枪之后）：
        //  这时不能直接往下重置 —— `doubleWindowAt` 一清，那颗迟到的枪到点就判「属于上一次按压」
        //  直接作废（见那个 shot 的 `stale` 分支），前一次的单击就此丢掉：连点两下只出一次动作。
        //  所以先把它**当场补派发**掉、把枪摘了，再按新的一下重置。
        //  判据见 `pressEntry` 的 CATCH_UP 那一支：首击已抬手、窗口已排、且已过期。
        if (entry == PressEntry.CATCH_UP) {
            val pendingClicks = settle(id, fireCount(p.clicks, config.judgeCap), config)
            p.doubleWindowRunnable?.let { handler.removeCallbacks(it) }
            p.doubleWindowRunnable = null
            p.sawFirstRelease = false
            p.doubleWindowAt = 0L
            p.longPressAt = 0L
            p.pressAt = 0L
            XLog.w(
                if (pendingClicks == 1) {
                    "${id.name}：单击（窗口已过期、那一枪没跑到，当场补）"
                } else {
                    "${id.name}：$pendingClicks 击（窗口已过期、那一枪没跑到，当场补）"
                },
            )
            fireClicks(id, config, pendingClicks)
        }

        p.sawFirstRelease = false
        p.longPressFired = false
        p.doubleFired = false
        //  这一位描述的是**某一次按压**：新的一下按下来就作废（上一按的 UP 真丢了时，
        //  `reset` 没机会清它 —— 兜底那条路之后就没有抬手了）
        p.closedWithoutUp = false
        p.clicks = 1
        p.longPressAt = now + config.longPressMs
        // 记下这一下是什么时候按下的 —— onKeyUp 的「立即触发单击」靠它认领同一次按压的直判
        p.pressAt = now
        //  窗口一律由**抬手**那一刻起算（两种判定时机都一样，差别只在后续抬手刷不刷新，
        //  见 onKeyUp 那条分叉）。按下时按住多久都不吃掉窗口预算。
        p.doubleWindowAt = 0L

        scheduleLongPress(id, config)
    }

    /** 一次按键抬起。 */
    fun onKeyUp(
        id: KeyRef,
        config: ChainSpec,
        now: Long = SystemClock.elapsedRealtime(),
    ) = synchronized(lock) { onKeyUpLocked(id, config, now) }

    private fun onKeyUpLocked(
        id: KeyRef,
        config: ChainSpec,
        now: Long,
    ) {
        val p = pending(id)
        //  **孤立抬手**（只看到 UP、没看到 DOWN）：`pressAt` 只在 `onKeyDown` 里写。
        //  常见来路是「模块在按下之后才装好」或者上一次按压的 DOWN 被别的接管点吞了。
        //  照旧判：用户确实按了这一下，宁可补一次单击，也别让他觉得「按了没反应」；
        //  但这一行必须留着 —— 否则日志里只有 UP、没有 DOWN，看起来像判定器漏了一条。
        //  双击的第二下抬手也满足 `pressAt==0`（判双击时 `reset` 已经清掉它）—— 那不是孤立抬手，
        //  它下面会被 `doubleFired` 那一支收尾，所以这一行只在**没判过双击**时打。
        if (p.pressAt == 0L && !p.doubleFired) {
            XLog.w("${id.name}：只收到抬手（没见到按下）⇒ 按孤立 UP 处理（补判一次单击）")
        }

        // 判据级：这一次按压按住了多久 —— 「长按没反应」最缺的就是这个数。
        //   按住 7ms 而用户自称按住不放 ⇒ 这颗键上报的是「按下即抬起」的一对事件，
        //    靠时长判长按先天不成立（长按枪在抬手那一刻就被摘了），只能靠 ROM 换码；
        //   按住 800ms 却没判出长按 ⇒ 问题在阈值配置或下面那三条栅栏，与这颗键无关。
        //   孤立抬手（`pressAt == 0`）不打：上面那行已经交代清楚了，再打一个负数只会误导。
        //  阈值一起打出来：用户按住 250ms、阈值是 500ms 时，两个数并排就能看出是「按得不够久」。
        if (p.pressAt != 0L) {
            XLog.w("${id.name}：按住 ${now - p.pressAt}ms（长按阈值 ${config.longPressMs}ms）")
        }

        // 抬手 ⇒ 长按那一枪作废。**摘枪**，不是只靠到点读一眼 `sawFirstRelease`：那次读跨线程，
        //  读到陈旧值就是「明明抬手了还判长按」。长按延迟压到 100ms 这一档时，抬手与到点只隔
        //  几毫秒，正是这种读最容易失手的位置。
        //
        //  **这一小段与长按那一枪互斥**（同一把 `p` 锁）：两边都是「读状态 → 派发」，
        //  抬手先拿到锁 ⇒ 枪到点时看到 `sawFirstRelease` 已置、作废；枪先拿到锁 ⇒
        //  `longPressFired` 已置，抬手只收尾、不再补一次单击。没有这把锁时两者能同时通过判定，
        //  一次按压会既执行长按动作、又执行单击动作。
        val longPressed =
            synchronized(p) {
                p.sawFirstRelease = true
                p.longPressFired
            }
        cancelLongPressShot(id)

        //  **两种判定时机在这里分叉**（用户口径，两者差别必须明显）。两种都从**抬手**
        //  起算（按下时按住多久都不吃掉窗口预算），差别只在**后续的抬手刷不刷新它**：
        //  · 固定窗口起点（`fixedWindowStart`）：只在**第一击抬手**排一次，之后
        //    每一击抬手都不延长 —— 一个窗口内收集到几击就算几击。
        //  · 每次松手重新起算（`fixedWindowStart` 为假）：每次抬手都把截止推到「此刻 + 一个窗口」。
        //
        //  这一支走哪一条，判据收在 `core/judge/ClickChainMath.releaseStep`；
        //  分支的顺序就是优先级：长按收尾压过一切，连击链收线次之，再往下才轮到排窗口。
        when (
            releaseStep(
                longPressFired = longPressed,
                doubleFired = p.doubleFired,
                clicks = p.clicks,
                cap = config.judgeCap,
                fixedWindowStart = config.fixedWindowStart,
                windowAt = p.doubleWindowAt,
                now = now,
            )
        ) {
            // 长按已在按下期间触发过 —— 抬手不再重复判单击（判据是 longPressFired，不是 longPressAt）
            ReleaseStep.FINISH_LONG -> {
                // 长按这一档在抬手时还要做什么（松手才触发 / 松手再执行另一个动作 / 只清状态）
                finishLong(id, config)
            }

            // 双击已经判过 —— 这次抬手是双击的第二下：**到这里才派发**（理由见 onKeyDown 里那段）。
            // 也不能再开一个单击窗口，否则 `doubleClickMs` 之后会补一次单击，双击变成「双击 + 单击」两下
            ReleaseStep.FIRE_CHAIN -> {
                fireChainResult(id, config)
            }

            //  **后面没有档位要等** ⇒ 抬手当场判单击，不排窗口。
            //
            //  `judgeCap` 按**档位开关**算（`doubleClickOn` / `extraClicksOn` / `clickThenLongOn`）：
            //  三样都关着时它就是 1，那个窗口里只可能等来「第二下」，而第二下没有动作可执行 ——
            //  等它纯粹是把单击推迟一个窗口。
            //  反过来，**多击开关开着时这一支不成立**：单击就要等满窗口（用户口径「开了就要等，
            //  不想等就把它关掉」—— 关掉之后第二下按下就是新的一轮）。
            //
            //  参与组合的那一份等待不在这里：`HeldPresses` 已经按组合窗口等过了（那颗键的按下
            //  是窗口结束后才补发进来的），所以这里不必再压一次。
            //
            //  长按那一档不受影响：`longPressFired` 在上面已经判过了（长按有动作时会更早走 FINISH_LONG）；
            //  长按**没绑**动作时这一支直接 `reset` 把枪摘掉 —— 按住什么都不做，抬手就是单击。
            ReleaseStep.SINGLE_NOW -> {
                reset(id)
                XLog.w("${id.name}：单击（后面没有多击手势要等）")
                dispatch(id, Gesture.Click(1), config, repeat = false)
            }

            //  首击已经排过窗口、而它还没到：交给那一枪
            ReleaseStep.STILL_WAITING -> {
                //  什么都不做 —— 窗口到点由 `scheduleDoubleWindow` 那一枪收尾
            }

            //  那个窗口已经到点、那一枪却没跑到：当场按实际击数判
            ReleaseStep.FIRE_EXPIRED -> {
                val fired = settle(id, fireCount(p.clicks, config.judgeCap), config)
                reset(id)
                XLog.w(if (fired == 1) "${id.name}：单击（窗口已结束）" else "${id.name}：$fired 击（窗口已结束）")
                fireClicks(id, config, fired)
            }

            //  从这次抬手起算一个窗口 —— 固定窗口起点的首击、以及逐次等那一档的每一次抬手
            ReleaseStep.START_WINDOW -> {
                // `sawFirstRelease` 在上面那段临界区里已经置上了（与长按枪互斥的那一笔）
                // 窗口长度在这一刻定格（见 Pending.doubleWindowMs）：排窗用的窗口与到点判定用的窗口
                // 必须是同一个数，否则中途改「等待窗口」会让两者悄悄变成两个数。
                // **取 `clickWindowMs` 而不是 `doubleClickMs`**：逐次等读的是那一档自己的
                //  「多击窗口」（长度由 `ChainSpec.clickWindowMs` 定，排窗那一刻定格）。
                val window = config.clickWindowMs
                p.doubleWindowMs = window
                p.doubleWindowAt = now + window
                keepAwakeFor(id, window)
                scheduleDoubleWindow(id, config)
            }
        }
    }

    /**
     * 一杆判定枪挂上后让 CPU 醒到它到点 —— 所有延时判定枪共用这一个出口。
     *
     *  深睡里 `postDelayed` 不走，干等就是「按了没反应」；每一杆要定点执行的枪都排一段
     *  [delayMs] + [AWAKE_MARGIN_MS] 的唤醒锁，代价是熄屏单击要晚一个窗口才执行（用户定的
     *  取舍：延时手势不能没有）。亮着时这一下什么都不做。
     *
     *  **排到主线程去执行，不在锁内做**：调用点都握着 `lock`，而顶 CPU 要借 Context、
     *  要拿 PowerManager，都是系统调用 —— 同一刻按下的另一颗键会排在 `lock` 上等它们。
     *  post 出去的那一段在锁释放之后才跑，顺序上仍是「先排枪、再顶 CPU」。
     *
     *  顶多久由 [holdAwake] 的截止时间去重收口：一次按下排的几杆枪里只有最晚到点的那一杆
     *  真正拿锁，不会每杆各醒一段、把短锁叠在长锁上。总开关也在那里统一判。
     */
    private fun keepAwakeFor(
        id: KeyRef,
        delayMs: Long,
    ) {
        handler.post {
            try {
                holdAwake(delayMs + AWAKE_MARGIN_MS)
            } catch (e: Throwable) {
                XLog.w("${id.name}：没顶住 CPU，熄屏这一按可能判不出手势：${e.javaClass.simpleName}", e)
            }
        }
    }

    /**
     * 连击链收尾（`doubleFired` 那一支）：抬手这一刻才派发 —— 双击就是这条链的 n=2，
     * 判在按下那一刻、派发在抬手（理由见 `onKeyDownLocked` 里 `doubleFired` 那一段）。
     *
     *  **`doubleFired` 这个名字比它的含义窄**：它表示「连击链已经收线、抬手时按数到的击数派发」，
     *  不一定是双击 —— 「单击后长按」把 [Config.judgeCap] 抬到 2 时，**只按了两下、什么长按都没做**
     *  的正常单击连击也走这一支。所以这一层不能假设「到这里就一定是双击」。
     */
    private fun fireChainResult(
        id: KeyRef,
        config: ChainSpec,
    ) {
        val p = pending(id)
        //  再取一次末档：`FIRE` 那一支已经在 `p.clicks` 上取过，但万一有别的路径把击数原样留过来，
        //  这里取一次是幂等的（取完的结果本身就在档位表里）
        val firedClicks = settle(id, p.clicks, config)
        p.doubleFired = false
        reset(id)
        fireClicks(id, config, firedClicks)
    }

    /**
     * 收线时把**击数**落到一个开着的点击档上 —— 落在空档里就打一行 w 说明按几击执行。
     *
     *  纯判据在 `core/judge/settleClicks`（那里有单测），`w` 留在这里：判定层不引日志出口。
     *  这一行是排查「按了三下什么都没发生」的第一个落点 —— 开了双击 + 四击时三击正好是空档，
     *  不写这一行，日志里只有「3 击」然后没有任何「已执行」。
     */
    private fun settle(
        id: KeyRef,
        raw: Int,
        config: ChainSpec,
    ): Int {
        val settled = settleClicks(raw, config.clickTiers)
        if (settled != raw) {
            XLog.w("${id.name}：$raw 击落在没开的档位上 ⇒ 按 $settled 击执行")
        }
        return settled
    }

    /**
     * 按**数到的击数**派发一次单击连击 —— 双击那一档关着时，两击拆成两次单击。
     *
     * ## 为什么必须拆
     *
     *  双击关着时装配方根本不会给这一档派发（那一档在执行侧就是
     *  无操作）。而「单击后长按」开着会把 `judgeCap` 抬到 2、连击链必须数到第 2 击才收线 ——
     *  于是**两下轻点必然被判成 `Click(2)`**：动作是无操作 → 执行侧只剩「无操作时振动」那次
     *  回执，用户看到的是「按两下什么都没发生，还振了一下」。
     *
     *  早先那版靠 `doubleFallsBackToSingles` 判据兜这件事，`1c4f833` 删掉它时给的替代说法是
     *  「想两下各算一次单击就关掉『启用双击』」—— 那句只在双击是**链尾**时成立：一旦
     *  「单击后长按」（以后还有三击 / 四击）把链拉长，关掉双击并不能让第二下当场判单击。
     *  所以判据落在这里：**双击这一档关着 ⇒ 两击就是两次单击**，与链有多长无关。
     *
     *  只拆 2 击：双击是唯一「关掉之后就没有对应档位」的击数；3 击 / 4 击关着时
     *  `judgeCap` 根本数不到那一档，走不到这里。
     */
    private fun fireClicks(
        id: KeyRef,
        config: ChainSpec,
        clicks: Int,
    ) {
        if (clicks == 2 && !config.doubleClickOn) {
            XLog.w("${id.name}：两击按两次单击派发（双击这一档关着）")
            dispatch(id, Gesture.Click(1), config, repeat = false)
            dispatch(id, Gesture.Click(1), config, repeat = false)
            return
        }
        dispatch(id, Gesture.Click(clicks), config, repeat = false)
    }

    /**
     * 清空某个键的状态与计时器（含「长按连续触发」正在跑的重复任务）。
     *
     * @param id `null` = **所有键**。配置里任意一颗键从「接管」翻成「不接管」时用
     *   （见 `SideKeyInterceptor.cancelPending`）：只清一颗的话，关掉某一颗自定义键时
     *   它按住不放的那一下会一路派发到连发上限。没有待定手势时是空操作。
     */
    fun reset(id: KeyRef?) = synchronized(lock) { resetLocked(id) }

    private fun resetLocked(id: KeyRef?) {
        if (id == null) {
            for (k in pendingByKey.keys.toList()) reset(k)
            return
        }
        val p = pending(id)
        cancelLongPressShot(id)
        cancelReleaseFallback(id)
        p.repeatRunnable?.let { handler.removeCallbacks(it) }
        p.repeatRunnable = null
        // 双击窗口那一枪也要摘：它与长按枪一样是「到点才读状态」，留着会在下一次按压期间醒来
        p.doubleWindowRunnable?.let { handler.removeCallbacks(it) }
        p.doubleWindowRunnable = null
        p.longPressAt = 0L
        p.doubleWindowAt = 0L
        p.doubleWindowMs = 0L
        p.sawFirstRelease = false
        p.longPressFired = false
        p.doubleFired = false
        p.closedWithoutUp = false
        p.clicks = 0
        p.longShotClicks = 1
        p.pressAt = 0L
    }

    private fun scheduleLongPress(
        id: KeyRef,
        config: ChainSpec,
    ) {
        // 这一枪属于哪一次按下：`pressAt` 就是那一次按下的时刻（`onKeyDown` 写、`reset` 清）。
        // 到点时它变了（中途又按过一次）或清零了（抬手 / 重置过）⇒ 这一枪作废；
        // 否则第 1 次排下的枪会在第 N 次按住期间醒来，凭空判出一次长按。
        val p0 = pending(id)
        val downAt = p0.pressAt
        val shotClicks = p0.clicks
        cancelLongPressShot(id)
        // 身份标记与 shotClicks 在排枪这一刻一起定格：别处（上一次连击 / 双击收尾）留下的旧值
        // 不得参与判定 —— shotDecision 也按这一刻的击数判这一枪是否还在等。
        p0.longShotClicks = shotClicks
        //  按**截止时刻**排枪，不是按「现在 + 阈值」：参与组合的那一按由 `HeldPresses` 带着
        //  真实按下时刻补发进来（`onKeyDown` 的 `now` 早于现在），这一刻距截止可能已经不足一个
        //  阈值 —— 按现在排会把长按整体推后一个窗口。截止已经过去（窗口比阈值长）就取 0：
        //  窗口一到就判，那是这一按最早能被判出来的一刻。
        val delay = (p0.longPressAt - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        val shot =
            Runnable {
                try {
                    val p = pending(id)
                    p.longPressRunnable = null
                    if (p.pressAt != downAt) {
                        XLog.w("${id.name}：这一枪属于上一次按下（已作废），不判长按")
                        return@Runnable
                    }
                    // 这一枪排在第几击，到点就必须还在那一击：击数变了（数到下一击、或被 reset
                    // 清回 0）都不是这一击的长按。判据读当前击数而非 longShotClicks —— 后者是
                    // 排枪时定格给 shotDecision 用的，拿它在这里反查会读到别的枪写下的值。
                    if (p.clicks != shotClicks) {
                        XLog.w("${id.name}：这一枪属于上一击（已作废），不判后长按")
                        return@Runnable
                    }
                    // 到点了还没抬手 → 长按。
                    // 若转发顺序是先 SINGLE 后 DOWN，那个 DOWN 会把 `longPressAt` 重新排上，
                    // 一个 `longPressMs` 之后照样判长按 ⇒ 又是两个动作。
                    // 状态位在锁里读改（与抬手那一段互斥），**派发留在锁外**：
                    //  dispatch 会发广播，不该占着这把锁。
                    //
                    // 三条栅栏哪一条没过：到点却没判时，这是唯一能把「按住够久但被作废」与
                    //  「压根没排上枪」分开的证据 —— 全静默的话，两种故障在日志里长得一模一样
                    //  （只有一条 DOWN/UP，没有「长按」那行）。攒成一句在**锁外**打：日志出口要走
                    //  logd，与 dispatch 同理，不该占着这把状态锁。
                    when (shotDecision(id, config)) {
                        //  这一枪排在第几击上，就对应「第几击后长按」（`count` = 击数 - 1）
                        SHOT_CHAINED -> fireChained(id, config, downAt, count = (pending(id).clicks - 1).coerceAtLeast(1))

                        SHOT_LONG -> fireLong(id, config, downAt)

                        else -> Unit
                    }
                } catch (e: Throwable) {
                    // 计时器跑在 system_server 主线程上，抛出去就是整机崩
                    XLog.w("长按判定失败（忽略）：${id.name}", e)
                }
            }
        pending(id).longPressRunnable = shot
        keepAwakeFor(id, delay)
        handler.postDelayed(shot, delay)
    }

    /**
     * 长按那一枪到点时**到底判不判** —— [SHOT_NONE] / [SHOT_CHAINED] / [SHOT_LONG]。
     *
     *  从 `scheduleLongPress` 的 Runnable 里抽出来的：那一支原本把「读状态 → 判 → 派发」
     *  全写在一个 lambda 里。现在这一半只回答「判不判」，派发留在调用点 —— 三态返回值正是
     *  「既不判、判连击、判长按」那三档，塞回 lambda 会让它既当状态机又当派发器。
     *
     *  状态位在锁里读改（与抬手那一段互斥），**日志留在锁外**：日志出口要走 logd，
     *  与 `dispatch` 同理，不该占着这把状态锁。
     */
    private fun shotDecision(
        id: KeyRef,
        config: ChainSpec,
    ): Int {
        val p = pending(id)
        var chained = false
        var missReason: String? = null
        val fire =
            synchronized(p) {
                //  三条栅栏收在 `core/judge/ClickChainMath.longShotStillWaiting`
                val stillWaiting = longShotStillWaiting(p.longPressAt, p.sawFirstRelease, p.clicks, p.longShotClicks)
                if (stillWaiting) {
                    //  与上面那一支同一判据：开关开着就归这一档（动作是无操作时不执行，但不许退化成单击）
                    chained = longShotIsChained(config.thenLongClicks, p.clicks)
                    p.longPressAt = 0L
                    p.longPressFired = true
                    true
                } else {
                    missReason =
                        "${id.name}：长按到点未判" +
                        "（长按位在=${p.longPressAt != 0L}" +
                        " 已抬手=${p.sawFirstRelease}" +
                        " 已数到第 ${p.clicks} 击）"
                    false
                }
            }
        missReason?.let { XLog.w(it) }
        return when {
            !fire -> SHOT_NONE
            chained -> SHOT_CHAINED
            else -> SHOT_LONG
        }
    }

    /**
     * 「单击后长按」：第 2 击按住了 ⇒ 到点这一下派发 —— **除非开了「松手时触发」**。
     *
     *  开了那一位就与长按那一档走同一支（见 [fireLong]）：到点只把这一按标成长按、不执行，
     *  执行留给抬手那一支（[finishLong]），并排上松手兜底那一枪 —— 抬手真丢了时不能什么都不做。
     *  连发一并不排：到点没有执行，就没有可重复的起点（数据侧另有 `clickThenLongRepeats` 一道）。
     *
     * @param downAt 这一枪属于哪一次按下（松手兜底那一枪要用它做身份判据）
     */
    private fun fireChained(
        id: KeyRef,
        config: ChainSpec,
        downAt: Long,
        count: Int,
    ) {
        val gesture = Gesture.ClickThenLong(count)
        //  三档各有自己的「松手时触发」与连发参数 —— 按**击数**取（count + 1 = 这一枪排在第几击）
        val spec = config.thenLong[count + 1]
        if (spec?.fireOnRelease == true) {
            XLog.w("${id.name}：${gesture.label}到点（松手时触发 ⇒ 等抬手再执行）")
            scheduleReleaseFallback(id, config, downAt, gesture)
            return
        }
        XLog.w("${id.name}：${gesture.label}")
        dispatch(id, gesture, config, repeat = false)
        //  这一档自己的连发（与长按那一族各一份参数）
        if (spec != null && spec.repeats) {
            scheduleRepeat(id, config, spec.repeatIntervalMs.toLong(), gesture)
        }
    }

    /**
     * 普通长按到点：松手才触发 / 面板动作 / 立刻派发，三条时序只走一条。
     *
     * @param downAt 这一枪属于哪一次按下（松手兜底那一枪要用它做身份判据）
     */
    private fun fireLong(
        id: KeyRef,
        config: ChainSpec,
        downAt: Long,
    ) {
        // 「松手才触发」（`longFireOnRelease`）：到点只把这一按标成长按，**不派发** ——
        //  执行在抬手那一支（`onKeyUp`）。状态位照旧置上，否则抬手会把它当短按再补一次单击。
        //  同时排上兜底那一枪：抬手真丢了的时候，这一档不能什么都不做。
        if (config.longFireOnRelease) {
            XLog.w("${id.name}：长按到点（松手才触发 ⇒ 等抬手再执行）")
            scheduleReleaseFallback(id, config, downAt)
            return
        }
        XLog.w("${id.name}：长按")
        dispatch(id, Gesture.LongPress, config, repeat = false)
        // 「长按连续触发」：按住不放就一直重复（松手由 reset 停掉）。
        //  不许连发的理由（松手才触发 / 多条命令 / 灵感语音）已经在装配方算成这一位了 ——
        //  判定层只问「该不该排」，不问为什么。
        //  「松手执行额外动作」不在此列：它是抬手那一刻的另一件事，与按住期间
        //  重复多少次互不干扰。
        if (config.longRepeats) {
            scheduleRepeat(id, config, config.longRepeatIntervalMs, Gesture.LongPress)
        }
    }

    /**
     * 摘掉还挂着的那一枪长按 —— [onKeyUp] 与 [reset] 都走它。
     *
     * `removeCallbacks` 可以从输入线程安全地调（Handler 自己带锁），而且是**确定**的：
     * 只要这一枪还没被 looper 取走，它就再也不会响。
     */
    private fun cancelLongPressShot(id: KeyRef) {
        val p = pending(id)
        p.longPressRunnable?.let { handler.removeCallbacks(it) }
        p.longPressRunnable = null
    }

    /**
     * 「长按连续触发」的重复派发 —— 长按那一档与「单击后长按」那一档**共用这一支**。
     *
     * @param intervalMs 这一族自己的间隔（两档各一份：`ChainSpec.longRepeatIntervalMs` /
     *   `clickThenLongRepeatIntervalMs`）—— 由调用点给，否则两条链会互相串
     * @param trigger 每次重复派发哪一档
     */
    private fun scheduleRepeat(
        id: KeyRef,
        config: ChainSpec,
        intervalMs: Long,
        trigger: Gesture,
    ) {
        val interval = intervalMs.coerceAtLeast(ChainSpec.MIN_REPEAT_INTERVAL_MS)
        val runnable =
            Runnable {
                try {
                    val p = pending(id)
                    // 松手 / 重置过了 → 停
                    if (!p.longPressFired || p.sawFirstRelease) {
                        p.repeatRunnable = null
                        return@Runnable
                    }
                    // 外部终止：UP 丢失（锁屏打断 / 非FLAG_CANCELED 的丢弃）时没有任何回调会停这条链，
                    // 每 interval 自循环派发 —— 距按下超过 30s 视为抬手事件已丢，强制停止。
                    if (p.pressAt != 0L && SystemClock.elapsedRealtime() - p.pressAt > REPEAT_MAX_MS) {
                        XLog.w("${id.name}：连续触发超过 ${REPEAT_MAX_MS}ms 未见抬手，强制停止（UP 可能已丢）")
                        p.repeatRunnable = null
                        // 等价于「替系统补一次抬手」：连发停掉、这一按的状态清干净。
                        //  （松手不再替任何动作收尾 —— 灵感语音拆成开始 / 结束两个显式动作之后，
                        //   抬手只影响判定侧自己的状态。）
                        reset(id)
                        return@Runnable
                    }
                    dispatch(id, trigger, config, repeat = true)
                    scheduleRepeat(id, config, intervalMs, trigger)
                } catch (e: Throwable) {
                    XLog.w("长按连续触发派发失败（已停止）：${id.name}", e)
                }
            }
        pending(id).repeatRunnable = runnable
        keepAwakeFor(id, interval)
        handler.postDelayed(runnable, interval)
    }

    /**
     * 「松手才触发」的**兜底那一枪** —— 到点之后再等 [RELEASE_FALLBACK_MS]，按着不放就当 UP 丢了。
     *
     *  到点时这一档什么都没执行（执行押在抬手），所以「UP 丢了」的代价是**整次长按零响应**，
     *  用户看到的就是「这颗键坏了」。兜底把这个失败面补上：就地执行一次，再把这一次按压
     *  **封掉**（`Pending.closedWithoutUp`），于是真迟到的那个 UP 走 [finishLong] 时只清状态。
     *
     * ## 为什么整段判据都在 `synchronized(p)` 里
     *
     *  它与抬手那一侧抢同一件事：「到底谁负责这一次执行」。抬手侧在 `synchronized(p)` 里置
     *  `sawFirstRelease`，这里在同一把锁里读它并置 `closedWithoutUp` —— 先到的那个赢：
     *  · 抬手先到 ⇒ 这里看到 `sawFirstRelease`，一声不响地作废；
     *  · 兜底先到 ⇒ 抬手侧的 [finishLong] 看到 `closedWithoutUp`，只清理不派发。
     *
     *  派发留在锁外（会发广播，不该占着状态锁）。
     *
     * @param downAt 这一枪属于哪一次按下（与长按枪同一条身份判据）
     * @param trigger 兜底要补哪一档 —— 长按那一档补 `LongPress`，「单击后长按」补 `ClickThenLong`
     *   （那一档也开了「松手时触发」，见 [fireChained]）
     */
    private fun scheduleReleaseFallback(
        id: KeyRef,
        config: ChainSpec,
        downAt: Long,
        trigger: Gesture = Gesture.LongPress,
    ) {
        cancelReleaseFallback(id)
        val shot =
            Runnable {
                try {
                    val p = pending(id)
                    p.releaseFallbackRunnable = null
                    val act =
                        synchronized(p) {
                            //  抬手已到 / 又按了一次 / 这一按已经被别的路径收尾 ⇒ 兜底不作数
                            if (p.pressAt != downAt || p.sawFirstRelease || !p.longPressFired) {
                                false
                            } else {
                                p.closedWithoutUp = true
                                true
                            }
                        }
                    if (!act) {
                        XLog.w("${id.name}：松手兜底作废（抬手已到或这一按已收尾）")
                        return@Runnable
                    }
                    XLog.w(
                        "${id.name}：" +
                            "${trigger.label}（松手才触发，但 ${RELEASE_FALLBACK_MS}ms 未见抬手 ⇒ 兜底执行一次）",
                    )
                    dispatch(id, trigger, config, repeat = false)
                } catch (e: Throwable) {
                    // 计时器跑在 system_server 主线程上，抛出去就是整机崩
                    XLog.w("松手兜底失败（忽略）：${id.name}", e)
                }
            }
        pending(id).releaseFallbackRunnable = shot
        keepAwakeFor(id, RELEASE_FALLBACK_MS)
        handler.postDelayed(shot, RELEASE_FALLBACK_MS)
    }

    /** 摘掉还挂着的那一枪兜底（抬手 / 重置都走它）。 */
    private fun cancelReleaseFallback(id: KeyRef) {
        val p = pending(id)
        p.releaseFallbackRunnable?.let { handler.removeCallbacks(it) }
        p.releaseFallbackRunnable = null
    }

    /** 抬手后开一个双击窗口：窗口内没有第二次按下就补一次单击。 */
    private fun scheduleDoubleWindow(
        id: KeyRef,
        config: ChainSpec,
    ) {
        // 排窗用的窗口长度在排窗这一刻定格，不再到点重读 `doubleClickMs`
        // （那一读会读到用户中途改过的新值，与 `p.doubleWindowAt` 的口径对不上）。
        //
        // 这一枪属于哪一次按下：与长按枪同一条身份判据（见 [scheduleLongPress] 的 `downAt`）——
        //  `pressAt` 在 `onKeyDown` 写、`reset` 清。不判的话，迟到的旧窗口会在**后来那次**按压
        //  期间醒来，读到它的 `sawFirstRelease` / `doubleWindowAt` 而抢先补一次单击并清掉标志，
        //  真正该补的那次单击（本次按压排的枪）反而落空。
        // 这一枪属于哪一段连击：**按排窗时定下的截止时刻**认，不按 `pressAt` 认。
        //  `pressAt` 每一击按下都会重写，而「固定窗口起点」那一路的窗口是跨整条连击链的
        //  （第一击抬手排一次，后面几击都不重排）—— 拿 `pressAt` 当身份，第三击按下时这一枪
        //  就自己作废了，表现正是「双击 / 三击都不触发」。新一轮按压会写下新的截止时刻，
        //  旧枪到点自然对不上，防误伤的目的一样达到。
        val p0 = pending(id)
        val deadline = p0.doubleWindowAt
        val window = p0.doubleWindowMs
        p0.doubleWindowRunnable?.let { handler.removeCallbacks(it) }
        val shot =
            Runnable {
                try {
                    val p = pending(id)
                    p.doubleWindowRunnable = null
                    //  状态位在锁里读改（与长按枪 / 抬手 / 兜底那几枪**同一把 `p` 锁**）；
                    //  日志与派发留在锁外：dispatch 会发广播，不该占着这把状态锁。
                    //  `fire` 的取值：0 = 窗口已被别处收走、什么都不做；其余 = 要补的击数。
                    var stale = false
                    var fire = 0
                    synchronized(p) {
                        if (p.doubleWindowAt != deadline) {
                            stale = true
                        } else if (p.sawFirstRelease && p.doubleWindowAt != 0L) {
                            // 这一次按压到此为止 —— 把长按那一枪**作废**（清 `longPressAt` 与 `pressAt`）。
                            //  不作废的后果：按住时长 < `longPressMs − doubleClickMs`
                            // （当前默认 400 − 300 = 100ms）时，长按枪排在**本回调之后**到点，而本回调
                            //  只清 `sawFirstRelease` 的话，长按枪的三条栅栏（`longPressAt != 0` /
                            //  `!sawFirstRelease` / `!directJustFired`）**全部通过** ⇒ 一次短按既判单击、
                            //  又判长按。这条窗口路径是**默认**走法（关掉「启用双击」时才在抬手当场判、
                            //  不进这里），所以这一处必须作废。
                            //  下面两条分支都要作废，所以在进分支时先清。
                            p.longPressAt = 0L
                            p.pressAt = 0L
                            //  **夹回这颗键配到的最高档**：抬手那一刻 `clicks` 理论上不会超上限
                            //  （到档就判了），但补发的 DOWN/UP 可能乱序 —— 夹一下，
                            //  派发到一档没有动作的击数等于「按了三下什么都没发生」。
                            fire = settle(id, fireCount(p.clicks, config.judgeCap), config)
                            p.sawFirstRelease = false
                            p.doubleWindowAt = 0L
                        }
                    }
                    if (stale) {
                        XLog.w("${id.name}：双击窗口属于上一次按压（已作废），不补单击")
                        return@Runnable
                    }
                    if (fire > 0) {
                        XLog.w(if (fire == 1) "${id.name}：单击" else "${id.name}：$fire 击")
                        fireClicks(id, config, fire)
                    }
                } catch (e: Throwable) {
                    // 计时器跑在 system_server 主线程上，抛出去就是整机崩
                    XLog.w("双击窗口判定失败（忽略）：${id.name}", e)
                }
            }
        p0.doubleWindowRunnable = shot
        handler.postDelayed(shot, window)
    }

    /**
     * 抬手时收尾一次长按 —— 三种时序在这里分开（互斥关系见 `ChainSpec.longFireOnRelease`）。
     *
     *  · 已经**兜底执行过**（UP 丢过）：这一下只清理 —— 不清理会让长按状态漏到下一次按压，
     *    再执行一次就是「一次按压两个动作」；
     *  · 「单击后长按」这一档也在这一支收尾：开了「松手时触发」就在这一下派发它的动作，
     *    否则按它自己的松手额外动作那一格补一条（见下面第一支）；
     *  · 「松手才触发」：到点只标了状态，长按动作放到这一下执行**一次**；
     *  · 「松手执行额外动作」（`releaseBound`）：长按早在按下期间执行过（可能还连发过几轮），
     *    这一下再补一条 `release`；
     *  · 其余：长按也已执行过，这一下只剩清状态。
     */
    private fun finishLong(
        id: KeyRef,
        config: ChainSpec,
    ) {
        val p = pending(id)
        //  与兜底那一枪同一把锁：谁先到谁负责，另一侧看得到这个结论（见 [scheduleReleaseFallback]）
        if (synchronized(p) { p.closedWithoutUp }) {
            XLog.w("${id.name}：抬手迟到（这一按已由松手兜底执行过，只清状态）")
            reset(id)
            return
        }
        //  「单击后长按」：它的松手**不是**长按那一档的收尾 —— 长按的「松手执行额外动作」/
        //  「松手才触发」都只属于「第 1 击按住」那条路。这一档有**自己那一格**松手动作
        //  （`clickThenLongRelease`），开着且配了才补一枪，然后清状态。
        //  判据是**开关**（与第 2 击那两支同一口径）：动作是无操作时这一档也要把抬手收掉，
        //  否则会落到下面「按长按收尾」那几支去补一条单击。
        val thenLongShot = config.thenLong[p.clicks]
        if (thenLongShot != null) {
            //  「松手时触发」（`clickThenLongFireOnRelease`）：到点只把这一按标成长按、没有派发
            //  （见 `fireChained`），动作放到这一下执行**一次** —— 与长按那一档（下面
            //  `config.longFireOnRelease` 那一支）同一支顺序。
            //  「松手执行额外动作」在这里不参与：两个动作都在抬手，同一刻执行两个没有意义
            //  （数据侧 `clickThenLongReleaseAction` 也把它排掉了，界面同样是灰的）。
            if (thenLongShot.fireOnRelease) {
                //  **击数必须在 [reset] 之前算**：它把 `p.clicks` 清成 0，之后减一就是 -1 ——
                //  档位 id 随之变成 `click-1_then_long`，宿主按「不认识的手势」丢掉，
                //  表现就是「开了松手时触发，抬手什么都不执行」。
                val gesture = Gesture.ClickThenLong((p.clicks - 1).coerceAtLeast(1))
                XLog.w("${id.name}：${gesture.label}（松手时触发）")
                reset(id)
                dispatch(id, gesture, config, repeat = false)
                return
            }
            //  那一档本身是「无操作」时松手也不补：松手动作是「这一档执行之后」的收尾，
            //  主语没有就不该有谓语（用户口径「设为无操作时禁用松手后额外触发」）。
            //  **场景块**给这一档配的松手也折进这一位了：宿主算好带过来的
            //  （注入侧看不到场景表），装配方把它并进 `clickThenLongReleaseActionExists`。
            if (thenLongShot.releaseActionExists) {
                //  击数同 `fireChained` 那条：**reset 之前**算好（之后 `p.clicks` 已清零）。
                //  这一位决定宿主用三档里的哪一格松手动作（`click2_then_long_release` 等）。
                val count = (p.clicks - 1).coerceAtLeast(1)
                XLog.w("${id.name}：${Gesture.ClickThenLong(count).label}松手")
                dispatch(id, Gesture.ClickThenLongRelease(count), config, repeat = false)
            }
            reset(id)
            return
        }
        if (config.longFireOnRelease) {
            XLog.w("${id.name}：长按（松手才触发）")
            reset(id)
            dispatch(id, Gesture.LongPress, config, repeat = false)
            return
        }
        if (config.longReleaseActionExists) {
            XLog.w("${id.name}：长按松手")
            dispatch(id, Gesture.Release, config, repeat = false)
        }
        reset(id)
    }

    /**
     * 执行一个手势对应的动作。
     *
     * `repeat` 只影响「长按连续触发」的重复派发，由 `onGesture` 一路带到执行侧。
     */
    private fun dispatch(
        id: KeyRef,
        gesture: Gesture,
        config: ChainSpec,
        repeat: Boolean,
    ) {
        // 链路自检的**端到端实证**：真判出一个手势就记一笔。
        //  接管点装上只说明反射找对了类与方法，说明不了这版 ROM 的侧键事件真的走到这里 ——
        //  只有这一笔能证明整条链通了（页面见 `ui/wire/LinkCheck.kt`）。
        onGestureNoted()
        // 触觉反馈**不在这里**：它已经挪回宿主侧、动作即将执行那一刻
        // （`host/GestureReceiver.runAction`）。理由见那边的 KDoc —— 一句话：
        // 判定侧振不出「服务在跑」这个事实（它判出手势就振，可宿主在不在它不知道），
        // 而用户要的是「不振就别让人以为功能能用」。
        onGesture(id, gesture, config, repeat)
    }
}

// 长按那一枪到点时的三种结论（见 `shotDecision`）——用常量而不是枚举：
//  它在 `system_server` 的热路径上，一个 Int 比较比装箱的 sealed 对象轻。

/** 不判（抬手了 / 已经数到第 3 击 / 长按无操作被忽视）。 */
private const val SHOT_NONE = 0

/** 判「单击后长按」（第 2 击按住）。 */
private const val SHOT_CHAINED = 1

/** 判普通长按。 */
private const val SHOT_LONG = 2

/**
 * [ComboDetector] 那几样**装配期才接得上**的回调 —— 打包成一份，构造时一次性传入。
 *
 * ## 为什么是单独一个 data class，而不是三个构造参数
 *
 *  这些可选回调（首键补派、按住档固定窗口起点、四格窗口、成员连击、熄屏唤醒）都不是
 *  「这个判定器必须知道什么」——
 *  它们是**可选**功能，早先因为 [ComboDetector] 的构造参数已贴着 detekt 的
 *  `LongParameterList` 上限，只能写成类体里的 `@Volatile var` + `apply { }` 再设。
 *  那样一来「必须设」被降成了可空，判据侧到处都是 `?.invoke() ?: 默认`，装配也有两个入口。
 *
 *  收进这一份之后：装配方在构造 [ComboDetector] 时**一次**给全，类型是非空的，
 *  `ComboDetector` 内部不再有「接没接上」这种不存在的状态。
 *
 * ## 为什么不收进构造参数清单本身
 *
 *  那 11 个参数回答的是「判定器必须知道什么」（去哪问绑定、扫多宽、跨度多大……），
 *  是它每一条判据的直接输入；这一份是「可选功能怎么接」，是另一层。分开之后加新判据
 *  仍只动参数清单，加新可选功能仍只动这一份，两边不会互相挤。
 */
internal data class DetectorBinds(
    /**
     * 「首键松手后仍执行它自己的长按」—— 判据与派发两半。
     *
     *  `enabled` 判「这一档开了吗」（装配方走 `Config.comboStarterKeepLongFor`），
     *  `fire` 补派首键自己的长按（转给宿主，与普通长按同一条 `forward`）。
     */
    val starterKeepLong: DetectorBinds.StarterKeepLong? = null,
    /**
     * 按住档成员的「固定窗口起点」—— 判「从首个成员起固定窗口」还是「逐次重置」。
     *
     *  这一位与等待组合那颗开关是**两个变量**（两张卡各管一种按法），
     *  装配方接 `Config.comboHoldWindowStartFor` —— 那一支还按「这一档是不是按顺序触发」挑一组
     *  （顺序组合有自己那两颗开关），所以别再退回 `comboHoldFixedWindowStartFor`。
     */
    val holdFixedWindowStartFor: (ComboBinding) -> Boolean = { false },
    /**
     * 这一档的**四格窗口**（等待 / 按住 × 固定窗口起点 开 / 关）——
     *  按住档的成员接收窗口按它取。装配方接 `ConfigChannel.windowsFor`。
     *
     *  返回本层自己的 [DetectorWindows]（四格毫秒数），不是配置那边的 `ComboWindows`：
     *  判定器只要「多宽」，不要那一份类型。
     */
    val windowsFor: (ComboBinding) -> DetectorWindows? = { null },
    /**
     * 这一档的**成员连击参数** —— 按住首键、唯一成员键连击时，连击链按这一份判
     *  （`Config.comboMemberChain`）。`null` = 这档不支持成员连击（不是按住档 / 不止一颗成员 /
     *  成员连击一档都没开）。
     *
     *  装配方接 `ConfigChannel` 的成员连击查询；判定逻辑仍在 `GestureDetector`（见
     *  `ComboDetector` 里那个成员连击实例）。
     */
    val memberChainFor: (ComboBinding) -> ChainSpec? = { null },
    /**
     * 熄屏时给**延时判定枪**顶 CPU 的出口（见 `KeyHooks.holdAwake`）—— 组合判定的等宽 / 长按 /
     * 连发三杆枪靠它到点；亮屏时实现内部什么都不做。
     */
    val holdAwake: (Long) -> Unit = {},
) {
    /**
     * 「首键松手后仍执行它自己的长按」那一档的两个回调。
     *
     *  判据在装配方（`Config.comboStarterKeepLongFor`：独立设置关着就看公共那份），
     *  派发也在装配方（转给宿主，走与普通长按同一条 `forward`）。
     */
    class StarterKeepLong(
        /** 这一档开了吗。 */
        val enabled: (ComboBinding) -> Boolean,
        /** 补派首键自己的长按。 */
        val fire: (KeyRef) -> Unit,
    )
}
