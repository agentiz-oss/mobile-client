package com.example.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.example.app.assistant.AssistantApp
import com.example.app.data.ActivitySummaryDto
import com.example.app.data.AgentizApi
import com.example.app.data.ApiException
import com.example.app.data.AppSettings
import com.example.app.data.LocalStore
import com.example.app.data.ProjectDto
import com.example.app.data.RunDto
import com.example.app.data.Session
import com.example.app.data.UploadCenter
import com.example.app.data.clearSession
import com.example.app.data.loadSession
import com.example.app.data.saveSession
import com.example.app.format.ViewerTime
import com.example.app.host.AgentizHost
import com.example.app.host.inScope
import com.example.app.i18n.AppLocale
import com.example.app.i18n.Lang
import com.example.app.inbox.InboxApp
import com.example.app.projects.ProjectsApp
import com.example.app.push.Push
import com.example.app.push.PushRoute
import com.example.app.push.ensurePushRegistration
import com.example.app.push.setAppBadge
import com.example.app.runs.RunsApp
import com.example.app.screens.AgentizScreens
import com.example.app.settings.AccountSection
import com.example.app.settings.NotificationsScreen
import com.example.app.settings.NotificationsSection
import com.example.app.settings.TextSizeSection
import com.example.app.uploads.UploadsApp
import com.example.app.workers.WorkersApp
import cx.m42.superizer.HostScreen
import cx.m42.superizer.HostSection
import cx.m42.superizer.LanguageOption
import cx.m42.superizer.Superizer
import cx.m42.superizer.SuperizerContract
import cx.m42.superizer.ThemeMode
import cx.m42.superizer.host.build
import cx.m42.superizer.host.platform.PlatformLifecycle
import cx.m42.superizer.host.platform.currentPlatform
import cx.m42.superizer.runtime.HostInfo
import cx.m42.superizer.runtime.HostLifecycle
import cx.m42.superizer.ui.shell.HostTheme
import cx.m42.superizer.ui.shell.ShellLayout
import cx.m42.superizer.ui.shell.ShellScope
import cx.m42.superizer.ui.shell.SuperizerShell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** How often the counters refresh while the app is in front. Cheap enough to run for the whole session. */
private const val COUNTERS_POLL_MS = 15_000L

/** The project list is re-read on every this-many-th poll of the counters (once a minute). */
private const val PROJECTS_EVERY = 4

/**
 * One sign-in, connected: the Superizer that is the whole app for this session, and the service
 * the apps read the session and the counters from. Signing out cancels [scope] and with it every
 * app, every poll and every open request.
 */
class Connection internal constructor(
    val superizer: Superizer,
    internal val service: HostService,
    internal val notifications: HostScreen,
    private val scope: CoroutineScope,
) {
    internal fun close() = scope.cancel()
}

/**
 * The host: Agentiz as a Superizer host, built the way RestoApp touch is.
 *
 * It owns what no app may: whether anyone is signed in, the stored session and its renewal, the
 * device's push registration, where a tapped notification leads, and the counters every menu mark
 * reads. The screens themselves are apps — «Входящие», «Проекты», «Запуски», «Воркеры»,
 * «Ассистент» — registered below and drawn by [SuperizerShell]; each sees only its `AppRuntime`
 * and the [AgentizHost] service.
 *
 * One Superizer per sign-in rather than one per process: an app is then never alive without a
 * session, which is what lets [AgentizHost.session] be non-null and keeps the previous person's
 * open screens from surviving a sign-out.
 *
 * One host per **process**, not per activity or controller — the entry points hold it.
 */
