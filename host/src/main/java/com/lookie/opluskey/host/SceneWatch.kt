package com.lookie.opluskey.host

import android.content.Context
import android.content.Intent
import com.lookie.opluskey.command.action.condition.ConditionProbe
import com.lookie.opluskey.core.config.CommandLibrary
import com.lookie.opluskey.core.config.ConfigStore
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.BranchCondition
import com.lookie.opluskey.core.model.Config
import com.lookie.opluskey.core.model.HostApp
import com.lookie.opluskey.core.model.KeyId
import com.lookie.opluskey.core.wire.ConfigBroadcast
import com.lookie.opluskey.core.wire.ModuleWire
import com.lookie.opluskey.core.wire.PageWire
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * 常驻的**场景状态机** —— 在按键被吞掉**之前**把「此刻哪些键要整键交还系统」算好，推给注入侧。
 *
 * ## 为什么不能在按键判完再算
 *
 *  注入侧必须吞 DOWN 才能数手势，而 ROM 的原生动作就在被吞掉的那个方法里。等手势广播到达宿主、
 *  宿主再说「这一下不要」，原方法已经没跑，系统动作不会发生 —— 不认领救不回来（这一点在
 *  `docs/runtime/key-to-gesture.md` 的口径里是「原理上做不到」）。常驻状态机换的是判定时机：
 *  条件在后台持续判，结果提前躺在注入侧，按下那一刻只读一位。
 *
 * ## 代价与边界
 *
 *  - 判据是「最后一次刷新时」的条件，不是「按下的那一刻」；前台应用这类高频变化的输入最多滞后
 *    一个 [TICK_MS]。时间 / 屏幕 / 各系统开关同样按这一拍更新。
 *  - 只在真有交还场景时跑；没有候选就停表（配置变化时由 `GestureReceiver` 再叫醒）。
 *  - 状态机自己出错就把位清空（[purge]）：交还暂停、回到吞键，绝不拿算了一半的表出去。
 *  - 只服务单键场景：组合键没有原生的「整键」可交还，也不把成员键放给系统（那会顺带放行别的键）。
 *
 * 线程：所有计算在一条单线程 executor 上，配置读取与条件判定（binder / 反射）都不碰主线程。
 */
internal object SceneWatch {
    /** 条件刷新间隔。前台应用那一项只能轮询（宿主拿不到它的变更回调），这一拍就是它的精度上限。 */
    private const val TICK_MS = 1_000L

    /** 交还位清空广播失败后的重试间隔与次数。 */
    private const val PURGE_RETRY_MS = 1_000L
    private const val PURGE_RETRIES = 3

