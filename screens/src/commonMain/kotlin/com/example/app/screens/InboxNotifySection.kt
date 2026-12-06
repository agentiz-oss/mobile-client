package com.example.app.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Bell
import com.composables.icons.lucide.BellOff
import com.composables.icons.lucide.Lucide
import com.example.app.data.InboxItemDto
import com.example.app.data.NotificationPolicyDoc
import com.example.app.data.NotificationPolicyDto
import com.example.app.data.Session
import com.example.app.i18n.strings
import com.example.app.ui.rememberApi
import com.example.app.ui.rememberErrorText
import cx.m42.superizer.kit.Button
import cx.m42.superizer.kit.ButtonVariant
import cx.m42.superizer.kit.Chip
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.Panel
import cx.m42.superizer.kit.Separator
import cx.m42.superizer.kit.Skeleton
import cx.m42.superizer.kit.Switch
import cx.m42.superizer.kit.Text
import cx.m42.superizer.kit.TextVariant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * "Why did this arrive, and how do I make it stop" — the notification rules behind one inbox row,
 * edited where the row is read.
 *
 * The inbox and the notifications screen are two views of one thing: a row is here because an event
 * of some type was recorded, and whether that event also woke anybody is the policy's decision.
 * Asking "stop writing to me about this" at the moment of annoyance is the only time anybody asks
 * it, and walking to a settings screen to hunt for the right type in the right project is exactly
 * where that intention dies — so the three rules that could possibly apply to this row are here,
 * named by the row itself.
 *
 * What it can express is what the policy can express, no more: delivery is per **type per scope**,
 * never per row. Silencing from here silences every future event of the same type in the scope
 * chosen, which is why each rule says whose rule it is writing. The row itself does not go away —
 * the feed and the inbox are written regardless of delivery, and hiding *this* row is the other
 * gesture ([InboxItemDto.dismissible]).
 *
 * Each change is saved as it is made (a single switch in a list, guidelines §7); the row's own
 * delivery line, refetched through [onChanged], is what shows that it took.
 *
 * Test tags: `notify:section`, `notify:error`, `notify:loading`, `notify:type-<value>` and
 * `notify:pipeline-<value>` (value = `inherit` / `on` / `silent` / `off`), `notify:mute-project`,
 * `notify:env-pinned`, `notify:all-settings`.
 */
