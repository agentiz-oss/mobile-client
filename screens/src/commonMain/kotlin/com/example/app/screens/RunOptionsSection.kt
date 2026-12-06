package com.example.app.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.example.app.data.RunOptionsDto
import com.example.app.i18n.strings
import cx.m42.superizer.kit.Chip
import cx.m42.superizer.kit.FactRow
import cx.m42.superizer.kit.Field
import cx.m42.superizer.kit.Grid
import cx.m42.superizer.kit.Icon
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.Panel
import cx.m42.superizer.kit.Select
import cx.m42.superizer.kit.SelectOption
import cx.m42.superizer.kit.Text
import cx.m42.superizer.kit.TextVariant
import cx.m42.superizer.kit.byWindow
import cx.m42.superizer.kit.kitClickable
import cx.m42.superizer.kit.textStyles

/**
 * What the next launch will use, and the three things a person may change about it.
 *
 * Null everywhere means "как настроен пайплайн" — the launch then sends nothing and the run is
 * byte-identical to what the button did before this block existed.
 */
data class RunChoice(
    val workerId: String? = null,
    val executorKey: String? = null,
    val model: String? = null,
    val reasoningLevel: String? = null,
)

/** What a `Select` stores for "not chosen": its value is a plain string, and null has no spelling there. */
private const val AS_PIPELINE = ""

