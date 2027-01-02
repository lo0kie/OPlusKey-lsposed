package com.lookie.opluskey.ui.kit

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.input.LineTextField
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.overlay.OverlayInputDialog
import io.github.suqi8.coui.kmp.theme.COUITheme

/** 一个名字最多能输多少字（超出的部分在输入框里直接吃掉）。 */
internal const val MAX_NAME_LENGTH = 24

/**
 * 「填一个值」这一类弹窗 —— **标题 + 一个输入框 + 取消 / 确定**。
 *
 *  全项目「填一个值」都走它：添加按键、按键重命名、配置重命名（填名字），以及**每一根滑杆行**
 *  （填数值，见 [range]）。各处只差**标题**、**输入框的标签**与「什么算填好了」——
 *  正文长得必须一模一样：同一件事（填一个值）在两个入口长得不一样，用户会以为哪里用法不同。
 *
 *  名字是**存下来的字面量**（按键名、配置名都是用户自己起的），不是字典文案：
 *  改完就落进配置，切界面语言不会再变。
 *
 *  弹窗每次打开都以 [initial] 为起点（`LaunchedEffect(show)` 那一下）：上一次改到一半关掉，
 *  再打开不该还挂着那半截没提交的字；而**退场那一段**不重置（否则输入框会跳回初值再消失）。
 *
 * @param title 标题（「添加按键」/「重命名」…；滑杆那一档取**原行**的标题）
 * @param label 输入框的占位文案（填的是什么名字 / 这一段的值域）
 * @param initial 打开时输入框里的初值
 * @param range 数值那一档的取值区间；`null` = 填名字。非 `null` 时：只收数字、位数按上限算、
 *   标题下面**不画**字数那一行（值域由 [subTitle] / [hint] 说明）、越界时「确定」按禁用色画且按不动
 * @param maxLength 名字那档能输多少字（默认 [MAX_NAME_LENGTH]）。比名字长的那种**一句话**
 *   （提示文案模板）单独传一个更大的数
 * @param allowEmpty 允不允许**填空**（默认不许）。给「空 = 用默认那句」的模板用：清空本身就是一种
 *   合法输入，此时「确定」不该是灰的
 * @param subTitle 标题**下面**那一行（`null` = 不写）。与 [hint] 共用 `OverlayInputDialog` 的
 *   `summary` 槽，优先取它 —— 给「这一格填什么」一句话说不完、又比 [hint] 更该常驻可读的那几档用
 *   （滑杆的范围 / 步进 / 默认值）
 * @param hint 标题**下面**那行小字说明（`null` = 不写）。给「这一格能写什么」说不完的那几档用 ——
 *   占位文案（[label]）只在框空着时看得见，填着东西时那条规矩就消失了
 * @param hintChips 给了就把 [hint] 里的 `%s` 按顺序换成**名字**（与键名同一套写法），见
 *   `ui/row/ChipLabel.ChipLegend`。给「这一格能填哪几个变量」那种清单用：变量名单独排一档才读得出
 *   「几个可填的东西」，纯文字读起来是一句话。**每一组可点**（名字带着它那句说明一起）——
 *   点一下把这个变量接到输入框末尾。模板里**不写分隔符**：几项怎么排开由那一层那两档间隙决定。
 *   空 = 走 COUI `OverlayInputDialog`；非空时它无 `customContent` 槽，走 `FrostedDialog` + [NameInputBody]
 * @param onConfirm 只在 [range] 内（或名字非空、或 [allowEmpty]）时回调，名字那档已去掉首尾空白
 *
 * ## 为什么参数一多就 `@Suppress("LongParameterList")`
 *
 *  `show` / `onDismiss` 是弹窗自己的开关与出口，`title` / `label` / `initial` / `range` /
 *  `maxLength` / `allowEmpty` / `hint` 都是「这一格怎么画」，`onConfirm` 是结果 —— 全是行参。
 *  拆成一个 options 对象只会让调用点各多一层壳，与 `FrostedDialog` / `SinglePickerDialog`
 *  那边同一个理由。
 *
 *  **按钮区只有两颗**（取消 / 确定）：曾经有第三颗「重置」，只有提示文案那一档用 ——
 *  而那一档的「重置」本来就能用「清空 + 确定」表达（空 = 用默认那句），多一颗按钮只是把
 *  同一件事说两遍，还让这一套弹窗里出现两种按钮区。
 */
