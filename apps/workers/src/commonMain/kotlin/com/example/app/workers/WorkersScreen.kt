package com.example.app.workers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.example.app.data.HomeSubscriptions
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.CreditCard
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pin
import com.composables.icons.lucide.Server
import com.example.app.data.HarnessSubscriptionDto
import com.example.app.data.HarnessWindowDto
import com.example.app.data.Session
import com.example.app.data.SubscriptionWorkerDto
import com.example.app.data.WorkerDto
import com.example.app.data.WorkerHarnessDto
import com.example.app.format.formatFullSessionWindows
import com.example.app.format.formatRemaining
import com.example.app.format.formatTimestamp
import com.example.app.format.formatWaiting
import com.example.app.i18n.AppLocale
import com.example.app.i18n.Lang
import com.example.app.i18n.strings
import com.example.app.ui.LocalFrameActive
import com.example.app.ui.PullToRefresh
import com.example.app.ui.RetryState
import com.example.app.ui.ScreenHeader
import com.example.app.ui.SkeletonRows
import com.example.app.ui.StaleNotice
import com.example.app.ui.rememberApi
import com.example.app.ui.rememberErrorText
import cx.m42.superizer.kit.Button
import cx.m42.superizer.kit.ButtonVariant
import cx.m42.superizer.kit.EmptyState
import cx.m42.superizer.kit.Grid
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.LocalWindowClass
import cx.m42.superizer.kit.Meter
import cx.m42.superizer.kit.Notice
import cx.m42.superizer.kit.Page
import cx.m42.superizer.kit.PageWidth
import cx.m42.superizer.kit.Panel
import cx.m42.superizer.kit.Ring
import cx.m42.superizer.kit.Separator
import cx.m42.superizer.kit.Stat
import cx.m42.superizer.kit.StatusBadge
import cx.m42.superizer.kit.Tabs
import cx.m42.superizer.kit.Text
import cx.m42.superizer.kit.TextVariant
import cx.m42.superizer.kit.Tone
import cx.m42.superizer.kit.WindowClass
import cx.m42.superizer.kit.byWindow
import cx.m42.superizer.kit.color
import cx.m42.superizer.kit.textColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * How often the page re-reads. Usage is reported by each worker every 120 s, so anything faster
 * only re-renders the same numbers — this is slow enough to be cheap and fast enough that a limit
 * that just closed shows up while the user is still looking at the screen.
 */
private const val CAPACITY_POLL_MS = 30_000L

/** The two halves of the page. Kept as a type so the tab strip and the body cannot disagree. */
enum class CapacityTab {
    Workers,
    Subscriptions,
    ;

    /** Resolved when the strip renders rather than stored on the constant: a language can change
     *  while the screen is open, and an enum's constructor argument would be frozen at class init. */
    val label: String get() = when (this) {
        Workers -> strings.workersTabWorkers
        Subscriptions -> strings.workersTabSubscriptions
    }
}

/**
 * What the reader chose on this screen. The tab is kept by the app's instance across a snapshot;
 * the fold of inactive workers is not — old, paused and disconnected records are valuable for
 * diagnosis but must not hide the machines that can actually claim work, so every visit starts
 * with them folded and one tap reveals the whole fleet.
 */
class WorkersViewState {
    var tab: CapacityTab by mutableStateOf(CapacityTab.Workers)
    var showInactiveWorkers: Boolean by mutableStateOf(false)
}

/**
 * Where the work can actually run: every worker with the harness limits it runs under, and — in the
 * second tab — the same limits seen from the subscription they belong to.
 *
 * Both tabs exist because a limit is not a property of a machine. It belongs to an *account*: two
 * workers signed into one Claude subscription run out together, and one worker running Claude and
 * Codex runs out of each independently. The worker tab answers "can this machine take a task now",
 * the subscription tab answers "what exactly ran out and when it renews" — neither is derivable
 * from the other by looking.
 *
 * Everything shown is read-only.
 */
