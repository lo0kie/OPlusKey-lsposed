package com.lookie.opluskey.command.action.condition

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.PowerManager
import android.provider.Settings
import android.telephony.TelephonyManager
import com.lookie.opluskey.command.action.app.ForegroundApp
import com.lookie.opluskey.command.action.setting.SettingSwitch
import com.lookie.opluskey.command.platform.AppCloneCatalog
import com.lookie.opluskey.command.platform.RingerController
import com.lookie.opluskey.command.platform.cloneLabel
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.AppIdentity
import com.lookie.opluskey.core.model.BatteryComparison
import com.lookie.opluskey.core.model.BatteryThreshold
import com.lookie.opluskey.core.model.BranchCondition
import com.lookie.opluskey.core.model.ConditionKind
import com.lookie.opluskey.core.model.SwitchKind
import com.lookie.opluskey.core.model.TimeRange
import com.lookie.opluskey.core.model.systemVarOf
import com.lookie.opluskey.core.present.conditionValueLabel
import java.util.Calendar
import kotlin.math.roundToInt

/**
 * 条件执行里每一种条件「此刻成不成立」—— 全项目唯一的判据出口。
 *
 * ## 为什么在这里集中
 *
 *  条件会一种一种往上加，每种都要读一个系统开关。读法散在各处时，「同一个条件两处判得不一样」
 *  只能靠人眼查；收成一个 `when` 之后，加一种条件就是加一行。
 *
 * ## 只有派发在这里
 *
 *  具体怎么读在本文件下半段（屏幕 / 充电 / Wi-Fi / 媒体 / 响铃 / 方向）
 *  （耳机 —— 「接着没有」要扫一遍音频输出设备）。加一种条件仍然只动两处：这里加一行、那边加一个函数。
 *
 * ## 权限
 *
 *  这些判据**都不需要额外权限**，而且权限在本项目里是按 **uid** 判的（见 `AndroidManifest.xml`
 *  顶部的说明：界面代码跑在宿主进程里，在清单里声明什么对宿主都没用）。所以这里只用
 *  「宿主 uid 本来就拿得到」的东西：`PowerManager.isInteractive`、sticky 电量广播、
 *  `AudioManager`、`Settings.Global` 读、`resources.configuration`。
 *
 * ## 判不出就返回 `false`
 *
 *  拿不到某个系统服务、读到异常值，一律当**这个条件不成立**（走兜底）。反过来（当成立）会执行
 *  用户完全没预期的那条命令，代价大得多。
 */
object ConditionProbe {
    fun matches(
        condition: BranchCondition,
        ctx: Context,
    ): Boolean {
        val kind = condition.kind ?: return false
        if (!condition.isUsable) return false
        return try {
            // 空取值退回这一档的默认值（老的 `wifi` / `media` 就是没有取值的，见 `defaultChoice`）
            judge(kind, condition.effectiveValue, ctx)
        } catch (e: Throwable) {
            XLog.w("分叉场景：判 ${kind.id} 时抛了异常，按不成立处理", e)
            false
        }
    }

