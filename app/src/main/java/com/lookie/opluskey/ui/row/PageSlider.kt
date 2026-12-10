package com.lookie.opluskey.ui.row

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.i18n.Strings
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.feedback.DisabledHint
import com.lookie.opluskey.ui.feedback.rememberTick
import com.lookie.opluskey.ui.kit.NameDialog
import com.lookie.opluskey.ui.kit.rememberRowIconColor
import com.lookie.opluskey.ui.model.page.ROW_START_ICON_GAP
import com.lookie.opluskey.ui.model.page.SLIDER_EDGE_BLEED
import com.lookie.opluskey.ui.model.page.SLIDER_ICON_INSET
import com.lookie.opluskey.ui.model.page.SLIDER_ICON_SINK
import com.lookie.opluskey.ui.model.page.SLIDER_INSIDE_MARGIN
import com.lookie.opluskey.ui.model.page.SLIDER_ROW_TAP_TRACK
import com.lookie.opluskey.ui.model.page.SLIDER_ROW_TAP_TRACK_NO_ICON
import com.lookie.opluskey.ui.model.page.SLIDER_TOP_TUCK
import com.lookie.opluskey.ui.model.page.SLIDER_TRACK_HEIGHT
import com.lookie.opluskey.ui.model.theme.COLOR_TRANSITION_SPEC
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.CardListPosition
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Slider
import io.github.suqi8.coui.kmp.basic.SliderDefaults
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlin.math.roundToInt

/**
 * 滑杆提交结果的统一出口：成功不动（等重组把 `dragging` 归位到新值），失败拨回当前真实值。
 *
 *  **先吸到取值刻度上**（[SliderSpec.snap]）：拖动那一路已经过 `snapDrag`（拖动刻度，取
 *  [SliderSpec.dragStep] 的整数倍），两者不一定是同一格 —— `dragStep` 不是 `step` 的整数倍时，
 *  这一步才是保证「写下去的数在取值刻度上」的那道闸；两者对齐时它对值是空操作。
 */
private fun sliderCommit(
    dragging: androidx.compose.runtime.MutableFloatState,
    spec: SliderSpec,
    onCommit: (Int) -> Boolean,
): (Int) -> Unit =
    { raw ->
        //  `coerceIn` 在 min > max 时抛 IllegalArgumentException（整页崩在组合期）：
        //  参数写反只该得到「夹到那一个值」，不该崩。
        val lo = minOf(spec.min, spec.max)
        val hi = maxOf(spec.min, spec.max)
        val v = spec.snap(raw.coerceIn(lo, hi))
        // 判据级：滑杆是「拖了没反应 / 值自己跳」这类问题的唯一锚点 ——
        //  它一次交互只有一条（抬手或点轨道各一条），不会刷屏。
        //  拨一次滑杆就是一次提交（高频）⇒ d；失败那条仍留 w
        XLog.d { "滑杆提交：${spec.title} → $v" }
        dragging.floatValue = v.toFloat()
        if (!onCommit(v)) {
            dragging.floatValue = spec.value.toFloat()
            XLog.w("滑杆值未提交成功，界面拨回 ${spec.value}（滑杆：${spec.title}）")
        }
    }

/**
 * 一根滑杆行 —— **灰着被点一下要说的话也在这里接**（见下面那层 `DisabledHint`）。
 *
 *  为什么这条通道开在 `SliderSpec` 上、由这一支统一投递：滑杆行几乎全是 `CardRow.Custom`
 *  （灰不灰由 `spec.enabled` 定，行本身没有 `enabled` / `disabledHint` 这两位），
 *  于是 `CardList` 那条「行自己带一句原因」的链根本走不到它们 —— 每一处都得自己包一层，
 *  漏一处就落到整页那句（用户口径「独立设置里点滑杆回落到默认提示」）。
 *  收在这里之后，调用点只答「这一行为什么灰」，投递永远只有这一份实现。
 */