@Composable
fun WorkersScreen(
    session: Session,
    view: WorkersViewState = remember { WorkersViewState() },
) {
    val api = rememberApi(session)
    val errorText = rememberErrorText()
    val active = LocalFrameActive.current
    // The loop below outlives a token renewal; it must read the session of the latest composition.
    val currentSession by rememberUpdatedState(session)

    var workers by remember { mutableStateOf<List<WorkerDto>?>(null) }
    var subscriptions by remember { mutableStateOf<List<HarnessSubscriptionDto>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }

    // Both lists are loaded together, whichever tab is open: switching tabs is then instant, and the
    // counts in the tab strip are true for the tab the user is *not* on — which is the whole point
    // of showing them there. One loop serves the first load, the retry, the pull and the watch.
    LaunchedEffect(api, active, reloadKey) {
        if (!active) return@LaunchedEffect
        while (true) {
            try {
                workers = api.workers(currentSession.token)
                subscriptions = api.harnessSubscriptions(currentSession.token)
                error = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                error = errorText(e)
            }
            refreshing = false
            delay(CAPACITY_POLL_MS)
        }
    }

    WorkersBoard(
        workers = workers,
        subscriptions = subscriptions,
        error = error,
        view = view,
        refreshing = refreshing,
        onRefresh = {
            refreshing = true
            reloadKey++
        },
        onRetry = { reloadKey++ },
    )
}

/** The page, given its data: a column of cards on a phone, a grid of them where there is width. */
@Composable
internal fun WorkersBoard(
    workers: List<WorkerDto>?,
    subscriptions: List<HarnessSubscriptionDto>?,
    error: String?,
    view: WorkersViewState,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
) {
    if (workers == null || subscriptions == null) {
        Page(PageWidth.Default, scroll = false) {
            WorkersHeader(null, null)
            if (error != null) {
                RetryState(message = error, onRetry = onRetry, modifier = Modifier.weight(1f))
            } else {
                SkeletonRows(rows = 3, rowHeight = 160.dp)
            }
        }
        return
    }
    PullToRefresh(refreshing = refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
        Page(PageWidth.Default, Modifier.testTag("workers:board")) {
            WorkersHeader(workers, subscriptions)

            // A failed refresh keeps the numbers and says they are not updating.
            if (error != null) StaleNotice(message = error, onRetry = onRetry)

            // The fleet at a glance, where there is room for it; a phone has the same facts in the
            // header's line and goes straight to the cards.
            if (LocalWindowClass.current != WindowClass.Compact) FleetStats(workers, subscriptions)

            Tabs(
                items = CapacityTab.entries.map { entry ->
                    "${entry.label} (${if (entry == CapacityTab.Workers) workers.size else subscriptions.size})"
                },
                selectedIndex = view.tab.ordinal,
                onSelect = { view.tab = CapacityTab.entries[it] },
                modifier = Modifier.testTag("workers:tabs"),
            )

            val columns = byWindow(1, 2, 2)
            when (view.tab) {
                CapacityTab.Workers -> {
                    val fleet = fleetOf(workers, view.showInactiveWorkers)
                    if (fleet.hidden.isNotEmpty()) {
                        InactiveWorkersToggle(
                            count = fleet.hidden.size,
                            expanded = view.showInactiveWorkers,
                            onClick = { view.showInactiveWorkers = !view.showInactiveWorkers },
                        )
                    }
                    if (fleet.visible.isEmpty()) {
                        EmptyState(
                            icon = Lucide.Server,
                            title = strings.workersTabWorkers,
                            description = if (workers.isEmpty()) strings.workersNoneRegistered else strings.workersNoneAvailable,
                            modifier = Modifier.testTag("workers:empty"),
                        )
                    } else {
                        Grid(columns = columns) { fleet.visible.forEach { WorkerCard(it) } }
                    }
                }

                CapacityTab.Subscriptions -> {
                    if (subscriptions.isEmpty()) {
                        EmptyState(
                            icon = Lucide.CreditCard,
                            title = strings.workersTabSubscriptions,
                            description = strings.workersNoSubscriptions,
                            modifier = Modifier.testTag("workers:subscriptions-empty"),
                        )
                    } else {
                        Grid(columns = columns) { subscriptions.forEach { SubscriptionCard(it) } }
                    }
                }
            }
        }
    }
}

