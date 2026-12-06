package com.example.app.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Bell
import com.composables.icons.lucide.BellOff
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.TriangleAlert
import com.example.app.data.ApiException
import com.example.app.data.NotificationPolicyDoc
import com.example.app.data.NotificationPolicyDto
import com.example.app.data.ProjectDto
import com.example.app.host.AgentizHost
import com.example.app.i18n.strings
import com.example.app.ui.CenterMessage
import com.example.app.ui.RetryState
import com.example.app.ui.rememberApi
import cx.m42.superizer.HostScreen
import cx.m42.superizer.Superizer
import cx.m42.superizer.kit.Alert
import cx.m42.superizer.kit.AlertVariant
import cx.m42.superizer.kit.Chip
import cx.m42.superizer.kit.Icon
import cx.m42.superizer.kit.IconTile
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.Page
import cx.m42.superizer.kit.PageHeader
import cx.m42.superizer.kit.PageWidth
import cx.m42.superizer.kit.Panel
import cx.m42.superizer.kit.SectionTitle
import cx.m42.superizer.kit.Separator
import cx.m42.superizer.kit.Spinner
import cx.m42.superizer.kit.SwitchItem
import cx.m42.superizer.kit.Text
import cx.m42.superizer.kit.TextVariant
import cx.m42.superizer.kit.Tone
import cx.m42.superizer.kit.WindowClass
import cx.m42.superizer.kit.LocalWindowClass
import cx.m42.superizer.kit.kitClickable
import cx.m42.superizer.kit.textColor
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * Notifications: which events reach this person's phone and the panel's bell. A screen of the
 * host's own (Settings › Notifications, the account menu, and an inbox row's notification panel
 * through [AgentizHost.openNotifications]) — the policy belongs to the person, not to an app.
 *
 * Laid out as scopes rather than as one list of switches — the general rules first, then a card per
 * project — because that is the shape of the policy itself: a project either follows the general
 * rules or overrides them, and a flat list hides which of the two is happening. Every card says
 * where it stands before it is opened (the bell and a one-line summary), so the screen answers
 * "why is it quiet" without expanding anything.
 *
 * Pipeline-level entries exist server-side but are edited from the panel / MCP — the app has no
 * pipeline screens to hang them on.
 *
 * Every change saves immediately (the server merges only this person's entries); the feed itself
 * is written whatever is switched off here, so nothing is ever lost — only quiet.
 */
internal class NotificationsScreen(private val host: AgentizHost) : HostScreen {
    override val id: String = "notifications"

    override fun title(langTag: String): String = strings.notificationsTitle

    @Composable
    override fun Content(superizer: Superizer, back: () -> Unit, open: (HostScreen) -> Unit) {
        NotificationsPage(host)
    }
}

@Composable
private fun NotificationsPage(host: AgentizHost) {
    val session by host.session.collectAsState()
    val api = rememberApi(session)

    var policy by remember { mutableStateOf<NotificationPolicyDto?>(null) }
    var projects by remember { mutableStateOf<List<ProjectDto>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var reloadKey by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    fun describe(e: Throwable): String {
        if (e is ApiException && e.status == 401) host.unauthorized()
        return if (e is ApiException) e.message ?: strings.networkError(null) else strings.networkError(e.message)
    }

    LaunchedEffect(reloadKey) {
        try {
            policy = api.notificationPolicy(session.token)
            projects = api.projects(session.token)
            error = null
        } catch (e: Throwable) {
            error = describe(e)
        }
    }

    /**
     * Optimistic save: the matrix updates at once, the PUT trails it. On failure the server's copy is
     * read again — showing a state the server refused would make every later tap build on a lie.
     */
    fun save(defaults: JsonObject, projectScopes: JsonObject) {
        val current = policy ?: return
        policy = current.copy(defaults = defaults, projects = projectScopes)
        saving = true
        scope.launch {
            try {
                policy = api.updateNotificationPolicy(session.token, defaults = defaults, projects = projectScopes)
                error = null
            } catch (e: Throwable) {
                error = describe(e)
                reloadKey++
            } finally {
                saving = false
            }
        }
    }

    val current = policy
    when {
        current == null && error != null -> RetryState(message = error!!, onRetry = { reloadKey++ })
        current == null -> CenterMessage(strings.notificationsLoading)
        else -> Page(PageWidth.Narrow, Modifier.testTag("notifications:root")) {
            PageHeader(
                title = strings.notificationsTitle,
                description = strings.notificationsDeliveryOnly,
                badge = if (saving) ({ Spinner(size = 16.dp) }) else null,
            )
            error?.let { Alert(title = it, variant = AlertVariant.Destructive, icon = Lucide.TriangleAlert) }
            if (current.shadowedByEnvironment) {
                Alert(title = strings.notificationsEnvPinned, variant = AlertVariant.Warning, icon = Lucide.TriangleAlert)
            }

            SectionTitle(strings.notificationsGeneralRules)
            ScopeCard(
                title = strings.notificationsAllProjects,
                summary = scopeSummary(current.defaults, muteLabel = strings.scopeMuteAll, emptyLabel = strings.scopeDefault),
                muted = NotificationPolicyDoc.isMuted(current.defaults),
                tag = "notifications:defaults",
            ) {
                PolicyMatrix(policy = current, scope = current.defaults, inherited = null) { updated -> save(updated, current.projects) }
            }

            SectionTitle(strings.notificationsProjects)
            if (projects.isEmpty()) {
                Text(strings.notificationsNoProjects, variant = TextVariant.Muted)
            } else {
                projects.forEach { project ->
                    val projectScope = NotificationPolicyDoc.scopeOf(current.projects, project.id)
                    val muted = NotificationPolicyDoc.isMuted(projectScope)
                    ScopeCard(
                        title = project.name,
                        summary = scopeSummary(projectScope, muteLabel = strings.scopeMuteProject, emptyLabel = strings.scopeInherit),
                        muted = muted,
                        tag = "notifications:project-${project.id}",
                    ) {
                        // The project-wide switch, above the per-type rules it overrides.
                        SwitchItem(
                            title = strings.notificationsMuteProject,
                            description = strings.notificationsMuteExcept,
                            checked = muted,
                            onCheckedChange = { mute ->
                                save(
                                    current.defaults,
                                    NotificationPolicyDoc.withScope(current.projects, project.id, NotificationPolicyDoc.withMute(projectScope, mute)),
                                )
                            },
                            modifier = Modifier.testTag("notifications:mute-${project.id}"),
                        )
                        Separator()
                        PolicyMatrix(policy = current, scope = projectScope, inherited = listOf(current.defaults)) { updatedScope ->
                            save(current.defaults, NotificationPolicyDoc.withScope(current.projects, project.id, updatedScope))
                        }
                    }
                }
            }
        }
    }
}

/** What a scope says, in one line — read before anything is expanded. */
private fun scopeSummary(scope: JsonObject, muteLabel: String, emptyLabel: String): String {
    val rules = scope.keys.count { it != "mute" }
    val muted = NotificationPolicyDoc.isMuted(scope)
    return when {
        muted && rules > 0 -> strings.scopeSummaryMutedExcept(muteLabel, rules)
        muted -> muteLabel
        rules > 0 -> strings.scopeSummaryRules(rules)
        else -> emptyLabel
    }
}

/**
 * One scope as a panel: a bell that already shows whether it is silenced, the name, the one-line
 * summary, and the rules themselves behind a tap. Folded by default — with a project each for a
 * dozen projects, an always-open matrix turns the screen into a wall of switches nobody scrolls.
 */
@Composable
private fun ScopeCard(title: String, summary: String, muted: Boolean, tag: String, content: @Composable () -> Unit) {
    var expanded by remember(title) { mutableStateOf(false) }
    Panel(flush = true, modifier = Modifier.testTag(tag)) {
        Row(
            Modifier.fillMaxWidth().kitClickable { expanded = !expanded }.padding(horizontal = 16.dp, vertical = 12.dp).testTag("$tag:toggle"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconTile(if (muted) Lucide.BellOff else Lucide.Bell, if (muted) Tone.Danger else Tone.Neutral, 34.dp)
            Column(Modifier.weight(1f)) {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    summary,
                    variant = TextVariant.Muted,
                    color = if (muted) Tone.Danger.textColor() else Kit.colors.mutedForeground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(if (expanded) Lucide.ChevronDown else Lucide.ChevronRight, contentDescription = null, size = 16.dp, tint = Kit.colors.mutedForeground)
        }
        if (expanded) {
            Separator()
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
        }
    }
}

/** on → silent → off → on for push; on → off → on for the bell; an override adds "as in general" to the cycle. */
private fun nextValue(currentValue: String?, channel: String, allowInherit: Boolean): String? {
    val cycle = if (channel == "push") listOf("on", "silent", "off") else listOf("on", "off")
    val position = cycle.indexOf(currentValue)
    return when {
        currentValue == null -> cycle.first()
        position == cycle.lastIndex -> if (allowInherit) null else cycle.first()
        else -> cycle[position + 1]
    }
}

private fun labelFor(value: String?): String = when (value) {
    "on" -> strings.channelOn
    "silent" -> strings.channelSilent
    "off" -> strings.channelOff
    else -> strings.channelInherit
}

/**
 * The type × channel matrix of one scope. For `defaults` ([inherited] == null) an unset cell shows
 * the built-in value and a tap writes an explicit one; for a project scope an unset cell reads "as
 * in general" and the cycle returns to it, expressed as removing the override. A selected chip is
 * an explicit value of this scope; an unselected one is what it inherits.
 */
@Composable
private fun PolicyMatrix(policy: NotificationPolicyDto, scope: JsonObject, inherited: List<JsonObject>?, onChange: (JsonObject) -> Unit) {
    // Wider than a phone the type and its two chips share a line; on a phone the chips go under it.
    val oneLine = LocalWindowClass.current != WindowClass.Compact
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        policy.types.forEach { type ->
            val chips: @Composable () -> Unit = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("push", "dashboard").forEach { channel ->
                        val explicit = NotificationPolicyDoc.channel(scope, type.type, channel)
                        val builtin = policy.builtinDefaults[type.type]?.let { if (channel == "push") it.push else it.dashboard } ?: "on"
                        val shown = explicit ?: builtin.takeIf { inherited == null }
                        Chip(
                            text = "${if (channel == "push") "push" else "bell"}: ${labelFor(shown)}",
                            selected = explicit != null,
                            onClick = { onChange(NotificationPolicyDoc.withChannel(scope, type.type, channel, nextValue(shown, channel, allowInherit = inherited != null))) },
                            modifier = Modifier.testTag("notifications:${type.type}:$channel"),
                        )
                    }
                }
            }
            if (oneLine) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(type.label.ifBlank { type.type }, Modifier.weight(1f).padding(end = 8.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    chips()
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(type.label.ifBlank { type.type }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    chips()
                }
            }
        }
    }
}
