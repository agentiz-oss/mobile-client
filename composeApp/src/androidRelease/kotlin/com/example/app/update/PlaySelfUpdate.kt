package com.example.app.update

import android.app.Activity
import android.content.Context
import androidx.compose.runtime.Composable
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.UpdateAvailability

/**
 * The Play bundle asks Google Play whether a newer build is out (Play Core in-app updates) and lets
 * Play offer it — Play's own screen with «Обновить», which downloads and restarts the app. The only
 * route Play allows an app it distributes; the GitHub self-update is not in this build type.
 *
 * At every start of the app and then at most every [CHECK_INTERVAL_MS]. A build the person turned
 * down is not offered again automatically — the next one is; Play's own page still has it.
 * An install that did not come from Play (sideloaded, internal sharing) is told «nothing available»
 * by Play, or fails the check — both mean silence.
 */
fun createSelfUpdate(context: Context): SelfUpdate? = PlaySelfUpdate(context)

private class PlaySelfUpdate(context: Context) : SelfUpdate {
    private val manager: AppUpdateManager = AppUpdateManagerFactory.create(context)
    private val preferences = context.getSharedPreferences("play-update", 0)
    private var lastChecked = 0L
    private var offering = false

    override val section = null

    @Composable
    override fun Overlay(langTag: String) = Unit

    override fun onForeground(activity: Activity) {
        if (offering) return
        val now = System.currentTimeMillis()
        val periodic = lastChecked != 0L && now - lastChecked < CHECK_INTERVAL_MS
        manager.appUpdateInfo.addOnSuccessListener { info ->
            if (activity.isFinishing || activity.isDestroyed) return@addOnSuccessListener
            val availability = info.updateAvailability()
            // An update started from here and left (the app was put away mid-download): Play
            // expects the flow to be resumed, or the app stays on the old build half-updated.
            val resume = availability == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS
            if (!resume) {
                if (periodic) return@addOnSuccessListener
                lastChecked = now
                if (availability != UpdateAvailability.UPDATE_AVAILABLE) return@addOnSuccessListener
                if (preferences.getInt(DECLINED, 0) == info.availableVersionCode()) return@addOnSuccessListener
            }
            // Immediate only: Play's screen downloads, installs and restarts. A flexible one would
            // need a «restart to finish» of our own, and is left half-done without it.
            if (!info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)) return@addOnSuccessListener
            offering = true
            runCatching {
                manager.startUpdateFlow(info, activity, AppUpdateOptions.defaultOptions(AppUpdateType.IMMEDIATE))
                    .addOnSuccessListener { result ->
                        offering = false
                        if (result == Activity.RESULT_CANCELED) preferences.edit().putInt(DECLINED, info.availableVersionCode()).apply()
                    }
                    .addOnFailureListener { offering = false }
            }.onFailure { offering = false }
        }
    }

    private companion object {
        const val DECLINED = "declinedVersionCode"
        const val CHECK_INTERVAL_MS = 6L * 60 * 60 * 1000
    }
}
