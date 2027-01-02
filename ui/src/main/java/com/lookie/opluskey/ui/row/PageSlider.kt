package com.lookie.opluskey.ui.row

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.feedback.rememberTick
import com.lookie.opluskey.ui.kit.DialogButtonRow
import com.lookie.opluskey.ui.kit.FrostedDialog
import com.lookie.opluskey.ui.kit.NameDialog
import com.lookie.opluskey.ui.kit.dialogSideMargin
import com.lookie.opluskey.ui.model.page.ROW_ICON_SIZE
import com.lookie.opluskey.ui.model.page.SLIDER_TRACK_HEIGHT
import com.lookie.opluskey.ui.model.page.SliderTapTrack
import com.lookie.opluskey.ui.model.theme.COLOR_TRANSITION_SPEC
import com.lookie.opluskey.ui.style.LocalReduceRowIcons
import com.lookie.opluskey.ui.style.tinted
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.CardListPosition
import io.github.suqi8.coui.kmp.basic.DividerDefaults
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Slider
import io.github.suqi8.coui.kmp.basic.SliderDefaults
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.basic.VerticalDivider
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlin.math.roundToInt

/**
 * 滑杆提交结果的统一出口 —— 先吸到取值刻度上（[SliderSpec.snap]），写盘失败只记日志。
 *
 *  以前行内滑杆失败还要手动把滑块拨回真实值；现在滑杆在弹窗里、按确定即关窗，
 *  失败时界面本来就停在配置的旧值上，不需要再回拨。
 */
private fun commitSlider(
    spec: SliderSpec,
    raw: Int,
    onCommit: (Int) -> Boolean,
) {
    //  `coerceIn` 在 min > max 时抛 IllegalArgumentException（整页崩在组合期）：
    //  参数写反只该得到「夹到那一个值」，不该崩。
    val lo = minOf(spec.min, spec.max)
    val hi = maxOf(spec.min, spec.max)
    val v = spec.snap(raw.coerceIn(lo, hi))
    // 判据级：滑杆是「拖了没反应 / 值自己跳」这类问题的唯一锚点 ——
    //  一次交互只有一条，不会刷屏。拨一次滑杆就是一次提交（高频）⇒ d；失败那条仍留 w
    XLog.d { "滑杆提交：${spec.title} → $v" }
    if (!onCommit(v)) {
        XLog.w("滑杆值未提交成功，界面保持 ${spec.value}（滑杆：${spec.title}）")
    }
}

/**
 * 一根滑杆行 —— 行内不再铺滑杆：点整行弹「滑杆」弹窗，行尾那颗当前值按钮点开「手动输入」小窗。
 */
@Composable
internal fun SettingsPage.SliderRow(
    position: CardListPosition,
    spec: SliderSpec,
    onCommit: (Int) -> Boolean,
) {
    SliderRowBody(position, spec, onCommit)
}

/**
 * 滑杆行的本体。
 *
 *  两件交互拆开，按 OEnhance 那一档用竖分隔线分成左右两半：左侧标题区打开滑杆弹窗
 *  （[SliderValueDialog]），右侧当前值按钮打开手动输入小窗（[SliderValueInput]）。
 *  左半单独吃点击，按压反馈只覆盖左半；整行不设 `onClick`，避免反馈铺满整行。
 */
