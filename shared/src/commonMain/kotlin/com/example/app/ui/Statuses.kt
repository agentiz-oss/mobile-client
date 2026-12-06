package com.example.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.CircleDot
import com.composables.icons.lucide.CircleMinus
import com.composables.icons.lucide.CircleX
import com.composables.icons.lucide.Lucide
import com.example.app.i18n.strings
import cx.m42.superizer.kit.Icon
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.Pill
import cx.m42.superizer.kit.StatusBadge
import cx.m42.superizer.kit.Text
import cx.m42.superizer.kit.TextVariant
import cx.m42.superizer.kit.Tone
import cx.m42.superizer.kit.color
import cx.m42.superizer.kit.textColor

/**
 * The run states during which the app keeps polling. Shared by the task screen (which polls for
 * whichever run is newest), the run board and a single run's page.
 *
 * `waiting_input` belongs here even though nothing is executing: the run is paused on a question
 * and resumes the moment it is answered, so treating it as finished would stop polling exactly when
 * the screen most needs to keep refreshing.
 */
val ACTIVE_RUN_STATES: Set<String> = setOf("pending", "running", "waiting_input")

/**
 * The one status dictionary of the app: the value the *server* sends → the tone it wears. The key
 * is the server's own word, so a status reaches the screen without a translation on the way; the
 * label comes from the string tables ([com.example.app.i18n.Strings.runState] / `taskState`), and a
 * value neither knows is printed as it is — a state this build has never heard of is still a state.
 *
 * Covers runs, stages, tasks, proposals and approvals: they share words, and where they do they
 * mean the same thing.
 */
fun statusTone(status: String): Tone = when (status) {
    "succeeded", "applied", "approved", "done", "pushed" -> Tone.Success
    "failed", "push_failed", "reset_failed", "error" -> Tone.Danger
    // The states that wait on a person: the one use of the "needs you" blue.
    "waiting_input", "waiting_review" -> Tone.Running
    "running", "continuing", "apply_queued", "reset_queued", "working" -> Tone.Warn
    "cancelled", "skipped", "rejected", "ignored", "new" -> Tone.Muted
    "pending", "queued" -> Tone.Neutral
    else -> Tone.Neutral
}

/** The word and tone a run's status wears, shared by the badge and a run page's facts. */
fun runStatusPresentation(status: String): Pair<String, Tone> =
    (strings.runState(status) ?: status) to statusTone(status)

/** A run's (or a stage's) status: the kit's one look of a status, the same in a list and on a record. */
@Composable
fun RunStatusBadge(status: String, modifier: Modifier = Modifier) {
    val (label, tone) = runStatusPresentation(status)
    StatusBadge(label, tone, modifier)
}

/** Pipeline status of a task. */
@Composable
fun TaskStatusBadge(status: String, modifier: Modifier = Modifier) {
    StatusBadge(strings.taskState(status) ?: status, statusTone(status), modifier)
}

/**
 * The state disc a run or a stage wears at the head of a list row — GitHub's workflow list read onto
 * Agentiz statuses. Verdicts are discs, in-flight states are dots.
 */
@Composable
fun StatusIcon(status: String, size: Dp = 18.dp) {
    val tone = statusTone(status)
    val icon: ImageVector = when (tone) {
        Tone.Success -> Lucide.CircleCheck
        Tone.Danger -> Lucide.CircleX
        Tone.Muted -> Lucide.CircleMinus
        else -> Lucide.CircleDot
    }
    Icon(icon, contentDescription = null, size = size, tint = if (tone == Tone.Neutral) Kit.colors.mutedForeground else tone.color())
}

/**
 * A capsule of metadata under a row's title — "5 мин 27 с" with a stopwatch, a date with a
 * calendar. Always muted: a chip is background information by definition.
 */
@Composable
fun MetaChip(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier) {
    Pill(text, Tone.Muted, modifier, icon)
}

/** One cell of a [FactGrid]. [tone] tints the value — a status fact wears its state colour. */
data class Fact(val label: String, val value: String, val tone: Tone? = null)

/**
 * The headline numbers of a record as equal columns split by hairlines — Status / Duration /
 * Tokens. Facts a screen has no value for are simply not passed; the grid divides whatever arrives.
 */
@Composable
fun FactGrid(facts: List<Fact>, modifier: Modifier = Modifier) {
    if (facts.isEmpty()) return
    Row(modifier = modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        facts.forEachIndexed { index, fact ->
            if (index > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(Kit.colors.border))
            Column(
                modifier = Modifier.weight(1f).padding(horizontal = Kit.spacing.md, vertical = Kit.spacing.sm),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(text = fact.label, variant = TextVariant.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = fact.value,
                    variant = TextVariant.Small,
                    color = fact.tone?.takeIf { it != Tone.Neutral }?.textColor() ?: Kit.colors.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** A row's status line: the disc and its word, where a full badge would be too heavy. */
@Composable
fun StatusLine(status: String, label: String = strings.runState(status) ?: status) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StatusIcon(status, size = 15.dp)
        Text(label, variant = TextVariant.Small, color = statusTone(status).let { if (it == Tone.Neutral) Kit.colors.mutedForeground else it.textColor() })
    }
}