@Composable
internal fun SettingsPage.SliderRow(
    position: CardListPosition,
    spec: SliderSpec,
    onCommit: (Int) -> Boolean,
) {
    //  与 `CardRow.Item` / `Switch` 同一条判据：**只有灰着**才换，能点的行不会被问「为什么点不了」。
    //  给 `null` 时不覆盖 —— 照旧交给页面那条「这一页为什么改不了」。
    DisabledHint(if (spec.enabled) null else spec.disabledHint) {
        SliderRowBody(position, spec, onCommit)
    }
}

/**
 * 滑杆行的本体 —— 从 [SliderRow] 分出来，只让那一支留「接线 + 那句原因」。
 *
 *  分出来的另一个好处：这一支的入参只有三样，长度线以内看着也不挤。
 */
@Composable
private fun SettingsPage.SliderRowBody(
    position: CardListPosition,
    spec: SliderSpec,
    onCommit: (Int) -> Boolean,
) {
    // 以 config 里的值为 key：写盘成功重组后回到真实值；拖动过程中 config 不变、不受干扰。
    //  注意：只靠这一个 key 不够：**写盘失败时 config 不变** ⇒ key 不变 ⇒ 拖出来的那个值留在滑杆上。
    //  所以下面 commit 失败还要手动拨回 [SliderSpec.value]，那条路不走重组。
    val dragging = remember(spec.value) { mutableFloatStateOf(spec.value.toFloat()) }
    val commit = sliderCommit(dragging, spec, onCommit)
    val tick = rememberTick()
    //  点标题 / 摘要（或标题行右侧那个当前值）弹「手动输入」小窗 —— 滑杆在这些档上**像素不够分**
    //  （长按延迟 200–2000 一档 50ms，36 档挤在一根轨道上），想落在「恰好 1250」几乎不可能。
    //  小窗就是全项目那一个（`NameDialog` 多收一个 `range`），标题与图标**取原行**。
    //  按**行身份**复位：`SliderSpec` 没有固定 id，行标题就是这一行在表里的身份 ——
    //  换了一颗键 / 换了一档参数时同一格会被复用，`typing` 留着就会把上一行的输入窗挂到新行上。
    var typing by remember(spec.title) { mutableStateOf(false) }
    //  注意：「点轨道跳值」那条手势的回调必须走 `rememberUpdatedState`：
    //  `tapSliderToSeek` 的 `pointerInput` 键里只有 `min/max/enabled`，闭包**停留在首次组合**
    //  那一刻 —— 直接捕获 `commit` 就等于一直用旧的那份（写盘失败时「拨回」拨到的是旧的 `value`，
    //  因为 `commit` 是个每次重组都新建的 val）。这里让闭包捕获一个**稳定的 State 对象**、
    //  调用时才读值，键不必跟着回调变、也不会在手势中途重启检测。
    val seekLatest by rememberUpdatedState<(Int) -> Unit> { v ->
        //  点轨道与拖动落同一套刻度（见 [SliderSpec.snapDrag]）：否则点一下落在细格上、
        //  拖一下落在粗格上，同一条轨道两套节奏。
        val next = spec.snapDrag(v)
        // 与 `commit` 那条分开记：点轨道与拖动是两条不同的来路，
        //  出问题时靠这两条就能分出「手势没进来」还是「进来了但没提交」。
        XLog.d { "滑杆点轨道跳值：${spec.title} → $next" }
        tick()
        commit(next)
    }
    // 拖动触觉与「点轨道跳值」共用同一条通道（`rememberTick`）：判据只有系统静音，
    //  与模块的「振动反馈」开关无关（完整口径见 `tickNow`）。
    val sliderIconColor by rememberRowIconColor(spec.enabled, icon = spec.icon, label = "SliderIcon")
    //  「减少界面图标」开着时行首那颗不画，滑杆也不必再让出那一格
    val reduceIcons = LocalReduceRowIcons.current
    // 文字三档色，与库的 `BasicComponentDefaults.titleColor()` / `summaryColor()`、
    // 以及 `SliderPreference` 里给当前值用的那一档**同源**（它们那个 `color(enabled)`
    // 是库的内部成员，取不到，所以自己按 `enabled` 选）。
    //  三处都**带过渡**（与上面 [sliderIconColor] 同一组参数）：主开关一拨，
    //  行首图标与这三行字一起渐变，不会出现「图标在淡、字在跳」。
    val colors = sliderTextColors(spec.enabled)

    // 注意：这里**不用** `SliderPreference`（改）：库那一版把滑杆摆在
    // `bottomAction` 里，而 `bottomAction` 在 `Layout { start | center | end }` **之外**、
    // 铺满整行宽度（见 `Component.kt`）—— 行首图标**挤不到它**，滑杆会从图标底下穿过去。
    // 改用库底下的 `BasicComponent`（自定义内容变体）+ 公开的 `Slider` 自己拼：
    // 滑杆走 [SLIDER_ICON_INSET] 左内缩，与标题文字同一个左边界。
    // 代价是标题 / 摘要 / 当前值这三处要自己画 —— 样式逐项照抄库那一版
    // （`BasicComponent` 的 headline1 + Medium、body2、2dp 行距）；当前值改成与**卡片行尾同一份**
    // （整份 `body2`，用户口径「都用 cardrow 那份」），比原先只取 `body2.fontSize` 多了行高 /
    // 字重 / 字距那几项；位置从「行尾」挪到了标题行右侧，见 [SliderRowTexts]。
    BasicComponent(
        insideMargin = SLIDER_INSIDE_MARGIN,
        cardListPosition = position,
        enabled = spec.enabled,
        //  **整行可点**：点行的任何一处（含行首图标那一格、行内边距、标题行右侧那个当前值）都弹
        //  「手动输入」小窗，按下反馈与波纹由库这一层给 —— 与页面其余行同一条口径。
        //  点轨道那一下不算：那条手势会把抬手消费掉（见 `tapSliderToSeek`），
        //  否则点轨道会同时「跳到那个值」与「弹窗」。
        onClick = {
            tick()
            typing = true
        },
        //  行首图标要自己管颜色：库只给**它自己画的东西**按 `enabled` 上色，
        // `startAction` 槽位原样渲染 —— 不给的话 `enabled = false` 会「字灰了、图标还亮着」
        // （与 [ArrowPreference] 那一行同一个坑）。
        //  「减少界面图标」开着时这一格不画：滑杆跟着回到行内边距（见 [SliderTrack] 那一处）
        startAction =
            if (reduceIcons) {
                null
            } else {
                {
                    Icon(
                        spec.icon,
                        contentDescription = null,
                        tint = sliderIconColor,
                        modifier =
                            Modifier
                                //  补上库少给的那 8dp，图标两侧留白才一样宽（见 [ROW_START_ICON_GAP]）
                                .padding(end = ROW_START_ICON_GAP)
                                //  库只把图标居中在标题与摘要那一块上，底下的滑杆不算进 `rowHeight`
                                //  （见 [SLIDER_ICON_SINK]）：往下坐半个「文本块以下」的高度，中心才落在整行内容上。
                                //  走 `offset` 而不是 `padding` —— 后者会改量出来的尺寸，父级按新高度重新居中，只挪到一半。
                                .offset(y = SLIDER_ICON_SINK),
                    )
                }
            },
        //  行尾那颗「点了能改」的箭头（用户口径）—— 放 `endActions`。
        //  **它不挤滑杆**：库的 `bottomAction` 铺满整行、在 `start / center / end` 之外（见上面
        //  那一段），所以这一列只把中间的标题 / 摘要挤窄，滑杆的宽度与那两档内缩一点不变
        //  （用户口径「不要挤到 slider，挤文字」）。
        //  禁用态得自己递下去：`RowEndIcon` 读 [LocalRowEnabled] 压暗，而 `enabled` 只交给库
        //  那一层、它只管它自己画的东西 —— 不递的话整行灰着、行尾这颗还亮着。
        endActions = {
            CompositionLocalProvider(LocalRowEnabled provides spec.enabled) {
                RowEndIcon()
            }
        },
        // 行尾**不再站当前值那一列**：值挪到主标题那一行的右侧（见 [SliderRowTexts]）。
        //  这不是纯排版偏好 —— 行尾那一列会把「摘要」挤窄，而摘要是这一行唯一的长句
        //  （「按住超过这么久才算长按」那种），挤窄之后它比标题还早折行。上面那颗箭头只占一格
        //  图标宽，比原来那一列窄得多，所以这一笔仍然成立。
        //  文案走 `spec.valueText`（毫秒那几档是 `durationText`：1000ms 以上写成秒；
        //  振动强度那档写「弱 / 中 / 强」）；给 `null` 的一档不画。
        //  读的是**拖动中的那个值**（`dragging`），所以它跟着滑杆实时变，不用等抬手写盘回来 ——
        //  那条回来时 `dragging` 会被重组归位到同一个值，不跳。
        bottomAction = {
            SliderTrack(
                spec = spec,
                value = dragging.floatValue,
                onValueChange = { raw ->
                    //  落点先吸到**拖动刻度**上（`spec.snapDrag` 取 dragStep 的整数倍）。
                    //  库的 `steps` 只按取值刻度均分，粗拖交给它会落出 175 / 278 那种数。
                    val next = spec.snapDrag(raw.roundToInt())
                    // 跨过一档振一次：与上一帧显示的那个值一比就知道有没有跨档（不用另存一份状态）。
                    if (next != dragging.floatValue.roundToInt()) tick()
                    dragging.floatValue = next.toFloat()
                },
                onValueChangeFinished = { commit(dragging.floatValue.roundToInt()) },
            )
        },
        // 点轨道跳值那条路不经过滑杆自己，得自己给一次触觉（拖动那条由 Slider 的 hapticEffect 给）
        //  注意：传**稳定的那份回调**（见上面 `seekLatest` 的注释）：`tick()` / `commit()` 每次重组
        //  都是新实例，直接捕获就停在首次组合那一刻了。
        modifier =
            Modifier.tapSliderToSeek(
                spec,
                if (reduceIcons) SLIDER_ROW_TAP_TRACK_NO_ICON else SLIDER_ROW_TAP_TRACK,
            ) { v ->
                seekLatest(v)
            },
    ) {
        SliderRowTexts(spec = spec, colors = colors, value = dragging.floatValue.roundToInt())
    }

    //  手动输入：小窗、落盘、触觉都在那一支里（见 [SliderValueInput]）
    SliderValueInput(show = typing, spec = spec, onDismiss = { typing = false }, onValue = commit)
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
        label = I18n.get(Strings.SLIDER_INPUT_LABEL),
        icon = spec.icon,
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
        subTitle = I18n.format(Strings.SLIDER_INPUT_RANGE, spec.min, spec.max, spec.tickStep, spec.default),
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
 * 标题行（标题 + 右侧当前值）与摘要 —— 从 [SettingsPage.SliderRow] 里分出来，让那一支只留接线。
 *
 * ## 当前值为什么在标题行、不在行尾
 *
 *  行尾那一列（`BasicComponent` 的 `endActions`）会从中间那一格里**切走一条宽度**，而中间那格
 *  装的是标题与摘要：摘要是这一行唯一的长句，被切窄之后比标题更早折行，整行看着像两段没对齐的
 *  文字。值挪进标题行之后，行尾空着，中间那格拿到整行宽度，摘要跟着**全宽**。
 *
 *  值跟着标题走还有一处好处：标题行是「这一项是什么」+「它现在是几」，读一行就够，不必在两处之间
 *  来回找；而它本来就读 `dragging`，拖动时与滑块同步跳动。
 *
 *  **本身不接点击**：整行的点击在 `BasicComponent` 那一层（`onClick`），波纹与按下反馈都归它 ——
 *  在这里再挂一个 `clickable` 只会得到「只有文字那一小块有反馈」的半吊子效果。
 */
@Composable
private fun SliderRowTexts(
    spec: SliderSpec,
    colors: SliderTextColors,
    value: Int,
) {
    // 标题与摘要的字号 / 字重 / 行距走全项目那一份（[RowTitleLine] / [RowSummaryLine]）；
    // 这一层只管这一行怎么排：值贴右、标题占剩下的宽度。
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RowTitleLine(
                text = spec.title,
                // 占满剩下的宽度：值贴右、标题超长时先折行，而不是把值顶出行外
                modifier = Modifier.weight(1f),
                color = colors.title,
            )
            // 值只占它自己要的那点宽度，与标题之间留一条缝（贴着标题读成一串）
            spec.valueText?.let { format ->
                Text(
                    text = format(value),
                    modifier = Modifier.padding(start = 8.dp),
                    //  **与卡片行尾那份逐项相同**（用户口径「都用 cardrow 那份」）：
                    //  原先只取 `body2.fontSize`，行高 / 字重 / 字距落在 `Text` 的默认 style 上，
                    //  于是同一个应用里两处「行尾的那句话」粗细与行距各走各的
                    //  （对照 `CardRow.RowEndSummary`，它给的是整份 `body2`）。
                    style = COUITheme.textStyles.body2,
                    color = colors.value,
                )
            }
        }
        //  副标题没写就不画这一行（`null` 与空串不是一回事：空串会留一行空白）
        spec.summary?.let { summary ->
            RowSummaryLine(
                text = summary,
                // 全宽：不设 `weight` / 不套行，摘要自己按整行宽度折行
                modifier = Modifier.padding(top = ROW_LINE_GAP),
                color = colors.summary,
            )
        }
    }
}