    /**
     * 这一档**此刻是什么值** —— 系统状态变量（`${sys.xxx}`）的唯一取值出口。
     *
     *  不是另写一套读取：拿 [ConditionKind.choices] 逐个问 [judge]（那几档互斥、或正好是正反两面），
     *  第一个成立的就是当前值；时间区间那一档没有候选，给它此刻的时刻。于是「场景条件命中哪一档」与
     *  「变量值是什么」永远是同一份判据 —— 两处各写一遍读取的话，改读取方式时必有一处漏掉。
     *
     *  契约与 [matches] 同一条：**判不出不是「某一档」** —— 读不到系统服务 / 手电筒那个键还没出现过
     *  时返回 `null`，变量按原样留在命令里（见 `SYSTEM_VAR_PREFIX` 那段说明）。
     *
     * @return 当前取值（`silent` / `on` / `14:30` / …）；判不出、或这一档没有「当前值」（前台应用）时 `null`
     */
    fun current(
        kind: ConditionKind,
        ctx: Context,
    ): String? =
        try {
            when (kind) {
                //  时间区间没有候选档，它在界面上的值是**此刻的时刻**（`HH:mm`）——「现在几点」的取法与
                //  判定同一个（本地时区、当天第几分钟），否则「区间判 `22:00` 命中、文案值念 `22:00`」
                //  会各走一路。（它的**输出值**是时间戳，见 [varValue]。）
                ConditionKind.TIME -> TimeRange.clock(minuteOfDayNow())

                //  前台应用也没有候选档：它的值是此刻前台那个应用的身份（主用户裸包名、分身带
                //  `999@` 前缀）—— 判定与 `${sys.app}` 同源，二者都能区分主应用与分身。
                ConditionKind.APP -> ForegroundApp.identity()?.key

                //  电量阈值有候选（低于 / 高于），但「此刻是什么」问的不是方向，而是**电量本身**
                //  （`57`）—— `${sys.battery.text}` 才会念成「57%」。
                ConditionKind.BATTERY -> batteryLevelPercent(ctx)?.toString()

                else -> kind.choices.firstOrNull { judge(kind, it, ctx) }
            }
        } catch (e: Throwable) {
            XLog.w("系统状态变量：读 ${kind.id} 时抛了异常，按判不出处理", e)
            null
        }

    /**
     * `${sys.xxx}` 里那个名字此刻的值（`null` = 不是系统变量 / 认不出 / 判不出）。
     *
     *  两种写法在这里分道（见 `SYSTEM_VAR_TEXT_SUFFIX`）：不带后缀给**输出值**（`silent` / `on`），
     *  带 `.text` 给**文案值**（「静音」/「开」）。文案那一支走 `core` 的 [conditionValueLabel] ——
     *  与界面条件行同一份翻译，所以「场景里写 `ringer:vibrate`」在这一处念出来也会是「振动」。
     *
     *  **时间区间那一档的输出值是时间戳**（毫秒，`System.currentTimeMillis()`）：场景条件那边比的是
     *  「几点到几点」这个区间，而命令里要的通常是「这一刻是什么时候」这个能比较、能相减的数；
     *  它的文案值仍是「14:30」那句给人看的话。
     *
     *  执行侧（`ActionRunner`）与界面那一列（命令详情下面那张菜单）共用这一处，别各写一份翻译。
     */
    fun varValue(
        name: String,
        ctx: Context,
    ): String? {
        val ref = systemVarOf(name) ?: return null
        if (ref.kind == ConditionKind.TIME && !ref.asText) return System.currentTimeMillis().toString()
        val raw = current(ref.kind, ctx) ?: return null
        //  前台应用的**文案值是应用名**（「微信」）：包名给人看不合适。其余各档的文案走
        //  `conditionValueLabel` 那张词表 —— 那一支不认识包名，只会把包名原样吐回来。
        if (ref.kind == ConditionKind.APP && ref.asText) return appLabelOf(raw, ctx) ?: raw
        return if (ref.asText) conditionValueLabel(ref.kind, raw) else raw
    }

    /** 应用身份 → 桌面上那个名字；分身补槽号，读不到基础名就 `null` 并退回目标本身。 */
    private fun appLabelOf(
        target: String,
        ctx: Context,
    ): String? {
        val identity = AppIdentity.of(target)
        val base =
            runCatching {
                val pm = ctx.packageManager
                pm.getApplicationInfo(identity.pkg, 0).loadLabel(pm).toString()
            }.getOrNull() ?: return null
        return if (identity.userId == 0) {
            base
        } else {
            cloneLabel(base, AppCloneCatalog.slotOf(ctx, identity.userId), identity.userId)
        }
    }

