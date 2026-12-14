package com.example.app

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import com.example.app.data.initLocalCache
import com.example.app.data.initSessionStorage
import com.example.app.platform.initHaptics
import com.example.app.push.Push
import com.example.app.push.DownloadService
import com.example.app.push.attachPushHost
import com.example.app.push.routeFromIntent
import com.example.app.update.SelfUpdate
import com.example.app.update.createSelfUpdate
import cx.m42.superizer.host.platform.AndroidHost
import cx.m42.superizer.host.storage.initPrefs

/**
 * Agentiz on Android: one activity drawing the host. A `FragmentActivity`, as RestoApp touch: the
 * shell's lock is the system's `BiometricPrompt`, which can only be shown from one.
 */
class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Before super.onCreate, where the window is first laid out: the shell pads for the safe
        // area itself, this only picks the bars' glyphs.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // Before the first composition: the host reads the stored session and Superizer its
        // preferences as they are built.
        initSessionStorage(this)
        initLocalCache(this)
        initHaptics(this)
        initPrefs(this)
        AndroidHost.init(this)
        // The permission launcher may only be registered while the activity is being created.
        attachPushHost(this)
        DownloadService.install(this)
        // A cold start from a tapped notification arrives as extras on the launch intent; parked
        // before the first composition, the host turns it into a link once a session is there.
        Push.deliverRoute(routeFromIntent(intent))
        deliverLink(intent)
        // The update check of this build type: GitHub Releases (`github`), Google Play (`release`), none (`debug`).
        val updates = Holder.updates(applicationContext)
        val host = Holder.host(applicationContext)
        setContent {
            App(host, overlay = updates?.let { update -> { langTag -> update.Overlay(langTag) } })
        }
    }

    override fun onResume() {
        super.onResume()
        Holder.updates(applicationContext)?.onForeground(this)
    }

    /** The app was already running: a tap or a link re-delivers through a new intent. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        Push.deliverRoute(routeFromIntent(intent))
        deliverLink(intent)
    }

    private fun deliverLink(intent: Intent?) {
        val link = intent?.data?.toString() ?: return
        if (link.startsWith("$SCHEME://")) Holder.host(applicationContext).deliverLink(link)
    }

    /** One host per process, not per activity: a rotation must not sign in again or rebuild every app. */
    private object Holder {
        private var host: AgentizAppHost? = null
        private var updates: SelfUpdate? = null
        private var updatesResolved = false

        fun updates(app: Context): SelfUpdate? {
            if (!updatesResolved) {
                updates = createSelfUpdate(app)
                updatesResolved = true
            }
            return updates
        }

        fun host(app: Context): AgentizAppHost = host ?: AgentizAppHost(
            debug = BuildConfig.DEBUG,
            platformSections = listOfNotNull(updates(app)?.section),
        ).also { host = it }
    }
}
