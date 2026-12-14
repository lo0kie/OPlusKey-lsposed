package com.lookie.opluskey.inject.wire

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.lookie.opluskey.bridge.inject.SystemContext
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.HostApp
import com.lookie.opluskey.core.wire.ModuleWire

/**
 * 注入侧持有的「整键交还位」—— 宿主常驻状态机（`host/SceneWatch`）算好的结果。
 *
 * ## 为什么交还不能等到手势判完再决定
 *
 *  注入侧必须吞掉 DOWN 才能数手势；而 ROM 的原生动作就在被吞掉的那个方法里（`interceptActionKeyDown`
 *  一路派发）。等手势广播到达宿主、宿主再说「这一下不要」，原方法早就没跑了 —— 不认领救不回来。
 *  所以交还必须**在按下之前**由一份常驻状态算好：宿主盯着场景条件，把「此刻哪些键整颗交给系统」
 *  推过来；注入侧的拦截点只读这一位，置位就放行原方法，系统原生动作直接发生（不补合成事件、
 *  不重注入）。
 *
 * ## 失效方向
 *
 *  只认**与当前配置同一指纹**的位：配置一变、新的位还没到，一律按 `false`（回到吞键）。
 *  宿主进程不在时也按 `false` —— 宁可交还暂停，也不拿一份没人维护的旧位把按键放出去。
 *  「宿主活着但状态机冻住」检测不到，这是这一版的已知边界（误判一次只影响那一次按压）。
 */
internal object HandBackChannel {
    /** 存活判定的缓存时长 —— 只在交还位命中的按压上才会问。 */
    private const val ALIVE_TTL_MS = 1_000L

    private class Mask(
        val tag: String,
        val keys: Set<String>,
    )

    @Volatile
    private var mask: Mask? = null

    /** 注入侧拿不到自己的配置，只能靠宿主推；存活判定要借一个真实 App 进程的 Context。 */
    @Volatile
    private var loader: ClassLoader? = null

    @Volatile
    private var manager: ActivityManager? = null

    @Volatile
    private var aliveAt = Long.MIN_VALUE / 2

    @Volatile
    private var alive = false

    fun install(loader: ClassLoader) {
        this.loader = loader
    }

    /** 收下一条交还位广播。调用点在 AMS 广播入口（热路径），只做解析 / 赋值 / 记日志。 */
    fun read(intent: Intent) {
        val tag = intent.getStringExtra(ModuleWire.EXTRA_SCENE_TAG)
        if (tag.isNullOrEmpty()) {
            // 没有指纹的位没法与配置对齐，整条作废（方向是「不交还」，安全的一侧）
            return
        }
        val keys =
            intent
                .getStringExtra(ModuleWire.EXTRA_SCENE_KEYS)
                .orEmpty()
                .split('\n')
                .filter { it.isNotEmpty() }
                .toSet()
        val prev = mask
        mask = Mask(tag, keys)
        // 这条广播本身就是「宿主刚刚还活着」的凭据：一秒内不必再问一次 ActivityManager
        alive = true
        aliveAt = SystemClock.elapsedRealtime()
        if (prev?.keys != keys) {
            XLog.w(
                "交还位：${keys.size} 颗键" +
                    if (keys.isEmpty()) "（已清空）" else "：${keys.joinToString(",")}",
            )
        }
    }

    /** 这颗键此刻要不要整键交还 —— 只信与当前配置同一指纹的那一份。 */
    fun handBackOf(id: String): Boolean {
        val current = mask ?: return false
        if (current.tag != ConfigChannel.configTag) return false
        return id in current.keys
    }

    /**
     * 宿主进程还在不在。
     *
     *  判不出来（借不到 Context / 拿不到 ActivityManager）按**不在**处理：交还失效、回到吞键，
     *  与「状态过期就不交还」同一条方向。结果缓存 [ALIVE_TTL_MS]，只在交还位命中的按压上花这一次代价。
     */
    fun hostAlive(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - aliveAt < ALIVE_TTL_MS) return alive
        val result =
            try {
                val am = manager ?: resolveManager()
                am?.getRunningAppProcesses()?.any { it.processName == HostApp.PACKAGE } ?: false
            } catch (e: Throwable) {
                XLog.w("交还位：查宿主进程失败，按「不在」处理", e)
                false
            }
        aliveAt = now
        if (result != alive) {
            alive = result
            XLog.w(
                if (result) {
                    "交还位：宿主进程在，整键交还生效"
                } else {
                    "交还位：宿主进程不在，整键交还暂停（回到吞键）"
                },
            )
        }
        return result
    }

    private fun resolveManager(): ActivityManager? {
        val l = loader ?: return null
        val ctx = SystemContext.get(l) ?: return null
        val svc = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return null
        manager = svc
        return svc
    }
}