class AgentizAppHost(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    private val debug: Boolean = false,
    /**
     * Settings sections only one platform has — today «Обновления» of the Android build published
     * to GitHub Releases, which updates itself. Shown after the host's own.
     */
    private val platformSections: List<HostSection> = emptyList(),
) {
    private val _active = MutableStateFlow<Connection?>(null)

    /** The session in force, or null: the sign-in screen. The root composable draws whichever this is. */
    val active: StateFlow<Connection?> get() = _active.asStateFlow()

    /** A link that arrived before anyone was signed in, or between two sessions: delivered to the next one. */
    private var pendingLink: String? = null

    /** The theme chosen in the last session, so the sign-in screen is not white after a dark app. */
    internal val theme = MutableStateFlow(ThemeMode.System)

    init {
        // Before the first composition, so the first frame is already in the right language.
        AppLocale.start()
        AgentizScreens.register()
        loadSession()?.let { _active.value = connect(it) }
    }

    /** The sign-in screen got a token. */
    fun signedIn(session: Session) {
        saveSession(session)
        _active.value?.close()
        _active.value = connect(session)
    }

    /**
     * Signing out. The server is told to forget this phone *before* the session is dropped —
     * afterwards there is no token left to authenticate the call, and the device would keep
     * receiving questions belonging to a user who is no longer signed in here.
     */
    fun signOut() {
        val connection = _active.value ?: return
        val session = connection.service.session.value
        val pushToken = Push.currentToken()
        if (pushToken != null) {
            scope.launch {
                val api = AgentizApi(session.serverUrl)
                try {
                    runCatching { api.unregisterDevice(session.token, pushToken) }
                } finally {
                    api.close()
                }
            }
        }
        drop(connection)
    }

    /** The token is gone for good (a 401): the same end as signing out, without the farewell call. */
    internal fun drop(connection: Connection) {
        if (_active.value !== connection) return
        clearSession()
        ViewerTime.utcOffsetMinutes = null
        setAppBadge(0)
        _active.value = null
        UploadCenter.stop()
        connection.close()
    }

    /** `agentiz://app/<id>/<path>?…` from outside: a desktop `--link=`, an Android VIEW intent. */
    fun deliverLink(link: String) {
        val connection = _active.value
        if (connection != null) connection.superizer.route.deliver(link) else pendingLink = link
    }

    private fun connect(session: Session): Connection {
        val job = SupervisorJob(scope.coroutineContext[Job])
        val connectionScope = CoroutineScope(scope.coroutineContext + job)
        val service = HostService(session)
        val notifications = NotificationsScreen(service)

        val superizer = Superizer.build(connectionScope) {
            host(
                HostInfo(
                    name = "Agentiz",
                    version = BuildInfo.VERSION,
                    build = BuildInfo.COMMIT + if (BuildInfo.DIRTY) "*" else "",
                    platform = currentPlatform(),
                    contractVersion = SuperizerContract.VERSION,
                    debug = debug,
                ),
            )
            scheme(SCHEME)
            languages(*Lang.entries.map { LanguageOption(it.tag, it.nativeName) }.toTypedArray(), fallback = Lang.En.tag)
            accent(AGENTIZ_ACCENT)
            // The run someone was watching in the evening is the run on screen in the morning.
            reopenLastApp()
            service(AgentizHost.Key, service as AgentizHost)
            contexts(ProjectContexts(service, connectionScope))
            hostSection(AccountSection(service, ::signOut))
            hostSection(NotificationsSection(notifications))
            hostSection(TextSizeSection())
            platformSections.forEach { hostSection(it) }

            // The order is the menu's, and the first three stand in the phone's bar after Home.
            register(InboxApp())
            register(ProjectsApp())
            register(RunsApp())
            register(WorkersApp())
            register(UploadsApp())
            register(AssistantApp())
            home("inbox", "projects", "runs", "workers", "assistant")
        }
        val connection = Connection(superizer, service, notifications, connectionScope)
        service.attach(this, connection)

        // The language is the profile's (`UserAP.locale`), with this device's choice behind it —
        // AppLocale has already resolved which; Superizer's own setting only follows.
        AppLocale.applyProfile(session.user.locale)
        if (superizer.settings.langTag.value != AppLocale.lang.tag) superizer.settings.chooseLanguage(AppLocale.lang.tag)
        ViewerTime.utcOffsetMinutes = session.user.utcOffsetMinutes
        theme.value = superizer.settings.theme.value

        connectionScope.launch { superizer.settings.theme.collect { theme.value = it } }
        connectionScope.launch { followLanguage(superizer, service) }
        connectionScope.launch { refreshSession(connection) }
        connectionScope.launch { registerDevice(service) }
        connectionScope.launch { followNotificationTaps(superizer) }
        connectionScope.launch { pollCounters(service) }
        // The upload queue lives as long as the sign-in: it must keep going with its screen closed.
        UploadCenter.start(connectionScope) { service.session.value }

        pendingLink?.let { link ->
            pendingLink = null
            superizer.route.deliver(link)
        }
        return connection
    }

    /**
     * The language picker is Superizer's (Settings › Language). A choice made there is the
     * person's: it turns the app's own tables over at once, and is written to the profile so the
     * panel and the next device agree — a write that may fail without taking the choice back.
     */
    private suspend fun followLanguage(superizer: Superizer, service: HostService) {
        superizer.settings.langTag.drop(1).collect { tag ->
            val lang = Lang.fromTag(tag) ?: return@collect
            if (lang == AppLocale.lang) return@collect
            AppLocale.choose(lang)
            val session = service.session.value
            val api = AgentizApi(session.serverUrl)
            try {
                runCatching { api.setLocale(session.token, lang.tag) }
                    .onSuccess { user -> service.updateSession(service.session.value.copy(user = user)) }
            } finally {
                api.close()
            }
        }
    }

    /**
     * Refreshes the session at every start and every return to the foreground, which does two
     * things. The stored copy carries the timezone offset and the language from sign-in day, and
     * DST or a profile edit moves them; and the server hands back a renewed token once the current
     * one is past half its life, so a phone that is opened at all never reaches the expiry —
     * storing it here is the whole of "stay signed in".
     *
     * A network failure is silent, because the stale copy still works. A 401 is not: the token is
     * gone for good and every screen would otherwise show the same error forever.
     */
    private suspend fun refreshSession(connection: Connection) {
        val service = connection.service
        PlatformLifecycle.state.collect { state ->
            if (state != HostLifecycle.Foreground) return@collect
            val current = service.session.value
            val api = AgentizApi(current.serverUrl)
            try {
                runCatching { api.me(current.token) }
                    .onSuccess { fresh ->
                        service.updateSession(current.copy(user = fresh.user, token = fresh.token ?: current.token))
                        AppLocale.applyProfile(fresh.user.locale)
                        val settings = connection.superizer.settings
                        if (settings.langTag.value != AppLocale.lang.tag) settings.chooseLanguage(AppLocale.lang.tag)
                    }
                    .onFailure { error -> if (error is ApiException && error.status == 401) drop(connection) }
            } finally {
                api.close()
            }
        }
    }

    /**
     * Push, towards the server. Asking for the token only once someone is signed in keeps the
     * permission prompt away from the sign-in screen, where it would be a prompt about nothing.
     * Failure is survivable and deliberately silent: without a registered token the person simply
     * gets no notifications.
     */
    private suspend fun registerDevice(service: HostService) {
        ensurePushRegistration()
        Push.registration.filterNotNull().collect { push ->
            val session = service.session.value
            val api = AgentizApi(session.serverUrl)
            try {
                runCatching {
                    api.registerDevice(
                        token = session.token,
                        pushToken = push.token,
                        platform = push.platform,
                        appVersion = BuildInfo.label,
                    )
                }.onFailure { println("[push] device registration failed: ${it.message}") }
            } finally {
                api.close()
            }
        }
    }

    /**
     * A tapped notification. It can arrive at any moment, including before the first frame after a
     * cold start, so it is turned into a link here — and from there goes through the same door as
     * any other link (`superizer.route`), which the shell opens ahead of yesterday's screen.
     */
    private suspend fun followNotificationTaps(superizer: Superizer) {
        Push.route.filterNotNull().collect {
            val route = Push.consumeRoute() ?: return@collect
            superizer.route.deliver(linkOf(route))
        }
    }

    /**
     * One summary request feeds every ambient counter: the marks beside the apps, Home, and the
     * app icon. Without it a parked run or a waiting review is invisible unless the person already
     * stands on the right screen. Paused while the app is in the background — a notification is
     * what speaks then.
     */
    private suspend fun pollCounters(service: HostService) {
        val api = AgentizApi(service.session.value.serverUrl)
        var tick = 0
        try {
            while (true) {
                PlatformLifecycle.state.first { it == HostLifecycle.Foreground }
                val token = service.session.value.token
                runCatching { api.activitySummary(token) }
                    .onSuccess { summary ->
                        service.summaryFlow.value = summary
                        // The icon says the same thing the menu does: everything actionable. Owned by
                        // the app so acting on things clears it between two pushes.
                        setAppBadge(summary.actionableCount)
                    }
                    .onFailure { error -> if (error is ApiException && error.status == 401) service.unauthorized() }
                runCatching { api.runBoard(token).active }.onSuccess { service.setActiveRuns(it) }
                // The projects change rarely; the switcher needs them fresh enough, not every 15 seconds.
                if (tick++ % PROJECTS_EVERY == 0) {
                    runCatching { api.projects(token) }.onSuccess { list ->
                        service.projectsFlow.value = list
                        LocalStore.saveProjects(list)
                        // A project that is gone (access withdrawn, deleted) must not leave the screens empty.
                        val chosen = service.projectScope.value
                        if (chosen != null && list.none { it.id == chosen }) service.selectProject(null)
                    }
                }
                withTimeoutOrNull(COUNTERS_POLL_MS) { service.refreshRequests.receive() }
            }
        } finally {
            api.close()
        }
    }
}

