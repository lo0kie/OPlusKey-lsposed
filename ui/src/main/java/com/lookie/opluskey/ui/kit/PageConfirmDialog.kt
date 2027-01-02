package com.lookie.opluskey.ui.kit

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.input.hideIme
import com.lookie.opluskey.ui.input.isImeVisible

/**
 * 项目通用的弹窗外壳 —— 走项目自己的 [DismissibleDialog]（视觉与覆盖层托管复用 COUI）。
 *
 *  确认窗、起名窗、卡片行弹窗等都走这一层（列表选择器另走 `DismissibleChoiceDialog` /
 *  `DismissibleListDialog`），同一页里所有弹窗保持同一套面板、模糊与度量，且点击遮罩可关。
 *
 * ## 为什么不用 COUI `OverlayDialog`
 *
 *  COUI 2.3.0 的 `Overlay*Dialog` 把 `dismissOnClickOutside` 写死为 `false`，只能点按钮关闭；
 *  [DismissibleDialog] 复用同一套 `COUIPopupUtils.DialogLayout` / 面板材质与度量，补上遮罩点击。
 *
 * ## 排版与滚动全交给 COUI `OverlayDialog`
 *
 *  面板底色、COUI 模糊与材质描边、标题 / 副标题、各区留白、长标题与长摘要的滚动及边界渐隐，
 *  都由库的 `OverlayDialog` 按 COUI 原生弹窗的度量负责：
 *  `title` / `summary` 收标题与副标题，`customContent` 收正文，`content` 收底部按钮栏
 *  （对应 COUI 原生弹窗的 `customPanel` 与按钮条）。这里只保留项目自己的开关：
 *  `show` / `title` / `subTitle` / `onDismiss`、`hideImeOnShow`、`onDismissFinished`、`centered`、
 *  `hasBody`、`footer`、`content`。
 *  `onDismissFinished` 是「收集按键 → 添加按键」两个弹窗交替时才需要的那一格（前一个窗收场后
 *  才让后一个窗去抢焦点），按这一个理由它也不能挪进正文槽。
 *
 * @param content 正文槽 —— 它是 `ColumnScope`，由这一层包进库的 `customContent` 槽；高度超出
 *   剩余空间时由 `customContent` 的权重压住，正文自己的滚动留在正文里（见 [DialogBody]）。
 * @param hasBody 正文槽里是否真有内容（默认 `true`）。正文可能为空的调用点传 `false`：
 *  `OverlayDialog` 才会按「纯标题窗」留标题到按钮之间的 22dp（有副标题时 16dp）；
 *  传一个发射不出内容的 `customContent` 会把这段留白换成自定义内容那一档（6 + 8dp）。
 */