/** 滑杆轨道（行里那一根）—— 规格取自 [SliderSpec]，实现转给 [TrackSlider]。 */
@Composable
private fun SliderTrack(
    spec: SliderSpec,
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    TrackSlider(
        value = value,
        min = spec.min,
        max = spec.max,
        //  库这一层的刻度只有一套（取值刻度）。「拖粗一点」那件事由 `onValueChange` 里
        //  按 `spec.snapDrag` 吸绝对倍数来做 —— 库的 `steps` 只能均分，除不尽会出 175 / 278 那种数
        step = spec.step,
        enabled = spec.enabled,
        modifier =
            Modifier
                .fillMaxWidth()
                // 行首图标把滑杆也挤开（见 [SLIDER_ICON_INSET]）；图标收起来时这一段也收掉
                .padding(start = if (LocalReduceRowIcons.current) 0.dp else SLIDER_ICON_INSET)
                // 库的轨道两端各内缩 `height × 0.2`（见 [SLIDER_EDGE_BLEED]）—— 补掉这一截，
                // 可见轨道才与上面的标题 / 摘要同一个左右边界。挂在 padding **之后**：
                // 量到的是「已经让开图标」的那条宽度，撑出去的部分压在行内边距上。
                .sliderEdgeBleed(SLIDER_EDGE_BLEED)
                // 库在 `bottomAction` 之前固定 8dp 间隔，轨道压到 18dp 之后那一段显得空
                // （见 [SLIDER_TOP_TUCK]）：布局高度减 2dp、绘制上移 2dp。
                .sliderTopTuck(SLIDER_TOP_TUCK),
        // 不给调用方那份时只标出厂默认值一个点（毫秒那几档要的就是这个）
        keyPoints = spec.keyPoints ?: listOf(spec.default.toFloat()),
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
    )
}