/**
 * The header says what is wrong in one line, with the thing a person can actually act on first: a
 * login is theirs to fix, an exhausted quota fixes itself.
 */
@Composable
private fun WorkersHeader(workers: List<WorkerDto>?, subscriptions: List<HarnessSubscriptionDto>?) {
    Box(Modifier.testTag("workers:header")) {
        ScreenHeader(
            title = strings.workersTitle,
            description = listOfNotNull(
                workers?.count { it.needsLogin }?.takeIf { it > 0 }?.let(strings::workersNeedLogin),
                subscriptions?.count { it.exhausted }?.takeIf { it > 0 }?.let(strings::workersSubscriptionsExhausted),
            ).takeIf { it.isNotEmpty() }?.joinToString(" · "),
        )
    }
}

/** Four numbers over the cards. A zero is a zero: the tiles carry no alarm colour of their own. */
@Composable
private fun FleetStats(workers: List<WorkerDto>, subscriptions: List<HarnessSubscriptionDto>) {
    val words = workersWords()
    Grid(columns = byWindow(2, 4, 4), modifier = Modifier.testTag("workers:stats")) {
        Stat(words.statOnline, "${workers.count { !isInactiveWorker(it) }} / ${workers.size}")
        Stat(words.statNeedLogin, workers.count { it.needsLogin }.toString())
        Stat(words.statExhausted, "${subscriptions.count { it.exhausted }} / ${subscriptions.size}")
        Stat(words.statRunning, workers.sumOf { worker -> worker.harnesses.sumOf { it.runningJobs } }.toString())
    }
}

/**
 * One worker: whether it is reachable at all, and then one block per harness it runs. A worker with
 * no harness bound to it is not broken — it can still take git-only jobs, which are never gated by a
 * limit — so it says that instead of showing an empty list.
 */
@Composable
private fun WorkerCard(worker: WorkerDto) {
    val meta = listOfNotNull(
        worker.hostname?.takeIf { it.isNotBlank() },
        worker.version?.takeIf { it.isNotBlank() },
        strings.workerMaxJobs(worker.maxConcurrentJobs),
        formatTimestamp(worker.lastSeenAt)?.let(strings::workerLastSeen),
    )
    Panel(
        modifier = Modifier.fillMaxWidth().testTag("workers:worker-${worker.id}"),
        title = worker.name,
        description = meta.joinToString(" · "),
        action = {
            // A machine can be perfectly reachable and still unable to do any work, and the card is
            // tall enough that the harness block saying so is below the fold. Without this the
            // header reads "online" and nothing else — which is exactly how a logged-out worker
            // looked healthy for a day.
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(Kit.spacing.xs)) {
                if (worker.needsLogin) {
                    StatusBadge(strings.workerNeedsLogin, Tone.Danger, Modifier.testTag("workers:needs-login-${worker.id}"))
                }
                ContactBadge(worker.contactState, worker.status)
            }
        },
    ) {
        if (worker.harnesses.isEmpty()) {
            Text(text = strings.workerNoHarnesses, variant = TextVariant.Muted)
        } else {
            worker.harnesses.forEachIndexed { index, harness ->
                if (index > 0) Separator()
                HarnessBlock(harness)
            }
        }
    }
}

