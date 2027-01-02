package com.lookie.opluskey.ui.feedback

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.Config
import com.lookie.opluskey.core.model.GlobalConfig
import com.lookie.opluskey.core.model.VibrationPattern
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.screen.HINT_HOLD_MS
import com.lookie.opluskey.ui.screen.retirePageHint
import com.lookie.opluskey.ui.screen.showPageHint
import com.lookie.opluskey.ui.state.command.CommandsSave
import com.lookie.opluskey.ui.write.write
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme

// 「提示怎么弹」与「点不动时说哪句」—— 控件层拿不到页面实例，这两条通道都从上面传。

/**
 * 「点一下振一次」—— 由页面在根上提供（实现是 `haptics.tick`，见 `PageHaptics`）。
 *
 *  为什么要有这一条：**能点的行默认就该振**（用户口径），而这一下振动发生在
 *  不带 `SettingsPage` 接收者的**控件层**——它们拿不到页面实例。
 *  所以从上面传下来，控件只管「点的时候叫一声」。
 *
 *  没提供时是空实现：这些控件在别的上下文里照样能用，只是不振动。
 */
internal val LocalTick = staticCompositionLocalOf<() -> Unit> { {} }

/**
 * 一句话 + 要按颗归位的那几个名字 —— 与 `SettingsPage.hint(text, chips)` 同一份口径。
 *
 *  为什么要有这个载体：文案模板（`%s`）与名字必须**一起**走完「控件层 → 页面」那一段 ——
 *  只传模板会在界面上留下裸 `%s`，只传名字则丢掉了语序（各语言的语序不同）。
 *
 *  只在这一层用：那是「点不动时说的那句话」的两个半边，和提示条最终那句 `text` + `chips`
 *  是同一种东西，区别只在它还没有进 COUI 队列。
 */
internal class HintText(
    val template: String,
    val chips: List<String> = emptyList(),
)

/**
 * 行尾那半句状态—— **场景卡那一族**用的（`RuleStateHint` 的 OFF 档，以及条件行）。
 *
 *  「这一项现在不生效」在那一页是同一件事，字号 / 颜色 / 与右侧那颗图标的间距必须一样；
 *  各写一遍的结果是几处同一句话看起来不是一回事。
 *
 *  **列表页（按键 / 组合按键）不用它**：那两页把这句话写成副标题（行的 `summary`），
 *  行尾那一格留给箭头 / 勾选框。
 *
 *  @param text 那一句话本身 —— 默认「已停用」
 */
@Composable
internal fun DisabledStateText(
    text: String = I18n.get("command_branch_disabled"),
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
) {
    Text(
        text,
        style = COUITheme.textStyles.bodyS,
        color = COUITheme.colorScheme.labelTertiary,
        maxLines = maxLines,
        //  **单行时省略**：这一格与标题、箭头挤在同一行，状态一长就只能收尾 ——
        //  不收的话它会把行尾那颗箭头整个顶出可视区（用户口径「角标把行尾箭头挤掉了」）。
        overflow = if (maxLines == 1) TextOverflow.Ellipsis else TextOverflow.Clip,
        modifier = modifier.padding(end = 6.dp),
    )
}

/**
 * 列表行**副标题**该写的那半句话 —— `null` = 什么都不写。
 *
 * ## 三态互斥（用户口径「和停用 / 启用三选一，启用不用显示」）
 *
 *  · 停着没 → 「已停用」；
 *  · 「只参与非首键的按住组合」→ 「只参与非首键的按住组合」；
 *  · 正常启用 → `null`，这一行不带副标题。
 *
 *  这两件事**不是一回事**：停用是「这颗键不接管任何按键」，只参与非首键的按住组合是「单键手势交还系统、
 *  模块只用它凑组合」—— 后者照样在干活，只是干的不是单键那一份。所以写成**同一行副标题**
 *  而不是两条：这一行本来就只放一句状态，两条一起写会挤掉标题。
 *
 *  判据放在这里而不是列表那一层：按键列表有两处（内置侧键 / 自定义键）各建一次行，
 *  各写一遍 `when` 的话，加第三种状态时一定会漏一处 —— 真机上就是一行写「已停用」、
 *  另一行什么都不写。组合键列表也调它（`comboOnly` 恒传 `false`：那一位只属于单键），
 *  两处都是**副标题**、判据同一份。
 *
 * @param enabled 这一项自己开着没有
 * @param comboOnly 是不是「只参与非首键的按住组合」（见 `KeyConfig.comboOnly`）
 */