    private fun judge(
        kind: ConditionKind,
        value: String,
        ctx: Context,
    ): Boolean =
        when (kind) {
            // 应用那一族两档：差别只在「要不要取反」，判据共用 [appMatches] 一份。
            ConditionKind.APP -> {
                appMatches(value, anyInForeground = true)
            }

            ConditionKind.APP_NOT -> {
                appMatches(value, anyInForeground = false)
            }

            ConditionKind.SCREEN -> {
                screenMatches(ctx, value)
            }

            ConditionKind.CHARGING -> {
                chargingMatches(ctx, value)
            }

            ConditionKind.HEADSET -> {
                headsetMatches(ctx, value)
            }

            ConditionKind.MEDIA -> {
                mediaMatches(ctx, value)
            }

            ConditionKind.WIFI -> {
                wifiMatches(ctx, value)
            }

            ConditionKind.RINGER -> {
                ringerMatches(ctx, value)
            }

            ConditionKind.ORIENTATION -> {
                orientationMatches(ctx, value)
            }

            // 时间区间不读系统开关，只比「现在几点」—— 跨午夜那个「或」在 `TimeRange` 里
            ConditionKind.TIME -> {
                timeMatches(value)
            }

            ConditionKind.CALL -> {
                callMatches(ctx, value)
            }

            ConditionKind.NETWORK -> {
                networkMatches(ctx, value)
            }

            // 电量阈值：取值 `below:20` / `above:80`，解析与比较都在 `BatteryThreshold` 旁边那一支
            ConditionKind.BATTERY -> {
                batteryMatches(ctx, value)
            }

            //  免打扰 / 省电 / 定位：读法与「系统开关」那几个动作共用一份（`SettingSwitch`）
            ConditionKind.DND -> {
                settingMatches(ctx, SwitchKind.DND, value)
            }

            ConditionKind.POWERSAVE -> {
                settingMatches(ctx, SwitchKind.POWERSAVE, value)
            }

            ConditionKind.LOCATION -> {
                settingMatches(ctx, SwitchKind.LOCATION, value)
            }

            //  这四个是「开 / 关」型系统开关：判据同一条（`switchMatches`），只有读哪个键不同。
            //  原先一格一分支，四行一模一样的话把这一处 `when` 的复杂度顶到上限。
            ConditionKind.BLUETOOTH, ConditionKind.CELLULAR,
            ConditionKind.AIRPLANE, ConditionKind.FLASHLIGHT,
            -> {
                switchByKind(kind, ctx, value)
            }
        }

    /**
     * 应用那一族的两档共用这一支：[anyInForeground] 为真 = 「选中的**任一**在前台」，
     * 为假 = 「选中的**都不**在前台」（[ConditionKind.APP_NOT]，就是取反）。
     *
     *  一条条件里可以多选（`包1||包2`），所以两边都是对**整组**下结论 —— 与块内多条条件之间的
     *  「且」不是一回事：那是几条同时成立，这里一条内部自己就是「或」。
     *
     *  取值可能带用户前缀（`999@包名`，分身那一档，见 `appKeyOf`）：判据与前台一起比
     *  包名和 Android 用户。主用户与分身同包名，只比包名会把另一份误判成命中；老配置里的
     *  裸包名按 [AppIdentity] 的同一口径表示主用户。
     *
     *  **读不到前台应用时返回 `false`**（两档都是）：判不出不能当成「不是」，否则探针失败时
     *  「前台应用以外」那一条会在所有界面上凭空成立。
     */
    private fun appMatches(
        value: String,
        anyInForeground: Boolean,
    ): Boolean {
        val foreground = ForegroundApp.identity() ?: return false
        val hit = value.split(BranchCondition.APP_SEPARATOR).any { AppIdentity.of(it.trim()) == foreground }
        return hit == anyInForeground
    }