/** One harness of one worker: its gate state, whose subscription it spends, and its limit windows. */
@Composable
private fun HarnessBlock(harness: WorkerHarnessDto) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Kit.spacing.md)) {
        Column(verticalArrangement = Arrangement.spacedBy(Kit.spacing.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Kit.spacing.md)) {
                Text(
                    text = harness.harnessKey,
                    modifier = Modifier.weight(1f),
                    variant = TextVariant.Mono,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                HarnessStateBadge(harness.state)
            }

            val subscription = harness.subscription
            Text(
                text = subscription?.let { strings.workerSubscription(it.name) }
                    // No binding to an account means nothing can close the gate for this harness:
                    // it is worth saying outright, because the rows around it all show a limit.
                    ?: strings.workerSubscriptionUnbound,
                variant = TextVariant.Muted,
            )

            val jobs = listOfNotNull(
                strings.workerRunningJobs(harness.runningJobs).takeIf { harness.runningJobs > 0 },
                strings.workerQueuedJobs(harness.queuedJobs).takeIf { harness.queuedJobs > 0 },
                harness.maxConcurrent?.let(strings::workerMaxConcurrent),
            )
            if (jobs.isNotEmpty()) Text(text = jobs.joinToString(" · "), variant = TextVariant.Muted)
        }

        if (harness.authState == "expired") NeedsLoginNote(harness)

        WindowList(harness.windows, observedAt = harness.observedAt)

        val subscription = harness.subscription
        SubscriptionIdleNote(subscription?.lastLimitChangeAt)

        subscription?.exhaustedUntil?.let { until -> ExhaustedNote(until = until, reason = subscription.exhaustedReason) }

        // The worker reported usage for a different account than the subscription it is bound to.
        // Silently re-binding would move a whole team's gate onto one machine's login, so it is
        // shown and left to a person.
        if (harness.accountMismatch) {
            Text(text = strings.workerAccountMismatch, variant = TextVariant.Muted, color = Tone.Danger.textColor())
        }

        // The limit belongs to the subscription, so that is what goes to Home — pinned from
        // either tab, it is the same widget.
        subscription?.let { HomePinButton(it.id) }
    }
}

/** One subscription: what it is, what is left of it, and which workers are spending it. */
@Composable
private fun SubscriptionCard(subscription: HarnessSubscriptionDto) {
    val meta = listOfNotNull(
        subscription.provider?.takeIf { it.isNotBlank() },
        subscription.authKind?.takeIf { it.isNotBlank() },
        subscription.accountId?.takeIf { it.isNotBlank() },
        formatTimestamp(subscription.lastSignalAt)?.let(strings::workerReportedAt),
    )
    val wide = LocalWindowClass.current != WindowClass.Compact
    Panel(
        modifier = Modifier.fillMaxWidth().testTag("workers:subscription-${subscription.id}"),
        title = subscription.name,
        description = meta.takeIf { it.isNotEmpty() }?.joinToString(" · "),
        action = {
            // The tightest window as a ring, where a grid of cards is scanned rather than read.
            if (wide) TightestWindowRing(subscription.windows)
            HarnessStateBadge(if (subscription.exhausted) "exhausted" else "available")
        },
    ) {
        WindowList(subscription.windows, observedAt = subscription.lastSignalAt)

        SubscriptionIdleNote(subscription.lastLimitChangeAt)

        subscription.exhaustedUntil?.let { until -> ExhaustedNote(until = until, reason = subscription.exhaustedReason) }

        Separator()
        Column(verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm)) {
            Text(text = strings.subscriptionWorkers(subscription.workers.size), variant = TextVariant.Small)
            if (subscription.workers.isEmpty()) {
                Text(text = strings.subscriptionNoWorkers, variant = TextVariant.Muted)
            }
            subscription.workers.forEach { SubscriptionWorkerRow(it) }
        }

        HomePinButton(subscription.id)
    }
}

