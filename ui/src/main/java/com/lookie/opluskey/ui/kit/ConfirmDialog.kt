package com.lookie.opluskey.ui.kit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextAlign
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.ui.feedback.LocalTick
import com.lookie.opluskey.ui.style.EmphasisText
import com.lookie.opluskey.ui.style.displayWidth
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.DialogButtonBarDefaults
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.COUILayoutGrid

// 确认弹窗与它的按钮行。

/**
 * 弹窗正文那一块 —— **可滚、可收缩**，由调用方把按钮栏钉在它下面。
 *
 *  正文走 [EmphasisText] 而不是库那个 `summary` 槽：那个槽只收纯文本，且标题与正文会被染成同一档色。
 *  短正文居中、长正文左对齐：与库 `DialogContentLayout` 自己那条口径一致（见 [isShortDialogBody]）。
 *
 *  **换行**：正文里的 `\n` 就是换行、`\n\n` 是分段（段间 6dp）、行首 `- ` 画成项目符号
 *  （渲染在 [EmphasisText] 那一层）。字典里按 JSON 的 `\n` 转义写即可；
 *  一句里塞了两三件事的时候分行写，比一整行长句好读。
 *
 *  为什么必须能滚能收：[ConfirmDialog] 那一层的高度是有界的（居中档被库限到窗口高的 2/3，
 *  非居中档受窗口自身高度约束），而 `OverlayDialog` 的 `customContent` 槽只给权重与底边 8dp、
 *  不替正文兜滚动 —— 正文一长（风险提示那种整段说明）会把按钮顶出可见区，用户看不到「确定」，
 *  弹窗就卡在那儿出不去。`weight` 让正文先给后面那些**非加权**子项让出位置，`fill = false`
 *  让短正文维持原高度、不把面板撑满。
 */
@Composable
internal fun ColumnScope.DialogBody(text: String) {
    Column(
        Modifier
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState()),
    ) {
        EmphasisText(
            text = text,
            textAlign = if (isShortDialogBody(text)) TextAlign.Center else TextAlign.Start,
            textStyle = COUITheme.textStyles.bodyS,
            color = DialogDefaults.summaryColor(),
            modifier =
                Modifier
                    .fillMaxWidth()
                    // 左右留白**自己补**：库把标题与摘要按 `insideMargin.width`（24dp）内缩，
                    //  而 `content` 槽它是不垫的 —— 不补这一步正文就贴着弹窗边（用户报的）。
                    //  用库那个值而不是写 24.dp，正文左边缘才与标题严格对齐。
                    //  底部留白由 `OverlayDialog.customContent` 槽的 8dp 给，这里不再叠一份。
                    .dialogSideMargin(),
        )
    }
}

/**
 * 正文那一块的**可组合版** —— 给「正文里要按颗念键名 / 摆组合列表」那种窗用。
 *
 *  与上面那个纯文本版的壳完全一致（同样的 `weight` + 滚动 + 左右内缩），差别只在内容：
 *  那一档会把一整段字符串交给 `EmphasisText` 排版，这一档让调用方自己画。
 *  为什么需要它：`summary` 只收纯文本，而按颗念的名字要在字流里各自占位（`ChipSentence`），
 *  写成一对方括号 `[侧键]` 就是另一套记号了。
 *
 *  正文仍是**可滚、可收缩**的（理由见上），所以调用方只管把内容按 `Column` 排好。
 */
@Composable
internal fun ColumnScope.DialogBody(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState())
            .dialogSideMargin(),
    ) {
        content()
    }
}

/**
 * 弹窗底部那组标准按钮 —— 走 COUI 2.3.0 的 `DialogButtonBar`。
 *
 *  普通确认动作标为推荐项，使用主题色胶囊；破坏性动作走库的 `neutral` 档，使用错误色文字。
 *  两个按钮在窄屏放不下时会由库自动改成竖排，不再硬挤。带模糊的对话框里，按钮还会自动
 *  获得 COUI 17 的材质填充、边缘光与触摸光斑。
 *
 *  「禁用但点了要给出原因」是项目自己的交互，`DialogButtonBarAction` 的 disabled 不派发点击，
 *  所以这一种状态保留同尺寸的兜底按钮行；其余状态全部使用库实现。
 *
 * @param positiveStyle 动作项那一格怎么画：是否按破坏性上色（红）、能不能点、写什么字。
 *   这几件都是「动作项自己的状态」。
 * @param negative 左半边那颗的字。默认就是「取消」—— 全项目只有更新窗不这么叫（「稍后」），
 *   其余七八处逐字一样，没必要每处各抄一遍 `I18n.get("dialog_cancel")`。
 */