    /**
     * **通话状态**：`in_call`（通话中）/ `ringing`（来电响铃）/ `idle`（不在通话）。
     *
     *  蜂窝通话走 `TelephonyManager.getCallState()`（宿主 uid 已有 `READ_PHONE_STATE`——本项目按
     *  uid 判权限，模块自己的清单不参与）；VoIP（微信 / QQ 通话）不走蜂窝状态，另用
     *  `AudioManager.mode` 的 `MODE_IN_CALL` / `MODE_IN_COMMUNICATION` 兜住，只算进 `in_call`。
     *  响铃那一刻不让 `in_call` 也成立，否则 `${sys.call}` 会念成「通话中」。
     *
     *  读不到（没有权限 / 系统服务拿不到）三档都不成立：判不出不能当成「不在通话」。
     */
    @Suppress("DEPRECATION")
    private fun callMatches(
        ctx: Context,
        value: String,
    ): Boolean {
        val state =
            try {
                (ctx.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager)?.callState
            } catch (e: Throwable) {
                null
            }
        val voip =
            try {
                val mode = (ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.mode
                mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION
            } catch (e: Throwable) {
                false
            }
        return when (value) {
            "in_call" -> state == TelephonyManager.CALL_STATE_OFFHOOK || (state != TelephonyManager.CALL_STATE_RINGING && voip)
            "ringing" -> state == TelephonyManager.CALL_STATE_RINGING
            "idle" -> state == TelephonyManager.CALL_STATE_IDLE && !voip
            else -> false
        }
    }

    /**
     * **免打扰 / 省电 / 定位**的开关状态 —— 读法复用 `SettingSwitch.currentOn`（与「系统开关」
     * 那几个动作同一份），避免两处对同一个键各写一套读法。
     *
     *  `on` / `off` 之外的值一律不成立；读不到也按「判不出」处理。
     */
    private fun settingMatches(
        ctx: Context,
        kind: SwitchKind,
        value: String,
    ): Boolean {
        val on =
            try {
                SettingSwitch.currentOn(ctx, kind.id)
            } catch (e: Throwable) {
                null
            } ?: return false
        return when (value) {
            "on" -> on
            "off" -> !on
            else -> false
        }
    }

    /**
     * **网络连接**：`online`（有网）/ `offline`（没网）。
     *
     *  「有网」= 当前活动网络同时具备 `INTERNET` 与 `VALIDATED`（系统联网检查通过）——
     *  连着 Wi-Fi 但上不了网、移动数据开着但没信号，都算没网。没有活动网络是明确的 `offline`；
     *  读不到服务 / 没有 `ACCESS_NETWORK_STATE` 时两档都不成立（判不出不能当成「没网」）。
     *
     *  权限按 **uid** 判（宿主本来就有 `ACCESS_NETWORK_STATE`），模块清单里的声明不参与 ——
     *  见文件头「权限」。下面的抑制只为过 Lint，不是把读取包进了「一定成功」的假设。
     */
    @SuppressLint("MissingPermission")
    private fun networkMatches(
        ctx: Context,
        value: String,
    ): Boolean {
        val manager =
            try {
                ctx.getSystemService(ConnectivityManager::class.java)
            } catch (e: Throwable) {
                null
            } ?: return false
        val network =
            try {
                manager.activeNetwork
            } catch (e: Throwable) {
                return false
            } ?: return value == "offline"
        val capabilities =
            try {
                manager.getNetworkCapabilities(network)
            } catch (e: Throwable) {
                return false
            }
        val online =
            capabilities != null &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        return when (value) {
            "online" -> online
            "offline" -> !online
            else -> false
        }
    }

    /**
     * 四个「开 / 关」型系统开关各读哪个键 —— **键名只在 `ConditionSwitchChecks` 里写一次**，
     * 这里只负责按种类分派（不复述字符串）。
     */
    private fun switchByKind(
        kind: ConditionKind,
        ctx: Context,
        value: String,
    ): Boolean =
        when (kind) {
            ConditionKind.BLUETOOTH -> bluetoothMatches(ctx, value)
            ConditionKind.CELLULAR -> cellularMatches(ctx, value)
            ConditionKind.AIRPLANE -> airplaneMatches(ctx, value)
            ConditionKind.FLASHLIGHT -> flashlightMatches(ctx, value)
            else -> false
        }

    /**
     * **耳机状态**：`connected`（接着）/ `disconnected`（没接）。
     *
     *  `disconnected` 直接取反 —— 设备要么在、要么不在，没有「第三种都不知道」的状态
     *  （与屏幕那三档不同：探针读不到时那三档都不成立）。
     */
    private fun headsetMatches(
        ctx: Context,
        value: String,
    ): Boolean {
        //  拿不到 AudioManager = **判不出**，两档都不成立（与 `ConditionChecks` 里充电 / 媒体
        //  那两档同一口径）。不能把 `null` 当成「没接耳机」—— `disconnected` 是取反得来的，
        //  那样它会在读不到服务时凭空成立。
        val connected = hasHeadset(ctx) ?: return false
        return when (value) {
            "disconnected" -> !connected
            "connected" -> connected
            else -> false
        }
    }

    /**
     * 接着耳机 —— 有线 / USB / 蓝牙 A2DP 三种都算；**取不到 AudioManager 返回 `null`**。
     *
     *  `isWiredHeadsetOn` 已废弃且在部分机型上恒 `false`，所以走 `getDevices(GET_DEVICES_OUTPUTS)`
     *  逐个看类型：蓝牙那档只算 A2DP（那是听媒体用的），不算 SCO（通话用）。
     */
    private fun hasHeadset(ctx: Context): Boolean? {
        val manager = audio(ctx) ?: return null
        val types =
            manager
                .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .orEmpty()
                .map { it.type }
        return types.any {
            it == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it == AudioDeviceInfo.TYPE_USB_HEADSET ||
                it == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                //  LE Audio 那一族：耳机只报 BLE_HEADSET、**不产生 A2DP 设备**，少了这两档
                //  「耳机 = 连接」会永不成立、「= 没接」在真接着时成立（条件正好反着走）。
                it == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                it == AudioDeviceInfo.TYPE_BLE_SPEAKER
        }
    }
}

// 「条件执行」里那些**带取值的判据** —— 一组条件一条，`ConditionProbe` 只负责派发。
//
// 从 `ConditionProbe` 拆出来：那边是「哪一种条件怎么判」的总入口，随着条件种类往上加，
// 一个 object 里塞进了十四个函数（detekt 的 `TooManyFunctions` 顶到 11 就报）。
// 拆法按「有没有取值」切：这里全是「要看 value 才成立」的档（屏幕 / 充电 / Wi-Fi / 媒体 /
// 响铃 / 方向），`ConditionProbe` 留下派发与那几个无取值的。
//
//  这些函数都是**顶层 internal**：同一个 `when` 里派发时不需要带接收者，
//  与 `ConditionProbe` 里原来那几个私有函数一一对应（逻辑一字未改）。

/**
 * **屏幕状态**：`on`（亮屏）/ `off`（熄屏）/ `locked`（锁屏）—— **三档互斥**。
 *
 *  判据是两个探针的组合，不能只看其中一个（真机上三种状态各错判过一次）：
 *  · `PowerManager.isInteractive` = 屏幕亮着没有；
 *  · `KeyguardManager.isKeyguardLocked` = **要解锁没有** —— 注意它**灭屏时也是 true**
 *    （点亮之后仍然要解锁），所以它单独不能当「锁屏」用，否则熄屏会被判成锁屏。
 *
 *  于是三档这样切：
 *  · `off`：灭着（**只看** `isInteractive`，不读锁屏）；
 *  · `locked`：**亮着且锁着**（锁屏界面就在眼前）；
 *  · `on`：亮着且没锁。
 *
 *  探针读不到 = **判不出**：用到它的那几档不成立（契约见 `ConditionProbe` 头部）。
 */
internal fun screenMatches(
    ctx: Context,
    value: String,
): Boolean {
    val interactive = power(ctx)?.isInteractive
    val locked = keyguard(ctx)?.isKeyguardLocked
    return when (value) {
        //  锁屏必须**同时**亮着：灭屏时系统同样报 locked（要点亮才谈得上解锁）
        "locked" -> interactive == true && locked == true

        //  亮屏 = 亮着且没锁
        "on" -> interactive == true && locked == false

        //  熄屏只看屏幕本身 —— 这一档不读锁屏，灭着时 `locked` 恰好也是真的
        "off" -> interactive == false

        else -> false
    }
}

/**
 * **充电状态**：`charging`（充电中，含充满）/ `idle`（没在充电）。
 *
 *  `idle` 就是「不在充电」，取反即可 —— 与屏幕那两档不同：这两个是真正的正反两面
 *  （电量广播要么在充、要么不在），不存在「第三种都不知道」的状态。
 */
internal fun chargingMatches(
    ctx: Context,
    value: String,
): Boolean {
    //  读不到电量广播 = **判不出**，两档都不成立。不能按 `false` 当成「没在充电」——
    //  那样 `idle` 会在读不到时凭空成立（与 `ConditionProbe` 头部那条契约相反）。
    val charging = isCharging(ctx) ?: return false
    return when (value) {
        "idle" -> !charging
        "charging" -> charging
        else -> false
    }
}

/**
 * Wi-Fi **开关状态**：`on` / `off`（`WIFI_ON` 1 = 开）。取不到或认不出的取值 ⇒ 不成立。
 *
 *  读不到（键不在 / 值不是 0/1）**不能按「关」算**：那会让 `off` 在取不到时凭空成立，去执行一条
 *  用户没预期的命令。`-1` 是哨位 —— `WIFI_ON` 的合法取值是 0（关）/ 1（开）/ 2（正在开）/ 3（正在关）。
 */
internal fun wifiMatches(
    ctx: Context,
    value: String,
): Boolean {
    val state =
        runCatching { Settings.Global.getInt(ctx.contentResolver, Settings.Global.WIFI_ON, -1) }
            .getOrDefault(-1)
    if (state != 0 && state != 1) {
        //  2 / 3 是「正在开 / 正在关」，与读不到同一档：此刻既不算开也不算关。
        //  判据级（为什么这条条件不成立）：必须用 w —— `d` 在 release 里被编译期消除，
        //  现场日志就只剩「规则没走对」，看不出是 Wi-Fi 正处在开关中途。
        XLog.w("Wi-Fi 状态读不到确定的开/关（WIFI_ON=$state）⇒ 这条条件按不成立")
        return false
    }
    return when (value) {
        "off" -> state == 0
        "on" -> state == 1
        else -> false
    }
}

/**
 * 媒体**播放状态**：`playing` / `paused`。
 *
 *  `isMusicActive` 为 `true` = 眼下有音频在放。反过来只能说明「没有音频在放」——
 *  可能是暂停、也可能是根本没起过播放器。对「暂停中」这一档来说那就是用户的意思
 *  （现在没声音），所以直接取反；要做到「真有会话且暂停」得读 `MediaSessionManager`，
 *  那需要通知读取权限，宿主 uid 拿不到。
 */
internal fun mediaMatches(
    ctx: Context,
    value: String,
): Boolean {
    //  取不到 AudioManager = **判不出**，两档都不成立。不能把 `null` 当成「没在放」——
    //  那样 `paused` 会在系统服务拿不到时凭空成立，去执行一条用户没预期的命令
    //  （`ConditionProbe` 头部的契约：判不出就不成立）。
    val playing = audio(ctx)?.isMusicActive ?: return false
    return when (value) {
        "paused" -> !playing
        "playing" -> playing
        else -> false
    }
}

/** 响铃档位：`normal` / `vibrate` / `silent`。取不到或认不出的取值 ⇒ 不成立。 */
internal fun ringerMatches(
    ctx: Context,
    value: String,
): Boolean {
    //  档位按**内部通道**读，与切换档位那条路共用一份（见 `RingerController.readModeOrNull`）：
    //  公共视图 `am.ringerMode` 在免打扰下**恒读静音**，照它判会把「响铃 / 振动」判成「静音」——
    //  动作按内部档位切、条件按公共视图判，两边正好相反（系统场景走错分支、变量念错档位）。
    val mode = RingerController.readModeOrNull(ctx) ?: return false
    val now =
        when (mode) {
            AudioManager.RINGER_MODE_NORMAL -> "normal"
            AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
            AudioManager.RINGER_MODE_SILENT -> "silent"
            else -> return false
        }
    return now == value
}

/** 屏幕方向：`portrait` / `landscape`。取不到或认不出的取值 ⇒ 不成立。 */
internal fun orientationMatches(
    ctx: Context,
    value: String,
): Boolean {
    val now =
        when (ctx.resources.configuration.orientation) {
            Configuration.ORIENTATION_LANDSCAPE -> "landscape"
            Configuration.ORIENTATION_PORTRAIT -> "portrait"
            else -> return false
        }
    return now == value
}

// 「条件执行」里那几个**开 / 关型的系统开关**。
//
//  拆的判据是「读哪张表」：这里全是 `Settings.Global` / `Settings.Secure` 里的 `0/1`，
//  而那边（`ConditionChecks`）是亮屏 / 充电 / Wi-Fi / 媒体 / 响铃 / 方向这些要靠服务问的档。
//  两边凑在一个文件里时，`ConditionChecks` 的函数数正好顶到 detekt 的上限。
//
//  这些函数仍是**顶层 internal**：`ConditionProbe` 的 `when` 里派发时不需要带接收者。

/**
 * 一个「开 / 关」型的系统开关 —— 这几个键都是 `Settings.Global` 里的 `0/1`。
 *
 *  与 [wifiMatches] 同一个读法：取不到（键不存在）时按 `0` 算，也就是「关着」。
 *  这一档不能读失败就整体不成立：那样「蓝牙关 = 成立」在没蓝牙的机器上永远不成立，
 *  而用户的规则会静默落到兜底 —— 宁可当它「关着」。
 *
 *  **键名用字面量**（`Settings.Global.BLUETOOTH_ON` 是 @hide）：与宿主侧
 *  `SettingSwitch.readOn` 读的是同一批键，两处保持一致的写法，也不依赖编译期的隐藏字段。
 */
internal fun switchMatches(
    ctx: Context,
    key: String,
    value: String,
): Boolean {
    val on = Settings.Global.getInt(ctx.contentResolver, key, 0) == 1
    return when (value) {
        "off" -> !on
        "on" -> on
        else -> false
    }
}

/** 蓝牙开关（`bluetooth_on`）。 */
internal fun bluetoothMatches(
    ctx: Context,
    value: String,
): Boolean = switchMatches(ctx, "bluetooth_on", value)

/** 移动数据（`mobile_data`）。 */
internal fun cellularMatches(
    ctx: Context,
    value: String,
): Boolean = switchMatches(ctx, "mobile_data", value)

/** 飞行模式（`airplane_mode_on`）。 */
internal fun airplaneMatches(
    ctx: Context,
    value: String,
): Boolean = switchMatches(ctx, "airplane_mode_on", value)

/**
 * 手电筒**开关状态**：`on` / `off`。
 *
 *  读 `Settings.Secure.flashlight_enabled` —— SystemUI 的 `FlashlightControllerImpl` 在 torch
 *  回调里同步的那一位（`1` 开 / `0` 关，见 `docs/device/actions/toggles.md` 23.1），宿主
 *  `platform_app` 直接读得到，不用开相机、也不用 root。
 *
 *  与 [switchMatches] 相反，这里**读不到就判不出**：这个键在第一次开灯之前可能根本不存在，
 *  按 `0` 当成「关着」会让一条「手电筒关着」的场景在从没开过灯的机器上凭空成立。
 */
internal fun flashlightMatches(
    ctx: Context,
    value: String,
): Boolean {
    val on =
        runCatching { Settings.Secure.getInt(ctx.contentResolver, "flashlight_enabled") }
            .getOrNull()
            ?: return false
    return when (value) {
        "off" -> on == 0
        "on" -> on != 0
        else -> false
    }
}

// 时间区间那一档判据 —— 从 `ConditionChecks` 拆出来：那一组全是「带取值的系统状态」，
// 只有这一档读的是**时钟**（`TimeRange` + 本地时区），与系统服务那边不是一路。

/**
 * **时间区间**：`HH:mm-HH:mm`（`22:00-07:00` 跨午夜）。
 *
 *  解析与比较全在 [TimeRange] 里 —— 跨午夜那个「或」写错一次就是「夜里怎么也不成立」，
 *  所以那种地方只留一份实现。认不出的串 ⇒ 不成立。
 *
 *  「现在几点」取**设备本地时区**（用户说的「晚上十点」就是他手机上的十点），
 *  不读 GMT、也不管夏令时（一天里的第几分钟本来就是本地概念）。
 */
internal fun timeMatches(
    value: String,
    now: Calendar = Calendar.getInstance(),
): Boolean {
    val range = TimeRange.parse(value) ?: return false
    return range.contains(minuteOfDayNow(now))
}

/**
 * 此刻是**当天第几分钟**（设备本地时区）—— 时间区间判定与 `${sys.time}` 的唯一取法。
 *
 *  两处各写一遍 `HOUR_OF_DAY * 60 + MINUTE` 的话，将来换读法（含秒 / 换时区来源）时必有一处漏掉，
 *  而「区间判 22:00 命中、变量念 22:00」本该永远是同一件事。
 */
internal fun minuteOfDayNow(now: Calendar = Calendar.getInstance()): Int = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)

