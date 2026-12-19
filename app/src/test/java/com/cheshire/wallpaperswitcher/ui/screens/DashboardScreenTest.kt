package com.cheshire.wallpaperswitcher.ui.screens

import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.cheshire.wallpaperswitcher.testutil.ViewModelFixture
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DashboardScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var fixture: ViewModelFixture

    @Before
    fun setup() {
        fixture = ViewModelFixture("test_datastore_dashboard", replaceMain = false)
    }

    @After
    fun tearDown() = fixture.close()

    private fun show(isEngineEnabled: Boolean) {
        fixture.pickFolder(listOf("a.jpg"))
        runTest { fixture.repository.updateCurrentWallpaper(Uri.parse("content://test/a.jpg"), "a.jpg") }
        val viewModel = fixture.newViewModel().also { fixture.waitTasks() }
        composeRule.setContent {
            MaterialTheme {
                DashboardScreen(
                    viewModel = viewModel,
                    isEngineEnabled = isEngineEnabled,
                    onSelectFolder = {},
                    onEnableEngine = {},
                )
            }
        }
    }

    @Test
    fun `with the engine off, Next is greyed out and the card offers to turn it on`() {
        show(isEngineEnabled = false)

        composeRule.onNodeWithText("Next").assertIsNotEnabled()
        composeRule.onNodeWithText("Enable Engine Now").assertExists()
    }

    @Test
    fun `with the engine on, Next works and there's no card`() {
        show(isEngineEnabled = true)

        composeRule.onNodeWithText("Next").assertIsEnabled()
        composeRule.onNodeWithText("Enable Engine Now").assertDoesNotExist()
        composeRule.onNodeWithText("a.jpg").assertExists()
    }
}
