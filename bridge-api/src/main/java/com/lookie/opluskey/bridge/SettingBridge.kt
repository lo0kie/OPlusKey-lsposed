package com.lookie.opluskey.bridge

import android.content.Context
import android.content.Intent
import com.lookie.opluskey.bridge.host.SettingSender
import com.lookie.opluskey.bridge.inject.SettingHandler

/**
 * 「系统开关」那几条开关的**执行侧**（跑在 system_server 里，uid 1000）。
 *
 *  本对象只留两边都必须认识的协议与入口：宿主那半边在 [SettingSender]，执行在 [SettingHandler]，
 *  具体到一条 id 一支的调用仍是 `SettingCalls`。
 *
 * ## 为什么不是 root shell
 *
 *  这些开关在控制中心里对应 SystemUI 自己的磁贴，而磁贴没有组件名、系统也没留「点一下」的入口。
 *  但它们各自背后的服务都有 binder 方法，而**模块本来就注入在 system_server 里**（uid 1000）——
 *  那个身份过得了这些方法上的权限检查，不必借 `su`：
 *
 *  | id | 服务 | 方法 |
 *  | --- | --- | --- |
 *  | `wifi` | `wifi` | `setWifiEnabled` |
 *  | `bt` | `bluetooth_manager` | `enable` / `disable` |
 *  | `cell` | `phone` | `setDataEnabled`（或 `setDataEnabledForReason`） |
 *  | `airplane` | `connectivity` | `setAirplaneMode` |
 *  | `dnd` | `notification` | `setZenMode` |
 *  | `darkmode` | `uimode` | `setNightMode` |
 *  | `rotation` | `window` | `isRotationFrozen` 读，`freezeDisplayRotation` / `thawDisplayRotation` 写 |
 *  | `powersave` | `power` | `setPowerMode` |
 *
 * ## 状态从哪来
 *
 *  除了自动旋转（它的「锁没锁」只有 `window` 自己知道），其余状态都由**宿主机**从 `Settings`
 *  读出「现在开着没有」，再把**目标值**带过来 —— 注入侧读不到 Settings（`system_server` 里
 *  借来的 Context 用 ContentResolver 必 NPE，见 `docs/device/lsposed.md` 六之五），
 *  会话两半各做一件自己做得来的事。
 *
 * ## 签名按名字 + 参数个数试
 *
 *  各 ROM 的签名不一致（`setWifiEnabled(boolean)` vs `(String,boolean)`），所以逐个试候选、
 *  命不中就记日志 —— 与 `SettingCalls` 里那套口径一致。
 */
object SettingBridge {
    /** 宿主进程调：把「切这个开关」转给 system_server（实现在 [SettingSender]）。 */
    fun send(
        context: Context,
        id: String,
        on: Boolean?,
    ) = SettingSender.send(context, id, on)

    /** 注入侧（`system_server`）调：从广播里取 id 与目标值（实现在 [SettingHandler]）。 */
    fun handle(
        intent: Intent,
        loader: ClassLoader?,
    ) = SettingHandler.handle(intent, loader)

    /** 真正执行：切一下这个开关（实现在 [SettingHandler]，仍归注入侧）。 */
    fun apply(
        loader: ClassLoader?,
        id: String,
        on: Boolean?,
    ) = SettingHandler.apply(loader, id, on)
}