@Composable
internal fun SettingsPage.FrostedDialog(
    show: Boolean,
    title: String,
    /**
     * 主标题**下面**那一行（`null` = 不写）。
     *
     *  它映射到 `OverlayDialog` 的 `summary` 槽：字号 `bodyS`、次要色，单行居中、换行后左对齐；
     *  过长时由库负责滚动与边界渐隐（`title` + `summary` 超出面板时合并成一块一起滚）。
     *  字数 / 条数那几处都走这一行。
     */
    subTitle: String? = null,
    onDismiss: () -> Unit,
    /**
     * 弹窗露出时先把软键盘收掉。
     *
     *  **带输入框的弹窗必须传 `false`**：键盘由输入框那侧的 `ImeGuard` 负责叫，
     *  而这里那句 `hideIme` 是「show 变 true 那一帧」跑的 —— 它要是晚于叫键盘，
     *  输入框拿到的焦点当场又被收走（真机反馈「聚焦后又自动失焦」）。
     *  这个行为本来是给**没有输入**的确认窗写的（那种窗弹出来时键盘还挂在下面，
     *  会跟它抢地方）。
     *
     *  **只在「露出」那一侧做事**：关窗时收键盘是库自己的（`DialogEntry` 在 `showState`
     *  变 false 时无条件 `hide()`）—— 「收集按键」刚关、「添加按键」刚开时那一下会顺手把
     *  键盘收掉，所以命名窗的聚焦要等前者收场（见 [onDismissFinished]）。
     */
    hideImeOnShow: Boolean = true,
    /**
     * 退场动画**播完**时回调（`show` 中途翻回 true 则不回调）。
     *
     *  给「两个弹窗交替」那种流程用：收集窗收场之后才让下一个窗去抢焦点 ——
     *  库在退场动画结束时会顺手 `hide()` 键盘，早一步聚焦就会让键盘刚弹出又被收掉
     *  （聚焦那一侧见 `FocusOnShow`：它按 `show` 变化重抢一次）。
     */
    onDismissFinished: (() -> Unit)? = null,
    /**
     * 强制**屏幕居中**（库在窄屏上默认是底部滑入）。
     *
     *  只有「内容型」窗口要它（命令预览那种要看一整段文字的）；确认窗维持库的默认档 ——
     *  那些窗口的位置一直是库说了算，不在这次改动里动。
     */
    centered: Boolean = false,
    /**
     * 正文槽里是否真有内容（见类注释的 `hasBody` 说明）。默认 `true`，只有正文可能为空的
     * 调用点（[ConfirmDialog]）才需要传 `false`。
     */
    hasBody: Boolean = true,
    /**
     * 底部那一区（通常是 [DialogButtonRow]）；`null` = 这个窗没有底部。
     *
     *  按钮栏放在 `OverlayDialog` 的 `content` 槽；它自己带 COUI 的顶部 / 底部与左右内边距，
     *  库负责它与上方内容之间的间距。
     */
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    // 弹之前先把软键盘收掉：确认窗是**模态**的，键盘留在下面会跟它抢地方（「选择应用」页那两句
    // 就是在搜索框聚焦、键盘露着时弹的）。走 [hideIme]（IMM 按 window token 发命令，与宿主 window
    // 自己的 `insetsController` 无关），**不清焦点** —— 关掉窗以后搜索框还能接着输入。
    //
    //  写在这款控件里而不是各调用点：这是它该有的通用行为，**每一处**调用点都要
    //  （清空配置 / 放弃命令 / 换一条命令 / 删除命令 / 选择应用那两句）。判据用 [isImeVisible]
    //  （IME inset），键盘没露着就什么都不做 ——
    //  `InputMethodManager.isActive()` 在键盘已收起时照样是 true，拿它当判据会白发命令刷日志。
    LaunchedEffect(show, hideImeOnShow) {
        if (!show || !hideImeOnShow) return@LaunchedEffect
        val host = activity ?: return@LaunchedEffect
        if (!isImeVisible(host)) return@LaunchedEffect
        XLog.w("弹窗：收键盘（$title）")
        hideIme(host)
    }
    // 页面离开时跟着一起收（见 [SettingsPage.closeOverlays]）—— 确认窗是**模态**的，
    // 留着它比留着菜单更糟：页面都走了它还在那儿等一个不会来的点击。
    OverlayCloser(show = show, onDismiss = onDismiss)
    DismissibleDialog(
        show = show,
        title = title,
        summary = subTitle,
        largeScreen = centered,
        onDismissRequest = onDismiss,
        onDismissFinished = onDismissFinished,
        customContent =
            if (hasBody) {
                {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            // 库的 `customContent` 自己留 8dp；无按钮的窗再补 8dp 回到 16dp 底边。
                            .padding(bottom = if (footer == null) NO_FOOTER_BOTTOM_EXTRA else 0.dp),
                    ) {
                        content()
                    }
                }
            } else {
                null
            },
        content = {
            footer?.invoke()
        },
    )
}

/** 没有底部按钮栏时，在库的 `customContent` 8dp 底边之上再补 8dp（合计 16dp）。 */
private val NO_FOOTER_BOTTOM_EXTRA = 8.dp

