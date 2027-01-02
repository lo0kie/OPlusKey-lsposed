package com.lookie.opluskey.ui.input

import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.model.page.ROW_ICON_SIZE
import io.github.suqi8.coui.kmp.basic.BasicComponentDefaults
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.InputView
import io.github.suqi8.coui.kmp.basic.SearchBarDefaults
import io.github.suqi8.coui.kmp.basic.TextField

// 卡片里那种「行首图标 + 输入」的行。

/**
 * [ImeGuard] 的观察窗口（毫秒）—— 从弹窗打开算起，这段时间内每 [IME_GUARD_TICK_FRAMES] 帧看一眼。
 *
 *  取 800ms：真机上「按电源键 → 命名窗弹出 → 键盘被 ROM 收走」那一串发生在开窗后 0.3s 上下，
 *  这里留一倍半余量。**再长就抢用户的手了** —— 键盘打开时按返回（只收键盘、弹窗还开着）也会被
 *  这一段看成「聚焦着但键盘没了」，于是补叫一次，表现成「键盘关了又自己弹起来」（真机口径）。
 *  原先取 2s，任何在这两秒内按返回的人都会撞上；收到 800ms 之后还落在窗口里的，只有「开窗后
 *  立刻按返回」这一种 —— 那本来也不该等键盘。
 */
private const val IME_GUARD_WINDOW_MS = 800L

/** [ImeGuard] 隔几帧看一眼 —— 6 帧 ≈ 100ms，比 IME 收放动画的一帧一步粗，够用且不烧 CPU。 */
private const val IME_GUARD_TICK_FRAMES = 6

/**
 * 一条输入项的**静态那几样**：行首图标、占位文案、长度上限。
 *
 *  打成一个参数（那三样天然是一组：它们说的是「这一栏是什么」，与「这一栏现在是什么值」无关）。
 *
 * @param maxLength 能输入多少字 —— 超出的部分在组件里直接截掉（**不显示计数**，用户口径）
 */
internal class InputSpec(
    val icon: ImageVector,
    val label: String,
    val maxLength: Int,
)

/**
 * 弹窗输入框的**焦点 / 键盘守卫** —— 打开后的一小段里，东西被外力收走就补回来。
 *
 * ## 它治的是什么
 *
 *  真机录屏抓到的：从「添加按键」进来、**按电源键**收集这颗键 → 命名窗弹出、键盘出现
 *  （约 300ms 后）**键盘自己没了**，而弹窗还开着。
 *  `logcat` 同一时刻有 `OplusKeyEventUtil: mIsPowerKeyDown=true` —— 电源键在 ROM 自己的
 *  处理链上会顺手把 IME 收掉。于是「打开时叫一次键盘」这个做法只管得住前半程，
 *  后半程掉下去就没人接了。
 *
 * ## 为什么必须先拿到 `show`
 *
 *  上一版把「失焦就抢回来」写在纯粹的 `onFocusChanged` 里，它**手里没有 `show`**：
 *  弹窗关掉（退出动画那两百毫秒里输入框还在组合树里）之后它照样 `requestFocus()`，
 *  真机表现就是「弹窗消失时键盘又被拉起来」。所以这里把 `show` 作为**唯一开关**：
 *  `show` 一变 false，effect 立刻取消，什么都不再做。
 *
 * ## 为什么是「定时看几眼」而不是「盯住每次变化」
 *
 *  盯 `focused` / IME 高度当 key 的话，IME 收放动画每帧都在变 —— effect 会被反复取消重启，
 *  最后谁也不确定它跑没跑完。改成在固定窗口内每 [IME_GUARD_TICK_FRAMES] 帧看一眼：
 *  键盘露着 + 焦点在 ⇒ 什么都不做；失焦 ⇒ 抢回来；聚焦着但键盘没了 ⇒ 补叫**一次**。
 *
 * ## 为什么只补一次
 *
 *  这一支治的是「刚打开那一下被 ROM 收走」。补回来就该收手 —— 一直盯着补的话，用户**按返回**
 *  收掉键盘（弹窗还开着）会被它当成同一种现象再叫回来，表现成「键盘关了又自己弹起来」。
 *  窗口（[IME_GUARD_WINDOW_MS]）与「只补一次」两道闸一起用：窗口管住「什么时候」，一次管住
 *  「补几回」。
 *
 * @param show 弹窗开着没有（`null` = 这不是弹窗输入框，整段不挂）
 * @param focusRequester 聚焦入口（`null` 同上）
 * @param focused 这一栏此刻有没有焦点 —— 调用方在 `onFocusChanged` 里维护
 */
