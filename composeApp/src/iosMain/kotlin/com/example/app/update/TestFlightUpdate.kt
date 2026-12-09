package com.example.app.update

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.app.HostWords
import cx.m42.superizer.kit.ConfirmDialog
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import platform.Foundation.NSBundle
import platform.Foundation.NSDate
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.Foundation.NSUserDefaults
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * «Вышла новая сборка» for the iOS app installed from TestFlight.
 *
 * TestFlight has no API an app may ask without a key, so the build numbers come from where the
 * Android ones do: `.github/workflows/ios-testflight.yml` tags a GitHub release `ios-<build>` for
 * every build it uploads (the `CFBundleVersion` TestFlight got). At start and on coming back to the
 * front (at most every [CHECK_INTERVAL_S]) the app reads this public repository's releases; a newer
 * `ios-` build than its own, published at least [PROCESSING_S] ago (Apple's processing, before
 * which TestFlight does not show it yet), is offered — «Открыть TestFlight», where it is installed.
 * «Later» stops offering that build; the next one is offered again.
 *
 * Only in a TestFlight install (the receipt is a sandbox one): a build run from Xcode carries any
 * number, and one from the App Store is updated by the App Store.
 */
object TestFlightUpdate {
    private const val RELEASES = "https://api.github.com/repos/agentiz-oss/mobile-client/releases?per_page=30"
    private const val TAG_PREFIX = "ios-"
    private const val CHECK_INTERVAL_S = 6 * 60 * 60
    private const val PROCESSING_S = 30 * 60
    private const val DECLINED = "testflightDeclinedBuild"

    private val scope = MainScope()
    private val json = Json { ignoreUnknownKeys = true }
    private var started = false
    private var lastChecked = 0.0
    private var checking = false

    /** The build to offer, or null. */
    private var offered: Int? by mutableStateOf(null)

    /** From TestFlight: its receipt is the sandbox one (`sandboxReceipt`), an App Store one is `receipt`. */
    private val fromTestFlight: Boolean
        get() = NSBundle.mainBundle.appStoreReceiptURL?.lastPathComponent == "sandboxReceipt"

    private val installedBuild: Int
        get() = (NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleVersion") as? String)?.toIntOrNull() ?: 0

    /** At the app's start: checks now, and again whenever it comes back to the front, every few hours. */
    fun start() {
        if (started || !fromTestFlight) return
        started = true
        check()
        NSNotificationCenter.defaultCenter.addObserverForName(
            UIApplicationWillEnterForegroundNotification, null, NSOperationQueue.mainQueue,
        ) { _ -> if (now() - lastChecked > CHECK_INTERVAL_S) check() }
    }

    private fun check() {
        if (checking) return
        checking = true
        scope.launch {
            val newest = runCatching { newestBuild(fetch()) }.getOrNull()
            checking = false
            lastChecked = now()
            val installed = installedBuild
            if (newest != null && installed > 0 && newest > installed &&
                NSUserDefaults.standardUserDefaults.integerForKey(DECLINED).toInt() != newest
            ) offered = newest
        }
    }

    private suspend fun fetch(): String = HttpClient().use { client ->
        client.get(RELEASES) { header("Accept", "application/vnd.github+json") }.bodyAsText()
    }

    /** The highest `ios-<build>` among published releases old enough for TestFlight to show it. */
    @OptIn(ExperimentalTime::class)
    private fun newestBuild(body: String): Int? =
        ((json.parseToJsonElement(body) as? JsonArray) ?: JsonArray(emptyList()))
            .mapNotNull { it as? JsonObject }
            .filter { (it["draft"] as? JsonPrimitive)?.booleanOrNull != true }
            .filter { release ->
                val published = (release["published_at"] as? JsonPrimitive)?.content ?: return@filter false
                val at = runCatching { Instant.parse(published).epochSeconds }.getOrNull() ?: return@filter false
                now() - at >= PROCESSING_S
            }
            .mapNotNull { (it["tag_name"] as? JsonPrimitive)?.content?.takeIf { tag -> tag.startsWith(TAG_PREFIX) } }
            .mapNotNull { it.removePrefix(TAG_PREFIX).toIntOrNull()?.takeIf { build -> build > 0 } }
            .maxOrNull()

    private fun now(): Double = NSDate().timeIntervalSince1970

    private fun later(build: Int) {
        NSUserDefaults.standardUserDefaults.setInteger(build.toLong(), DECLINED)
        offered = null
    }

    /** TestFlight itself, on its list of apps with the new build; its App Store page if it is not installed. */
    private fun openTestFlight() {
        offered = null
        val app = UIApplication.sharedApplication
        val testflight = NSURL.URLWithString("itms-beta://") ?: return
        app.openURL(testflight, options = emptyMap<Any?, Any>()) { opened ->
            if (!opened) NSURL.URLWithString(TESTFLIGHT_IN_APP_STORE)?.let { app.openURL(it, options = emptyMap<Any?, Any>(), completionHandler = null) }
        }
    }

    private const val TESTFLIGHT_IN_APP_STORE = "https://apps.apple.com/app/testflight/id899247664"

    /** Above every screen (see `App`'s overlay). */
    @Composable
    fun Overlay() {
        val build = offered ?: return
        val words = HostWords.current
        ConfirmDialog(
            title = words.newBuildTitle,
            text = words.newBuildText(build),
            confirm = words.openTestFlight,
            cancel = words.later,
            onConfirm = ::openTestFlight,
            onDismiss = { later(build) },
        )
    }
}