@Composable
fun InboxNotifySection(
    session: Session,
    item: InboxItemDto,
    /** Called after a successful write, so the row's own delivery line is refetched. */
    onChanged: () -> Unit,
    /** The whole matrix, for the rules this panel deliberately does not show (bell, other types). */
    onOpenAllSettings: (() -> Unit)? = null,
) {
    val api = rememberApi(session)
    val errorText = rememberErrorText()
    val scope = rememberCoroutineScope()

    var policy by remember { mutableStateOf<NotificationPolicyDto?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(item.id) {
        try {
            policy = api.notificationPolicy(session.token)
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            error = errorText(e)
        }
    }

    /**
     * Writes one scope map back. Only the map that changed is sent: the server leaves an omitted
     * one exactly as stored, so editing a project rule from here cannot disturb pipeline rules
     * this panel never showed.
     */
    fun save(projects: JsonObject? = null, pipelines: JsonObject? = null) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                policy = api.updateNotificationPolicy(session.token, projects = projects, pipelines = pipelines)
                error = null
                onChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                error = errorText(e)
            } finally {
                saving = false
            }
        }
    }

    val notify = item.notify
    Panel(
        modifier = Modifier.fillMaxWidth().testTag("notify:section"),
        title = notify?.typeLabel?.ifBlank { item.badge } ?: item.badge,
        description = notify?.label?.takeIf { it.isNotBlank() }?.let { strings.notificationsCurrent(it) },
        icon = if (notify?.push == "off") Lucide.BellOff else Lucide.Bell,
        gap = Kit.spacing.md,
    ) {
        Text(strings.notificationsDeliveryOnlyShort, variant = TextVariant.Muted)

        error?.let { message ->
            Text(
                text = message,
                variant = TextVariant.Small,
                color = Kit.colors.destructive,
                modifier = Modifier.testTag("notify:error"),
            )
        }

        val current = policy
        when {
            current == null && error != null -> Unit
            // The rules have a shape before they arrive: two rows of choices.
            current == null -> Column(
                modifier = Modifier.testTag("notify:loading"),
                verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
            ) {
                repeat(2) { Skeleton(Modifier.fillMaxWidth().height(40.dp)) }
            }
            else -> {
                val projectScope = NotificationPolicyDoc.scopeOf(current.projects, item.projectId)
                val projectMuted = NotificationPolicyDoc.isMuted(projectScope)

                // The narrowest rule first: this kind of event, in this project. It is the one a
                // reader actually means by "stop writing about this".
                NotifyRule(
                    title = strings.notificationsRowThisType(item.projectName ?: strings.projectUnnamed),
                    subtitle = strings.notificationsRowThisTypeHint,
                    value = NotificationPolicyDoc.channel(projectScope, item.activityType, "push"),
                    enabled = !saving,
                    tagPrefix = "notify:type",
                    onSelect = { value ->
                        save(
                            projects = NotificationPolicyDoc.withScope(
                                current.projects,
                                item.projectId,
                                NotificationPolicyDoc.withChannel(projectScope, item.activityType, "push", value),
                            ),
                        )
                    },
                )

                item.notify?.pipelineSpecId?.let { pipelineId ->
                    val pipelineScope = NotificationPolicyDoc.scopeOf(current.pipelines, pipelineId)
                    NotifyRule(
                        title = strings.notificationsRowPipeline,
                        subtitle = strings.notificationsRowPipelineHint,
                        value = NotificationPolicyDoc.channel(pipelineScope, item.activityType, "push"),
                        enabled = !saving,
                        tagPrefix = "notify:pipeline",
                        onSelect = { value ->
                            save(
                                pipelines = NotificationPolicyDoc.withScope(
                                    current.pipelines,
                                    pipelineId,
                                    NotificationPolicyDoc.withChannel(pipelineScope, item.activityType, "push", value),
                                ),
                            )
                        },
                    )
                }

                Separator()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Kit.spacing.md),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(strings.notificationsMuteProject)
                        Text(strings.notificationsMuteExcept, variant = TextVariant.Muted)
                    }
                    // The word names the project's delivery, the switch names the mute: "off" beside
                    // a switch that is on is the pair that says the same thing twice.
                    Text(if (projectMuted) strings.scopeOff else strings.scopeOn, variant = TextVariant.Muted)
                    Switch(
                        checked = projectMuted,
                        onCheckedChange = { muted ->
                            save(
                                projects = NotificationPolicyDoc.withScope(
                                    current.projects,
                                    item.projectId,
                                    NotificationPolicyDoc.withMute(projectScope, muted),
                                ),
                            )
                        },
                        enabled = !saving,
                        contentDescription = strings.notificationsMuteProject,
                        modifier = Modifier.testTag("notify:mute-project"),
                    )
                }

                if (current.shadowedByEnvironment) {
                    Text(
                        text = strings.notificationsEnvPinnedShort,
                        variant = TextVariant.Small,
                        color = Kit.colors.destructive,
                        modifier = Modifier.testTag("notify:env-pinned"),
                    )
                }

                onOpenAllSettings?.let { open ->
                    Button(
                        text = strings.notificationsAllSettings,
                        onClick = open,
                        variant = ButtonVariant.Link,
                        modifier = Modifier.testTag("notify:all-settings"),
                    )
                }
            }
        }
    }
}

/** One rule as four chips: the three values the policy has, plus "as in general" for removing it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NotifyRule(
    title: String,
    subtitle: String,
    value: String?,
    enabled: Boolean,
    tagPrefix: String,
    onSelect: (String?) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title)
            Text(subtitle, variant = TextVariant.Muted)
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
        ) {
            // Absence is a value here, and the first one: "no rule of its own" is where most rows
            // stand, and a person undoing a mute needs it to be as reachable as setting one.
            // A chip has no disabled state, so a write in flight is refused in the handler.
            val options = listOf(
                Triple(null, "inherit", strings.channelInherit),
                Triple("on", "on", strings.channelSend),
                Triple("silent", "silent", strings.channelSendSilently),
                Triple("off", "off", strings.channelDoNotSend),
            )
            options.forEach { (option, tag, label) ->
                Chip(
                    text = label,
                    selected = value == option,
                    onClick = { if (enabled) onSelect(option) },
                    modifier = Modifier.testTag("$tagPrefix-$tag"),
                )
            }
        }
    }
}