/**
 * Where a tapped notification leads, as a link the inbox app serves (`InboxApp`'s deep links): the
 * question it is about; the run an event belongs to when the payload names one; the feed otherwise.
 */
internal fun linkOf(route: PushRoute): String {
    fun query(vararg pairs: Pair<String, String?>): String =
        pairs.filter { !it.second.isNullOrEmpty() }
            .joinToString("&") { (k, v) -> "$k=${encodeQuery(v!!)}" }
            .let { if (it.isEmpty()) "" else "?$it" }
    val base = "$SCHEME://app/inbox"
    return when (route) {
        is PushRoute.Question -> "$base/question" + query(
            "id" to route.interactionId,
            "projectId" to route.projectId,
            "projectName" to route.projectName,
            "taskId" to route.taskId,
        )
        is PushRoute.Activity -> {
            val taskId = route.taskId
            val runId = route.runId
            if (taskId != null && runId != null) {
                "$base/run" + query(
                    "taskId" to taskId,
                    "runId" to runId,
                    "projectId" to route.projectId,
                    "projectName" to route.projectName,
                )
            } else {
                "$base/feed"
            }
        }
    }
}

/** Percent-encoding of one query value: everything but unreserved characters, as UTF-8 bytes. */
internal fun encodeQuery(value: String): String = buildString {
    for (byte in value.encodeToByteArray()) {
        val c = byte.toInt().toChar()
        if (byte >= 0 && (c.isLetterOrDigit() || c in "-_.~")) {
            append(c)
        } else {
            append('%')
            append("0123456789ABCDEF"[(byte.toInt() shr 4) and 15])
            append("0123456789ABCDEF"[byte.toInt() and 15])
        }
    }
}

