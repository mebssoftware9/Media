package com.media.app

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability

// ============================================================================
//  UPDATES - Google Play's in-app updates
//
//  When Play has a newer Hopsody, the game says so at start. An ordinary
//  release is a flexible update: it downloads while the player plays, and
//  the menus offer a restart once it is in. A release marked urgent in Play
//  (in-app update priority 4 or 5) is an immediate update: Play's own screen
//  takes over until it is installed. The player is asked about an ordinary
//  release at most once every three days.
//
//  Only an app installed from Play gets updates this way; anywhere else
//  (a sideloaded APK, the emulator) the check fails quietly and nothing shows.
// ============================================================================

class Updates(private val activity: ComponentActivity) {
    private val prefs = activity.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val manager: AppUpdateManager? = runCatching { AppUpdateManagerFactory.create(activity) }.getOrNull()
    private val launcher: ActivityResultLauncher<IntentSenderRequest> =
        activity.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { }

    /** A flexible update has downloaded: the menus offer to restart into it. */
    var ready by mutableStateOf(false)
        private set

    private val listener = InstallStateUpdatedListener { s ->
        if (s.installStatus() == InstallStatus.DOWNLOADED) ready = true
    }
    private var listening = false

    /** At start: is there a newer version? Ask for it, flexibly or at once. */
    fun check() {
        val m = manager ?: return
        m.appUpdateInfo.addOnSuccessListener { info ->
            if (info.installStatus() == InstallStatus.DOWNLOADED) { ready = true; return@addOnSuccessListener }
            if (info.updateAvailability() != UpdateAvailability.UPDATE_AVAILABLE) return@addOnSuccessListener
            when {
                urgent(info) -> start(m, info, AppUpdateType.IMMEDIATE)
                info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE) && askAgain(info) -> {
                    prefs.edit().putInt("askedFor", info.availableVersionCode()).putLong("askedAt", System.currentTimeMillis()).apply()
                    if (!listening) { m.registerListener(listener); listening = true }
                    start(m, info, AppUpdateType.FLEXIBLE)
                }
            }
        }
    }

    /** Back in the game: a finished download offers its restart; an urgent update left half-way goes on. */
    fun resume() {
        val m = manager ?: return
        m.appUpdateInfo.addOnSuccessListener { info ->
            if (info.installStatus() == InstallStatus.DOWNLOADED) ready = true
            else if (info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS && urgent(info)) {
                start(m, info, AppUpdateType.IMMEDIATE)
            }
        }
    }

    /** Installs the downloaded update: the game closes and opens again in the new version. */
    fun restart() {
        manager?.completeUpdate()
    }

    fun close() {
        if (listening) manager?.unregisterListener(listener)
        listening = false
    }

    private fun urgent(info: AppUpdateInfo) = info.updatePriority() >= 4 && info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)

    /** An ordinary update is offered once for each new version, then again after three days. */
    private fun askAgain(info: AppUpdateInfo): Boolean {
        if (prefs.getInt("askedFor", -1) != info.availableVersionCode()) return true
        return System.currentTimeMillis() - prefs.getLong("askedAt", 0L) > 3 * 86_400_000L
    }

    private fun start(m: AppUpdateManager, info: AppUpdateInfo, type: Int) {
        runCatching { m.startUpdateFlowForResult(info, launcher, AppUpdateOptions.newBuilder(type).build()) }
    }
}
