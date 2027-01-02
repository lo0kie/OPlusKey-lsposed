package com.lookie.opluskey.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.model.icon.PageIcons
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.effect.LocalMaterialBackdrop
import io.github.suqi8.coui.kmp.effect.MaterialBackdropSpec
import io.github.suqi8.coui.kmp.squircle.SquircleShape
import io.github.suqi8.coui.kmp.squircle.squircleSurface
import io.github.suqi8.coui.kmp.theme.COUIRoundCorner
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicLong

/** 页面级唯一一条消息条 —— 后来的覆盖前一句，几秒自己消失，不排队列。 */
internal data class PageHint(
    val text: String,
    val holdMs: Long = HINT_HOLD_MS,
    val loading: Boolean = false,
    val token: Long = nextHintToken(),
)

private val hintTokenCounter = AtomicLong(0)

/** 自增序号作 token：同一毫秒内连发两条也各不相同，`LaunchedEffect` 会按新 token 重新计时。 */
private fun nextHintToken(): Long = hintTokenCounter.incrementAndGet()

internal const val HINT_HOLD_MS = 2200L
private const val HINT_SPIN_MS = 800
private val HINT_BORDER_WIDTH = 0.5.dp
private val HINT_SIDE_MARGIN = 16.dp
private val HINT_TOP_GAP = 4.dp
private val HINT_ICON_SIZE = 18.dp
private val HINT_ICON_GAP = 6.dp

/** 当前显示的那一条（`null` = 没有）；写它不触发重组队列，只有这一格订阅。 */
internal var currentPageHint by mutableStateOf<PageHint?>(null)

internal fun showPageHint(
    text: String,
    holdMs: Long = HINT_HOLD_MS,
    loading: Boolean = false,
) {
    currentPageHint = PageHint(text, holdMs, loading)
}

internal fun retirePageHint() {
    currentPageHint = null
}

/**
 * 消息条渲染 —— 挂在 `PageContent` 的 `popupHost` 槽，排在弹窗宿主之后。
 *
 *  `statusBarTop` 由页面级量好传进来：`popupHost` 是 `SubcomposeLayout` 另起的子组合，
 *  在这里读 `statusBarsPadding()` 恒为 0。画布从状态栏里开始，胶囊落在状态栏下 4dp。
 */
@Composable
internal fun SettingsPage.PageSnackbars(statusBarTop: Dp) {
    val hint = currentPageHint
    //  退场时 `hint` 已为 null，留着最后一句把淡出动画画完。
    var shown by remember { mutableStateOf<PageHint?>(null) }
    if (hint != null) shown = hint
    LaunchedEffect(hint?.token) {
        val current = hint
        if (current != null && !current.loading) {
            delay(current.holdMs)
            if (currentPageHint?.token == current.token) currentPageHint = null
        }
    }
    AnimatedVisibility(
        visible = hint != null,
        enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.92f, animationSpec = tween(180)) + slideInVertically { -it / 4 },
        exit = fadeOut(tween(180)) + scaleOut(targetScale = 0.92f, animationSpec = tween(180)) + slideOutVertically { -it / 4 },
    ) {
        val item = shown ?: return@AnimatedVisibility
        val colors = COUITheme.colorScheme
        val shape = remember { SquircleShape(COUIRoundCorner.Full, COUIRoundCorner.CapsuleWeight) }
        val backdropSpec = remember(colors.isDark) { snackbarBackdropSpec(colors.isDark) }
        val backdropProvider = LocalMaterialBackdrop.current
        val backdropModifier =
            remember(backdropProvider, backdropSpec, shape) {
                backdropProvider?.materialBackdrop(backdropSpec, shape)
            }
        Box(
            Modifier.fillMaxWidth().padding(top = statusBarTop + HINT_TOP_GAP),
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(
                modifier =
                    Modifier
                        .padding(horizontal = HINT_SIDE_MARGIN)
                        .squircleSurface(
                            color =
                                if (backdropProvider != null) {
                                    Color.Transparent
                                } else {
                                    colors.backgroundTop
                                },
                            cornerRadius = COUIRoundCorner.Full,
                            weight = COUIRoundCorner.CapsuleWeight,
                        ).then(backdropModifier ?: Modifier)
                        .border(HINT_BORDER_WIDTH, colors.outline, shape)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HintLeadingIcon(item.loading, colors.labelPrimary)
                    Box(Modifier.size(width = HINT_ICON_GAP, height = 1.dp))
                    Text(
                        text = item.text,
                        style = COUITheme.textStyles.bodyM,
                        color = colors.labelPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * The COUI 17 view-backdrop material of a secondary content button (25 raw pixels, SrcOver
 * #CCFFFFFF in light / #33FFFFFF in dark), used for the snackbar's frosted background.
 */
private fun snackbarBackdropSpec(isDark: Boolean): MaterialBackdropSpec =
    if (isDark) {
        MaterialBackdropSpec(
            blurRadiusPx = 25f,
            layer1 = Color(0x33FFFFFF),
            mode1 = BlendMode.SrcOver,
            layer2 = Color(0x00FFFFFF),
            mode2 = BlendMode.SrcOver,
        )
    } else {
        MaterialBackdropSpec(
            blurRadiusPx = 25f,
            layer1 = Color(0xCCFFFFFF),
            mode1 = BlendMode.SrcOver,
            layer2 = Color(0x00FFFFFF),
            mode2 = BlendMode.SrcOver,
        )
    }

@Composable
private fun HintLeadingIcon(
    loading: Boolean,
    tint: Color,
) {
    val spin: Modifier =
        if (loading) {
            val angle by
                rememberInfiniteTransition(label = "hint-loading").animateFloat(
                    initialValue = 0f,
                    targetValue = 360f,
                    animationSpec = infiniteRepeatable(tween(HINT_SPIN_MS, easing = LinearEasing)),
                    label = "hint-loading-angle",
                )
            Modifier.rotate(angle)
        } else {
            Modifier
        }
    Icon(
        imageVector = if (loading) PageIcons.HintLoading else PageIcons.HintAlert,
        contentDescription = null,
        modifier = Modifier.size(HINT_ICON_SIZE).then(spin),
        tint = tint,
    )
}
