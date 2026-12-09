package com.example.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.app.data.HarnessSubscriptionDto
import com.example.app.data.HarnessWindowDto
import com.example.app.data.HomeSubscriptions
import com.example.app.data.Session
import com.example.app.format.formatRemaining
import com.example.app.format.formatTimestamp
import com.example.app.i18n.strings
import com.example.app.ui.rememberApi
import com.example.app.ui.rememberErrorText
import cx.m42.superizer.kit.Button
import cx.m42.superizer.kit.ButtonSize
import cx.m42.superizer.kit.ButtonVariant
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.Meter
import cx.m42.superizer.kit.Panel
import cx.m42.superizer.kit.Separator
import com.example.app.ui.SkeletonRows
import cx.m42.superizer.kit.StatusBadge
import cx.m42.superizer.kit.Text
import cx.m42.superizer.kit.TextVariant
import cx.m42.superizer.kit.Tone
import cx.m42.superizer.kit.color
import cx.m42.superizer.kit.kitClickable
import cx.m42.superizer.kit.textColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Workers report usage every 120 s; Home re-reads at that pace, and only while it is on screen. */
private const val HOME_LIMITS_POLL_MS = 60_000L

/**
 * Home's limits widget: the subscriptions pinned on this device from «Воркеры» («На главную»),
 * each with what is *left* of every window and when it renews — the question a person opens the
 * app with is «хватит ли на задачу», so the number is always the remaining share, whichever way
 * the provider's own console states it. Nothing pinned, nothing shown: Home does not grow a panel
 * nobody asked for. A tap opens the workers screen, where the full picture and the pin live.
 */
@Composable
internal fun HomeLimitsPanel(session: Session, openWorkers: () -> Unit) {
    val pinned by HomeSubscriptions.pinned.collectAsState()
    if (pinned.isEmpty()) return

    val api = rememberApi(session)
    val errorText = rememberErrorText()
    val currentSession by rememberUpdatedState(session)
    var subscriptions by remember { mutableStateOf<List<HarnessSubscriptionDto>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(api) {
        while (true) {
            try {
                subscriptions = api.harnessSubscriptions(currentSession.token)
                error = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                error = errorText(e)
            }
            delay(HOME_LIMITS_POLL_MS)
        }
    }

    // In the order they were pinned; one the server no longer has simply drops out.
    val shown = subscriptions?.let { all -> pinned.mapNotNull { id -> all.firstOrNull { it.id == id } } }
    if (shown != null && shown.isEmpty() && error == null) return

    Panel(
        modifier = Modifier.testTag("home:limits"),
        title = words.subscriptionLimits,
        action = {
            Button(text = words.allWorkers, onClick = openWorkers, variant = ButtonVariant.Ghost, size = ButtonSize.Sm, modifier = Modifier.testTag("home:all-workers"))
        },
    ) {
        error?.let { Text(it, variant = TextVariant.Muted, color = Tone.Danger.textColor()) }
        when {
            shown == null -> if (error == null) SkeletonRows(rows = pinned.size.coerceAtMost(3), rowHeight = 44.dp)
            else -> shown.forEachIndexed { index, subscription ->
                if (index > 0) Separator()
                SubscriptionLimits(subscription, openWorkers)
            }
        }
    }
}

@Composable
private fun SubscriptionLimits(subscription: HarnessSubscriptionDto, openWorkers: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().kitClickable(onClick = openWorkers).testTag("home:limits-${subscription.id}"),
        verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Kit.spacing.md)) {
            Text(subscription.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subscription.exhausted) StatusBadge(strings.subscriptionState("exhausted") ?: "exhausted", Tone.Danger)
        }
        if (subscription.windows.isEmpty()) {
            Text(strings.subscriptionNoTelemetry, variant = TextVariant.Muted)
        }
        subscription.windows.forEach { LimitWindow(it) }
    }
}

/** One window: what is left as a number and a bar, and when it renews. */
@Composable
private fun LimitWindow(window: HarnessWindowDto) {
    val used = window.usedPercent?.coerceIn(0.0, 100.0)
    val left = used?.let { (100.0 - it).roundToInt() }
    // Coloured by the spent share, the same thresholds as the workers screen: an almost empty
    // window has to read as the alarming one.
    val tone = when {
        used == null -> Tone.Neutral
        used >= 90.0 -> Tone.Danger
        used >= 70.0 -> Tone.Warn
        else -> Tone.Brand
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Kit.spacing.md)) {
            Text(
                window.label?.takeIf { it.isNotBlank() } ?: window.key,
                Modifier.weight(1f),
                variant = TextVariant.Small,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                left?.let(strings::subscriptionRemainingPercent) ?: strings.subscriptionNoData,
                variant = TextVariant.Small,
                color = if (left != null) tone.textColor() else Kit.colors.mutedForeground,
            )
        }
        if (left != null) Meter(value = left / 100f, color = tone.color(), contentDescription = strings.subscriptionRemainingPercent(left))
        window.resetsAt?.let { resetsAt ->
            formatTimestamp(resetsAt)?.let { at ->
                val until = formatRemaining(resetsAt)?.let { strings.subscriptionResetLeft(it, "") } ?: ""
                Text(strings.subscriptionResetAt(at, until), variant = TextVariant.Muted)
            }
        }
    }
}