@Composable
private fun SubscriptionWorkerRow(worker: SubscriptionWorkerDto) {
    val loggedOut = worker.authState == "expired"
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Kit.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = listOfNotNull(worker.name, worker.harnessKey.takeIf { it.isNotBlank() }).joinToString(" · "),
            modifier = Modifier.weight(1f),
            // A binding switched off is still listed, quieter than the ones that spend the account.
            color = if (worker.enabled) Kit.colors.foreground else Kit.colors.mutedForeground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = listOfNotNull(
                // First and in red: from the subscription's side this is the machine that stopped
                // spending it, and "online" alone would say the opposite.
                strings.workerNeedsLogin.takeIf { loggedOut },
                contactLabel(worker.contactState),
                strings.workerRunningJobs(worker.runningJobs).takeIf { worker.runningJobs > 0 },
            ).joinToString(" · "),
            variant = TextVariant.Muted,
            color = if (loggedOut) Tone.Danger.textColor() else Kit.colors.mutedForeground,
        )
    }
}

/** What a window's number is, once: the spent share, the share printed, and which of the two it states. */
private class WindowReading(val used: Double, val shown: Int, val remaining: Boolean)

/**
 * Which half of the quota the number states is the provider's decision and arrives with the window
 * (`meter`): Claude reports "spent", Codex "remaining". Rounded once, so the bar and the number
 * beside it cannot disagree. Null for a window whose provider gives a reset time but no number.
 */
private fun readingOf(window: HarnessWindowDto): WindowReading? {
    val used = window.usedPercent?.coerceIn(0.0, 100.0) ?: return null
    val remaining = window.meter == "remaining"
    return WindowReading(used, (if (remaining) 100.0 - used else used).roundToInt(), remaining)
}

private fun readingLabel(reading: WindowReading): String =
    if (reading.remaining) strings.subscriptionRemainingPercent(reading.shown)
    else strings.subscriptionUsedPercent(reading.shown)

/**
 * Tone of a usage number. Thresholds are the app's own reading aid and decide nothing: whether a
 * worker may take a job is `state`, which the server sends — a subscription can be closed at 40% by
 * a `stopPolicy` or by a refusal, and open at 95%. Always from the *spent* share: a nearly empty
 * "remaining" bar has to read as the alarming one.
 */
private fun usageTone(usedPercent: Double): Tone = when {
    usedPercent >= 90.0 -> Tone.Danger
    usedPercent >= 70.0 -> Tone.Warn
    else -> Tone.Brand
}

@Composable
private fun TightestWindowRing(windows: List<HarnessWindowDto>) {
    val window = windows.filter { it.usedPercent != null }.maxByOrNull { it.usedPercent ?: 0.0 } ?: return
    val reading = readingOf(window) ?: return
    Ring(
        value = reading.shown / 100f,
        size = 36.dp,
        stroke = 4.dp,
        color = usageTone(reading.used).color(),
        contentDescription = "${window.label?.takeIf { it.isNotBlank() } ?: window.key}: ${readingLabel(reading)}",
    )
}

/**
 * The limit windows themselves. Empty is a normal state and says so: it means nothing has reported
 * usage for this harness yet, which is different from "the limit is untouched".
 */
@Composable
private fun WindowList(windows: List<HarnessWindowDto>, observedAt: String?) {
    if (windows.isEmpty()) {
        Text(text = strings.subscriptionNoTelemetry, variant = TextVariant.Muted)
        return
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Kit.spacing.md)) {
        windows.forEach { WindowRow(it) }
        // One timestamp for the whole block rather than per window: they all come from one report,
        // and stale numbers read as current ones without it.
        formatTimestamp(windows.firstOrNull { it.observedAt != null }?.observedAt ?: observedAt)?.let { at ->
            Text(text = strings.subscriptionDataAt(at), variant = TextVariant.Muted)
        }
    }
}

/**
 * One window as a labelled bar. A window without a percentage still shows its reset time. The bar
 * always fills with the number printed beside it, while the colour follows the *spent* share.
 */