/**
 * Collapsed, this is one line naming the runner, the model and the thinking level the run will
 * actually get — the question "чем оно сейчас поедет" used to have no answer on the phone at all.
 * Its header opens the pickers; nothing is chosen until somebody picks, so the launch button keeps
 * working exactly as before for anyone who never opens it.
 *
 * The runner and the model are lists that grow with the fleet, so they are `Select`s (a dropdown
 * in a wide window, a sheet on a phone); the reasoning level is four words and stays a row of chips.
 * With [enabled] off — a launch is in flight — the pickers are replaced by what was chosen, read-only.
 *
 * Tags: `run-options:toggle`, `run-options:harness`, `run-options:model`, `run-options:level-<value>`
 * (`run-options:level-default` for "as the pipeline says").
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RunOptionsSection(
    options: RunOptionsDto,
    choice: RunChoice,
    expanded: Boolean,
    enabled: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onChoice: (RunChoice) -> Unit,
) {
    val executor = options.executors.firstOrNull {
        it.workerId == choice.workerId && it.executorKey == choice.executorKey
    }
    // A chosen runner decides which models are on offer; with none chosen that is the pipeline's
    // own harness, which is also the one the defaults were resolved from.
    val harnessKey = executor?.harnessKey ?: options.defaults.harnessKey
    val harness = options.harnesses.firstOrNull { it.key == harnessKey }
    val harnessTitle = executor?.title ?: harness?.title ?: options.defaults.harnessTitle
    val model = choice.model ?: options.defaults.model
    val levelTitle = choice.reasoningLevel
        ?.let { value -> options.reasoningLevels.firstOrNull { it.value == value }?.title ?: value }

    val summary = listOfNotNull(
        harnessTitle ?: strings.runOptionsPipelineHarness,
        model ?: strings.runOptionsPipelineModel,
        levelTitle?.let(strings::runOptionsLevelSummary) ?: strings.runOptionsCliLevel,
    ).joinToString(" · ")

    Panel(modifier = Modifier.fillMaxWidth().testTag("run-options:panel"), flush = true) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("run-options:toggle")
                .kitClickable { onExpandedChange(!expanded) }
                .defaultMinSize(minHeight = 56.dp)
                .padding(horizontal = Kit.spacing.lg, vertical = Kit.spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Kit.spacing.md),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (expanded) strings.runOptionsTitle else strings.runOptionsSummary(summary),
                    style = Kit.textStyles.label,
                )
                if (!expanded) Text(text = strings.runOptionsHint, variant = TextVariant.Muted)
            }
            Icon(
                if (expanded) Lucide.ChevronDown else Lucide.ChevronRight,
                contentDescription = null,
                size = 16.dp,
                tint = Kit.colors.mutedForeground,
            )
        }

        if (!expanded) return@Panel

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = Kit.spacing.lg, end = Kit.spacing.lg, bottom = Kit.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Kit.spacing.lg),
        ) {
            val executorOptions = listOf(SelectOption(AS_PIPELINE, defaultLabel(options.defaults.harnessTitle))) +
                // The worker stays in the label, not in a hint: two machines with the same executor
                // must still read as two choices once the list is closed.
                options.executors.map { SelectOption("${it.workerId}:${it.executorKey}", "${it.title} · ${it.workerName}") }
            val models = harness?.models.orEmpty()
            val modelOptions = listOf(SelectOption(AS_PIPELINE, defaultLabel(options.defaults.model))) +
                models.map { SelectOption(it.id, it.title.ifBlank { it.id }) }

            // Two short fields share a row where there is room for both.
            Grid(columns = byWindow(1, 2, 2), gap = Kit.spacing.lg) {
                if (options.executors.isNotEmpty()) {
                    Picker(
                        title = strings.runOptionsHarness,
                        options = executorOptions,
                        selected = choice.workerId?.let { "$it:${choice.executorKey}" } ?: AS_PIPELINE,
                        enabled = enabled,
                        tag = "run-options:harness",
                        onSelect = { value ->
                            val picked = options.executors.firstOrNull { "${it.workerId}:${it.executorKey}" == value }
                            // Switching runners drops a model picked for the previous one: model ids
                            // are harness vocabulary, and "gpt-5.5" sent to Claude is a failed run.
                            onChoice(
                                choice.copy(
                                    workerId = picked?.workerId,
                                    executorKey = picked?.executorKey,
                                    model = if (picked?.harnessKey == harnessKey) choice.model else null,
                                ),
                            )
                        },
                    )
                }
                if (models.isNotEmpty()) {
                    Picker(
                        title = strings.runOptionsModel,
                        options = modelOptions,
                        selected = choice.model ?: AS_PIPELINE,
                        enabled = enabled,
                        tag = "run-options:model",
                        onSelect = { value -> onChoice(choice.copy(model = value.takeIf { it != AS_PIPELINE })) },
                    )
                }
            }

            val levels = options.reasoningLevels.filter { level ->
                harness == null || harness.reasoningLevels.isEmpty() || level.value in harness.reasoningLevels
            }
            if (levels.isNotEmpty()) {
                Field(label = strings.runOptionsLevel) {
                    FlowRow(
                        // The kit's own spelling of "disabled": half opacity, taps ignored.
                        modifier = Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.5f),
                        horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
                    ) {
                        Chip(
                            text = strings.runOptionsDefault,
                            selected = choice.reasoningLevel == null,
                            onClick = { if (enabled) onChoice(choice.copy(reasoningLevel = null)) },
                            modifier = Modifier.testTag("run-options:level-default"),
                        )
                        levels.forEach { level ->
                            Chip(
                                text = level.title.ifBlank { level.value },
                                selected = choice.reasoningLevel == level.value,
                                onClick = { if (enabled) onChoice(choice.copy(reasoningLevel = level.value)) },
                                modifier = Modifier.testTag("run-options:level-${level.value}"),
                            )
                        }
                    }
                }
            }

            if (options.stages.size > 1) {
                Text(text = strings.runOptionsAppliesToStages(options.stages.size), variant = TextVariant.Muted)
            }
        }
    }
}

/** The "не выбрано" option names what the pipeline itself would use, so the field has no blank end. */
private fun defaultLabel(value: String?): String =
    if (value.isNullOrBlank()) strings.runOptionsAsPipeline else strings.runOptionsAsPipelineNamed(value)

/**
 * One choice out of a list under its caption. The kit's `Select` has no disabled state, so while a
 * launch is in flight the field gives way to the chosen value as a plain fact — which is also the
 * honest picture: at that moment it is no longer a choice.
 */
@Composable
private fun Picker(
    title: String,
    options: List<SelectOption>,
    selected: String,
    enabled: Boolean,
    tag: String,
    onSelect: (String) -> Unit,
) {
    if (enabled) {
        Field(label = title) {
            Select(
                value = selected,
                options = options,
                onSelect = onSelect,
                title = title,
                modifier = Modifier.fillMaxWidth().testTag(tag),
            )
        }
    } else {
        FactRow(
            label = title,
            value = options.firstOrNull { it.value == selected }?.label ?: selected,
            modifier = Modifier.testTag(tag),
        )
    }
}