@Composable
private fun SettingsPage.SliderRowBody(
    position: CardListPosition,
    spec: SliderSpec,
    onCommit: (Int) -> Boolean,
) {
    //  按**行身份**复位：`SliderSpec` 没有固定 id，行标题就是这一行在表里的身份 ——
    //  换了一颗键 / 换了一档参数时同一格会被复用，开关留着就会把上一行的弹窗挂到新行上。
    var sliderDialog by remember(spec.title) { mutableStateOf(false) }
    var typing by remember(spec.title) { mutableStateOf(false) }
    val tick = rememberTick()
    val commit: (Int) -> Unit = { raw -> commitSlider(spec, raw, onCommit) }
    val sliderIconColor by animateColorAsState(
        targetValue =
            spec.icon.tinted().takeIf { spec.enabled }
                ?: if (spec.enabled) {
                    COUITheme.colorScheme.labelPrimary
                } else {
                    COUITheme.colorScheme.disabledNeutral
                },
        animationSpec = COLOR_TRANSITION_SPEC,
        label = "SliderIcon",
    )
    //  与 COUI `SwitchWithDividerPreference` 同一套左右分区：只有 `main` 有整行按压反馈，
    //  `trailing` 与它等高、自带竖分隔线，这一处只把右侧控件换成当前值按钮。
    WithDividerLayout(
        main = {
            BasicComponent(
                title = spec.title,
                summary = spec.summary,
                startAction =
                    if (LocalReduceRowIcons.current) {
                        null
                    } else {
                        {
                            Icon(
                                spec.icon,
                                contentDescription = null,
                                modifier = Modifier.size(ROW_ICON_SIZE),
                                tint = sliderIconColor,
                            )
                        }
                    },
                onClick = {
                    tick()
                    sliderDialog = true
                },
                enabled = spec.enabled,
                cardListPosition = position,
            )
        },
        trailing = {
            //  值文字走 `spec.valueText`（毫秒那几档写成秒；振动强度写「弱 / 中 / 强」），
            //  没有值时连分隔线一起不画。
            val valueText = spec.valueText
            if (valueText != null) {
                Row(
                    modifier =
                        Modifier
                            .pointerInput(spec.enabled) {
                                if (spec.enabled) {
                                    detectTapGestures {
                                        tick()
                                        typing = true
                                    }
                                }
                            }.withDividerTrailingPadding(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WithDividerSeparator(color = DividerDefaults.DividerColor)
                    TextButton(
                        text = valueText(spec.value),
                        colors = ButtonDefaults.textButtonColors(),
                        onClick = {
                            tick()
                            typing = true
                        },
                        enabled = spec.enabled,
                        cornerRadius = ButtonDefaults.CornerRadius,
                        minWidth = 0.dp,
                        minHeight = 32.dp,
                        insideMargin = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        textStyle = COUITheme.textStyles.bodyS,
                        maxLines = 1,
                    )
                }
            }
        },
    )
    SliderValueDialog(show = sliderDialog, spec = spec, onDismiss = { sliderDialog = false }, onValue = commit)
    //  手动输入：小窗、落盘、触觉都在那一支里（见 [SliderValueInput]）
    SliderValueInput(show = typing, spec = spec, onDismiss = { typing = false }, onValue = commit)
}

/** 与 COUI `SwitchWithDividerPreference` 相同的左右分区布局：`main` 取剩余宽度，`trailing` 等高贴右。 */
@Composable
private fun WithDividerLayout(
    main: @Composable () -> Unit,
    trailing: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(
        modifier = modifier,
        content = {
            Box(Modifier.layoutId("main")) { main() }
            Box(Modifier.layoutId("trailing"), propagateMinConstraints = true) { trailing() }
        },
    ) { measurables, constraints ->
        val mainMeasurable = measurables.first { it.layoutId == "main" }
        val trailingMeasurable = measurables.first { it.layoutId == "trailing" }
        val trailingWidth = trailingMeasurable.maxIntrinsicWidth(Constraints.Infinity).coerceAtMost(constraints.maxWidth)
        val mainMaxWidth =
            if (constraints.hasBoundedWidth) {
                (constraints.maxWidth - trailingWidth).coerceAtLeast(0)
            } else {
                Constraints.Infinity
            }
        val mainPlaceable = mainMeasurable.measure(constraints.copy(minWidth = 0, maxWidth = mainMaxWidth))
        val height = mainPlaceable.height
        val trailingPlaceable = trailingMeasurable.measure(Constraints.fixed(trailingWidth, height))
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else mainPlaceable.width + trailingWidth
        layout(width, height) {
            mainPlaceable.placeRelative(0, 0)
            trailingPlaceable.placeRelative(width - trailingWidth, 0)
        }
    }
}

/** 右区前那根竖分隔线：1dp × 22dp，线后 16dp 留给按钮。 */
@Composable
private fun WithDividerSeparator(color: Color) {
    VerticalDivider(
        modifier = Modifier.padding(end = 16.dp).height(22.dp),
        thickness = 1.dp,
        color = color,
    )
}

/** 右区末端留白：与 COUI 那条带分隔线的偏好行同档。 */
private fun Modifier.withDividerTrailingPadding(): Modifier = padding(end = 16.dp)

/** 弹窗里那根滑杆的「点轨道跳值」几何：手势节点就是滑杆本身，两端都不让位。 */
private val SLIDER_DIALOG_TAP_TRACK =
    SliderTapTrack(
        startInset = 0.dp,
        endInset = 0.dp,
        zone = SLIDER_TRACK_HEIGHT,
    )

/**
 * 「点整行」弹出的滑杆窗 —— 标题 + 实时值 + 一根 [TrackSlider] + 取消 / 确定。
 *
 *  手感与原先行内滑杆同一套：拖动落点按 `spec.snapDrag` 吸、点轨道也走同一档，
 *  跨档振动由 `rememberTick` 给；按「确定」才写盘（走 [commitSlider]，钳制与判据日志都在那一处）。
 *  没动过就按确定不改写原值（与 [com.lookie.opluskey.ui.kit.NameDialog] 数值档同一条）。
 */
@Composable
private fun SettingsPage.SliderValueDialog(
    show: Boolean,
    spec: SliderSpec,
    onDismiss: () -> Unit,
    onValue: (Int) -> Unit,
) {
    val lo = minOf(spec.min, spec.max)
    val hi = maxOf(spec.min, spec.max)
    val initial = spec.value.coerceIn(lo, hi)
    var value by remember { mutableIntStateOf(initial) }
    var touched by remember { mutableStateOf(false) }
    LaunchedEffect(show) {
        if (show) {
            value = initial
            touched = false
        }
    }
    val tick = rememberTick()
    //  回调必须是稳定的：`tapSliderToSeek` 的 `pointerInput` 键里只有 min/max/step/enabled，
    //  闭包停留在首次组合那一刻 —— 直接捕获 `value` 会一直用旧的那份。
    val seekLatest by rememberUpdatedState<(Int) -> Unit> { v ->
        val next = spec.snapDrag(v)
        if (next != value) {
            tick()
            value = next
            touched = true
        }
    }
    FrostedDialog(
        show = show,
        title = spec.title,
        onDismiss = onDismiss,
        footer = {
            DialogButtonRow(
                onNegative = onDismiss,
                onPositive = {
                    onDismiss()
                    if (touched) {
                        tick()
                        onValue(spec.snap(value))
                    }
                },
            )
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .dialogSideMargin(),
        ) {
            Text(
                text = spec.valueText?.invoke(value) ?: value.toString(),
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                style = COUITheme.textStyles.headlineXS,
                fontWeight = FontWeight.Medium,
                color = COUITheme.colorScheme.primary,
                textAlign = TextAlign.Center,
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .tapSliderToSeek(
                        min = lo,
                        max = hi,
                        step = spec.step,
                        enabled = true,
                        track = SLIDER_DIALOG_TAP_TRACK,
                    ) { next -> seekLatest(next) },
            ) {
                TrackSlider(
                    value = value.toFloat(),
                    min = lo,
                    max = hi,
                    step = spec.step,
                    enabled = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyPoints = spec.keyPoints ?: listOf(spec.default.toFloat()),
                    onValueChange = { raw ->
                        val next = spec.snapDrag(raw.roundToInt())
                        if (next != value) {
                            tick()
                            value = next
                            touched = true
                        }
                    },
                    onValueChangeFinished = {},
                )
            }
        }
    }
}

/**
 * 滑杆行那个「手动输入」小窗。
 *
 *  小窗本体是**全项目那一个**（`NameDialog` 多收一个 `range`），标题与图标**取原行**
 *  （同一张卡里可能并着两根滑杆，弹出来的是哪一根要先认得出）。写回去走的还是滑杆那条
 *  `commit`（见 `sliderCommit`）—— 钳制、写盘失败拨回、判据日志都在那一处，
 *  手动输入不另开一条落盘路径。
 *
 *  **打进来的数要先吸到刻度上**（`spec.snap`）：不吸的话配置里会存进 260 这种「不在档位上」
 *  的值，滑杆画出来滑块夹在两档之间 —— 看着就像 step 失效了。拖动与点轨道本来就落在刻度上，
 *  所以这条只有手动输入这一路要补。
 */
@Composable
private fun SettingsPage.SliderValueInput(
    show: Boolean,
    spec: SliderSpec,
    onDismiss: () -> Unit,
    onValue: (Int) -> Unit,
) {
    val tick = rememberTick()
    NameDialog(
        show = show,
        title = spec.title,
        label = I18n.get("slider_input_label"),
        initial = spec.value.toString(),
        range = spec.min..spec.max,
        //  值域、**真实档距**与出厂默认值放在**标题下面**那行：占位在填着字时就看不见了，而这三件事
        //  正是打字时要看的。放标题下面而不是框下：这三样是「这一格能填什么」的前提，框还没读就先
        //  该看见，而框下那一行留给「这一句怎么写」的规矩（本窗没有，故不占位）。
        //  档距取 `spec.tickStep`（区间不整除时是均分出来的那一档），
        //  与轨道 / 吸附同一套；默认值就是轨道上那个圆点标的数（`SliderSpec.default`）——
        //  「想不起来原来是多少」时不用退出小窗去看那一点。
        //  四个数都按**输入框的单位**写（原始值，不走 `spec.valueText`）：那一档可能把它写成
        //  「弱 / 中 / 强」，与框里的数字并排会读成两个参数。
        subTitle = I18n.format("slider_input_range", spec.min, spec.max, spec.tickStep, spec.default),
        onDismiss = onDismiss,
        onConfirm = { raw ->
            onDismiss()
            raw.toIntOrNull()?.let { v ->
                tick()
                onValue(spec.snap(v))
            }
        },
    )
}

/**
 * 弹窗里那根滑杆本身 —— 滑杆行点的滑杆弹窗与 `PercentDialog` 的数值弹窗共用这一支。
 *
 *  刻度点配色、`steps` 的算法、`magnetThreshold = 0`、触觉交给调用方（`hapticEffect = None`）。
 *
 *  **「点轨道跳值」不在这里**：它要挂在比滑杆大的外层节点上（见 `tapSliderToSeek`
 *  与调用点的 `SliderTapTrack`），挂在滑杆自己的 `modifier` 上会与它内部的拖动争事件。
 *  同理，跨档振动（`rememberTick`）也由调用方在 `onValueChange` 里给。
 *
 * ## 为什么参数到 8 个（`@Suppress("LongParameterList")`）
 *
 *  值域（min / max / step / enabled）、当前值、两个回调、`modifier`、刻度点 —— 全是行参，
 *  拆成 options 对象只会让两个调用点各多一层壳（与 `NameInputBody` 那边同一个理由）。
 *
 * @param step 轨道上那两个端点之间**分几档**由它算（见 `sliderTickCount`）—— 走的是**取值刻度**。
 *   拖动要更粗不在这里做：库的 `steps` 只能把区间均分，除不尽时会分出不整的数
 *   （20~1000 分 19 档 ⇒ 175 / 278 那种），所以「粗拖」由调用方按 `SliderSpec.snapDrag` 吸
 *   绝对倍数（见 `SliderRow`）。
 * @param keyPoints 要在轨道上**画出来的**刻度点；`null` = 一个点都不画
 *   （库那边 `showKeyPoints` 只在 `keyPoints` 非 null 时有效）
 */
@Composable
internal fun TrackSlider(
    value: Float,
    min: Int,
    max: Int,
    step: Int,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    keyPoints: List<Float>? = null,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    //  注意：这里要的是**配色方案**，不是 [SliderRow] 里那个 `colors`（那是行内三处文字的颜色）。
    val scheme = COUITheme.colorScheme
    // 刻度点分两档，库按「这一点是不是在滑块左边（已走过的那一段）」二选一：
    //  · 满段上那一档（`keyPointForegroundColor`）压在强调色轨道上，值本身是强调色提亮 —— 看得见，不动；
    //  · 空段上那一档（`keyPointColor`）压在**轨道底色**上 —— 库给浅色的是 `#F2F2F2`，
    //    而 `sliderBackground` 是 5% 黑压在卡片上，合成出来**正好也是 `#F2F2F2`**：
    //    同一个颜色，于是「出厂默认值」那个圆点只要落在滑块右边就整个消失
    //    （界面缩放滑杆默认 100%、拖到 80% 时那一格就在白区里，看不见）。
    //  **取前景色（`labelPrimary`）、按固定不透明度画，不再从 `sliderBackground` 的 alpha 推**：
    //  「同色 × 4」这条路只在库那套自带色板下成立（那边 `sliderBackground` 是 5% / 10% 的
    //  前景色）；Monet 那一档整套 `Colors` 是库按系统配色另算的，`sliderBackground` 在那里是
    //  不透明实色 —— 乘几倍还是同一个颜色，圆点与轨道一模一样，整个看不见
    //  （用户口径「slider 的 step 在 Monet 下看不见」）。
    //  前景色天然与底子反向：浅底上是淡灰点、深底上是淡白点，与主题怎么算配色无关。
    //  不直接用强调色：那一点只是「出厂值在这儿」的记号，染成主题色会亮到像个可点的把手。
    //  置灰时压薄一档（[TRACK_TICK_DIM_ALPHA]）：禁用态的轨道本来就淡
    //  （库的禁用轨道本来就淡），点若还用「启用那一档」的浓度，
    //  会比旁边那根灰轨道还显眼 —— 看着像还能点。压薄之后它只是「隐约还在那儿」。
    val trackTick = scheme.labelPrimary.copy(alpha = TRACK_TICK_ALPHA)
    val trackTickDim = scheme.labelPrimary.copy(alpha = TRACK_TICK_DIM_ALPHA)
    Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        //  刻度点（`keyPoints`）的颜色库**不看 `enabled`**：`keyPointColor` /
        //  `keyPointForegroundColor` 各只有一对值，绘制处只按「这一点是不是当前值」二选一
        //  （见库 `Slider.kt` 里的 `kpColor`）—— 于是滑杆置灰时轨道灰了、那几个点还是主题色，
        //  看着像还能点。
        //  这里自己换一套：置灰时两档都退成 [trackTickDim]（轨道那一色、压薄一档），
        //  压在禁用态的浅灰轨道上只是隐约一个点 ——
        //  整行只有一个灰调，与轨道一起退成灰，也不会有哪一档比轨道更显眼。
        //  其余几项不传，走 `sliderColors` 的默认值（就是库本来用的那一套），不接管它们。
        colors =
            SliderDefaults.sliderColors(
                keyPointColor = if (enabled) trackTick else trackTickDim,
                keyPointForegroundColor = if (enabled) scheme.labelOnColor else trackTickDim,
            ),
        valueRange = min.toFloat()..max.toFloat(),
        // 离散刻度：两端之间分 `sliderTickCount` 档（`steps` 不含两个端点）—— 取值刻度，
        //  与 `snapToStep` / 输入窗那句「步进」同一个来源。**粗拖不靠它**（它只能均分，
        //  除不尽就分出不整的数），见 `TrackSlider` 的 @param step 与 `SliderSpec.snapDrag`。
        steps = (sliderTickCount(min, max, step) - 1).coerceAtLeast(0),
        // 调用方给了刻度点就画（库的 `keyPoints` + `showKeyPoints` 要一起给）。
        //  只标**不吸附**：`steps > 0` 时库的磁性吸附分支本来就走不到（它只在 `steps == 0`
        //  且 keyPoints 非空时吸附），这里再把 `magnetThreshold` 显式写 0f 兜一道 ——
        //  免得将来哪一档的 steps 变成 0，拖动手感被这个点悄悄改掉。
        showKeyPoints = keyPoints != null,
        keyPoints = keyPoints.orEmpty(),
        magnetThreshold = 0f,
        // 轨道静止高度（[SLIDER_TRACK_HEIGHT]，16dp）—— 显式写出来是因为「点轨道跳值」
        // 与行高都按它算账（见 [SLIDER_TAP_ZONE] / [SLIDER_EDGE_BLEED]）。
        //  注意：库这边叫 `height`，调的是**轨道带子**（轨道粗细、滑块半径都按它等比），
        //  不是整行高度。
        height = SLIDER_TRACK_HEIGHT,
        // 库那一档关掉：`SliderHapticState.handleStepHaptic` 是**二选一** —— `keyPoints` 非空
        //  就整条切到「只在关键点上振一次」，为空才按「跨一档振一次」。默认的圆点只有一个，
        //  开着它就等于拖动全程只在拖回默认值时振。圆点要留，于是触觉由调用方自己给
        //  （见 `SliderRow` 与 `BrightnessDialog` 的 `onValueChange` 里那次 tick）。
        hapticEffect = SliderDefaults.SliderHapticEffect.None,
        onValueChangeFinished = onValueChangeFinished,
    )
}

/**
 * 轨道上那个刻度点的**不透明度**（颜色取 `labelPrimary`，见 [SettingsPage.SliderRow] 里 `trackTick` 的说明）。
 *
 *  20%：浅底上是淡灰点、深底上是淡白点 —— 比轨道实一档，不抢眼也不会看不见。
 *  库的浅色档两处同色（点 `#F2F2F2`、轨道合成出来也是 `#F2F2F2`）会整个消失，这一档就是
 *  为了把它拉开；Monet 那套配色下 `sliderBackground` 是不透明实色，只能改用前景色才分得开。
 */
private const val TRACK_TICK_ALPHA = 0.20f

/**
 * 置灰时那个点的不透明度（同上，取 `labelPrimary`）。
 *
 *  10%：比「启用那一档」淡一半，压在禁用态的浅灰轨道上只剩一个若有若无的点 ——
 *  与「这一行现在不能动」对得上，又还看得出出厂值在哪儿。
 */
private const val TRACK_TICK_DIM_ALPHA = 0.10f
