package com.damn.aisuper.host

import androidx.compose.ui.unit.IntRect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SplitPanesTest {
    private fun split(width: Int, height: Int, isWide: Boolean, vararg folds: WindowFold) =
        splitPanes(width, height, isWide, folds.toList(), density = 1f)

    private fun vertical(left: Int, right: Int, height: Int, separating: Boolean = false) =
        WindowFold(IntRect(left, 0, right, height), isVertical = true, isSeparating = separating)

    private fun horizontal(y: Int, width: Int, separating: Boolean) =
        WindowFold(IntRect(0, y, width, y), isVertical = false, isSeparating = separating)

    @Test
    fun phoneIsNotSplit() = assertNull(split(850, 390, isWide = false))

    @Test
    fun tabletGivesTheAppletMoreRoom() {
        assertEquals(Panes(IntRect(0, 0, 800, 800), IntRect(801, 0, 1280, 800)), split(1280, 800, isWide = true))
        assertEquals(480, split(800, 1280, isWide = true)?.main?.width)
    }

    @Test
    fun panesMeetAtTheFold() {
        assertEquals(Panes(IntRect(0, 0, 420, 700), IntRect(421, 0, 840, 700)), split(840, 700, true, vertical(420, 420, 700)))
        // a hinge that hides content belongs to neither pane
        assertEquals(Panes(IntRect(0, 0, 400, 700), IntRect(440, 0, 840, 700)), split(840, 700, true, vertical(400, 440, 700, true)))
    }

    @Test
    fun horizontalFoldStacksOnlyWhenHalfOpen() {
        val stacked = split(840, 700, true, horizontal(350, 840, separating = true))
        assertEquals(Panes(IntRect(0, 0, 840, 350), IntRect(0, 351, 840, 700)), stacked)
        assertEquals(504, split(840, 700, true, horizontal(350, 840, separating = false))?.main?.width)
    }

    @Test
    fun foldTooCloseToTheEdgeIsIgnored() = assertNull(split(500, 700, false, vertical(100, 100, 700, true)))
}