/**
 * 一根滑杆本身 —— **全项目唯一一处**直接碰库 `Slider` 的地方。
 *
 *  行里的那一根（[SliderTrack]）与弹窗里的那一根（`BrightnessDialog`）走同一份实现：
 *  刻度点配色、`steps` 的算法、`magnetThreshold = 0`、触觉交给调用方（`hapticEffect = None`）
 *  这些口径必须一致 —— 各写一份的话，同一个应用里的两根滑杆手感与配色会不一样。
 *
 *  **「点轨道跳值」不在这里**：它要挂在比滑杆大的外层节点上（见 `tapSliderToSeek`
 *  与 `SLIDER_ROW_TAP_TRACK`），挂在滑杆自己的 `modifier` 上会与它内部的拖动争事件。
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
    //    （界面缩放滑杆默认 100%、拖到 70% 时那一格就在白区里，看不见）。
    //  **取前景色（`onSurface`）、按固定不透明度画，不再从 `sliderBackground` 的 alpha 推**：
    //  「同色 × 4」这条路只在库那套自带色板下成立（那边 `sliderBackground` 是 5% / 10% 的
    //  前景色）；Monet 那一档整套 `Colors` 是库按系统配色另算的，`sliderBackground` 在那里是
    //  不透明实色 —— 乘几倍还是同一个颜色，圆点与轨道一模一样，整个看不见
    //  （用户口径「slider 的 step 在 Monet 下看不见」）。
    //  前景色天然与底子反向：浅底上是淡灰点、深底上是淡白点，与主题怎么算配色无关。
    //  不直接用强调色：那一点只是「出厂值在这儿」的记号，染成主题色会亮到像个可点的把手。
    //  置灰时压薄一档（[TRACK_TICK_DIM_ALPHA]）：禁用态的轨道本来就淡
    //  （`disabledSecondary` / `disabledPrimarySlider`），点若还用「启用那一档」的浓度，
    //  会比旁边那根灰轨道还显眼 —— 看着像还能点。压薄之后它只是「隐约还在那儿」。
    val trackTick = scheme.onSurface.copy(alpha = TRACK_TICK_ALPHA)
    val trackTickDim = scheme.onSurface.copy(alpha = TRACK_TICK_DIM_ALPHA)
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
        //  压在 `disabledPrimarySlider` / `disabledSecondary` 这对浅灰轨道上只是隐约一个点 ——
        //  整行只有一个灰调，与轨道一起退成灰，也不会有哪一档比轨道更显眼。
        //  其余几项不传，走 `sliderColors` 的默认值（就是库本来用的那一套），不接管它们。
        colors =
            SliderDefaults.sliderColors(
                keyPointColor = if (enabled) trackTick else trackTickDim,
                keyPointForegroundColor = if (enabled) scheme.sliderKeyPointForeground else trackTickDim,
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
 * 把绘制宽度往两边各撑 [inset]，父布局仍按原宽度排版 —— 只让轨道两端的圆头压到行内边距上。
 *
 *  为什么需要它：库的 `Slider` 把 `Modifier.fillMaxWidth().height(height)` 交给画轨道的 Canvas，
 *  而那个 Canvas 里两端各让出 `height × 0.7`（私有的 `TrackCapInsetRatio`）、圆头再回吐
 *  `height / 2`，净缩进 `height × 0.2`。滑杆节点本身是按行内边距摆的（左边界与标题同一个 x），
 *  于是可见轨道比文字窄两截 —— 一列滑杆行叠起来看，左边那根明显靠右、右边比摘要早收。
 *
 *  撑出去的是**绘制**宽度：`layout` 报给父节点的仍是原宽、摆放偏 `-inset`，
 *  于是 Canvas 的坐标系两端各多出 [inset] 可用，圆头正好落在原边界上。
 *  触摸几何不受影响 —— `tapSliderToSeek` 挂在行节点上、按 [SLIDER_ROW_TAP_TRACK] 算，
 *  补完之后它算的轨道两端与可见轨道重合（原来差的就是这一截）。
 */
