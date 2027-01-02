package com.lookie.opluskey.ui.kit

import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import io.github.suqi8.coui.kmp.basic.SwipeActionItemState
import io.github.suqi8.coui.kmp.basic.rememberSwipeActionItemState
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.launch

/** 滑动动作的种类 —— 颜色与文案都从这一份派生，两页共用一套 token。 */
internal enum class SwipeActionKind {
    MoveUp,
    MoveDown,
    Delete,
}

/** 三个动作各自取 COUI 色板里的一档（与应用标题取色同一套 token，随主题与深浅走）。 */
@Composable
internal fun SwipeActionKind.color(): Color =
    when (this) {
        SwipeActionKind.MoveUp -> COUITheme.colorScheme.azure
        SwipeActionKind.MoveDown -> COUITheme.colorScheme.orange
        SwipeActionKind.Delete -> COUITheme.colorScheme.error
    }

/**
 * 让一组 `SwipeActionItem` 最多只展开一条，并在点展开行以外时收起。
 *
 * COUI 没有内置的互斥控制器：每行各自 `rememberSwipeActionItemState()`，滑开一行不会收起另一行。
 * 这里把每行的 state 与位置登记到列表级，另一行展开或点在外面时收掉已展开的行
 * （对应 `COUISlideView.shrink`）。
 */
internal class SingleOpenSwipe<ID : Any> {
    private val states = mutableMapOf<ID, SwipeActionItemState>()
    private val rows = mutableMapOf<ID, LayoutCoordinates>()
    private var openId: ID? = null
    private var root: LayoutCoordinates? = null

    @Composable
    fun stateFor(id: ID): SwipeActionItemState {
        //  行身份变了（比如下标复用）必须换新 state，别把上一行的删除/展开残影带过来。
        val state = key(id) { rememberSwipeActionItemState() }
        DisposableEffect(id, state) {
            states[id] = state
            onDispose {
                if (states[id] === state) states.remove(id)
                rows.remove(id)
            }
        }
        LaunchedEffect(state.isOpen) {
            if (state.isOpen) {
                openId = id
                states.forEach { (otherId, other) ->
                    if (otherId != id && other.isOpen) other.close()
                }
            } else if (openId == id) {
                openId = null
            }
        }
        return state
    }

    internal fun trackRow(
        id: ID,
        coordinates: LayoutCoordinates,
    ) {
        rows[id] = coordinates
    }

    internal fun trackRoot(coordinates: LayoutCoordinates) {
        root = coordinates
    }

    internal fun toWindow(point: Offset): Offset? = root?.localToWindow(point)

    /** 当前展开的那一行的 state 与窗口坐标范围。 */
    internal fun openEntry(): Pair<SwipeActionItemState, Rect?>? {
        val open = openId ?: return null
        val state = states[open] ?: return null
        return state to rows[open]?.boundsInWindow()
    }
}

/** 登记这一行的位置，供「点在外面收起」判断按下是否落在展开行内。 */
internal fun <ID : Any> Modifier.trackSwipeRow(
    swipe: SingleOpenSwipe<ID>,
    id: ID,
): Modifier = onGloballyPositioned { swipe.trackRow(id, it) }

/** 挂在列表根上：按下展开行以外的任何地方，收起已展开的菜单。 */
@Composable
internal fun <ID : Any> Modifier.dismissSwipeOnOutside(swipe: SingleOpenSwipe<ID>): Modifier {
    val scope = rememberCoroutineScope()
    return onGloballyPositioned { swipe.trackRoot(it) }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val down = awaitFirstDown(requireUnconsumed = false)
                val at = swipe.toWindow(down.position) ?: continue
                val (state, bounds) = swipe.openEntry() ?: continue
                if (bounds == null || !bounds.contains(at)) scope.launch { state.close() }
            }
        }
    }
}