@Composable
private fun WindowRow(window: HarnessWindowDto) {
    val reading = readingOf(window)
    Column(Modifier.fillMaxWidth().testTag("workers:window-${window.key}"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Kit.spacing.md)) {
            Text(
                text = window.label?.takeIf { it.isNotBlank() } ?: window.key,
                modifier = Modifier.weight(1f),
                variant = TextVariant.Small,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = reading?.let(::readingLabel) ?: strings.subscriptionNoData,
                variant = TextVariant.Small,
                color = reading?.let { usageTone(it.used).textColor() } ?: Kit.colors.mutedForeground,
            )
        }
        if (reading != null) {
            Meter(
                value = reading.shown / 100f,
                color = usageTone(reading.used).color(),
                contentDescription = readingLabel(reading),
            )
        }
        window.resetsAt?.let { resetsAt ->
            formatTimestamp(resetsAt)?.let { at ->
                // A long window — the weekly one in practice — also says how many whole session
                // windows are left in it: "154 h 12 min left" is not a number anyone can plan
                // against, and the sessions left in it is what that figure gets read for.
                val left = formatRemaining(resetsAt)?.let { until ->
                    val sessions = formatFullSessionWindows(resetsAt, window.sessionWindowMinutes)
                        ?.let(strings::subscriptionAlsoSessions) ?: ""
                    strings.subscriptionResetLeft(until, sessions)
                } ?: ""
                Text(text = strings.subscriptionResetAt(at, left), variant = TextVariant.Muted)
            }
        }
    }
}

/** The user-facing idle clock is based on quota changes, never on the report freshness timestamp. */
@Composable
private fun SubscriptionIdleNote(lastLimitChangeAt: String?) {
    if (lastLimitChangeAt == null) return
    val idle = formatWaiting(lastLimitChangeAt) ?: strings.subscriptionJustNow
    Text(text = strings.subscriptionIdle(idle), variant = TextVariant.Muted)
}

/**
 * «На главную»: puts this subscription's limits on Home («Обзор») as a widget, or takes them off.
 * Kept on this device only ([HomeSubscriptions]).
 */
@Composable
private fun HomePinButton(subscriptionId: String) {
    val pinned = subscriptionId in HomeSubscriptions.pinned.collectAsState().value
    val words = workersWords()
    Button(
        text = if (pinned) words.unpinHome else words.pinHome,
        onClick = { HomeSubscriptions.toggle(subscriptionId) },
        modifier = Modifier.testTag("workers:home-pin-$subscriptionId"),
        variant = if (pinned) ButtonVariant.Secondary else ButtonVariant.Outline,
        leadingIcon = if (pinned) Lucide.Check else Lucide.Pin,
    )
}

@Composable
private fun InactiveWorkersToggle(count: Int, expanded: Boolean, onClick: () -> Unit) {
    Button(
        text = if (expanded) strings.workersHideInactive(count) else strings.workersShowInactive(count),
        onClick = onClick,
        modifier = Modifier.testTag("workers:inactive-toggle"),
        variant = ButtonVariant.Outline,
        leadingIcon = if (expanded) Lucide.ChevronUp else Lucide.ChevronDown,
    )
}

@Composable
private fun ExhaustedNote(until: String, reason: String?) {
    Text(
        text = listOfNotNull(
            formatTimestamp(until)?.let {
                val left = formatRemaining(until)?.let(strings::remainingSuffix) ?: ""
                strings.workerLimitUntil(it, left)
            } ?: strings.workerLimitClosed,
            reason?.takeIf { it.isNotBlank() },
        ).joinToString(" — "),
        variant = TextVariant.Muted,
        color = Tone.Danger.textColor(),
    )
}

