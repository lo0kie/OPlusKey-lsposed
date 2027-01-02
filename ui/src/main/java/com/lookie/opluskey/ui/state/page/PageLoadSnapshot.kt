package com.lookie.opluskey.ui.state.page

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.highcapable.yukihookapi.YukiHook
import com.lookie.opluskey.core.ModuleInfo
import com.lookie.opluskey.core.config.CommandLibrary
import com.lookie.opluskey.core.config.ConfigStore
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.Command
import com.lookie.opluskey.core.model.Config
import com.lookie.opluskey.core.rom.DeviceSupport

/**
 * 建页那一刻要读的**三份文件**（主配置 / 命令库 / 界面偏好）—— 一份快照，**纯数据**。
 *
 *  ## 为什么中间要隔这一层
 *
 *  这三份以前是 `SettingsPage.createView()` 里**同步**读的。而 `createView()` 跑在宿主
 *  Activity 的**主线程**上（`SettingsPageHooks` 在 `onCreate` / `onResume` 那条路上回调它），
 *  于是一次进设置页就是三趟「open + readText + parseJSON」全压在首帧前的主线程上：
 *  StrictMode 的 diskRead 违规，也是「从设置进模块页面偶尔顿一下」的一个来源。
 *
 *  现在整段读放在 [readPageLoadSnapshot] 里、由组合期的 `loadPageState` 挪到 IO 线程上跑，
 *  回到主线程只做「把这份结果写进状态」（见 `ui/chrome/PageLoad.kt`）。
 *
 *  分开还有第二个理由：读的那一半**不能引用 `SettingsPage`** —— `ui.state` 不依赖 `ui`
 *  （`docs/architecture/decoupling.md` 的清零包环），所以只能拿这份数据当两边之间的接口。
 */
internal class PageLoadSnapshot(
    /**
     * 主配置读出来的三个结论（内容 / 要不要只读 / 是不是从备份恢复）—— 见 [ConfigRead]。
     *
     *  打成一份而不是三个形参：它们互斥且总是一起用。
     */
    val configRead: ConfigRead,
    val commands: List<Command>,
    /** 命令库读不懂 ⇒ 命令库进只读（见 [ConfigState.commandsReadOnly]）。 */
    val commandsReadOnly: Boolean,
    /** 界面状态文件读出来的那几项（显示偏好 + 链路历史），整包里带着，不再拆成一个一个参数。 */
    val prefs: UiPrefs,
    /**
     * 判「某一侧跑的是不是盘上这份」要的三样事实，打包在一起：这三项本来也只在同一个判据里用。
     */
    val linkBaseline: LinkBaseline,
    /** YukiHook 的模块激活判据（`YukiHook.Status.isModuleActive`）—— 建页时采一次。 */
    val yukiActive: Boolean,
)

/**
 * 链路的「基线事实」—— 判「某个进程是不是还在跑旧版」要的那三样。
 *
 * @param installedAt 盘上那份模块包的更新时间（`PackageInfo.lastUpdateTime`，wall clock）。
 *   与某一侧进程的启动时刻一比就知道它加载的是不是盘上这份。0 = 读不到（宿主没有查包可见性之类），
 *   此时**不判**这一档，宁可不说也不乱说。
 * @param injectEverAlive 系统那一侧**曾经**回过话没有（只增不减，见 [UiState]）；
 *   **`null` = 不知情** —— 这一层原样往上传，折叠成布尔在 `LinkFacts` 那一处
 * @param injectAliveBoot 上一次回话时的那轮开机（0 = 从没回话）——
 *   用来把「装好等重启」与「本轮刚才还在、现在不回」分开
 */
internal class LinkBaseline(
    val installedAt: Long,
    val injectEverAlive: Boolean?,
    val injectAliveBoot: Long,
)

/**
 * 读齐建页需要的三份文件。**阻塞调用** —— 调用方负责把它放在非主线程（见 `ui/chrome/PageLoad.kt`）。
 *
 * ## 三态纪律原样保留
 *
 * 「文件不存在」与「文件在、但读不懂」必须分开：只有前两态（[ConfigStore.Load.Ok] /
 * `Absent`）才允许之后写回，`Unreadable` 一律置只读位。理由见 [ConfigState.readOnly] ——
 * 读不懂时手上这份默认值不是用户的真相，谁写回谁就把用户配的东西整份抹掉。
 *
 * ## 兜底：这个函数**不抛**
 *
 * 真出了意外（文件系统抽风、某处没兜住的 OOM），退回「两份都只读」。那是最保守的一档：
 * 页面照常能看（默认值），但一个字节都写不回去 —— 用户的文件不会被覆盖。
 * 少了这一层，异常会从 `LaunchedEffect` 里冒出去，`configState.loaded` 永远翻不成 true，
 * 页面就停在一屏底色上，连「为什么」都看不到。
 */
