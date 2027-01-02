package com.lookie.opluskey.ui.dialog

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.vector.ImageVector
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.feedback.HintText
import com.lookie.opluskey.ui.input.hideIme
import com.lookie.opluskey.ui.input.isImeVisible
import com.lookie.opluskey.ui.kit.DismissibleChoiceDialog
import com.lookie.opluskey.ui.kit.DismissibleListDialog
import com.lookie.opluskey.ui.kit.plain
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.ListDialogItem

// 选择器 —— 全部走 COUI 2.3.0 自己的列表对话框：
//
//  · 动作列表（点一行就办完）→ OverlayListDialog（整宽胶囊按钮行）
//  · 单选（当前项 + 单选框）→ OverlaySingleChoiceDialog
//  · 多选（勾选框 + 取消 / 确定）→ OverlayMultiChoiceDialog
//
//  面板底色 / COUI 模糊 / 材质描边 / 进出场 / 标题与按钮栏都由库负责，
//  这里只保留项目自己的业务语义：选项模型、点选后的关窗顺序、退场播完的回调。

/**
 * 选择器里的一行。
 *
 * @param label 这一行的文案（可以带 `%s` 占位符，由 [chips] 填进去）
 * @param enabled `false` = 置灰（这一档在这一趟里不可选）
 * @param chips 文案里那几个**名字**（`label` 里的 `%s` 占位符按顺序换成它们）；
 *   空表 = 整行就是一句纯文字
 * @param summary 行下方那行小字（可选）：给「这一行为什么置灰」这类补充说明
 * @param icon 行首图标（可选）
 */
internal class PickerOption(
    val label: String,
    val enabled: Boolean = true,
    val chips: List<String> = emptyList(),
    val summary: String? = null,
    val icon: ImageVector? = null,
)

/** 把 [PickerOption] 的占位符填成整句 —— 与提示条共用 [HintText.plain] 那一份填法。 */
private fun PickerOption.text(): String = if (chips.isEmpty()) label else HintText(label, chips).plain()

private fun PickerOption.item(): ListDialogItem =
    ListDialogItem(
        text = text(),
        summary = summary,
        enabled = enabled,
        icon = icon,
    )

/**
 * 选择器弹窗的页面级接线 —— 与 `FrostedDialog` 同一套纪律：
 *  · 登记进页面浮窗表（换页 / 关页时一起收掉）；
 *  · 露出时把软键盘收掉（选择器是模态的，键盘留在下面会跟它抢地方）。
 */
@Composable
internal fun SettingsPage.PickerDialogSetup(
    show: Boolean,
    title: String,
    onDismiss: () -> Unit,
) {
    OverlayCloser(show = show, onDismiss = onDismiss)
    LaunchedEffect(show) {
        if (!show) return@LaunchedEffect
        val host = activity ?: return@LaunchedEffect
        if (!isImeVisible(host)) return@LaunchedEffect
        XLog.w("选择器：收键盘（$title）")
        hideIme(host)
    }
}

/**
 * **动作**选择器弹窗 —— 一列「做哪件事」的胶囊按钮，没有当前值。
 *
 *  给「对某一个东西做一件事」那种窗用（变量操作、添加来源等）：点一行就办，办完窗就收。
 *
 * @param onPick 点了第几行 —— **窗已经开始收了**再回调（与 [SinglePickerDialog] 同一顺序）
 */
@Composable
internal fun SettingsPage.PickerActionDialog(
    show: Boolean,
    title: String,
    labels: List<String>,
    onDismiss: () -> Unit,
    onDismissFinished: (() -> Unit)? = null,
    onPick: (Int) -> Unit,
) {
    PickerActionDialog(
        show = show,
        title = title,
        options = labels.map { PickerOption(it) },
        onDismiss = onDismiss,
        onDismissFinished = onDismissFinished,
        onPick = onPick,
    )
}

/** 带置灰 / 摘要的那一版（见 [PickerOption]）—— 壳与上面那个完全同一份。 */
@JvmName("PickerActionDialogWithOptions")
@Composable
internal fun SettingsPage.PickerActionDialog(
    show: Boolean,
    title: String,
    options: List<PickerOption>,
    onDismiss: () -> Unit,
    onDismissFinished: (() -> Unit)? = null,
    onPick: (Int) -> Unit,
) {
    PickerDialogSetup(show = show, title = title, onDismiss = onDismiss)
    DismissibleListDialog(
        show = show,
        title = title,
        items = options.map { it.item() },
        onItemClick = { index ->
            onDismiss()
            onPick(index)
        },
        onDismissRequest = onDismiss,
        onDismissFinished = onDismissFinished,
    )
}

/**
 * **单选**选择器弹窗 —— 标题 + 一列带单选框的选项，点一行就算选完（自己关窗再回调）。
 *
 * @param selectedIndex 当前那一个（`-1` = 一个都不选）
 * @param onPick 选中第几行 —— **窗已经关了**再回调，调用方不用自己收
 */
@Composable
internal fun SettingsPage.SinglePickerDialog(
    show: Boolean,
    title: String,
    labels: List<String>,
    selectedIndex: Int,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit,
) {
    SinglePickerDialog(
        show = show,
        title = title,
        options = labels.map { PickerOption(it) },
        selectedIndex = selectedIndex,
        onDismiss = onDismiss,
        onPick = onPick,
    )
}

/** 带置灰 / 摘要的那一版（见 [PickerOption]）—— 壳与上面那个完全同一份。 */
@JvmName("SinglePickerDialogWithOptions")
@Composable
internal fun SettingsPage.SinglePickerDialog(
    show: Boolean,
    title: String,
    options: List<PickerOption>,
    selectedIndex: Int,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit,
    onDismissFinished: (() -> Unit)? = null,
) {
    PickerDialogSetup(show = show, title = title, onDismiss = onDismiss)
    DismissibleChoiceDialog(
        show = show,
        title = title,
        items = options.map { it.item() },
        checked = { it == selectedIndex },
        multiChoice = false,
        onItemClick = { index ->
            onDismiss()
            onPick(index)
        },
        onDismissRequest = onDismiss,
        onDismissFinished = onDismissFinished,
    )
}

/**
 * **多选**选择器弹窗 —— 标题 + 一列可勾选的选项 + 「取消 / 确定」。
 *
 * @param subTitle 标题下面那句说明（`null` = 不写），交给 COUI 列表对话框的 `summary`
 * @param selected 已勾上的下标
 * @param confirmEnabled 「确定」能不能点（例如不足两颗时不能）
 */
@Composable
internal fun SettingsPage.MultiPickerDialog(
    show: Boolean,
    title: String,
    subTitle: String?,
    labels: List<String>,
    selected: Set<Int>,
    onToggle: (Int) -> Unit,
    confirmText: String,
    confirmEnabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    PickerDialogSetup(show = show, title = title, onDismiss = onDismiss)
    DismissibleChoiceDialog(
        show = show,
        title = title,
        summary = subTitle,
        items = labels.map { ListDialogItem(text = it) },
        checked = { it in selected },
        multiChoice = true,
        onItemClick = { index -> onToggle(index) },
        negative =
            DialogButtonBarAction(
                text = I18n.get("dialog_cancel"),
                onClick = onDismiss,
            ),
        positive =
            DialogButtonBarAction(
                text = confirmText,
                enabled = confirmEnabled,
                recommended = true,
                onClick = onConfirm,
            ),
        onDismissRequest = onDismiss,
    )
}