@Composable
private fun ImeGuard(
    show: Boolean?,
    focusRequester: FocusRequester?,
    focused: Boolean,
) {
    if (show == null || focusRequester == null) return
    val insets = WindowInsets.ime
    val density = LocalDensity.current
    val keyboard = LocalSoftwareKeyboardController.current
    // effect 只随 `show` 重启，闭包里读到的 `focused` 是启动那一刻的旧值 —— 抓当前那份
    val focusedNow by rememberUpdatedState(focused)
    LaunchedEffect(show, focusRequester) {
        if (!show) return@LaunchedEffect
        val start = SystemClock.uptimeMillis()
        //  这一次弹窗里键盘**露过**没有 —— 决定「键盘没了」要不要补（见下面那一支）
        var imeSeen = false
        while (SystemClock.uptimeMillis() - start < IME_GUARD_WINDOW_MS) {
            repeat(IME_GUARD_TICK_FRAMES) { withFrameNanos { } }
            val imeVisible = insets.getBottom(density) > 0
            if (imeVisible) imeSeen = true
            //  一眼只判一件事：
            //   · 键盘露着 + 焦点在 ⇒ 没有要补的，接着看；
            //   · 焦点还没到（`FocusOnShow` 排在下一帧）⇒ 抢回来，不算「补过」，接着看；
            //   · 焦点在、键盘没了、而且**先露过** ⇒ ROM 刚把它收走，补叫这一次然后收手。
            //     还没露过就补，等于在开窗那一刻先叫一遍，真正要被补的那一下（ROM 在 300ms
            //     后抢收）反而没人接。
            val done =
                when {
                    imeVisible && focusedNow -> {
                        false
                    }

                    !focusedNow -> {
                        runCatching { focusRequester.requestFocus() }
                        false
                    }

                    imeSeen -> {
                        keyboard?.show()
                        true
                    }

                    else -> {
                        false
                    }
                }
            if (done) break
        }
    }
}

/**
 * 输入框那一栏的**焦点行为**：第一次拿到焦点时把光标挪到末尾，并把焦点状态报给调用方。
 *
 * ## 「打开就聚焦 / 叫键盘」不在这里
 *
 *  那件事要跟着弹窗的 `show` 一起生灭：聚焦归 `FocusOnShow`，键盘与补焦点归 [ImeGuard]
 *  （它显式收 `show`，关窗即收手）。这一层只做「一次性、无副作用」的挪光标。
 *
 * @param focusRequester `null` = 这一栏不需要程序化聚焦（普通输入行），整段不挂
 * @param caretToEnd 预填了内容那种（弹窗里的按键名称）才需要 —— 见 [moveCaretToEnd]
 * @param onFocusedChange 焦点状态变化时回报（[ImeGuard] 的判据）
 */
@Composable
private fun Modifier.inputFocusBehavior(
    focusRequester: FocusRequester?,
    caretToEnd: Boolean,
    onFocusedChange: (Boolean) -> Unit,
): Modifier {
    if (focusRequester == null) return this
    val view = LocalView.current
    // 只在**第一趟**挪光标：之后用户点出去再点回来，光标该停在他点的地方
    var caretMoved by remember { mutableStateOf(false) }
    return this
        .focusRequester(focusRequester)
        .onFocusChanged { state ->
            //  判据是 `hasFocus` 而不是 `isFocused`：这个修饰符挂在**外面的那一层**上，
            //  真正拿到焦点的是库内部的输入框节点 —— 外层这一层只会看到 `isFocused = false`、
            //  但 `hasFocus = true`（「焦点在我下面某处」）。原来用 `isFocused` 判，
            //  那两行**一次都走不到**，光标于是永远停在开头（真机上就是这个表现）。
            onFocusedChange(state.hasFocus)
            if (!state.hasFocus || !caretToEnd || caretMoved) return@onFocusChanged
            caretMoved = true
            moveCaretToEnd(view)
        }
}

/**
 * 把光标挪到末尾 —— 给「打开就能接着打字」的输入框用。
 *
 * ## 为什么要绕这一下
 *
 *  库的 `InputField` 只收 `String`，而 Compose 的 `BasicTextField(String)` 在新建内部状态时
 *  用的是 `TextFieldValue(text)` —— 那个构造器的默认选区是 **0**，于是预填了名字的输入框
 *  一聚焦，光标贴着**开头**：接着打字就插到最前面（真机反馈）。
 *  拿不到 `TextFieldValue` 就没法直接写选区，所以走键盘那条路：
 *  Compose 的 `defaultKeyMapping` 认 `KEYCODE_MOVE_END`（映射到「光标到末尾」那条命令），
 *  往**当前窗口**发一次即可，输入框外观一个字都不用改。
 *
 *  事件要发给**这一层真实的那棵视图树**（`LocalView`）—— 页面里是宿主那个 `ComposeView`，
 *  浮层里是浮层自己那一份；只要它是**在窗口里**的那个，事件就能沿焦点走到正在编辑的输入框。
 *  反过来，拿到一个不在窗口里的 `View`，发按键就是空发 —— 判据与踩过的坑见 `moveCaretToEnd` 正文与
 *  `docs/device/coui.md` 四十三。
 *
 *  排一帧再发：焦点刚到时 `CoreTextField` 内部那份状态还没跟上，这一下会被丢掉。
 *
 *  调用方两处：弹窗里「打开就把光标放末尾」（本文件的 `inputFocusBehavior`），以及命令页
 *  「点了『支持的命令格式』之后」那一段（`CommandPage` 的 `SingleCommandField`）——
 *  后者是**每次点都挪**，所以不能只靠 `caretToEndOnFirstFocus` 那个一次性开关。
 */