internal fun readPageLoadSnapshot(context: Context): PageLoadSnapshot =
    try {
        val loadedConfig = loadConfigOrReadOnly()
        val commandLoad = loadCommandsOrReadOnly()

        // 一次读全：逐项各读一遍会把同一个文件 open + parse 好几遍（同 [UiState.readPrefs] 的注释）。
        val prefs = UiState.readPrefs()

        PageLoadSnapshot(
            configRead = loadedConfig,
            commands = commandLoad.commands,
            commandsReadOnly = commandLoad.readOnly,
            prefs = prefs,
            linkBaseline =
                LinkBaseline(
                    installedAt = readInstalledAt(context),
                    injectEverAlive = prefs.injectEverAlive,
                    injectAliveBoot = prefs.injectAliveBoot,
                ),
            yukiActive = readYukiModuleActive(),
        )
    } catch (e: Throwable) {
        XLog.w("建页读盘失败（两份都进只读、界面用默认值）：${e.message}", e)
        //  **别把「注入侧活过没有」一起抹成 false**：这一页已经是「默认值 + 只读」，
        //  再把这一位断言成 false，首页就会指着「去勾作用域」—— 而用户本来可能就勾着。
        //  单独再读一次那几位；读不到就按「不知情」算（true = 不指控作用域）。
        val prefs = runCatching { UiState.readPrefs() }.getOrNull()
        PageLoadSnapshot(
            configRead = ConfigRead(Config.DEFAULT, readOnly = true),
            commands = emptyList(),
            commandsReadOnly = true,
            prefs =
                UiPrefs(
                    showSystemApps = prefs?.showSystemApps ?: false,
                    showUnopenable = prefs?.showUnopenable ?: false,
                    injectEverAlive = prefs?.injectEverAlive,
                    injectAliveBoot = prefs?.injectAliveBoot ?: 0L,
                    skipUpdateVersion = prefs?.skipUpdateVersion,
                ),
            linkBaseline =
                LinkBaseline(
                    installedAt = 0L,
                    injectEverAlive = prefs?.injectEverAlive,
                    injectAliveBoot = prefs?.injectAliveBoot ?: 0L,
                ),
            yukiActive = readYukiModuleActive(),
        )
    }

/**
 * 读一次 YukiHook 的激活判据。
 *
 *  `isModuleActive` 在已注入的宿主进程里短路成 `isHostEnvironment` 的结果，不会走 binder；
 *  这里仍放在建页那次 IO 里读，并兜住异常，避免任何静态初始化问题把建页链路打断。
 */
private fun readYukiModuleActive(): Boolean =
    runCatching { YukiHook.Status.isModuleActive }
        .onFailure {
            XLog.w("读取 YukiHook 激活状态失败：${it.message ?: it.javaClass.simpleName}")
        }.getOrDefault(false)

/**
 * 读主配置，并把「读不懂」翻成只读位。
 *
 *  单独拆出来只为两件事：`readPageLoadSnapshot` 已经贴着 `LongMethod` 的线，
 *  以及这三态的判断（[ConfigStore.Load]）不该和「读命令库」混在同一个函数里读。
 */
private fun loadConfigOrReadOnly(): ConfigRead =
    when (val l = ConfigStore.load()) {
        is ConfigStore.Load.Ok -> {
            ConfigRead(l.config, readOnly = false)
        }

        ConfigStore.Load.Absent -> {
            XLog.w("还没有配置文件（首装 / 刚清过数据）—— 用默认值，可以写回")
            ConfigRead(Config.DEFAULT, readOnly = false)
        }

        //  **从备份恢复**：主文件坏了，但上一次成功写入那份读得懂。
        //  页面照常可写 —— 用户一改，`write` 就把这份写回去，主文件当场修好。
        is ConfigStore.Load.Recovered -> {
            XLog.w("配置从 .bak 恢复（比最后一次成功写入旧一个版本）—— 页面照常可写，改一次即修好主文件")
            ConfigRead(l.config, readOnly = false)
        }

        ConfigStore.Load.Unreadable -> {
            // 这条必须是 w：它是「页面为什么变只读」的唯一判据行
            XLog.w("配置读不懂 ⇒ 页面进只读，本次不许写回（否则会把默认值当真相固化）")
            ConfigRead(Config.DEFAULT, readOnly = true)
        }
    }