private fun Modifier.sliderEdgeBleed(inset: Dp): Modifier =
    layout { measurable, constraints ->
        if (!constraints.hasBoundedWidth) {
            //  宽度不受限（例如被放进可横滚的容器）时不撑：没有「边界」可对齐，撑了只会溢出
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        } else {
            val extra = inset.roundToPx()
            val placeable =
                measurable.measure(
                    constraints.copy(
                        minWidth = constraints.maxWidth + extra * 2,
                        maxWidth = constraints.maxWidth + extra * 2,
                    ),
                )
            layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
        }
    }

/**
 * 把滑杆的**布局高度**减 [inset]、绘制上移 [inset] —— 只吃掉它上面那截间隔。
 *
 *  库在 `BasicComponent` 的 `bottomAction` 前固定摆了一个 `Spacer(8.dp)`，没有参数可调；
 *  轨道压到 [SLIDER_TRACK_HEIGHT] 之后，那 8dp 相对变宽，看着像滑杆上方空了一块。
 *  这里报给父节点的高度比实际矮 [inset]、摆放上偏同样的量：视觉间隔回到 6dp。
 *  轨道**底边**不动（仍贴着行内边距），顶边跟着矮下去 —— [SLIDER_TAP_ZONE] 按这个算。
 *
 *  绘制会探出自身布局边界上方 [inset] —— 父级（`BasicComponent` 的 Column）不裁剪，
 *  那一点落在原来那 8dp 间隔里，不会压到上面的摘要。
 */
