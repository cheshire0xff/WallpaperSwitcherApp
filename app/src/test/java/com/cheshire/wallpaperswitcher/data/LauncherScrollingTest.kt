package com.cheshire.wallpaperswitcher.data

import android.Manifest
import android.app.Application
import android.database.ContentObserver
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowBuild

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class LauncherScrollingTest {
    private val context: Application = ApplicationProvider.getApplicationContext()

    private var setting: Int
        get() = Settings.Secure.getInt(context.contentResolver, SCROLL_SETTING, -1)
        set(value) {
            Settings.Secure.putInt(context.contentResolver, SCROLL_SETTING, value)
            context.contentResolver.notifyChange(Settings.Secure.getUriFor(SCROLL_SETTING), null)
        }

    @Before
    fun setup() {
        ShadowBuild.setManufacturer("Xiaomi")
        setting = 0
    }

    private fun newScrolling() = LauncherScrolling(context, ShizukuGrant(Dispatchers.Unconfined))

    private fun grantPermission() = shadowOf(context).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)

    @Test
    fun `status follows the setting and the permission`() {
        val scrolling = newScrolling()
        assertEquals(ScrollingStatus.OFF, scrolling.status())
        setting = 1
        assertEquals(ScrollingStatus.ON, scrolling.status())
        grantPermission()
        assertEquals(ScrollingStatus.KEPT_ON, scrolling.status())
    }

    @Test
    fun `other phones have no status and their settings stay alone`() =
        runTest {
            ShadowBuild.setManufacturer("Google")
            grantPermission()
            val scrolling = newScrolling()
            assertNull(scrolling.status())
            scrolling.keepOn()
            assertEquals(0, setting)
        }

    @Test
    fun `turning on needs Shizuku only without the permission`() =
        runTest {
            val scrolling = newScrolling()
            assertEquals(GrantResult.NOT_RUNNING, scrolling.turnOn())
            assertEquals(0, setting)
            grantPermission()
            assertEquals(GrantResult.GRANTED, scrolling.turnOn())
            assertEquals(1, setting)
        }

    @Test
    fun `keepOn turns the setting back on every time it goes off`() =
        runTest {
            grantPermission()
            val job = launch { newScrolling().keepOn() }
            advanceUntilIdle()
            assertEquals(1, setting)
            setting = 0
            advanceUntilIdle()
            assertEquals(1, setting)
            job.cancel()
        }

    @Test
    fun `keepOn gives up when something turns the setting off every time`() =
        runTest {
            grantPermission()
            var turnedOn = 0
            val opponent =
                object : ContentObserver(null) {
                    override fun onChange(selfChange: Boolean) {
                        if (setting == 1) {
                            turnedOn++
                            setting = 0
                        }
                    }
                }
            context.contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(SCROLL_SETTING),
                false,
                opponent,
            )
            val job = launch { newScrolling().keepOn() }
            advanceUntilIdle()
            assertEquals(MAX_TRIES, turnedOn)
            assertEquals(0, setting)
            job.cancel()
        }

    @Test
    fun `keepOn leaves the setting alone without the permission`() =
        runTest {
            val job = launch { newScrolling().keepOn() }
            advanceUntilIdle()
            assertEquals(0, setting)
            job.cancel()
        }
}