/** 主配置读出来的两个结论 —— 用类而不是 `Pair`。 */
internal class ConfigRead(
    val config: Config,
    /** 读不懂 ⇒ 页面只读、绝不写回。 */
    val readOnly: Boolean,
)

/** 命令库读盘结果 —— 只读位要和命令表一起往上传。 */
private class CommandLoad(
    val commands: List<Command>,
    val readOnly: Boolean,
)

/** 读命令库，同上（三态与只读位）。 */
private fun loadCommandsOrReadOnly(): CommandLoad =
    when (val l = CommandLibrary.loadState()) {
        is CommandLibrary.Load.Ok -> {
            CommandLoad(l.commands, readOnly = false)
        }

        CommandLibrary.Load.Absent -> {
            XLog.w("还没有命令库文件（首装 / 刚清过数据）—— 用空表，可以写回")
            CommandLoad(emptyList(), readOnly = false)
        }

        CommandLibrary.Load.Unreadable -> {
            // 这条必须是 w：它是「命令库为什么进只读」的唯一判据行
            XLog.w("命令库读不懂 ⇒ 命令库进只读，本次不许写回（否则会把用户的命令覆盖掉）")
            CommandLoad(emptyList(), readOnly = true)
        }
    }

/**
 * 盘上那份模块包的更新时间 —— 判「某个进程跑的是不是这一份」的那把尺子（见 [PageLoadSnapshot.installedAt]）。
 *
 *  读不到就返回 0（= 不判）。**不抛**：它只是诊断用的一位，为此让整页进退默认值不值得。
 *  查的是**模块自己的包名**（[ModuleInfo.PACKAGE]）而不是 `context.packageName` —— 这段代码跑在
 *  宿主进程里，后者拿到的是宿主包名（同 `ModuleInfo` 那段注释）。
 */
private fun readInstalledAt(context: Context): Long =
    try {
        context.packageManager
            .getPackageInfo(ModuleInfo.PACKAGE, PackageManager.PackageInfoFlags.of(0))
            .lastUpdateTime
    } catch (e: Throwable) {
        XLog.w("读模块包更新时间失败（这一档不判）：${e.message}")
        0L
    }

// 「适配清单」那一档：本机「机型 + 系统版本」在不在清单里（只用于提示，不拦任何东西）。
//
// 与链路自检（`LinkCheck.kt`）**不是一域**：那一边答的是「这一趟跑起来断在哪一段」，
// 这一边答的是「这一组验过没有」—— 结论只进「更多选项」里那一行，不参与任何闸。

/**
 * 调试通道塞进来的机型（`--es model CPH9999`，见 `SettingsPageDebug`）—— `null` = 用真机值。
 *
 *  给「不换机也能看另外两档长什么样」用。清单只影响「更多选项」里那一行的措辞、不拦任何东西，
 * 所以这个覆盖项也只动显示，不碰注入也不碰任何闸。
 *  只有 debug 包设得了：那条广播的接收器只在 `src/debug/` 源集里存在（release 是空壳）。
 */
internal var fakeModel by mutableStateOf<String?>(null)

/**
 * 本机代号（真机是 `PLK110`）—— 「适配清单」里「本机」那一行的主标题要摆它出来
 *（见 `AboutMachineCard` 的 `localDeviceTitle`）。
 *
 *  与 [deviceSupport] 同一个来路（`DeviceSupport.currentModel`），被调试覆盖时跟着变：
 *  两者必须同源，否则会出现「标题写着 PLK110、结论却按别的机型算」。
 */
internal val deviceModel: String
    get() = fakeModel ?: DeviceSupport.currentModel

/**
 * 本机「机型 + 系统版本」在不在**适配清单**里（三档，见 `core/model/DeviceSupport`）。
 *
 *  清单外的组合照样注入、照样能用（`KeyModule` 不拿它做任何判断）—— 这里算一次只是为了
 * 「更多选项」里那一行能说清「这一组验过没有」。
 *
 *  现算而不是缓存：机型可以被调试通道覆盖（见 [fakeModel]），而 `check` 只是扫一遍清单、比几个
 *  字符串，重组里读它够便宜。系统版本两个输入仍是进程内的定值。
 */
internal val deviceSupport: DeviceSupport.Support
    get() =
        DeviceSupport.check(
            deviceModel,
            DeviceSupport.currentAndroid,
            // ROM 版本取法与判定同源（见 DeviceSupport.currentRomSeries）
            DeviceSupport.currentRomSeries,
        )