@Composable
internal fun SettingsPage.NameDialog(
    show: Boolean,
    title: String,
    label: String,
    initial: String,
    range: IntRange? = null,
    maxLength: Int = MAX_NAME_LENGTH,
    allowEmpty: Boolean = false,
    subTitle: String? = null,
    hint: String? = null,
    hintChips: List<String> = emptyList(),
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    //  **只按开合重置**：把 `initial` 也当键的话，弹窗开着时外面刷新一次配置（滑杆值写回、
    //  改名同步）就会把用户正在输入的内容整段重置回初值、光标也跳走。
    //  **关闭动画期间同样不能重置** —— 键写成 `remember(show)` 时，`show` 一翻 false 就重算成
    //  初值，输入框在退场那一段会「跳回去再消失」（`PercentDialog` 那边踩过同一条）。
    //  所以值只**打开时**取一次初值：`remember` 不带键，重置交给下面那个 effect。
    var text by remember { mutableStateOf(initial) }
    LaunchedEffect(show) {
        if (show) text = initial
    }
    // 「什么算填好了」：名字要非空（`allowEmpty` 那档除外）；数值要落在区间内（空 / 越界都不给确定）
    val ready =
        if (range == null) {
            allowEmpty || text.trim().isNotEmpty()
        } else {
            text.toIntOrNull()?.let { it in range } == true
        }

    if (hintChips.isNotEmpty()) {
        //  COUI OverlayInputDialog 没有 customContent 槽，放不下可点的变量名清单：
        //  这一支保留 FrostedDialog + NameInputBody。
        val focus = remember { FocusRequester() }
        FocusOnShow(show, focus)
        FrostedDialog(
            show = show,
            title = title,
            onDismiss = onDismiss,
            hideImeOnShow = false,
            subTitle = subTitle ?: counterText(codePointLength(text), maxLength),
            footer = {
                DialogButtonRow(
                    onNegative = onDismiss,
                    onPositive = { onConfirm(if (range == null) text.trim() else text) },
                    positiveStyle = DialogPositiveStyle(enabled = ready),
                )
            },
        ) {
            NameInputBody(
                text = text,
                onTextChange = { text = it },
                label = label,
                focus = focus,
                show = show,
                maxLength = range?.last?.toString()?.length ?: maxLength,
                digitsOnly = range != null,
                hint = hint,
                hintChips = hintChips,
            )
        }
    } else {
        //  COUI 的 OverlayInputDialog：不传 maxCount 走 SingleEdit（下划线式的单行输入视觉），
        //  只有命令详情那种长输入才传 maxCount 走 SingleInput（多行 + 自带计数）。
        OverlayCloser(show = show, onDismiss = onDismiss)
        OverlayInputDialog(
            show = show,
            value = text,
            onValueChange = { next ->
                val limit = range?.last?.toString()?.length ?: maxLength
                val filtered = if (range != null) next.filter { it.isDigit() } else next
                if (codePointLength(filtered) <= limit) text = filtered
            },
            title = title,
            //  名字档自己补字数那一行（SingleEdit 不带计数）；填数值时值域由 subTitle 说明，不画字数
            summary = subTitle ?: if (range == null) counterText(codePointLength(text), maxLength) else hint,
            label = label,
            keyboardOptions =
                KeyboardOptions(keyboardType = if (range != null) KeyboardType.Number else KeyboardType.Unspecified),
            negative = DialogButtonBarAction(text = I18n.get("dialog_cancel"), onClick = onDismiss),
            positive =
                DialogButtonBarAction(
                    text = I18n.get("dialog_confirm"),
                    enabled = ready,
                    recommended = true,
                    onClick = { onConfirm(if (range == null) text.trim() else text) },
                ),
            onDismissRequest = onDismiss,
        )
    }
}