private fun Modifier.sliderTopTuck(inset: Dp): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        //  不能收到负高度（极端约束下 `height - tuck` 会变负，`layout` 会抛）
        val tuck = inset.roundToPx().coerceIn(0, placeable.height)
        layout(placeable.width, placeable.height - tuck) { placeable.place(0, -tuck) }
    }

/**
 * 轨道上那个刻度点的**不透明度**（颜色取 `onSurface`，见 [SliderTrack] 里 `trackTick` 的说明）。
 *
 *  20%：浅底上是淡灰点、深底上是淡白点 —— 比轨道实一档，不抢眼也不会看不见。
 *  库的浅色档两处同色（点 `#F2F2F2`、轨道合成出来也是 `#F2F2F2`）会整个消失，这一档就是
 *  为了把它拉开；Monet 那套配色下 `sliderBackground` 是不透明实色，只能改用前景色才分得开。
 */
private const val TRACK_TICK_ALPHA = 0.20f

/**
 * 置灰时那个点的不透明度（同上，取 `onSurface`）。
 *
 *  10%：比「启用那一档」淡一半，压在禁用态的浅灰轨道上只剩一个若有若无的点 ——
 *  与「这一行现在不能动」对得上，又还看得出出厂值在哪儿。
 */
private const val TRACK_TICK_DIM_ALPHA = 0.10f