@Composable
internal fun DialogButtonRow(
    onNegative: () -> Unit,
    onPositive: () -> Unit,
    positiveStyle: DialogPositiveStyle = DialogPositiveStyle(),
    negative: String = I18n.get("dialog_cancel"),
) {
    val positive = positiveStyle.label ?: I18n.get("dialog_confirm")
    val tick = LocalTick.current
    val onNegativeClick = {
        tick()
        onNegative()
    }
    if (!positiveStyle.enabled && positiveStyle.onDisabledClick != null) {
        DisabledFeedbackButtonRow(
            negative = negative,
            positive = positive,
            onNegative = onNegativeClick,
            onPositive = {
                tick()
                positiveStyle.onDisabledClick()
            },
        )
        return
    }
    val negativeAction =
        DialogButtonBarAction(
            text = negative,
            onClick = onNegativeClick,
        )
    val onPositiveClick = {
        tick()
        onPositive()
    }
    if (positiveStyle.danger) {
        DialogButtonBar(
            negative = negativeAction,
            positive = null,
            neutral =
                DialogButtonBarAction(
                    text = positive,
                    enabled = positiveStyle.enabled,
                    recommended = true,
                    onClick = onPositiveClick,
                ),
            modifier = Modifier.fillMaxWidth(),
        )
    } else {
        DialogButtonBar(
            negative = negativeAction,
            positive =
                DialogButtonBarAction(
                    text = positive,
                    enabled = positiveStyle.enabled,
                    recommended = true,
                    onClick = onPositiveClick,
                ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * 「禁用了但点了要有说法」那一行 —— 尺寸与 `DialogButtonBar` 一致，保证外观不跳。
 */
@Composable
private fun DisabledFeedbackButtonRow(
    negative: String,
    positive: String,
    onNegative: () -> Unit,
    onPositive: () -> Unit,
) {
    // 按钮间距用 COUI 响应式栅格的紧凑档（与 OEnhance 的弹窗按钮栏同一套度量）
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = DialogDefaults.ButtonBarMinHeight)
                .padding(
                    start = DialogButtonBarDefaults.CellPaddingEdge,
                    end = DialogButtonBarDefaults.CellPaddingEdge,
                    top = DialogButtonBarDefaults.CellPaddingTop,
                    bottom = DialogButtonBarDefaults.CellPaddingBottom,
                ),
        horizontalArrangement = Arrangement.spacedBy(COUILayoutGrid.Gutter),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(
            text = negative,
            onClick = onNegative,
            modifier = Modifier.weight(1f),
            cornerRadius = DialogDefaults.ButtonBarMinHeight / 2,
            minHeight = DialogDefaults.ButtonBarMinHeight,
            colors = DialogButtonBarDefaults.buttonColors(),
        )
        TextButton(
            text = positive,
            onClick = onPositive,
            modifier = Modifier.weight(1f),
            cornerRadius = DialogDefaults.ButtonBarMinHeight / 2,
            minHeight = DialogDefaults.ButtonBarMinHeight,
            colors = DialogButtonBarDefaults.buttonColors(textColor = COUITheme.colorScheme.disabledNeutral),
        )
    }
}

/**
 * 弹窗动作项（右半边那颗按钮）的两种状态。
 *
 * @param danger 按破坏性上色（红）—— 非破坏性动作给红会被读成「这是危险操作」
 * @param enabled false 时灰掉且不吃点击（「名字为空不让确定」这类判据用）
 */
internal data class DialogPositiveStyle(
    val danger: Boolean = false,
    val enabled: Boolean = true,
    /**
     * 禁用时点一下要做什么（`null` = 什么都不做，按钮真的按不动）。
     *
     *  给了这一格之后按钮**仍然可点**、但按禁用色画：用户点下去能听到「为什么还不能确定」——
     *  灰着一颗按钮、点了没反应，是最容易被当成「坏了」的形态。
     */
    val onDisabledClick: (() -> Unit)? = null,
    /**
     * 这一颗的字（`null` = 「确定」）。
     *
     *  放进来而不是留在 [DialogButtonRow] 的参数表里：动作项这一格已经有「什么颜色 / 能不能点 /
     *  点了怎么说」三件事，字是同一格的第四件（口径与 `danger` / `enabled` 打进这个类时同一个理由）。
     *  实际要换字的只有「去下载」「导入」那几处，其余沿用默认。
     */
    val label: String? = null,
)

/**
 * 弹窗正文的左右内缩 —— 用库自己那一档，正文才与标题左缘对齐。
 *
 *  库把 `content` 槽留空（好让按钮条横跨整个面板），左右要靠调用方自己让开。
 */
internal fun Modifier.dialogSideMargin(): Modifier =
    padding(
        start = DialogDefaults.insideMargin.width,
        end = DialogDefaults.insideMargin.width,
    )

/** [FocusOnShow] 最多试几帧 —— 浮层通常一两帧就挂好，十帧是给慢机器留的余量。 */
private const val FOCUS_ATTEMPTS = 10

/**
 * 弹窗一打开就把焦点交给 [focus]（输入框那一栏）。
 *
 * ## 为什么不能只等一帧
 *
 *  弹窗正文要等浮层挂上去才进组合树，`requestFocus()` 早几帧会因为「还没挂到可聚焦节点上」
 *  直接抛 `IllegalStateException`；挂上之后也可能**返回 false**（这一帧没抢到焦点）。
 *  两种情况都得再试，所以判据必须是**返回值**而不是「有没有抛异常」——
 *  先前那版只看异常、外层套 `runCatching`，于是「返回 false」被当成成功、第一帧就收工，
 *  用户看到的是「弹窗开了，光标没进去，还得再点一下输入框」。
 *
 * ## 键盘不在这里管
 *
 *  这里只负责**把焦点交过去**；「叫键盘 / 键盘被人收走后补回来」归输入框那一侧
 *  （`IconInputView` 的 `ImeGuard`）—— 那里能读到 IME 的实际高度，也拿得到 `show`。
 *
 * ## 窗口焦点要一起看
 *
 *  弹窗刚露出时这一位还是 false，此时 `requestFocus()` 抢到的是「窗口还没焦点时的那份焦点」，
 *  窗口焦点一到它就没了。把这一位放进 key：它一翻 true 就重跑一遍、重新抢焦点。
 *  （`isWindowFocused` 不是 `State`，不能 `by` —— 但在组合里读它就订阅了它。）
 *
 * ## 只抢一次
 *
 *  窗口焦点在弹窗停留期间会翻（ROM 收键盘、输入法切换、宿主那边抢一下）。以前它也是 key，
 *  于是每翻一次就重新 `requestFocus()` 一遍 —— 输入框反复「刚拿到又被丢」，
 *  观感正是**键盘反复被拉起又消失**（真机反馈）。现在抢到过一次就不再抢：
 *  真丢了焦点时用户点一下输入框就回来了，比自动抢一百遍稳。
 *
 * ## 两个弹窗交替时为什么要「等前一个收场」
 *
 *  「收集按键 → 添加按键」是两个**独立**的 `OverlayDialog`：窗口一销毁，平台会把键盘一起带走。
 *  所以调用点（`CollectKeyDialog`）**等收集窗收场之后才把命名窗的 `show` 打开** ——
 *  两个窗口不叠，这里也就没有「刚聚焦就被前一个窗的销毁收走」那一刻。
 *
 * @param show 弹窗开着没有（关着时不动）
 * @param focus 要拿焦点的那一栏
 */
@Composable
internal fun FocusOnShow(
    show: Boolean,
    focus: FocusRequester,
) {
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    // 这一次「开窗」里抢到过没有 —— 只抢一次（见上），`show` 变了就重来
    var grantedOnce by remember(show) { mutableStateOf(false) }
    LaunchedEffect(show, windowFocused) {
        if (!show || !windowFocused || grantedOnce) return@LaunchedEffect
        var granted = false
        var attempt = 0
        while (!granted && attempt < FOCUS_ATTEMPTS) {
            withFrameNanos { }
            granted = runCatching { focus.requestFocus() }.getOrDefault(false)
            attempt++
        }
        grantedOnce = granted
        if (!granted) {
            XLog.w("弹窗输入框没拿到焦点（这一档得靠用户点一下）")
        }
    }
}

/**
 * 弹窗正文算不算「短」—— 短则**整段居中**，长的左对齐。
 *
 * 判据只有一条：**每一段（`\n` 分开的每一行）按宽度折算后都不超过 [DIALOG_BODY_CENTER_MAX]**。
 *
 *  为什么按「每一段」而不是「整篇」：正文分几段是**版式**（作者想让人一句一行读），不是「长短」——
 *  两段短句分行之后仍该居中。真正要挡的是**长**：某一段一行放不下、要折行，居中之后残尾会吊在
 *  面板中间（比如塞进一个长应用名的「是否取消「…」以小窗口打开？」）。所以判据落在「每一行放得下」
 *  上，与正文分几段无关。
 */
internal fun isShortDialogBody(text: String): Boolean = text.lines().all { dialogBodyDisplayWidth(it) <= DIALOG_BODY_CENTER_MAX }

/**
 * 短正文居中的**上限**（按 [dialogBodyDisplayWidth] 折算的格数）—— 面板一行放得下的量级。
 *
 *  按一行算：屏宽 360dp 减掉面板两侧各 24dp 内缩 = 312dp，除以 `bodyM` 那个字号，一行约
 *  22 个汉字 = 44 格 —— 阈值就取这个**一行的实际上限**。
 *
 *  取**一行的实际上限**而不是留余量的保守值：留余量会把几处一行放得下的句子
 *  （`设置与已保存的命令都会被清空，**不可恢复**。` 42 格、自定义命令那份第二段 42 格）
 *  误判成长、无谓地靠左。
 */
private const val DIALOG_BODY_CENTER_MAX = 44

/**
 * 去标记之后的**显示宽度**：全角（中日韩、全角标点）算两格，其余算一格；加粗记号不占位。
 *
 * 只为上面那条判据服务，所以**只处理我们正文里出现的那几样记号**（`**` / 行首 `- ` / 反斜杠转义），
 * 不是通用解析器 —— 出现没预料到的记号时只会把句子判得偏长（退回左对齐），不影响读。
 */
private fun dialogBodyDisplayWidth(text: String): Int =
    displayWidth(
        text
            .replace("**", "")
            .removePrefix("- ")
            // 转义用的反斜杠不显示（正文里的命令名、应用名过 [escapeEmphasis]）
            .replace("\\", ""),
    )
