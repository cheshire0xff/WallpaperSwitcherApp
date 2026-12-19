package com.cheshire.wallpaperswitcher.ui.screens

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The scroll thumb's sums, checked against a real grid. */
@RunWith(RobolectricTestRunner::class)
class GridScrollbarTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var state: LazyGridState

    private fun grid(
        count: Int,
        padding: Int,
        spacing: Int,
    ) {
        composeRule.setContent {
            state = rememberLazyGridState()
            LazyVerticalGrid(
                state = state,
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(padding.dp),
                verticalArrangement = Arrangement.spacedBy(spacing.dp),
            ) {
                items((0 until count).toList()) { Box(Modifier.aspectRatio(0.6f)) }
            }
        }
    }

    private fun details() = composeRule.runOnIdle { calculateLayoutDetails(state.layoutInfo)!! }

    private fun scroll(action: suspend LazyGridState.() -> Unit) {
        composeRule.runOnIdle { runBlocking { state.action() } }
        composeRule.waitForIdle()
    }

    /** The thumb follows the grid from top to bottom, and dragging it to the bottom shows the last row. */
    private fun checkScrollbar(
        count: Int,
        padding: Int,
        spacing: Int,
    ) {
        grid(count, padding, spacing)
        assertEquals(0f, details().getCurrentPosition().ratio)

        scroll { scrollBy(500f) }
        assertEquals(500, details().getCurrentPosition().px)

        scroll { scrollToItem(count - 1) }
        val atEnd = details()
        assertFalse(state.canScrollForward)
        assertEquals(atEnd.maxScrollPositionPx, atEnd.getCurrentPosition().px)

        scroll { scrollToItem(0) }
        val target = details().calcPositionInGrid(1f)
        scroll { scrollToItem(target.itemIndex, target.itemOffset) }
        assertFalse(state.canScrollForward)
    }

    @Test
    fun `a part-filled last row is reached`() = checkScrollbar(count = 31, padding = 4, spacing = 4)

    @Test
    fun `a full last row is reached`() = checkScrollbar(count = 30, padding = 4, spacing = 4)

    @Test
    fun `the gap between rows can differ from the padding`() = checkScrollbar(count = 31, padding = 12, spacing = 2)

    @Test
    fun `a grid without padding`() = checkScrollbar(count = 31, padding = 0, spacing = 10)
}
