
package com.lookie.opluskey

import com.highcapable.yukihookapi.annotation.xposed.YukiHookLibXposedEntry
import com.highcapable.yukihookapi.hook.factory.encase
import com.highcapable.yukihookapi.hook.param.PackageParam
import com.highcapable.yukihookapi.hook.xposed.YukiHookXposedModule
import com.lookie.opluskey.bridge.host.CommandPlatformImpl
import com.lookie.opluskey.core.DEBUG_PROBE
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.HostApp
import com.lookie.opluskey.core.model.MiniWindowGeometry
import com.lookie.opluskey.core.reflect.ActivityThreadCompat
import com.lookie.opluskey.core.rom.DeviceSupport
import com.lookie.opluskey.core.rom.RomProfile
import com.lookie.opluskey.core.seal.Seal
import com.lookie.opluskey.core.seal.Verdict
import com.lookie.opluskey.host.GestureReceiver
import com.lookie.opluskey.host.SideKeyGestureHooks
import com.lookie.opluskey.inject.key.KeyHooks
import com.lookie.opluskey.inject.wire.ProbeChannel
import com.lookie.opluskey.ui.hook.SettingsPageHooks

/** 模块入口。 */
@YukiHookLibXposedEntry(targetApiVersion = 102, scope = ["system", "com.oplus.gesture"], staticScope = true)
object KeyModule : YukiHookXposedModule {
    override fun onHook() =
        encase {
            logRole(processName)
            loadSystem {
                XLog.w("system_server 启动，开始安装按键 Hook")
                XLog.guard("安装按键 Hook") {
                    hostClassLoader?.let { KeyHooks.install(this, it) }
                }
            }
            loadApp(HostApp.PACKAGE) {
                withProcess(HostApp.PAGE_PROCESS) { installSettingsPage(this) }
                withProcess(mainProcessName) { installHostApp(this) }
            }
            if (DEBUG_PROBE) {
                loadApp(LAUNCHER_PACKAGE) {
                    if (ActivityThreadCompat.currentProcessName() == LAUNCHER_PACKAGE) {
                        installLauncherDebug(this)
                    }
                }
            }
        }

    private fun logRole(processName: String) {
        XLog.guard("模块加载日志") {
            val role =
                when {
                    processName == "system" || processName == "android" -> "侧键接管（system_server）"
                    processName == HostApp.PAGE_PROCESS -> "设置页替换（${HostApp.PAGE_PROCESS}）"
                    processName == HostApp.PACKAGE -> "宿主侧手势劫持与执行（${HostApp.PACKAGE}）"
                    else -> "无关进程（不做任何事）"
                }
            XLog.w("模块已加载：process=$processName → $role")
            XLog.w(
                "本机机型：${DeviceSupport.describe(DeviceSupport.currentModel)}；" +
                    "系统：${DeviceSupport.systemOf(DeviceSupport.currentAndroid, DeviceSupport.currentRomSeries)}" +
                    "；适配清单=${if (DeviceSupport.isAdapted) "已适配" else "未适配"}",
            )
            if (!DeviceSupport.isAdapted) {
                XLog.w("${DeviceSupport.whyNotInjecting()} ⇒ 照常注入（清单外的机器可能不生效）")
            }
            XLog.w(
                "适配档位：内置命令=${RomProfile.describeCurrent()}；" +
                    "小窗几何=${MiniWindowGeometry.describeCurrent()}",
            )
        }
    }

    private fun installSettingsPage(param: PackageParam) {
        XLog.w("侧键设置页进程启动，开始安装换页 Hook")
        XLog.guard("安装设置页 Hook") {
            val loader = param.hostClassLoader ?: return@guard
            SettingsPageHooks.install(param, loader) { context ->
                CommandPlatformImpl { context.applicationContext }
            }
        }
    }

    private fun installHostApp(param: PackageParam) {
        val loader = param.hostClassLoader ?: return
        var rejected = false
        XLog.guard("签名闸") { rejected = sealRejected(loader) }
        if (rejected) return
        XLog.w("侧键宿主主进程启动，开始安装手势劫持 Hook")
        XLog.guard("安装手势劫持 Hook") { SideKeyGestureHooks.install(param, loader) }
        XLog.guard("安装手势接收器") { GestureReceiver.install(loader) }
    }

    private fun installLauncherDebug(param: PackageParam) {
        XLog.w("桌面进程启动，装 debug 通道落点")
        XLog.guard("在桌面进程装 debug 通道") {
            param.hostClassLoader?.let { ProbeChannel.installInProcess(it, LAUNCHER_PACKAGE) }
        }
    }

    private fun sealRejected(loader: ClassLoader): Boolean {
        val context = ActivityThreadCompat.currentApplication(loader) ?: return false
        if (Seal.verdict(context) != Verdict.UNOFFICIAL) return false
        XLog.e("本包签名与出厂指纹不符 ⇒ 不装 Hook（见「关于 → 签名」；换回官方包即恢复）")
        return true
    }

    const val LAUNCHER_PACKAGE = "com.android.launcher"
}