internal fun keyStateLabel(
    enabled: Boolean,
    comboOnly: Boolean,
): String? =
    when {
        !enabled -> I18n.get("command_branch_disabled")
        comboOnly -> I18n.get("binding_combo_only")
        else -> null
    }

/**
 * 设置页的**触觉反馈**那一域：两个系统服务 + 「该不该振」的判据 + 真的振一下。
 *
 * ## 为什么服务要在建页期就拿好
 *
 *  第一次 `View.performHapticFeedback` 会同步走 `SystemVibrator Created`（binder + 服务查询），
 *  砸在 push 动画第一帧上，就是「进子页偶发卡顿」。提前拿到这里，点击路径上只剩一次 `vibrate`。
 *  宿主已持有 `android.permission.VIBRATE`（`dumpsys` 确认过，模块跑在宿主进程里共用）。
 *
 * ## 判据：系统状态 + 模块自己的「界面振动反馈」
 *
 *  [allowed] 看两样：系统铃声模式（静音不振，跟随系统礼节），以及模块的「界面振动反馈」
 *  （`GlobalConfig.uiVibrate`，「更多选项 → 外观」里那一颗）。它**不看**「振动反馈」开关
 *  —— 后者管的是命令执行时的振动，判定在 `host/GestureReceiver`。
 *  判定放在每次振动时现查（[tick] 每振一次查一次），拨完开关 / 系统静音一变立刻生效。
 *
 * ## 为什么这一组要收
 *
 *  两个服务字段 + 两处判据原先散在 [SettingsPage] 与 `PageFeedback.kt` 里，而它们说的是
 *  同一件事：「这台机器的触觉现在能不能用」。摊开时「为什么静音不振」要在两个文件之间找。
 */
internal class PageHaptics(
    context: Context,
    /**
     * 模块自己的「界面振动反馈」开关（`GlobalConfig.uiVibrate`）。
     *
     *  每次现查（[tick] 每振一次查一次），拨完开关立刻生效，不必重建页面。
     *  默认 `true`：没有配置来源时（别的入口 new 一个）按「振」处理，与 [allowed] 读不到
     *  响铃模式时宁可多振同一个口径。
     */
    private val uiVibrate: () -> Boolean = { true },
) {
    private val vibrator: android.os.Vibrator? =
        try {
            context.getSystemService(android.os.Vibrator::class.java)
        } catch (e: Throwable) {
            XLog.w("拿 Vibrator 失败（触觉反馈不可用）：${e.message}")
            null
        }

    private val audioManager: android.media.AudioManager? =
        try {
            context.getSystemService(android.media.AudioManager::class.java)
        } catch (e: Throwable) {
            XLog.w("拿 AudioManager 失败（响铃状态不可读）：${e.message}")
            null
        }

    /**
     * 这一刻该不该振：**模块的「界面振动反馈」开着 且 系统没静音**。
     *
     *  静音不振是跟随系统礼节；模块那一颗管的是「这套界面要不要有触觉」——两者都得成立。
     *  读不到响铃模式时**振**（宁可多振），但开关关着时一律不振。
     */
    fun allowed(): Boolean = uiVibrate() && audioManager?.ringerMode != android.media.AudioManager.RINGER_MODE_SILENT

    /**
     * 实际执行一次点击触觉。
     *
     *  `MissingPermission` 这一条按「谁在执行」判：设置页整套跑在**宿主**进程
     *  （`com.oplus.gesture` / `com.oplus.gesture.ui`）里，而宿主自己声明并被授予了
     *  `android.permission.VIBRATE`（真机 `dumpsys package` 核对过）。模块清单里不声明它 ——
     *  写上也管不到宿主那个 UID。
     */
    @SuppressLint("MissingPermission")
    fun tick() {
        if (!allowed()) return
        try {
            vibrator?.vibrate(
                android.os.VibrationEffect.createPredefined(
                    android.os.VibrationEffect.EFFECT_CLICK,
                ),
            )
        } catch (e: Throwable) {
            XLog.w("触觉反馈失败（忽略）：${e.message}")
        }
    }

    /**
     * 按一档**振动方式**播一次预览 —— 选择器点一行时用。
     *
     *  时间轴取 [VibrationPattern.timings]、振幅取 [GlobalConfig.vibrateAmplitude]：
     *  预览与执行用的是同一份时长与同一档强度，试听是什么样、按下去就是什么样。
     *  与 [tick] 同一道闸（模块界面振动 + 系统没静音），失败只记日志 —— 预览振不出来不该影响选择。
     */
    @SuppressLint("MissingPermission")
    fun previewPattern(
        pattern: VibrationPattern,
        strength: Int,
    ) {
        if (!allowed()) return
        val v = vibrator ?: return
        try {
            v.vibrate(
                android.os.VibrationEffect.createWaveform(
                    pattern.timings(),
                    pattern.amplitudes(GlobalConfig.vibrateAmplitude(strength)),
                    -1,
                ),
            )
        } catch (e: Throwable) {
            XLog.w("振动组合预览失败（忽略）：${e.message}")
        }
    }
}

