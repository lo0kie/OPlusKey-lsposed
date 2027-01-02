package com.lookie.opluskey.ui.style

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarDefaults
import io.github.suqi8.coui.kmp.blur.LayerBackdrop
import io.github.suqi8.coui.kmp.blur.MaterialBlendMode
import io.github.suqi8.coui.kmp.blur.MaterialBlurStyle
import io.github.suqi8.coui.kmp.blur.ViewBlurStyle
import io.github.suqi8.coui.kmp.blur.couiMaterialBlur
import io.github.suqi8.coui.kmp.blur.couiViewBlur
import io.github.suqi8.coui.kmp.blur.isRuntimeShaderSupported
import io.github.suqi8.coui.kmp.effect.LocalMaterialBackdrop
import io.github.suqi8.coui.kmp.effect.LocalPanelMaterialBlur
import io.github.suqi8.coui.kmp.effect.LocalPopupMaterialBlur
import io.github.suqi8.coui.kmp.effect.MaterialBackdropProvider
import io.github.suqi8.coui.kmp.effect.MaterialBackdropSpec
import io.github.suqi8.coui.kmp.effect.MaterialBlurBlendMode
import io.github.suqi8.coui.kmp.effect.MaterialBlurProvider
import io.github.suqi8.coui.kmp.effect.MaterialBlurSpec
import io.github.suqi8.coui.kmp.theme.COUITheme

/**
 * 把页面背景接到 COUI 的弹层材质模糊。
 *
 *  provider 放在 `layerBackdrop` 节点里面、根 `Scaffold` 外面：菜单 / 弹窗 / 抽屉在根
 *  `Scaffold` 的浮层宿主里绘制，不会落进自己取样的捕获层；而调用点又读得到这份 provider。
 */
@Composable
internal fun MaterialBlurProviderScope(
    backdrop: LayerBackdrop?,
    content: @Composable () -> Unit,
) {
    val provider = rememberMaterialBlurProvider(backdrop)
    CompositionLocalProvider(
        LocalPopupMaterialBlur provides provider,
        LocalPanelMaterialBlur provides provider,
    ) {
        content()
    }
}

/**
 * 给 COUI 17 组件（如悬浮底栏）提供页面背景采样。
 *
 *  调用点必须在页面记录层（`layerBackdrop`）**之外**, 否则组件会采到自己。
 */
@Composable
internal fun MaterialBackdropProviderScope(
    backdrop: LayerBackdrop?,
    content: @Composable () -> Unit,
) {
    val provider = rememberMaterialBackdropProvider(backdrop)
    CompositionLocalProvider(LocalMaterialBackdrop provides provider) { content() }
}

/**
 * 编辑态悬浮工具栏的模糊 —— 直接套首页底栏那一档 `FloatingNavigationBarDefaults.backdropSpec`。
 *
 *  COUI `FloatingActionButton` 默认用 `fabBackdropSpec`（10dp 半径 + `containerColor` 当 `layer1`），
 *  与底栏（25dp 半径 + ColorDodge / Luminosity 双层）观感不同；这里在工具栏局部覆盖
 *  `LocalMaterialBackdrop`，让左右 FAB 与中间工具栏都用底栏同一套参数。
 */
@Composable
internal fun MaterialFloatingBarBlurScope(
    backdrop: LayerBackdrop?,
    content: @Composable () -> Unit,
) {
    val shaderSupported = isRuntimeShaderSupported()
    val isDark = COUITheme.colorScheme.isDark
    val provider =
        remember(backdrop, shaderSupported, isDark) {
            if (backdrop != null && shaderSupported) {
                val spec = FloatingNavigationBarDefaults.backdropSpec(isDark)
                MaterialBackdropProvider { _, shape ->
                    Modifier.couiViewBlur(
                        backdrop = backdrop,
                        style = spec.toViewBlurStyle(),
                        shape = shape,
                    )
                }
            } else {
                null
            }
        }
    CompositionLocalProvider(LocalMaterialBackdrop provides provider) { content() }
}

@Composable
private fun rememberMaterialBlurProvider(backdrop: LayerBackdrop?): MaterialBlurProvider? {
    val shaderSupported = isRuntimeShaderSupported()
    return remember(backdrop, shaderSupported) {
        if (backdrop != null && shaderSupported) {
            MaterialBlurProvider { spec, shape ->
                Modifier.couiMaterialBlur(
                    backdrop = backdrop,
                    style = spec.toMaterialBlurStyle(),
                    shape = shape,
                )
            }
        } else {
            null
        }
    }
}

@Composable
private fun rememberMaterialBackdropProvider(backdrop: LayerBackdrop?): MaterialBackdropProvider? {
    val shaderSupported = isRuntimeShaderSupported()
    return remember(backdrop, shaderSupported) {
        if (backdrop != null && shaderSupported) {
            MaterialBackdropProvider { spec, shape ->
                Modifier.couiViewBlur(
                    backdrop = backdrop,
                    style = spec.toViewBlurStyle(),
                    shape = shape,
                )
            }
        } else {
            null
        }
    }
}

private fun MaterialBlurSpec.toMaterialBlurStyle(): MaterialBlurStyle =
    MaterialBlurStyle(
        blurRadiusPx = blurRadiusPx,
        mixColor = mixColor,
        blendColor = blendColor,
        blendMode =
            when (blendMode) {
                MaterialBlurBlendMode.Overlay -> MaterialBlendMode.Overlay
                MaterialBlurBlendMode.ColorDodge -> MaterialBlendMode.ColorDodge
                MaterialBlurBlendMode.GlowOverlay -> MaterialBlendMode.GlowOverlay
                MaterialBlurBlendMode.GlowColorDodge -> MaterialBlendMode.GlowColorDodge
            },
    )

private fun MaterialBackdropSpec.toViewBlurStyle(): ViewBlurStyle =
    ViewBlurStyle(
        blurRadiusPx = blurRadiusPx,
        layer1 = layer1,
        mode1 = mode1,
        layer2 = layer2,
        mode2 = mode2,
    )
