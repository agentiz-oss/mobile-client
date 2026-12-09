package com.example.app.update

import android.app.Activity
import androidx.compose.runtime.Composable
import cx.m42.superizer.HostSection

/**
 * What the activity needs of an update check, and nothing of how it is done. One per build type:
 *
 * - `github` (the APK on GitHub Releases) updates itself — Superizer's `cx.m42.superizer:updates`,
 *   a dependency of that build type **only**;
 * - `release` (the Play bundle) asks Google Play — Play Core's in-app updates, a dependency of
 *   `release` only. Play forbids an app it distributes to update itself by another route, so the
 *   GitHub updater and its permission never get there;
 * - `debug` answers [createSelfUpdate] with null.
 *
 * Either way the check runs at every start of the app (the first [onForeground] of the process),
 * and then periodically, and offers the new build.
 */
interface SelfUpdate {
    /** «Обновления» in Settings; null where the store has its own. */
    val section: HostSection?

    /** The offer and the progress, above every screen. */
    @Composable
    fun Overlay(langTag: String)

    /** The activity came to the front: the check at start, the periodic one, the return from a permission or a store screen. */
    fun onForeground(activity: Activity)
}