/** [AgentizHost] as the host implements it: flows the host's own jobs write and the apps read. */
internal class HostService(session: Session) : AgentizHost {
    private val sessionFlow = MutableStateFlow(session)
    override val session: StateFlow<Session> get() = sessionFlow.asStateFlow()

    val summaryFlow = MutableStateFlow(ActivitySummaryDto())
    override val summary: StateFlow<ActivitySummaryDto> get() = summaryFlow.asStateFlow()

    val activeRunsFlow = MutableStateFlow(0)
    override val activeRuns: StateFlow<Int> get() = activeRunsFlow.asStateFlow()

    private val scopeFlow = MutableStateFlow<String?>(AppSettings.project)
    override val projectScope: StateFlow<String?> get() = scopeFlow.asStateFlow()

    val projectsFlow = MutableStateFlow<List<ProjectDto>>(LocalStore.loadProjects().orEmpty())
    override val projects: StateFlow<List<ProjectDto>> get() = projectsFlow.asStateFlow()

    /** Every run in flight, whatever the project: [activeRuns] is this narrowed by the scope, so a switch recounts at once. */
    private var activeNow: List<RunDto> = emptyList()

    /** The same runs as a list, for Home's «Идёт сейчас»: the screen narrows it by the scope itself. */
    val activeList = MutableStateFlow<List<RunDto>>(emptyList())

