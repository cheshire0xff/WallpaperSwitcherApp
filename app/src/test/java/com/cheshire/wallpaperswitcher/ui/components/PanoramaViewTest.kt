package com.cheshire.wallpaperswitcher.ui.components

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PanoramaViewTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `a swipe on an image too narrow to pan isn't a tap`() {
        var taps = 0
        composeRule.setContent {
            PanoramaView(
                uri = null,
                aspect = 0.5f,
                isFlipped = false,
                modifier = Modifier.fillMaxSize().testTag("image"),
                onTap = { taps++ },
            )
        }

        composeRule.onNodeWithTag("image").performTouchInput { swipeLeft() }
        assertEquals(0, taps)
        composeRule.onNodeWithTag("image").performClick()
        assertEquals(1, taps)
    }
}