// 条件判据要用的那几个系统服务与一次电量广播 —— 从 `ConditionChecks` 拆出来：
// 那边是「每种条件怎么判」，这边是「判之前从系统问什么」，两件事各自涨。
//
//  都是**顶层 internal**：同一个 `when` / 同一个判据函数里直接调，不需要带接收者。

/**
 * 充电中（含充满）；**读不到电量广播返回 `null`（判不出）**。
 *
 *  用 **sticky 广播**而不是 `BatteryManager` 那几个 `isCharging`（那是 API 33 才有的静态属性，
 *  而且与 `status` 语义略有出入）：`registerReceiver(null, …)` 拿到的就是最近一次电量广播，
 *  不需要注册、也不需要权限。
 *
 *  返回 `null` 而不是 `false`：这一档的「不在充电」是**取反**得来的，把「没读到」当成 `false`
 *  会让 `idle` 凭空成立（调用方见 `chargingMatches`）。
 */
internal fun isCharging(ctx: Context): Boolean? {
    val intent: Intent =
        ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return null
    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
    return status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
}

/**
 * **电量阈值**是否成立 —— 取值 `below:20` / `above:80` / `equal:50`，解析见 [BatteryThreshold]。
 *
 *  低于 / 高于按**严格不等**（设 20 时正好 20% 不算「低于」），等于按精确相等；
 *  `above:100` 永远不成立。读不到电量广播 ⇒ 判不出 ⇒ 不成立（与 [matches] 那条契约一致）。
 */