/**
 * 通用确认窗：一句标题 + 一段正文 + 「取消 / 动作」两颗按钮。
 *
 * ## 为什么参数到 9 个（`@Suppress("LongParameterList")`）
 *
 *  与 [FrostedDialog] 同一个理由：这八样都是「这个窗自己长什么样、点完干什么」，
 *  平铺成行参是 Compose 的惯例；拆成 options 对象只会让二十多个调用点各多一层壳。
 *  最后那个 `onDismissFinished` 是「关掉之后才接着做下一件事」用的（目前只有「填前缀」那一处），
 *  它和 `onConfirm` 是**先后**关系而不是同一件事，不能合并。
 *  `body` 与 `summary` 是同一个槽的两条路（纯文本 / 自己画），给了 `body` 就不看 `summary`。
 */
@Composable
internal fun SettingsPage.ConfirmDialog(
    show: Boolean,
    title: String,
    summary: String? = null,
    /** 动作项文案（「重置」/「删除」…）。 */
    action: String,
    positiveDanger: Boolean = true,
    /**
     * 动作项能不能点（`false` = 灰着）—— 给「前置条件不成立，这一步现在做不了」的确认窗用
     * （例如「还有人在引用这颗变量，先别删」）。
     */
    positiveEnabled: Boolean = true,
    /**
     * 动作项灰着时点一下要做什么（`null` = 按钮真的按不动）。
     *
     *  与 `DialogPositiveStyle.onDisabledClick` 同一个意思：灰着一颗按钮、点了没反应，
     *  最容易让人以为界面坏了 —— 给一句「为什么还不行」比什么都不说好。
     */
    onBlocked: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    /**
     * 退场动画**播完**时回调（`show` 中途翻回 true 则不回调）—— 见 [FrostedDialog]。
     *
     *  要「关掉之后才接着做下一件事」的调用点传它。确认窗是独立窗口，库在退场结束时
     *  会顺手把键盘收掉：**在退场途中**去聚焦 / 叫键盘，等窗一销毁平台又把键盘带走，
     *  用户看到的就是「键盘闪一下又没了」。「填前缀」那一处正是这个形状。
     */
    onDismissFinished: (() -> Unit)? = null,
    /**
     * 正文的**可组合版**（`null` = 用 [summary] 那一整段纯文本）。
     *
     *  给「正文里要画键名框 / 组合列表」那种窗用：`summary` 只收字符串，把 `[侧键]` 写进字里
     *  就成了另一套记号（这个界面里键名一直是圆角框）。两格互斥 —— 给了这个就不再看 `summary`。
     */
    body: (@Composable ColumnScope.() -> Unit)? = null,
) {
    FrostedDialog(
        show = show,
        title = title,
        // 正文两格都没给时是纯标题窗，交给库按它自己的标题到按钮间距排版。
        hasBody = body != null || summary != null,
        onDismiss = onDismiss,
        onDismissFinished = onDismissFinished,
        //  按钮是**底部那一区**（不是正文的尾巴）：竖向留白由库的弹窗布局统一给
        footer = {
            DialogButtonRow(
                onNegative = onDismiss,
                onPositive = onConfirm,
                positiveStyle =
                    DialogPositiveStyle(
                        danger = positiveDanger,
                        enabled = positiveEnabled,
                        onDisabledClick = onBlocked,
                        //  动作项那颗的字（「删除」「停止」这类动词由调用方给）
                        label = action,
                    ),
            )
        },
    ) {
        // 正文走 [DialogBody]（可滚、可收缩）
        when {
            body != null -> DialogBody(body)
            summary != null -> DialogBody(summary)
        }
    }
}

/**
 * 弹窗退场期间保持最后一次内容 —— COUI 的 `show = false` 只启动退场动画，动画播完才卸载，
 * 期间仍按最后一次组合渲染。调用方若在关闭时把 `show` 与内容一起清空，动画里画的就是空窗。
 *
 * [show] 为 true 时每帧重算快照；为 false 时沿用上一次快照，撑完退场动画。
 */
@Composable
internal fun <T> rememberLastShown(
    show: Boolean,
    compute: () -> T,
): T? {
    var held by remember { mutableStateOf<T?>(null) }
    if (show) held = compute()
    return held
}
