package com.example.app.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.example.app.i18n.AppLocale
import com.example.app.i18n.strings
import com.google.firebase.messaging.FirebaseMessaging

/**
 * Android's half of push: the notification channel, the runtime permission, the FCM token, and
 * reading a tapped notification back off the intent that launched the activity.
 *
 * Everything here tolerates Firebase being absent. A build without `google-services.json` has no
 * `FirebaseApp` to initialise, and the calls below then throw — which must leave an app that still
 * works, only without notifications, rather than one that cannot start.
 */

/** Must match `android.notification.channelId` in the server's FCM payload, or O+ drops the push. */
const val INTERACTIONS_CHANNEL_ID = "agentiz-interactions"

/** Reviews, held diffs, failed pushes — actionable, but not a parked agent. */
const val ACTIONS_CHANNEL_ID = "agentiz-actions"

/** Failed runs. Their own channel so "уведомляй только о падениях" is one OS toggle away. */
const val FAILURES_CHANNEL_ID = "agentiz-failures"

/** Progress of the «Скачать» button's downloads — the foreground service's notification. */
const val DOWNLOADS_CHANNEL_ID = "agentiz-downloads"

/** Successes and other quiet news — low importance, the server sends these silent by default. */
const val RESULTS_CHANNEL_ID = "agentiz-results"

private var permissionRequest: (() -> Unit)? = null

/**
 * Wires the activity into push. Called from `onCreate`, before the first composition: the
 * permission launcher has to be registered while the activity is still being created, and the
 * channels have to exist before any notification can be shown against them.
 */
fun attachPushHost(activity: ComponentActivity) {
    createNotificationChannels(activity)
    val launcher = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // Denied is a normal answer, not an error: the questions screen and its badge still work,
        // they just stop announcing themselves.
        if (granted) fetchFcmToken()
    }
    permissionRequest = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            fetchFcmToken()
        }
    }
}

/**
 * One channel per kind of news, matching the server's `androidChannel` catalogue
 * (`app-agentiz/lib/notifications/activityTypes.ts`). The OS settings then double as a free coarse
 * filter — muting "Результаты" on the phone needs no server round trip.
 */
fun createNotificationChannels(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    // A channel's name and description are written into the OS and outlive this process, so they
    // have to be in the reader's language even when nothing of the app is on screen — this runs
    // from a background push as well as from the activity. Idempotent, and re-creating a channel
    // with the same id is how a name is corrected once the language is known.
    AppLocale.start()
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    manager.createNotificationChannel(
        NotificationChannel(
            INTERACTIONS_CHANNEL_ID,
            strings.pushChannelQuestions,
            // High: a question holds its whole pipeline run until someone answers it.
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = strings.pushChannelQuestionsHint
        },
    )
    manager.createNotificationChannel(
        NotificationChannel(
            ACTIONS_CHANNEL_ID,
            strings.pushChannelActionable,
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = strings.pushChannelActionableHint
        },
    )
    manager.createNotificationChannel(
        NotificationChannel(
            FAILURES_CHANNEL_ID,
            strings.pushChannelFailures,
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = strings.pushChannelFailuresHint
        },
    )
    manager.createNotificationChannel(
        NotificationChannel(
            RESULTS_CHANNEL_ID,
            strings.pushChannelResults,
            // Low: the server sends successes silent on purpose; the channel matches.
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = strings.pushChannelResultsHint
        },
    )
    manager.createNotificationChannel(
        NotificationChannel(DOWNLOADS_CHANNEL_ID, strings.pushChannelDownloads, NotificationManager.IMPORTANCE_LOW),
    )
}

private fun fetchFcmToken() {
    runCatching {
        FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
            Push.deliverToken(token, "android")
        }
    }.onFailure {
        println("[push] FCM token unavailable: ${it.message}")
    }
}

actual fun ensurePushRegistration() {
    permissionRequest?.invoke() ?: fetchFcmToken()
}

/**
 * Reads the `data` payload FCM put on the launch intent when a notification was tapped. Extras are
 * `Any?`-typed and full of Android's own keys, so only string values are considered.
 */
fun routeFromIntent(intent: Intent?): Map<String, String> {
    val extras = intent?.extras ?: return emptyMap()
    return buildMap {
        for (key in extras.keySet()) {
            val value = extras.getString(key) ?: continue
            put(key, value)
        }
    }
}

/** Android has no app-owned badge: the launcher derives one from the notifications themselves. */
actual fun setAppBadge(count: Int) = Unit