/**
 * 「值 + 取消 / 确定」那一块正文 —— [NameDialog] 与它的调用方共用。
 *
 *  状态（[text]）留给调用方：初值与「关掉再打开要不要重置」是各自弹窗的事。
 *
 * @param show 弹窗开着没有 —— 往下透给输入框，供它的键盘守卫判断该不该动手
 * @param maxLength 能输多少字 —— 名字是 [MAX_NAME_LENGTH]，数值那一档按上限的位数算
 * @param digitsOnly 只收半角数字（滑杆的手动输入这一档：中文输入法、全角数字、粘贴进来的
 *   「1 500」都在这一层被筛掉）
 *
 * ## 为什么参数一多就 `@Suppress("LongParameterList")`
 *
 *  除了值 / 回调之外，`label`、`focus`、`show`、`maxLength`、`digitsOnly`、`hint` 都只是
 *  「这一格怎么画」的修饰位 —— 拆成 options 对象反而让调用点各多一层壳，而 Compose 的
 *  写法惯例就是把这些平铺成行参。
 */
@Composable
internal fun SettingsPage.NameInputBody(
    text: String,
    onTextChange: (String) -> Unit,
    label: String,
    focus: FocusRequester,
    show: Boolean,
    maxLength: Int = MAX_NAME_LENGTH,
    digitsOnly: Boolean = false,
    hint: String? = null,
    hintChips: List<String> = emptyList(),
) {
    Column(Modifier.fillMaxWidth()) {
        LineTextField(
            value = text,
            onValueChange = onTextChange,
            label = label,
            focusRequester = focus,
            // 打开就聚焦，光标落在**末尾** —— 接着打字是追加，不是在开头插字（真机反馈过
            //  「聚焦在文字起始处」）。`show` 交给输入框自己管键盘：按电源键收集时 ROM 会
            //  在开窗后把 IME 收掉，它要在那之后补回来（见 `ImeGuard`）。
            show = show,
            caretToEndOnFirstFocus = true,
            maxLength = maxLength,
            digitsOnly = digitsOnly,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .dialogSideMargin(),
        )
        //  输入框下面那行小字 —— 与弹窗里别的说明同一档（页面上那些行副标题也是它）：
        //  `bodyS` + 次要色。占位文案只在框空着时可见，这条规矩填着东西时也得在。
        hint?.let {
            val body =
                Modifier
                    .fillMaxWidth()
                    .dialogSideMargin()
                    .padding(top = 8.dp)
            if (hintChips.isEmpty()) {
                Text(
                    text = it,
                    style = COUITheme.textStyles.bodyS,
                    color = COUITheme.colorScheme.labelSecondaryVariant,
                    //  水平居中：这行是「这一格怎么填」的说明，不是正文的一段 —— 左对齐时它会与
                    //  上面那个输入框的左边缘咬在一起，读起来像框里溢出来的字。
                    textAlign = TextAlign.Center,
                    modifier = body,
                )
            } else {
                //  变量清单那一档：名字 + 各自的说明排成一条，**左对齐**（它是清单不是一句话，
                //  居中时换行后每行起点都不一样，读起来更散）。
                //  每一组**可点**（名字与它那句说明一起）：点一下把这个变量接到输入框末尾 ——
                //  这一行既是说明也是入口。
                ChipLegend(
                    template = it,
                    chips = hintChips,
                    textStyle = COUITheme.textStyles.bodyS,
                    textColor = COUITheme.colorScheme.labelSecondaryVariant,
                    modifier = body,
                    onClick = { token ->
                        val next = appendToken(text, token, maxLength)
                        if (next != text) onTextChange(next)
                    },
                )
            }
        }
    }
}

/**
 * 把一枚变量名接到输入框**末尾** —— 点一下那排变量名走的就是这条路。
 *
 *  - **接在末尾、不是光标处**：这一栏对外只有一个 `String`（`AppInputField` 不把选区交出来），
 *    拿不到光标。弹窗打开时光标本来就在末尾（`caretToEndOnFirstFocus`），两边口径一致。
 *  - **原样接上去，不补分隔符**：空格与箭头都是用户自己在模板里打的，替他想一步就等于
 *    猜他这一句要怎么写。
 *  - **放不下就整枚都不放**（返回原值）：按码点截一半会留下 `$sta` 这种半截占位符 —— 那比
 *    「点了没反应」更糟，而长度已经满了这件事标题行那格计数写着。
 */
private fun appendToken(
    text: String,
    token: String,
    maxLength: Int,
): String {
    val next = text + token
    return if (next.codePointCount(0, next.length) > maxLength) text else next
}