/** `available` / `exhausted` / `unauthorized` / `disabled`, exactly as the server decided it. */
@Composable
private fun HarnessStateBadge(state: String) {
    val tone = when (state) {
        "available" -> Tone.Success
        "exhausted" -> Tone.Danger
        // Not a limit: nothing here ends on a clock, which is why the tables word it as a demand
        // ("login needed") and not as a state.
        "unauthorized" -> Tone.Danger
        "disabled" -> Tone.Muted
        else -> Tone.Neutral
    }
    StatusBadge(strings.subscriptionState(state) ?: state, tone)
}

/**
 * What to do about a machine nobody is logged into any more — the one state on this screen that
 * cannot be fixed from the phone, and therefore the one that has to say where it *can* be fixed.
 *
 * Sits above the limit bars rather than below them: with no credential the numbers next to it are
 * frozen at whatever the last working report said, and reading them as current is exactly the
 * mistake that made this outage take a day to spot.
 */
@Composable
private fun NeedsLoginNote(harness: WorkerHarnessDto) {
    val since = formatTimestamp(harness.authFailedSince)
    Notice(
        tone = Tone.Danger,
        icon = Lucide.KeyRound,
        title = since?.let(strings::workerAuthEndedAt) ?: strings.workerAuthEnded,
        // The worker's own diagnosis, then where to fix it, then what happens to the queue meanwhile.
        text = listOfNotNull(
            harness.authDetail?.takeIf { it.isNotBlank() },
            if (harness.harnessKey == "claude") strings.workerAuthFixClaude else strings.workerAuthFixOther,
            strings.workerAuthQueueNote,
        ).joinToString("\n"),
        modifier = Modifier.testTag("workers:auth-${harness.id}"),
    )
}

/**
 * Whether the machine is talking to the server at all. A revoked or paused worker is shown by its
 * `status` instead: it is offline on purpose, and "offline" would read as a fault.
 */
@Composable
private fun ContactBadge(contactState: String, status: String) {
    if (status != "active") {
        StatusBadge(strings.workerStatusWord(status) ?: status, Tone.Muted)
        return
    }
    // Danger rather than muted for an *active* machine that stopped answering: the operator said
    // this one should be taking work, so its silence is a fault and not a setting.
    val tone = when (contactState) {
        "online" -> Tone.Success
        "offline" -> Tone.Danger
        else -> Tone.Muted
    }
    StatusBadge(contactLabel(contactState), tone)
}

private fun contactLabel(contactState: String) = strings.workerContactState(contactState)

/**
 * The names of the summary tiles a wide window shows; the shared tables have none (a phone says the
 * same in the header's line). Kept here rather than added to the shared tables while several
 * modules are being ported at once.
 */
private interface WorkersWords {
    val statOnline: String
    val statNeedLogin: String
    val statExhausted: String
    val statRunning: String
    val pinHome: String
    val unpinHome: String
}

private object WorkersWordsRu : WorkersWords {
    override val statOnline = "Воркеры на связи"
    override val statNeedLogin = "Без входа"
    override val statExhausted = "Подписки исчерпаны"
    override val statRunning = "Задач выполняется"
    override val pinHome = "На главную"
    override val unpinHome = "На главной · убрать"
}

private object WorkersWordsEn : WorkersWords {
    override val statOnline = "Workers online"
    override val statNeedLogin = "Logged out"
    override val statExhausted = "Subscriptions exhausted"
    override val statRunning = "Jobs running"
    override val pinHome = "Show on Overview"
    override val unpinHome = "On Overview · remove"
}

private object WorkersWordsEs : WorkersWords {
    override val statOnline = "Workers en línea"
    override val statNeedLogin = "Sin sesión"
    override val statExhausted = "Suscripciones agotadas"
    override val statRunning = "Tareas en curso"
    override val pinHome = "Mostrar en Resumen"
    override val unpinHome = "En Resumen · quitar"
}

private fun workersWords(): WorkersWords = when (AppLocale.lang) {
    Lang.Ru -> WorkersWordsRu
    Lang.En -> WorkersWordsEn
    Lang.Es -> WorkersWordsEs
}
