package com.cheshire.wallpaperswitcher.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Build
import android.provider.Settings
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "LauncherScrolling"

/** Xiaomi's launcher reports scrolling to wallpapers only while this secure setting is 1. See docs/xiaomi.md. */
internal const val SCROLL_SETTING = "pref_key_wallpaper_screen_scrolled_span"

// Lets Xiaomi's wallpaper app finish its own writes first, and keeps the two from racing each other.
private const val TURN_ON_DELAY_MS = 1000L

// If something keeps turning the setting off again, give up after this many tries instead of writing forever.
internal const val MAX_TRIES = 5

// The setting has to stay on this long for the tries to start again from zero.
private const val SETTLED_MS = 60_000L

enum class ScrollingStatus {
    OFF,
    ON,

    /** On, and we have the permission to turn it back on. */
    KEPT_ON,
}

/** The setting that makes a Xiaomi phone's launcher report scrolling, without which wide images don't pan. */
@Singleton
class LauncherScrolling
    @Inject
    constructor(
        @param:ApplicationContext
        private val context: Context,
        private val shizuku: ShizukuGrant,
    ) {
        private val isXiaomi = Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true)

        /** Null on phones that don't have the setting. */
        fun status(): ScrollingStatus? =
            when {
                !isXiaomi -> null
                !isOn() -> ScrollingStatus.OFF
                canWrite() -> ScrollingStatus.KEPT_ON
                else -> ScrollingStatus.ON
            }

        /** Turns the setting on, first getting the permission for it through Shizuku if we don't have it yet. */
        suspend fun turnOn(): GrantResult {
            if (!canWrite()) {
                val result = shizuku.grant(context.packageName, Manifest.permission.WRITE_SECURE_SETTINGS)
                if (result != GrantResult.GRANTED) return result
            }
            return if (write()) GrantResult.GRANTED else GrantResult.FAILED
        }

        /**
         * Turns the setting back on whenever something turns it off, as Xiaomi's wallpaper app can after a restart or
         * when a wallpaper is set. Does nothing until [turnOn] has got the permission, and gives up after [MAX_TRIES]
         * tries if the setting won't stay on. Runs until it's cancelled.
         */
        suspend fun keepOn() {
            if (!isXiaomi) return
            var tries = 0
            // Each change cancels the delay that the one before it started.
            settingChanges().collectLatest {
                if (isOn()) {
                    delay(SETTLED_MS)
                    tries = 0
                } else if (tries < MAX_TRIES) {
                    delay(TURN_ON_DELAY_MS)
                    if (canWrite()) {
                        tries++
                        write()
                    }
                }
            }
        }

        private fun canWrite(): Boolean =
            context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

        private fun isOn(): Boolean =
            try {
                Settings.Secure.getInt(context.contentResolver, SCROLL_SETTING, 0) == 1
            } catch (e: SecurityException) {
                Log.e(TAG, "Can't read the setting", e)
                false
            }

        private fun write(): Boolean =
            try {
                Settings.Secure.putInt(context.contentResolver, SCROLL_SETTING, 1)
            } catch (e: SecurityException) {
                Log.e(TAG, "Can't change the setting", e)
                false
            }

        /** Emits once at the start, then on every change. */
        private fun settingChanges(): Flow<Unit> =
            callbackFlow {
                val observer =
                    object : ContentObserver(null) {
                        override fun onChange(selfChange: Boolean) {
                            trySend(Unit)
                        }
                    }
                context.contentResolver.registerContentObserver(
                    Settings.Secure.getUriFor(SCROLL_SETTING),
                    false,
                    observer,
                )
                send(Unit)
                awaitClose { context.contentResolver.unregisterContentObserver(observer) }
            }.conflate()
    }
