package com.example.app.update

import android.app.Activity
import android.content.Context
import androidx.compose.runtime.Composable
import com.example.app.BuildInfo
import cx.m42.superizer.HostSection
import cx.m42.superizer.updates.AndroidAppUpdates
import cx.m42.superizer.updates.GithubReleases
import cx.m42.superizer.updates.UpdateOverlay
import cx.m42.superizer.updates.UpdatesSection

/**
 * The `github` build updates itself from this repository's releases, tagged `android-<versionCode>`
 * by `.github/workflows/android-play.yml` in the same run that uploads that versionCode to Play.
 */
fun createSelfUpdate(context: Context): SelfUpdate? = GithubSelfUpdate(AndroidAppUpdates.get(context, RELEASES))

private val RELEASES = GithubReleases("agentiz-oss/mobile-client", tagPrefix = "android-")

private class GithubSelfUpdate(private val updates: AndroidAppUpdates) : SelfUpdate {
    /** The library checks every few hours; a start of the app checks whatever the time since the last one. */
    private var checkedThisProcess = false

    override val section: HostSection = UpdatesSection(updates, versionLabel = BuildInfo.label)

    @Composable
    override fun Overlay(langTag: String) = UpdateOverlay(updates, langTag)

    override fun onForeground(activity: Activity) {
        updates.onForeground()
        if (!checkedThisProcess) {
            checkedThisProcess = true
            // A no-op when onForeground has just started one (or a download is under way).
            updates.check(manual = false)
        }
    }
}