    fun setActiveRuns(runs: List<RunDto>) {
        activeNow = runs
        activeList.value = runs
        recount()
    }

    private fun recount() {
        val scope = scopeFlow.value
        activeRunsFlow.value = activeNow.count { inScope(scope, it.projectId) }
    }

    override fun selectProject(projectId: String?) {
        if (scopeFlow.value == projectId) return
        AppSettings.project = projectId
        scopeFlow.value = projectId
        recount()
    }

    /** Conflated: ten answers in a row are one refresh. */
    val refreshRequests = Channel<Unit>(Channel.CONFLATED)

    private var host: AgentizAppHost? = null
    private var connection: Connection? = null

    /** What the shell hands its chrome: the only door from here to one of the host's own screens. */
    var shell: ShellScope? = null

    fun attach(host: AgentizAppHost, connection: Connection) {
        this.host = host
        this.connection = connection
    }

    override fun refreshSummary() {
        refreshRequests.trySend(Unit)
    }

    override fun updateSession(session: Session) {
        if (session == sessionFlow.value) return
        // The stored session is what the next launch reads before `/auth/me` answers.
        saveSession(session)
        sessionFlow.value = session
        ViewerTime.utcOffsetMinutes = session.user.utcOffsetMinutes
    }

    override fun unauthorized() {
        val connection = connection ?: return
        host?.drop(connection)
    }

    override fun openNotifications() {
        val connection = connection ?: return
        shell?.openScreen?.invoke(connection.notifications)
    }
}

/**
 * The root composable every entry point calls: the shell of the session in force, or the sign-in
 * screen. A new key per Superizer — nothing the previous session's shell remembered survives.
 */
@Composable
fun App(host: AgentizAppHost, overlay: (@Composable (langTag: String) -> Unit)? = null) {
    ScaledText { AppContent(host, overlay) }
}

@Composable
private fun AppContent(host: AgentizAppHost, overlay: (@Composable (langTag: String) -> Unit)?) {
    val connection by host.active.collectAsState()
    val current = connection
    val mode by host.theme.collectAsState()
    val accent = cx.m42.superizer.kit.KitAccent.byId(AGENTIZ_ACCENT) ?: cx.m42.superizer.kit.KitAccent.Graphite
    if (current == null) {
        HostTheme(mode, accent, AgentizTypography) {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                SignInScreen(onSignedIn = host::signedIn)
                overlay?.invoke(AppLocale.lang.tag)
            }
        }
        return
    }
    // Above the shell and in its theme: something the platform has to say whatever screen is up
    // (Android's «вышла новая сборка»).
    if (overlay != null) {
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
            Shell(host, current)
            val langTag by current.superizer.settings.langTag.collectAsState()
            HostTheme(mode, accent, AgentizTypography) { overlay(langTag) }
        }
    } else {
        Shell(host, current)
    }
}

@Composable
private fun Shell(host: AgentizAppHost, current: Connection) {
    key(current) {
        // Phone, tablet and desktop from one menu: a bottom bar, a rail, a sidebar.
        SuperizerShell(
            current.superizer,
            Modifier,
            swipeBack = true,
            layout = ShellLayout.Adaptive,
            typography = AgentizTypography,
            chrome = remember(current) { agentizChrome(host, current) },
        )
    }
}
