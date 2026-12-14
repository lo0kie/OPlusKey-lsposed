package com.lookie.opluskey.bridge.inject

import com.lookie.opluskey.bridge.Framework
import com.lookie.opluskey.bridge.asSystem
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.reflect.Reflect
import java.lang.reflect.InvocationTargetException

/**
 * 「调一次亮度」那一条 —— [StatusBarBridge.CMD_BRIGHTNESS] 的注入侧实现。
 *
 * ## 为什么要走 system_server
 *
 *  `IDisplayManager.setTemporaryBrightness` 要 `CONTROL_DISPLAY_BRIGHTNESS`（signature|privileged），
 *  宿主只有 `WRITE_SETTINGS` + `DEVICE_POWER`；system_server 是 uid 1000，天然放行
 *  （依据见 `docs/device/actions/brightness.md` 38.3）。
 *
 * ## 为什么要推临时亮度
 *
 *  控制中心的亮度条只在 `DisplayPowerController.saveBrightnessInfo()` 判成「这块屏的背光变了」时
 *  才刷新（它随后 `sendDisplayEventsIfEnabledLocked(display, 128)` → `onDisplayChanged` →
 *  SystemUI 重读 `screen_brightness`）。写库那一刻背光不一定跟着走 —— 小布 `j40.j.r()` 在写库前
 *  先推一下临时亮度，正是为了这一下（38.2 / 38.3）。
 *
 *  小布那一步还有一句 `setTemporaryAutoBrightnessAdjustment`，**这里不调**：它是「自动亮度下的临时
 *  偏移」语义，调完就被 DPC 消费掉；而且它正是 38.4 那道「背光真变了也不发 display 通知」的闸门
 *  条件之一。这一档已经改走「先把自动亮度关掉再写亮度」，没有它要表达的东西。
 *
 * ## 独立成一个对象
 *
 *  `StatusBarBridge` 已经贴着 detekt 的「对象内函数数」上限（[StatusBarBridge] 那几条指令各一支
 *  private 实现），再往里塞几个函数就顶破了；这一支与状态栏也本来没关系 —— 它只是借了那条广播。
 */
internal object BrightnessBridge {
    /**
     * 把主屏背光推到 [raw]（raw 尺度，本机 `2..4095`）。
     *
     *  与系统自己拖动亮度条同一条路（`SystemUI/BrightnessController.setBrightness` 调的也是它）。
     *  **不写库**：两个键都由宿主写（`screen_auto_brightness_adj` 那一档已经不走了）。
     */
    fun apply(
        loader: ClassLoader?,
        raw: Int,
    ) {
        if (raw < 0) {
            XLog.w("亮度指令没带值，跳过")
            return
        }
        val global = displayManager(loader) ?: return
        try {
            if (!pushTemporaryBrightness(global, raw.toFloat())) return
            XLog.w("已把背光推到 $raw（DisplayManager 临时亮度）")
        } catch (e: InvocationTargetException) {
            // 服务端抛的异常包在 InvocationTargetException 里 —— 只打外层等于没打
            XLog.w("setTemporaryBrightness 被拒：${e.cause?.javaClass?.name}: ${e.cause?.message}")
        } catch (e: Throwable) {
            XLog.w("推背光失败（忽略）：${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /** 取 `DisplayManagerGlobal` 实例（`setTemporaryBrightness` 的载体）；取不到就记一行、返回 `null`。 */
    private fun displayManager(loader: ClassLoader?): Any? {
        val cls =
            Reflect.findClass(loader, Framework.Calls.DISPLAY_MANAGER_GLOBAL) ?: run {
                XLog.w("找不到 ${Framework.Calls.DISPLAY_MANAGER_GLOBAL}，亮度刷新跳过")
                return null
            }
        return Reflect.callStatic(cls, Framework.Calls.GET_INSTANCE) ?: run {
            XLog.w("DisplayManagerGlobal.getInstance() 返回 null，亮度刷新跳过")
            return null
        }
    }

    /** 推临时亮度；方法不存在时记一行并返回 `false`（调用方据此不再往下走）。 */
    private fun pushTemporaryBrightness(
        global: Any,
        value: Float,
    ): Boolean {
        val m =
            Reflect.methodByNameAndArity(
                global.javaClass,
                Framework.Calls.SET_TEMPORARY_BRIGHTNESS,
                2,
            ) ?: run {
                XLog.w("${global.javaClass.name} 上没有 setTemporaryBrightness(int, float)，亮度刷新跳过")
                return false
            }
        val result = asSystem { Reflect.invoke(global, m, 0, value) }
        if (result is Reflect.InvokeResult.Failed) throw result.error
        return true
    }
}