internal fun moveCaretToEnd(view: View) {
    //  事件只沿**有窗口的那棵视图树**派发：拿到一个不在窗口里的 View 就等于把这两下按键扔了
    //  —— 光标停在开头，且没有任何报错。
    //  这一条是真机上「挪光标没反应」的成因，所以判据写在这里，不要等下次再从光标位置反推。
    if (!view.isAttachedToWindow) {
        XLog.w("挪光标失败：LocalView 不在窗口里（${view.javaClass.simpleName}）")
        return
    }
    view.post {
        view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MOVE_END))
        view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MOVE_END))
    }
}

/**
 * 输入框行首那一格图标。
 *
 * ## 内外边距必须自己补
 *
 *  库里自带那颗放大镜是这么画的（`SearchBar.kt` 的默认 `leadingIcon`）：
 *  `Icon(Search, Modifier.padding(start = LeadingIconStartPadding, end = LeadingIconEndPadding))`。
 *  换成自己的图标时**这两档不能省** —— 省了图标就贴着输入框左边缘、跟文字挤在一起
 *  （真机上就是「很诡异」那种观感）。库那两个常量是 public 的，直接用。
 *
 *  尺寸仍取 [ROW_ICON_SIZE]（22dp）：比其他行首图标是同一档，比库自带的 24dp 小一点点，
 *  肉眼看不出来，但全页口径一致。
 */
@Composable
internal fun InputLeadingIcon(
    icon: ImageVector,
    startPadding: Dp = SearchBarDefaults.LeadingIconStartPadding,
    endPadding: Dp = SearchBarDefaults.LeadingIconEndPadding,
) {
    // 颜色**取库自己的那一档**（`SearchBarColors.IconColor`）：页面里其他行首用的
    //  `labelPrimary` 在输入框这块底色上偏亮（用户口径「太亮」），与旁边的占位文字
    //  一比就更突兀。用同一个 `searchBarColors()`，将来库调色我们跟着变。
    val colors = SearchBarDefaults.searchBarColors()
    Icon(
        icon,
        contentDescription = null,
        modifier =
            Modifier
                .padding(
                    start = startPadding,
                    end = endPadding,
                ).size(ROW_ICON_SIZE),
        tint = colors.iconColor,
    )
}

// 输入法的两件小事（收起 / 是否露出）—— 页面层到处要用，留在 ui 包。

/**
 * 软键盘现在是否露着 —— 判据用 IME 的 inset 可见性（`WindowInsets.Type.ime()`），
 * 不是 `InputMethodManager.isActive()`：后者只表示「当前有输入连接」，字段拿到焦点、键盘收起后照样是 true，
 * 拿它当判据会让「键盘明明关着、返回却被吃掉」。
 *
 * `rootWindowInsets` 在 `onCreate` 早期还没下发，那时读到 null ⇒ 返回 false（键盘本来也不可能开着）。
 */
internal fun isImeVisible(activity: android.app.Activity): Boolean =
    try {
        activity.window
            ?.decorView
            ?.rootWindowInsets
            ?.isVisible(
                android.view.WindowInsets.Type
                    .ime(),
            ) == true
    } catch (e: Throwable) {
        XLog.d("读 IME inset 失败（当作键盘没开）：${e.message}")
        false
    }

/**
 * 收起软键盘 —— 走 `InputMethodManager.hideSoftInputFromWindow` 而不是
 * `WindowInsetsController.hide(ime())`：宿主 window 的 `insetsController` 由宿主自己配，
 * IME 那段不一定交给我们控制；IMM 按 window token 直接发命令，与谁配的无关。
 *
 * 不清焦点：字段保持焦点、只收起键盘，再点一下键盘就回来；清焦点会让光标消失。
 */
internal fun hideIme(activity: android.app.Activity) {
    try {
        val imm =
            activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
                as? android.view.inputmethod.InputMethodManager ?: return
        imm.hideSoftInputFromWindow(activity.window?.decorView?.windowToken, 0)
    } catch (e: Throwable) {
        XLog.d("收键盘失败（忽略）：${e.message}")
    }
}