/** COUI `EmptyState` 插画槽（120×100）里那颗字形的大小 —— 取 64dp，居中、不把插画槽撑满。 */
internal val EMPTY_STATE_GLYPH_SIZE = 64.dp

/**
 * 整页空态（COUI `EmptyState`）里的那颗字形 —— 与 [Feedback] 用同一档取色。
 *
 *  插画槽比整页空态原先那颗 32dp 字形大一圈；这里只放大这一格字形本身，
 *  插画槽的尺寸、标题 / 副标题 / 动作的排版与居中位置都由 COUI `EmptyState` 负责。
 */
@Composable
internal fun EmptyStateGlyph(icon: ImageVector) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(EMPTY_STATE_GLYPH_SIZE),
            tint = COUITheme.colorScheme.labelSecondaryVariant,
        )
    }
}

/**
 * 「按键绑定」页里**所有操作回执共用的那一个语义位**。
 *
 * ## 为什么整页只给一个位
 *
 *  这一页的动作密度是全模块最高的：挑动作、停用键、改名、删键、收集按键、长按连续触发与它
 *  那几个下属开关……原先是**各给各的位**（绑定那条按 `bind:${spec.token}` 分发，开关那条按
 *  `what` 的前缀分发），于是连着改两格就是「已绑定「录音」」+「已绑定「微信」」两条叠在顶上。
 *  可这两句说的是**同一件事的先后两态**，不是两件并列的事。
 *
 *  这也正是这批提示的出身：它们取代的是 Android `Toast`（见上面 [SettingsPage.hint] 的类注释），
 *  而 Toast 的天然语义就是**后来的顶掉前一条** —— 屏幕上永远只有一句。`HintCenter` 的「位」
 *  把这件事落在状态层：同一个位上再来一句话直接改写现有条目，不把「开」和「关」两态叠成两行。
 *
 * ## 边界
 *
 *  只管**按键绑定这一页**（含它那几个弹窗与卡片）。别处仍按「改的是哪一项」分位
 *  （[writeAndNotice] 默认取 `what` 的前缀）—— 那些页一次只改一项，分位才看得出「这条说的是哪个开关」。
 */
internal const val HINT_SLOT_BINDING = "binding"

/**
 * 「组合键」那两页共用的语义位 —— 加一档、删一档、写盘失败都报在这里。
 *
 *  整页一次只改一件事（加一组 / 删一组），共用一个位就够：连着删两档时是那一条在改字，
 *  而不是两条叠着往下推。
 */
internal const val HINT_SLOT_COMBO = "combo"

/**
 * 「独立设置」页那几颗开关共用的语义位 —— 与公共页每一颗开关各占一个位的口径不同，这里收成一位。
 *
 *  这一页整屏改的是**同一份**独立设置（接口 / 振动 / 强度 / 提示 / 文案，组合再多两项），
 *  连着拨两颗时应当是那一条在改字（「已开启「振动反馈」」→「已开启「执行时提示」」），
 *  而不是两条叠着往下推。滑杆与文案窗不占这个位（它们不弹拨动回执）。
 */
internal const val HINT_SLOT_OWN_SETTINGS = "own_settings"

/**
 * 拨开关的回执 —— 「已开启「振动反馈」」/「已关闭「振动反馈」」。
 *
 *  [title] 由调用点把自己那一行的标题递进来（含译文），不在这里按功能列表反查：开关散在
 *  四个文件里，一处分档就得改三处；由那一行自己报名字，改文案只跟着那一行走。
 */
internal fun switchNotice(
    title: String,
    on: Boolean,
): String =
    I18n
        .get(
            if (on) "toast_switch_on" else "toast_switch_off",
        ).format(title)

/**
 * 「换了一档」的回执 —— 「强调色 已切换到「蓝色」」。
 *
 *  比 [switchNotice] 多一个**主语**：[switchNotice] 那句「已开启「振动反馈」」自己就说明了对象
 *  （开关的标题就在句子里）；而「已切换到「蓝色」」没有主语时，用户看不出是主题、强调色还是语言
 *  变了 —— 这三行同一个句式：主语 + 变了什么。
 *
 *  [subject] 与 [value] 都由调用点传译文，不在这里按功能列表反查（理由同 [switchNotice]）。
 */
