package com.cheshire.wallpaperswitcher.data

import android.content.pm.PackageManager
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku
import javax.inject.Inject
import kotlin.coroutines.resume

private const val TAG = "ShizukuGrant"
private const val REQUEST_CODE = 1

enum class GrantResult {
    GRANTED,

    /** Shizuku isn't installed, or isn't started. */
    NOT_RUNNING,

    /** The user didn't let us use Shizuku. */
    DENIED,

    /** The system refused, as Xiaomi phones do without "USB debugging (Security settings)". */
    REFUSED,

    /** Anything else, such as Shizuku stopping half way. */
    FAILED,
}

/** Grants our app a permission that only adb can grant, through Shizuku, which runs commands as adb on the phone. */
class ShizukuGrant
    @Inject
    constructor(
        private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ) {
        suspend fun grant(
            packageName: String,
            permission: String,
        ): GrantResult =
            try {
                when {
                    !Shizuku.pingBinder() -> GrantResult.NOT_RUNNING
                    !askAccess() -> GrantResult.DENIED
                    pmGrant(packageName, permission) -> GrantResult.GRANTED
                    else -> GrantResult.REFUSED
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Shizuku failed", e)
                GrantResult.FAILED
            }

        /** Shows Shizuku's own dialog the first time. True if we may use Shizuku. */
        private suspend fun askAccess(): Boolean {
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) return true
            // Here it means "denied, and don't ask again".
            if (Shizuku.shouldShowRequestPermissionRationale()) return false
            return suspendCancellableCoroutine { continuation ->
                val listener =
                    object : Shizuku.OnRequestPermissionResultListener {
                        override fun onRequestPermissionResult(
                            requestCode: Int,
                            grantResult: Int,
                        ) {
                            if (requestCode != REQUEST_CODE) return
                            Shizuku.removeRequestPermissionResultListener(this)
                            continuation.resume(grantResult == PackageManager.PERMISSION_GRANTED)
                        }
                    }
                Shizuku.addRequestPermissionResultListener(listener)
                continuation.invokeOnCancellation { Shizuku.removeRequestPermissionResultListener(listener) }
                Shizuku.requestPermission(REQUEST_CODE)
            }
        }

        private suspend fun pmGrant(
            packageName: String,
            permission: String,
        ): Boolean =
            withContext(ioDispatcher) {
                // Shizuku.newProcess is private, and its replacement (a UserService) is a lot for one command.
                val service = IShizukuService.Stub.asInterface(Shizuku.getBinder())
                val exitCode = service.newProcess(arrayOf("pm", "grant", packageName, permission), null, null).waitFor()
                if (exitCode != 0) Log.e(TAG, "pm grant $permission exited with $exitCode")
                exitCode == 0
            }
    }
