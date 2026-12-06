package com.example.app.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.composables.icons.lucide.FileDiff
import com.composables.icons.lucide.GitBranch
import com.composables.icons.lucide.GitPullRequestArrow
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.TriangleAlert
import com.example.app.data.ProposalDto
import com.example.app.i18n.strings
import cx.m42.superizer.kit.Button
import cx.m42.superizer.kit.ButtonVariant
import cx.m42.superizer.kit.Field
import cx.m42.superizer.kit.Input
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.Panel
import cx.m42.superizer.kit.Pill
import cx.m42.superizer.kit.Text
import cx.m42.superizer.kit.TextVariant
import cx.m42.superizer.kit.Tone

/**
 * The decision block of a workspace proposal: approve (commit + push by the pinned worker) or
 * reject (reset the workspace). Shown on the run's page when its proposal still needs a person —
 * `waiting_review` and `push_failed` offer both, `reset_failed` only the retryable reject. A
 * revision the server marks not `approvable` (the run touched no file) offers the reject alone:
 * there is nothing to push, and only the worker's directory is still held.
 *
 * Both actions confirm in place rather than in a dialog: approve expands into the editable commit
 * message / target branch first, reject into a one-line "sure?" — and that confirming reject is the
 * one destructive button here, since it is the step that resets the directory. The revision travels
 * with either decision, so a phone looking at yesterday's revision gets the server's 409 instead of
 * pushing something unseen.
 *
 * Test tags: `proposal:section`, `proposal:facts`, `proposal:error`, `proposal:approve`,
 * `proposal:reject`, `proposal:commit-message`, `proposal:branch`, `proposal:confirm`,
 * `proposal:submit`, `proposal:back`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProposalReviewSection(
    proposal: ProposalDto,
    busy: Boolean,
    /**
     * Which half of the block to open with. The inbox card already asked "approve or reject" with
     * its own two buttons, and repeating that question inside the block it just opened would cost
     * a second tap for nothing; the run screen passes nothing and gets both buttons.
     */
    initialMode: String? = null,
    onApprove: (revision: Int, targetBranch: String?, commitMessage: String?) -> Unit,
    onReject: (revision: Int) -> Unit,
) {
    val canApprove = proposal.approvable && proposal.status in listOf("waiting_review", "push_failed")
    val canReject = proposal.status in listOf("waiting_review", "push_failed", "reset_failed")
    if (!canApprove && !canReject) return

    var mode by remember(proposal.id, proposal.revision, proposal.status, initialMode) {
        // A mode the proposal's status does not offer is ignored rather than shown empty.
        mutableStateOf(initialMode?.takeIf { (it == "approve" && canApprove) || (it == "reject" && canReject) })
    }
    var commitMessage by remember(proposal.id, proposal.revision) { mutableStateOf(proposal.commitMessage ?: "") }
    var targetBranch by remember(proposal.id, proposal.revision) { mutableStateOf(proposal.targetBranch ?: "") }

    val failed = proposal.status == "push_failed" || proposal.status == "reset_failed"
    Panel(
        modifier = Modifier.fillMaxWidth().testTag("proposal:section"),
        title = when (proposal.status) {
            "push_failed" -> strings.proposalTitlePushFailed
            "reset_failed" -> strings.proposalTitleResetFailed
            else -> strings.proposalTitleWaiting
        },
        icon = if (failed) Lucide.TriangleAlert else Lucide.GitPullRequestArrow,
        gap = Kit.spacing.md,
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth().testTag("proposal:facts"),
            horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
        ) {
            Pill(strings.proposalRevision(proposal.revision), Tone.Muted)
            proposal.diff?.let { diff ->
                val stats = diff.stats
                Pill(
                    text = if (stats != null) strings.proposalFileStats(stats.files, stats.insertions, stats.deletions)
                    else strings.proposalOperations(diff.operations),
                    tone = Tone.Muted,
                    icon = Lucide.FileDiff,
                )
            }
            proposal.targetBranch?.takeIf { it.isNotBlank() }?.let {
                Pill(strings.proposalBranch(it), Tone.Muted, icon = Lucide.GitBranch)
            }
        }
        proposal.lastError?.takeIf { it.isNotBlank() }?.let {
            Text(
                text = it,
                variant = TextVariant.Small,
                color = Kit.colors.destructive,
                modifier = Modifier.testTag("proposal:error"),
            )
        }

        when (mode) {
            "approve" -> {
                Field(label = strings.proposalCommitMessage) {
                    Input(
                        value = commitMessage,
                        onValueChange = { commitMessage = it },
                        label = strings.proposalCommitMessage,
                        enabled = !busy,
                        singleLine = false,
                        minLines = 2,
                        modifier = Modifier.testTag("proposal:commit-message"),
                    )
                }
                if (proposal.targetMode == "new") {
                    Field(label = strings.proposalBranchLabel) {
                        Input(
                            value = targetBranch,
                            onValueChange = { targetBranch = it },
                            label = strings.proposalBranchLabel,
                            enabled = !busy,
                            leadingIcon = Lucide.GitBranch,
                            modifier = Modifier.testTag("proposal:branch"),
                        )
                    }
                }
                DecisionButtons(
                    submit = if (busy) strings.sending else strings.proposalPush,
                    busy = busy,
                    submitEnabled = !busy,
                    onSubmit = {
                        onApprove(
                            proposal.revision,
                            targetBranch.trim().takeIf { it.isNotBlank() },
                            commitMessage.trim().takeIf { it.isNotBlank() },
                        )
                    },
                    onBack = { mode = null },
                    tagPrefix = "proposal",
                )
            }

            "reject" -> {
                Text(strings.proposalRejectConfirm, modifier = Modifier.testTag("proposal:confirm"))
                DecisionButtons(
                    submit = if (busy) strings.sending else strings.proposalRejectSubmit,
                    busy = busy,
                    submitEnabled = !busy,
                    onSubmit = { onReject(proposal.revision) },
                    onBack = { mode = null },
                    tagPrefix = "proposal",
                    destructive = true,
                )
            }

            else -> FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
            ) {
                if (canApprove) {
                    Button(
                        text = strings.proposalApprove,
                        onClick = { mode = "approve" },
                        enabled = !busy,
                        modifier = Modifier.testTag("proposal:approve"),
                    )
                }
                if (canReject) {
                    Button(
                        text = if (proposal.status == "reset_failed") strings.proposalRejectRetry
                        else strings.proposalReject,
                        onClick = { mode = "reject" },
                        // With nothing to approve the reject is the block's only way forward, and a
                        // lone outlined button would read as a secondary one with no primary beside it.
                        variant = if (canApprove) ButtonVariant.Outline else ButtonVariant.Default,
                        enabled = !busy,
                        modifier = Modifier.testTag("proposal:reject"),
                    )
                }
            }
        }
    }
}