internal fun switchToNotice(
    subject: String,
    value: String,
): String =
    I18n
        .get("toast_switched_to")
        .format(subject, value)

/**
 * 写一次配置 + 报一句回执（拨开关、改绑定这类「改完就完事」的动作都走它）。
 *
 *  **只在 [CommandsSave.Ok] 时报**：[write] 对「没落盘」与「落盘了但广播没出去」各自已经报过
 *  自己的那一条，这里再补一句「已开启」会把那条警告顶掉 —— 底部只有一行操作回执。
 *
 *  [notice] 用 lambda 而不是字符串：切语言那一条的名字必须在**写盘之后**取
 *  （[write] 里换了 [I18n.currentLanguage]），先算好的话整句话还是旧语言。
 *
 *  @return 与 [write] 同一套三态 —— 拨开关的调用点大多不看，但写回层
 *    （`updateKey` / `updateCombo`）要把它折成「成没成」交回去
 */
internal fun SettingsPage.writeAndNotice(
    next: Config,
    what: String,
    //  **[what] 的前缀就是这一条的语义位**：它长这样 `vibrate=1` / `palette=dark` / `theme=light`，
    //  等号前那一截正是「这次改的是哪一项」。同一个开关连点两下时，屏幕上应当是**一条在改字**
    //  （「已开启「振动反馈」」→「已关闭「振动反馈」」），而不是两条叠着（用户口径
    //  「同态的提示拿引用修改而不是弹一条新的」）。
    //  极少数「写的是 A、回的却是 B」的场合（首次启用把免责声明与总闸一起写）用 [slot] 覆盖。
    slot: String? = what.substringBefore('='),
    /**
     * 回执里那几个名字（键名 / 应用名按颗归位，见 [hint] 的 `chips`）——
     * lambda 与 [notice] 同一个理由：写盘之后才取，切语言那一条才不会取到旧名字。
     */
    chips: () -> List<String> = { emptyList() },
    notice: () -> String,
): CommandsSave {
    val result = write(next, what)
    if (result != CommandsSave.Ok) return result
    return result
}

// UI 触觉反馈的唯一判据是 `PageHaptics.allowed`：只看系统状态（静音不振），模块的「振动反馈」
//  开关不参与 —— 它管的是命令执行时的振动（判定在 `host/GestureExec`）。

/**
 * 通用振动通道 —— 界面所有点击 / 长按的触觉都走这里（实现在 [PageHaptics.tick]）。
 */
@Composable
internal fun SettingsPage.rememberTick(): () -> Unit = remember { { tickNow() } }

/**
 * 点滚动条那一下的振动 —— 判据是「这次按下**已经被滚动条 consume**」。
 *
 *  滚动条把 DOWN 吃掉（点在拇指或轨道上）才会走到这里；页面别处、行与卡片都不 consume，
 *  于是「按到滚动条」与「按到内容」靠这一条就能分开，不必自己算那条 12dp 的窄带。
 *  **只有 `ui/row/AppScrollBar` 用它**：浮层菜单、选择应用列表、图标网格、更新弹窗那几条
 *  滚动条都走那一份，别再在调用点各挂一遍。
 */
@Composable
internal fun Modifier.scrollBarTick(): Modifier {
    val tick = LocalTick.current
    return pointerInput(tick) {
        awaitEachGesture {
            //  `requireUnconsumed = false`：要的正是「**已经**被 consume」的那一次按下
            if (awaitFirstDown(requireUnconsumed = false).isConsumed) tick()
        }
    }
}

/**
 * 实际执行一次点击触觉。判据只有 [PageHaptics.allowed]（系统状态），与模块开关无关。
 * `MissingPermission` 为什么成立写在 [PageHaptics.tick] 那里。
 */
internal fun SettingsPage.tickNow() = haptics.tick()

/** 弹一条操作提示（取代 Android Toast）—— 页面级只有一条，后来的覆盖前一句，几秒自己消失。 */
internal fun SettingsPage.hint(
    text: String,
    holdMs: Long? = null,
    loading: Boolean = false,
) {
    XLog.d("提示：$text")
    showPageHint(text, holdMs ?: HINT_HOLD_MS, loading)
}

/** 提前收掉消息条。 */
internal fun SettingsPage.retireHint() = retirePageHint()