internal fun batteryMatches(
    ctx: Context,
    value: String,
): Boolean {
    val threshold = BatteryThreshold.parse(value) ?: return false
    val percent = batteryLevelPercent(ctx) ?: return false
    return when (threshold.comparison) {
        BatteryComparison.BELOW -> percent < threshold.percent
        BatteryComparison.ABOVE -> percent > threshold.percent
        BatteryComparison.EQUAL -> percent == threshold.percent
    }
}

/**
 * 此刻电量百分比（`0..100`）；读不到 sticky 广播、或 `level` / `scale` 不是有效值时返回 `null`。
 *
 *  与 [isCharging] 同一条读取路径（`ACTION_BATTERY_CHANGED`，不需要权限）——
 *  两处各注册一次换来的是「充电」与「电量」各自读失败互不牵连。
 */
internal fun batteryLevelPercent(ctx: Context): Int? {
    val battery: Intent =
        ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return null
    val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    if (level < 0 || scale <= 0) return null
    return (level * 100f / scale).roundToInt().coerceIn(0, 100)
}

/** 三个系统服务各取一次 —— `getSystemService` 本身不会返回错类型，直接转。 */
internal fun power(ctx: Context): PowerManager? = ctx.getSystemService(PowerManager::class.java)

internal fun keyguard(ctx: Context): KeyguardManager? = ctx.getSystemService(KeyguardManager::class.java)

internal fun audio(ctx: Context): AudioManager? = ctx.getSystemService(AudioManager::class.java)