    private val executor =
        Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "opluskey-scene").apply { isDaemon = true }
        }

    @Volatile
    private var appContext: Context? = null

    /**
     * 下一次刷新要重算指纹。
     *
     *  显式 [refresh]（配置广播 / 启动）时置上：指纹里含「长按绑的是不是串行命令」这一位，
     *  而命令库换了**不一定换 `Config` 实例** —— 只按配置内容判会拿着旧指纹，注入侧那边
     *  已经按新指纹收配置，交还位就永远对不上。
     */
    @Volatile
    private var tagDirty = true

    //  下面这几项只在 executor 那条线程上读写。
    private var tick: ScheduledFuture<*>? = null
    private var planConfig: Config? = null
    private var planTag: String? = null
    private var planKeys: List<KeyId> = emptyList()

    /** 上一次成功推给注入侧的那一份 —— 只在真的变了时才发，避免每秒一条广播。 */
    private var sentKeys: Set<String>? = null
    private var sentTag: String? = null

    /** [purge] 清空失败后的重试；只在 executor 线程上读写。 */
    private var purgeRetry: ScheduledFuture<*>? = null
    private var purgeRetriesLeft = 0

    /** 宿主拿到 Context 后调用一次；之后配置变化由 [refresh] 再叫醒。 */
    fun start(ctx: Context) {
        appContext = ctx
        refresh()
    }

    /** 配置变了（或链路刚起来）—— 重新读配置、重算指纹与交还位。 */
    fun refresh() {
        tagDirty = true
        executor.execute { safeRefresh() }
    }

    private fun safeRefresh() {
        try {
            refreshNow()
        } catch (e: Throwable) {
            XLog.w("场景状态机：刷新失败，交还位清空（等下一次配置变化再起）", e)
            purge()
        }
    }

    private fun refreshNow() {
        //  新的一轮刷新比任何清空重试都权威：先撤掉待重试，避免它随后把刚发出去的新位清掉。
        cancelPurgeRetry()
        val ctx = appContext ?: return
        val config = ConfigStore.read()
        val changed = config != planConfig
        if (changed || tagDirty) {
            if (changed) {
                planConfig = config
                planKeys =
                    config.allKeys.filter { id ->
                        config.isLive(id) && config.key(id).scenes.any { it.enabled && it.handBack }
                    }
                XLog.w("场景状态机：配置更新 —— 跟踪 ${planKeys.size} 颗键")
            }
            //  指纹只在配置变化或显式刷新（配置广播）时重算：它要读命令库，不能塞进每秒那一拍
            planTag = tagOf(config)
            tagDirty = false
        }
        val tag = planTag ?: return
        val keys = evaluate(ctx, config)
        if (keys != sentKeys || tag != sentTag) {
            if (send(ctx, tag, keys)) {
                sentKeys = keys
                sentTag = tag
            }
        }
        val needed = config.global.enabled && planKeys.isNotEmpty()
        if (needed) ensureTick() else stopTick()
    }

    /** 这一刻该交还的键 —— 一次刷新里同一条件只判一次。 */
    private fun evaluate(
        ctx: Context,
        config: Config,
    ): Set<String> {
        val judged = HashMap<BranchCondition, Boolean>()

        fun matches(condition: BranchCondition): Boolean = judged.getOrPut(condition) { ConditionProbe.matches(condition, ctx) }

        val out = LinkedHashSet<String>()
        if (!config.global.enabled) return out
        for (id in planKeys) {
            if (config.key(id).scenes.any { it.handsBack(::matches) }) out += id.id
        }
        return out
    }

    private fun ensureTick() {
        val current = tick
        if (current != null && !current.isCancelled && !current.isDone) return
        tick =
            executor.scheduleWithFixedDelay(
                { safeRefresh() },
                TICK_MS,
                TICK_MS,
                TimeUnit.MILLISECONDS,
            )
    }

    private fun stopTick() {
        tick?.cancel(false)
        tick = null
    }

    /** 出错时的收尾：停表 + 尽力把注入侧那一位清空（没有可用的指纹就什么都不发，那边照样按不交还）。 */
    private fun purge() {
        stopTick()
        planKeys = emptyList()
        planConfig = null
        tagDirty = true
        cancelPurgeRetry()
        purgeRetriesLeft = PURGE_RETRIES
        try {
            tryPurgeSend()
        } catch (e: Throwable) {
            XLog.w("场景状态机：交还位清空失败，重试也排不上", e)
        }
    }

    /**
     * 尽力把交还位清空；广播失败时 1 秒后重试，最多 [PURGE_RETRIES] 次。
     *
     *  失败时不能把 [sentKeys] 记成空 —— 注入侧那份旧位还在，而状态机已经停表，没有人会再改它。
     */
    private fun tryPurgeSend() {
        purgeRetry = null
        val ctx = appContext ?: return
        val tag = sentTag ?: return
        if (sentKeys?.isNotEmpty() != true) return
        if (send(ctx, tag, emptySet())) {
            sentKeys = emptySet()
            purgeRetriesLeft = 0
            return
        }
        if (purgeRetriesLeft <= 0) {
            XLog.w("场景状态机：交还位清空重试已用尽，注入侧仍保留旧位（下一次刷新会再清）")
            return
        }
        purgeRetriesLeft--
        purgeRetry =
            executor.schedule(
                {
                    try {
                        tryPurgeSend()
                    } catch (e: Throwable) {
                        XLog.w("场景状态机：交还位清空重试失败，放弃这一轮", e)
                    }
                },
                PURGE_RETRY_MS,
                TimeUnit.MILLISECONDS,
            )
    }

    private fun cancelPurgeRetry() {
        purgeRetry?.cancel(false)
        purgeRetry = null
        purgeRetriesLeft = 0
    }

    private fun send(
        ctx: Context,
        tag: String,
        keys: Set<String>,
    ): Boolean {
        val sorted = keys.sorted()
        val ok =
            PageWire.send(
                ctx,
                HostApp.PACKAGE,
                Intent(ModuleWire.ACTION_SCENE_HAND_BACK)
                    .putExtra(ModuleWire.EXTRA_SCENE_TAG, tag)
                    .putExtra(ModuleWire.EXTRA_SCENE_KEYS, sorted.joinToString("\n")),
            )
        if (ok) {
            XLog.w(
                "场景状态机：交还位 ${sorted.size} 颗" +
                    if (sorted.isEmpty()) "（空）" else "：${sorted.joinToString(",")}",
            )
        }
        return ok
    }

    /**
     * 与配置广播同一口径的指纹 —— 注入侧只认与它手上那份配置相同的交还位。
     *
     *  只在配置变化时算一次：它要读命令库（`longIsSerial` 那几位），不能放进每秒那一条路。
     */
    private fun tagOf(config: Config): String =
        ConfigBroadcast.tag(
            config,
            { CommandLibrary.longIsSerial(config, it) },
            { CommandLibrary.clickThenLongIsSerial(config, it) },
            { CommandLibrary.memberChainIsSerial(it) },
        )
}
