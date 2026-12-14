package com.lookie.opluskey.bridge

import android.content.Context
import android.content.Intent
import com.lookie.opluskey.bridge.host.StatusBarSender
import com.lookie.opluskey.bridge.inject.StatusBarHandler

/** 状态栏指令的跨进程桥：「通知中心 / 控制中心」与「最近任务」这几个动作的专用通道。
 *
 *  分两半：宿主侧只负责发（[StatusBarSender]），`system_server` 里执行在 [StatusBarHandler]。
 */
object StatusBarBridge {
    /** 状态栏指令的转交广播 —— 宿主发，注入侧接住并在本机执行。 */
    const val ACTION_STATUSBAR = "com.lookie.opluskey.STATUSBAR"

    /** 状态栏指令：展开 / 收起通知中心。 */
    const val CMD_NOTIFICATIONS = "notifications"

    /** 状态栏指令：拉下控制中心（快捷设置那一块）。 */
    const val CMD_CONTROL_CENTER = "control_center"

    /** 状态栏指令：切换最近任务。 */
    const val CMD_RECENTS = "recents"

    /** 状态栏指令：弹系统电源菜单。 */
    const val CMD_POWER_MENU = "power_menu"

    /**
     * 状态栏指令：唤醒小布（语音助手）。
     *
     *  与 [CMD_POWER_MENU] 同属「**必须由 system_server 本人干**」那一类：ROM 里长按电源键是
     *  `PhoneWindowManagerExtImpl.startSpeech` 用自己的身份去起语音服务的，宿主不一定有那个
     *  签名级权限（见 `core/model/RomProfile.NAME_VOICE_ASSIST`）。
     */
    const val CMD_VOICE_ASSIST = "voice_assist"

    /** 状态栏指令：切一个系统开关（`setting:<id>`，见 [SettingBridge]）。 */
    const val CMD_SETTING = "setting"

    /**
     * 状态栏指令：结束一个应用（`proc:stop:`，见 [ProcessBridge]）。
     *
     *  与 [CMD_SETTING] 同一条广播、同一个理由：宿主那个身份停不掉别的应用，而 `system_server`
     *  （uid 1000）连系统应用都停得动。
     */
    const val CMD_STOP_PACKAGE = "stop_package"

    /** [CMD_STOP_PACKAGE] 里带「停哪个包」。 */
    const val EXTRA_STOP_PACKAGE = "stop_package_name"

    /**
     * [CMD_STOP_PACKAGE] 里带「停在哪个用户下」。
     *
     *  缺省按主用户（0）处理，兼容旧宿主。分身与主用户同包名，不带这一项就会停错份。
     */
    const val EXTRA_STOP_USER = "stop_package_user"

    /**
     * 状态栏指令：起一个**倒计时**（[EXTRA_TIMER_SECONDS] 秒）。
     *
     *  与 [CMD_POWER_MENU] / [CMD_VOICE_ASSIST] 同属「**必须由 system_server 本人干**」那一类，
     *  但理由不同：`HandleApiActivity` 是**导出**的，谁都能起；拦人的是**后台起活动**（BAL）——
     *  宿主（普通应用 uid）不在前台时，`startActivity` 不抛异常、直接把这一次丢掉，
     *  表现是「按了没反应、也看不到流体云」（真机 2026-11-14 就是这样）。
     *  system_server 自己起没有那道闸，时钟收到之后才会照常出胶囊。
     */
    const val CMD_TIMER = "start_timer"

    /** [CMD_TIMER] 里带「倒计时多少秒」。 */
    const val EXTRA_TIMER_SECONDS = "timer_seconds"

    /**
     * 状态栏指令：把这块屏的背光推到某个 raw 值。
     *
     *  **只推不写库** —— 库由宿主自己写（两个键都是公开的）。这条指令唯一的职责是让
     *  `DisplayPowerController` 走一次**真实亮度变化**：控制中心的亮度条只在那一刻刷新
     *  （见 `docs/device/actions/brightness.md` 38.3）。
     */
    const val CMD_BRIGHTNESS = "brightness"

    /** [CMD_BRIGHTNESS] 里带「推到多少」（raw 尺度，不是 0..1）。 */
    const val EXTRA_BRIGHTNESS = "brightness"

    /** [CMD_SETTING] 里带「哪一条」（`wifi` / `rotation` …）。 */
    const val EXTRA_SETTING_ID = "setting_id"

    /** [CMD_SETTING] 里带「切成什么」（没有这一项 = 由执行侧自己读状态取反）。 */
    const val EXTRA_SETTING_ON = "setting_on"

    /** 上面那条广播里带指令名的 extra。 */
    const val EXTRA_CMD = "cmd"

    /** 宿主进程调：把一条状态栏指令转给注入侧执行（实现在 [StatusBarSender]）。 */
    fun send(
        context: Context,
        cmd: String,
    ) = StatusBarSender.send(context, cmd)

    /** 宿主进程调：把这块屏的背光推到 [raw]（实现在 [StatusBarSender]）。 */
    fun sendBrightness(
        context: Context,
        raw: Int,
    ) = StatusBarSender.sendBrightness(context, raw)

    /** 宿主进程调：请 `system_server` 起一个 [seconds] 秒的倒计时（实现在 [StatusBarSender]）。 */
    fun sendTimer(
        context: Context,
        seconds: Int,
    ): Boolean = StatusBarSender.sendTimer(context, seconds)

    /** 注入侧（`system_server`）调：接住广播并执行（实现在 [StatusBarHandler]）。 */
    fun handle(
        intent: Intent,
        loader: ClassLoader?,
    ): Boolean = StatusBarHandler.handle(intent, loader)
}
