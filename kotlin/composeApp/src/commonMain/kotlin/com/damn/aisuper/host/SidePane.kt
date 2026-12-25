package com.damn.aisuper.host

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp

/** A fold in the window, in pixels. A fold with no width or height has [bounds] with equal edges. */
data class WindowFold(
    val bounds: IntRect,
    /** Runs from top to bottom, so it divides the window into left and right. */
    val isVertical: Boolean,
    /** Half open, or a hinge that hides content: nothing should cross it. */
    val isSeparating: Boolean
)

data class Panes(val main: IntRect, val side: IntRect) {
    val isStacked get() = side.top > 0
}

/**
 * Where the main and side panes go, or null when they do not fit next to each other.
 * Panes meet at the fold if there is one; a flat window is only split left and right.
 */
fun splitPanes(width: Int, height: Int, isWide: Boolean, folds: List<WindowFold>, density: Float): Panes? {
    fun px(dp: Int) = (dp * density).toInt()
    val gap = px(1)

    fun leftRight(left: Int, right: Int) =
        Panes(IntRect(0, 0, left, height), IntRect(maxOf(right, left + gap), 0, width, height))
            .takeIf { it.main.width >= px(280) && it.side.width >= px(280) }

    fun topBottom(top: Int, bottom: Int) =
        Panes(IntRect(0, 0, width, top), IntRect(0, maxOf(bottom, top + gap), width, height))
            .takeIf { it.main.height >= px(200) && it.side.height >= px(200) }

    // ponytail: uses the first fold that gives usable panes; give a tri-fold its own layout if one matters
    folds.sortedByDescending { it.isSeparating }.forEach { fold ->
        val panes = when {
            fold.isVertical -> leftRight(fold.bounds.left, fold.bounds.right)
            fold.isSeparating -> topBottom(fold.bounds.top, fold.bounds.bottom)
            else -> null
        }
        if (panes != null) return panes
    }
    if (!isWide) return null
    val left = width - (width * 2 / 5).coerceIn(px(320), px(480))
    return leftRight(left, left)
}

/**
 * Shows [side] next to [main] when [split] gives them room, and on top of it otherwise.
 * Both keep their state when the layout changes, because they never move in the composition.
 *
 * @wk-id side-pane-layout
 * @wk-tags kotlin, compose, foldable, tablet
 * @wk-categories ai-applet-editing
 */
@Composable
fun SidePaneLayout(
    split: (width: Int, height: Int, density: Float) -> Panes?,
    /** Null when there is nothing to show beside [main]. */
    side: (@Composable (isBeside: Boolean) -> Unit)?,
    main: @Composable () -> Unit
) {
    BoxWithConstraints(Modifier.background(Color(0xFFCAC4D0))) {
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val density = LocalDensity.current.density
        val panes = if (side == null) null else split(width, height, density)
        val stacked = panes?.isStacked == true
        // The edge where the panes meet is not a window edge, so its bars and cutouts belong to the other pane
        val mainInner = if (stacked) WindowInsetsSides.Bottom else WindowInsetsSides.Right
        val sideInner = if (stacked) WindowInsetsSides.Top else WindowInsetsSides.Left
        val none = WindowInsets(0.dp, 0.dp, 0.dp, 0.dp)
        val insets = WindowInsets.safeDrawing
        Layout(
            content = {
                Box(Modifier.consumeWindowInsets(if (panes == null) none else insets.only(mainInner))) { main() }
                Box(Modifier.consumeWindowInsets(if (panes == null) none else insets.only(sideInner))) {
                    side?.invoke(panes != null)
                }
            }
        ) { measurables, _ ->
            val full = IntRect(0, 0, width, height)
            val rects = listOf(panes?.main ?: full, if (side == null) IntRect.Zero else panes?.side ?: full)
            val placeables = measurables.mapIndexed { i, it -> it.measure(Constraints.fixed(rects[i].width, rects[i].height)) }
            layout(width, height) {
                placeables.forEachIndexed { i, it -> it.place(rects[i].left, rects[i].top) }
            }
        }
    }
}