/** 滑杆那一行三处文字的颜色 —— 一份，三处同源（理由见 [SliderRow] 里那段注释）。 */
private class SliderTextColors(
    val title: Color,
    val summary: Color,
    val value: Color,
)

@Composable
private fun sliderTextColors(enabled: Boolean): SliderTextColors {
    val title by animateColorAsState(
        targetValue =
            if (enabled) {
                COUITheme.colorScheme.onBackground
            } else {
                COUITheme.colorScheme.disabledOnSecondaryVariant
            },
        animationSpec = COLOR_TRANSITION_SPEC,
        label = "SliderTitle",
    )
    val summary by animateColorAsState(
        targetValue =
            if (enabled) {
                COUITheme.colorScheme.onSurfaceVariantSummary
            } else {
                COUITheme.colorScheme.disabledOnSecondaryVariant
            },
        animationSpec = COLOR_TRANSITION_SPEC,
        label = "SliderSummary",
    )
    val value by animateColorAsState(
        //  与卡片行尾那句**同一个取色**（`rowEndTextTint`）：那一档是「文字」，比行尾图标亮一档，
        //  两处（`CardRow.RowEndSummary` 与这里）共用同一份。原先这里是 `onSurfaceSecondary`。
        targetValue = rowEndTextTint(enabled = enabled),
        animationSpec = COLOR_TRANSITION_SPEC,
        label = "SliderValue",
    )
    return SliderTextColors(title = title, summary = summary, value = value)
}