/**
 * 名称与命令详情共用的 COUI 卡片输入框（[InputView]）.
 *
 * 这里的字段会参与页面滚动、卡片展开等布局变化, 使用库的 [InputView] 组件.
 */
@Composable
internal fun InputCardView(
    spec: InputSpec,
    value: String,
    onValueChange: (String) -> Unit,
    errorMessage: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    sanitize: (String) -> String = ::foldLineBreaks,
) {
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val interactionSource = remember { MutableInteractionSource() }
    ImeFocusRelease(focused = focused) { focusManager.clearFocus() }
    InputView(
        value = value,
        onValueChange = { raw ->
            val folded = sanitize(raw)
            onValueChange(folded.takeCodePoints(spec.maxLength))
        },
        modifier = modifier.onFocusChanged { focused = it.hasFocus },
        label = spec.label,
        enabled = enabled,
        showClearButton = true,
        errorMessage = errorMessage,
        leadingIcon = {
            InputLeadingIcon(
                spec.icon,
                startPadding = 0.dp,
                endPadding = BasicComponentDefaults.StartActionSpacing,
            )
        },
        singleLine = true,
        interactionSource = interactionSource,
    )
}

/**
 * 弹窗里的**普通单行输入框** —— 库的 `TextField`（默认 Line 形态：裸文本 + 下划线）。
 *
 *  不使用填充底色和行首图标：放在弹窗里会像「点开要展开一页结果」的搜索入口，
 *  表单弹窗要的是 ColorOS 设置对话框里那种普通输入框。
 *  弹窗已有的内部守卫（打开即聚焦、失焦补焦点、补一次键盘）原样接过来。
 *
 * @param value 当前值
 * @param onValueChange 值变了（已折换行、按 [digitsOnly] 过滤、按 [maxLength] 截断）
 * @param label 占位文案（为空时显示，输入后消失）
 * @param focusRequester `null` = 不需要程序化聚焦
 * @param show 弹窗开着没有（`null` = 不启用弹窗的键盘守卫）
 * @param caretToEndOnFirstFocus 第一次拿到焦点后把光标挪到末尾
 * @param maxLength 最多收多少个字符（按码点，见 [takeCodePoints]）；`null` = 不设上限
 * @param digitsOnly 只收半角数字
 */
@Composable
internal fun SettingsPage.LineTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    show: Boolean? = null,
    caretToEndOnFirstFocus: Boolean = false,
    maxLength: Int? = null,
    digitsOnly: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    ImeFocusRelease(
        focused = focused,
        holdMs = if (show != null) IME_GUARD_WINDOW_MS else 0L,
    ) { focusManager.clearFocus() }
    TextField(
        value = value,
        onValueChange = { raw ->
            val folded = foldLineBreaks(raw)
            val filtered = if (digitsOnly) folded.filter { it in '0'..'9' } else folded
            onValueChange(if (maxLength == null) filtered else filtered.takeCodePoints(maxLength))
        },
        modifier =
            modifier
                .inputFocusBehavior(focusRequester, caretToEndOnFirstFocus) { focused = it },
        label = label,
        showClearButton = true,
        singleLine = true,
    )
    ImeGuard(show, focusRequester, focused)
}

/**
 * 把换行折成**一个空格** —— 输入框默认折法。
 *
 *  连续几个换行（含 CRLF、单独 CR）一起折成一个空格：`a\n\nb` 折成 `a b` 而不是 `a  b`，
 *  名字里多出一个看不见的空格比少一个更难查。
 *
 *  **没有换行就原样返回**：正常打字一个字符都不碰（与 `singleLine` 同一条口径）。
 */
internal fun foldLineBreaks(raw: String): String {
    if (!raw.contains('\n') && !raw.contains('\r')) return raw
    return raw
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .replace(NEWLINE_RUN, " ")
}

/**
 * [foldLineBreaks] 里那段「一续串换行」—— **顶层常量**，不是内联 `Regex("…")`。
 *
 *  它服务的路径是**每次往输入框里贴东西 / 每次按键**（`sanitize` 是组合期的默认值），
 *  内联写法等于每次都重新编译一遍这条正则。
 */
private val NEWLINE_RUN = Regex("\n+")

/**
 * 按**码点**取前 [max] 个字符 —— 长度上限不能按 UTF-16 单元切。
 *
 *  Kotlin 的 `String.take(n)` 数的是 `Char`，而一个 emoji / 扩展区汉字占两个 `Char`；正好切在
 *  代理对中间时，留下的是半个码点（界面上是一颗替换符，写进配置也还原不回来）。
 */
internal fun String.takeCodePoints(max: Int): String =
    if (max <= 0) {
        ""
    } else {
        substring(0, offsetByCodePoints(0, minOf(max, codePointCount(0, length))))
    }
