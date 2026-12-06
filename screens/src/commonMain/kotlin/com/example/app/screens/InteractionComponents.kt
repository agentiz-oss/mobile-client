package com.example.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.Lucide
import com.example.app.data.InteractionDto
import com.example.app.format.formatRemaining
import com.example.app.format.formatTimestamp
import com.example.app.i18n.strings
import cx.m42.superizer.kit.Button
import cx.m42.superizer.kit.ButtonSize
import cx.m42.superizer.kit.ButtonVariant
import cx.m42.superizer.kit.Card
import cx.m42.superizer.kit.ChoiceItem
import cx.m42.superizer.kit.Field
import cx.m42.superizer.kit.Icon
import cx.m42.superizer.kit.Input
import cx.m42.superizer.kit.ItemGroup
import cx.m42.superizer.kit.ItemSeparator
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.LocalContentColor
import cx.m42.superizer.kit.StatusBadge
import cx.m42.superizer.kit.Switch
import cx.m42.superizer.kit.Text
import cx.m42.superizer.kit.TextVariant
import cx.m42.superizer.kit.Tone
import cx.m42.superizer.kit.kitClickable
import cx.m42.superizer.kit.palette
import cx.m42.superizer.kit.textColor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject

/**
 * An agent's question, rendered from the JSON Schema the server sent with it.
 *
 * The schema is authored by whatever agent asked, so the app deliberately renders the handful of
 * shapes a phone can present honestly — text, number, yes/no, a fixed list of choices — and falls
 * back to a raw JSON box for anything else rather than dropping the field. The server validates the
 * answer against the same schema either way, so a fallback answer is checked exactly as strictly as
 * a rendered one; what the fallback avoids is *silently* submitting a form the user could not see.
 */

/** The kinds of field the form renders natively; everything else becomes [FieldKind.RAW]. */
enum class FieldKind { TEXT, NUMBER, BOOLEAN, CHOICE, RAW }

/** The value a [FieldKind.CHOICE] field holds while "Other" is selected instead of an option. */
const val OTHER_SELECTION: String = "other"

/**
 * One option of a choice field. [value] is the JSON the answer must carry — a schema commonly pairs
 * a compact `const` with a human-readable `title`, and submitting the title is exactly what the
 * server rejects.
 */
data class InteractionChoice(
    val value: JsonElement,
    val label: String,
    val description: String?,
)

/**
 * One property of `requestedSchema.properties`, reduced to what the renderer needs.
 *
 * [otherName] is the sibling property a free-text "Other" answer goes into: Codex splits such a
 * question into the choice itself plus a `<name>__other` field, and renders as one control here.
 */
data class InteractionField(
    val name: String,
    val title: String,
    val description: String?,
    val kind: FieldKind,
    val choices: List<InteractionChoice>,
    val otherName: String?,
    val required: Boolean,
    val initial: String,
)

private val compactJson = Json

/** A schema value as editable text: primitives as themselves, anything else as its JSON. */
private fun JsonElement.asText(): String = when (this) {
    is JsonPrimitive -> if (this is JsonNull) "" else content
    else -> compactJson.encodeToString(JsonElement.serializer(), this)
}

private fun JsonObject.stringField(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.takeIf { it.isNotBlank() }

/** The `_meta.codex` annotations Codex attaches to the two halves of an "Other" question. */
private fun JsonObject.codexMeta(): JsonObject? = (this["_meta"] as? JsonObject)?.get("codex") as? JsonObject

/** The question this property carries the free-text answer for, if it is such a sibling. */
private fun JsonObject.otherAnswerFor(): String? {
    val codex = codexMeta() ?: return null
    if ((codex["isOtherAnswer"] as? JsonPrimitive)?.booleanOrNull != true) return null
    return (codex["questionId"] as? JsonPrimitive)?.takeIf { it.isString }?.content
}

/**
 * The options of a choice field. `oneOf` comes first because that is what ACP agents emit: a
 * compact `const` to submit next to the title a person reads. A bare `enum` keeps its values as
 * they are typed in the schema — a numeric option must not turn into the string of its digits.
 */
private fun choicesOf(definition: JsonObject): List<InteractionChoice> {
    val oneOf = (definition["oneOf"] as? JsonArray)?.mapNotNull { entry ->
        val option = entry as? JsonObject ?: return@mapNotNull null
        val const = option["const"] ?: return@mapNotNull null
        InteractionChoice(
            value = const,
            label = option.stringField("title") ?: const.asText(),
            description = option.stringField("description"),
        )
    } ?: emptyList()
    if (oneOf.isNotEmpty()) return oneOf
    return (definition["enum"] as? JsonArray)
        ?.map { InteractionChoice(value = it, label = it.asText(), description = null) }
        ?: emptyList()
}

/** The form to render for this question, in the order the schema declares its properties. */
fun InteractionDto.formFields(): List<InteractionField> {
    val properties = requestedSchema["properties"] as? JsonObject ?: return emptyList()
    val required = (requestedSchema["required"] as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.content }
        ?.toSet()
        ?: emptySet()

    // A `<question>__other` property is not a question of its own — it is the "Other" branch of
    // the one it names, and is rendered inside it rather than as a second, cryptically named field.
    val otherOf = properties.mapNotNull { (name, raw) ->
        (raw as? JsonObject)?.otherAnswerFor()?.let { question -> question to name }
    }.toMap()
    val otherNames = otherOf.values.toSet()

    return properties.mapNotNull { (name, raw) ->
        if (name in otherNames) return@mapNotNull null
        val definition = raw as? JsonObject ?: JsonObject(emptyMap())
        // `type` may legitimately be a list ("string" or null); only a plain scalar is rendered
        // natively, the union falls through to the raw box.
        val type = definition.stringField("type")
        val choices = choicesOf(definition)
        val kind = when {
            choices.isNotEmpty() -> FieldKind.CHOICE
            type == "boolean" -> FieldKind.BOOLEAN
            type == "number" || type == "integer" -> FieldKind.NUMBER
            // An untyped property is a free-text one in practice; every ACP form seen so far names
            // its type, and guessing "raw JSON" for the omission would be hostile to the reader.
            type == "string" || type == null -> FieldKind.TEXT
            else -> FieldKind.RAW
        }
        val default = definition["default"]
        InteractionField(
            name = name,
            title = definition.stringField("title") ?: name,
            description = definition.stringField("description"),
            kind = kind,
            choices = choices,
            otherName = otherOf[name],
            required = name in required,
            initial = when {
                // A choice is held as the index of the picked option, so the answer can carry the
                // option's own JSON value rather than whatever its label happened to say.
                kind == FieldKind.CHOICE ->
                    choices.indexOfFirst { it.value == default }.takeIf { it >= 0 }?.toString() ?: ""
                default != null -> default.asText()
                kind == FieldKind.BOOLEAN -> "false"
                else -> ""
            },
        )
    }
}

/** The free text typed into a choice field's "Other" branch, if there is one. */
private fun InteractionField.otherText(values: Map<String, String>): String =
    otherName?.let { values[it] }?.trim().orEmpty()

/** The option currently picked, or null while none is (including when "Other" is). */
private fun InteractionField.pickedChoice(values: Map<String, String>): InteractionChoice? =
    (values[name] ?: initial).toIntOrNull()?.let { choices.getOrNull(it) }

/**
 * The `content` object for an `accept`. A blank optional field is left out entirely rather than
 * submitted as an empty string: `""` is a value a schema can reject, absence is what "not filled in"
 * actually means.
 */
fun buildAnswerContent(fields: List<InteractionField>, values: Map<String, String>): JsonObject =
    buildJsonObject {
        fields.forEach { field ->
            val text = values[field.name] ?: field.initial
            if (field.kind == FieldKind.CHOICE) {
                val other = field.otherText(values)
                // "Other" replaces the option instead of accompanying it: the agent reads the
                // sibling field, and the choice — optional in exactly this schema — would only give
                // the server's validator an empty value to reject.
                if (field.otherName != null && (text == OTHER_SELECTION || text.isBlank()) && other.isNotEmpty()) {
                    put(field.otherName, JsonPrimitive(other))
                    return@forEach
                }
                // The option's own JSON, not its label and not a string of it: `oneOf` consts and
                // numeric `enum` values are compared by value on the server.
                field.pickedChoice(values)?.let { put(field.name, it.value) }
                return@forEach
            }
            if (field.kind != FieldKind.BOOLEAN && text.isBlank()) return@forEach
            when (field.kind) {
                FieldKind.BOOLEAN -> put(field.name, JsonPrimitive(text.equals("true", ignoreCase = true)))
                FieldKind.NUMBER -> {
                    val number: Number? = text.toLongOrNull() ?: text.toDoubleOrNull()
                    // Unparseable text is sent as typed rather than dropped: the server's schema
                    // error names the field, which is a better answer than a silently missing key.
                    put(field.name, if (number != null) JsonPrimitive(number) else JsonPrimitive(text))
                }
                FieldKind.RAW -> put(
                    field.name,
                    runCatching { compactJson.parseToJsonElement(text) }.getOrElse { JsonPrimitive(text) },
                )
                else -> put(field.name, JsonPrimitive(text))
            }
        }
    }

/**
 * Fields that still block sending. Booleans always hold a value, so they can never be missing; a
 * choice always does, whether the schema marks it required or not — an unanswered question submitted
 * as an empty form is accepted by the server and read by the agent as "no preference", which is a
 * worse outcome than a disabled button.
 */
fun missingRequired(fields: List<InteractionField>, values: Map<String, String>): List<InteractionField> =
    fields.filter { field ->
        when (field.kind) {
            FieldKind.BOOLEAN -> false
            FieldKind.CHOICE -> field.pickedChoice(values) == null && field.otherText(values).isEmpty()
            else -> field.required && (values[field.name] ?: field.initial).isBlank()
        }
    }

/**
 * One unanswered question with its form and the three ways out of it.
 *
 * "Answer" sends the form, "Skip" (decline) and "Cancel" let the agent continue without one — all
 * three unblock the run, which is why none of them is hidden behind a menu. Answering is the one
 * primary action; the two ways of not answering sit under it as equals of each other.
 *
 * Test tags: `interaction:card`, `interaction:message`, `interaction:context`,
 * `interaction:field-<name>` (the input, the switch), `interaction:choice-<name>-<index>`,
 * `interaction:choice-<name>-other`, `interaction:other-<name>`, `interaction:no-fields`,
 * `interaction:deadline`, `interaction:missing`, `interaction:answer`, `interaction:skip`,
 * `interaction:cancel`.
 */
@Composable
fun InteractionCard(
    interaction: InteractionDto,
    busy: Boolean,
    onAnswer: (action: String, content: JsonObject?) -> Unit,
    showContext: Boolean = false,
    onOpenTask: (() -> Unit)? = null,
) {
    val fields = remember(interaction.id, interaction.requestedSchema) { interaction.formFields() }
    // Keyed by the question, not by the list position: the task screen re-polls every two seconds
    // and half-typed input must survive every one of those refreshes.
    val values = remember(interaction.id) {
        mutableStateMapOf<String, String>().apply { fields.forEach { put(it.name, it.initial) } }
    }
    val missing = missingRequired(fields, values)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(Kit.shapes.xl)
            .background(Kit.colors.card)
            // A pending question is the one thing on the screen that is actively holding work up,
            // so it gets the accent border rather than the neutral one every other card wears.
            .border(1.dp, Kit.palette.brandBorder, Kit.shapes.xl)
            .padding(Kit.spacing.lg)
            .testTag("interaction:card"),
        verticalArrangement = Arrangement.spacedBy(Kit.spacing.lg),
    ) {
        CompositionLocalProvider(LocalContentColor provides Kit.colors.onCard) {
            Column(verticalArrangement = Arrangement.spacedBy(Kit.spacing.xs)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusBadge(strings.interactionWaiting, Tone.Running)
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                        formatTimestamp(interaction.createdAt)?.let { Text(it, variant = TextVariant.Muted) }
                    }
                }
                val origin = listOfNotNull(
                    interaction.stageRole?.takeIf { it.isNotBlank() },
                    interaction.source.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                if (origin.isNotEmpty()) Text(origin, variant = TextVariant.Muted)

                if (showContext) {
                    val context = listOfNotNull(
                        interaction.projectName?.takeIf { it.isNotBlank() },
                        interaction.taskTitle?.takeIf { it.isNotBlank() },
                    ).joinToString(" → ")
                    if (context.isNotEmpty()) {
                        if (onOpenTask != null) {
                            Text(
                                text = context,
                                variant = TextVariant.Small,
                                color = Kit.palette.onBrandSoft,
                                modifier = Modifier
                                    .kitClickable(shape = Kit.shapes.sm, onClick = onOpenTask)
                                    .testTag("interaction:context"),
                            )
                        } else {
                            Text(context, variant = TextVariant.Muted, modifier = Modifier.testTag("interaction:context"))
                        }
                    }
                }
            }

            // Agents ask in Markdown — a list of options, a path in backticks — so the question is
            // rendered as such rather than shown with its punctuation.
            MarkdownText(
                text = interaction.message,
                modifier = Modifier.testTag("interaction:message"),
                style = Kit.typography.p,
                color = Kit.colors.foreground,
            )

            fields.forEach { field ->
                FieldEditor(
                    field = field,
                    value = values[field.name] ?: field.initial,
                    otherValue = field.otherName?.let { values[it] }.orEmpty(),
                    enabled = !busy,
                    onValueChange = { values[field.name] = it },
                    onOtherChange = { text -> field.otherName?.let { values[it] = text } },
                )
            }

            if (fields.isEmpty()) {
                Text(strings.interactionNoFields, variant = TextVariant.Muted, modifier = Modifier.testTag("interaction:no-fields"))
            }

            val deadline = formatTimestamp(interaction.expiresAt)
            if (deadline != null) {
                // The run is cancelled when this passes, so it is a consequence, not a footnote.
                val left = formatRemaining(interaction.expiresAt).orEmpty()
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Lucide.Clock, contentDescription = null, size = 16.dp, tint = Tone.Warn.textColor())
                    Text(
                        text = strings.interactionDeadline(deadline, left),
                        variant = TextVariant.Muted,
                        modifier = Modifier.testTag("interaction:deadline"),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm)) {
                if (missing.isNotEmpty()) {
                    Text(
                        text = strings.interactionMissing(missing.joinToString(", ") { it.title }),
                        variant = TextVariant.Muted,
                        modifier = Modifier.testTag("interaction:missing"),
                    )
                }
                Button(
                    text = strings.interactionAnswer,
                    onClick = { onAnswer("accept", buildAnswerContent(fields, values)) },
                    size = ButtonSize.Lg,
                    enabled = !busy && missing.isEmpty(),
                    loading = busy,
                    modifier = Modifier.fillMaxWidth().testTag("interaction:answer"),
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm)) {
                    Button(
                        text = strings.interactionSkip,
                        onClick = { onAnswer("decline", null) },
                        variant = ButtonVariant.Outline,
                        enabled = !busy,
                        modifier = Modifier.weight(1f).testTag("interaction:skip"),
                    )
                    Button(
                        text = strings.interactionCancel,
                        onClick = { onAnswer("cancel", null) },
                        variant = ButtonVariant.Outline,
                        enabled = !busy,
                        modifier = Modifier.weight(1f).testTag("interaction:cancel"),
                    )
                }
            }
        }
    }
}

@Composable
private fun FieldEditor(
    field: InteractionField,
    value: String,
    otherValue: String,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
    onOtherChange: (String) -> Unit,
) {
    val label = if (field.required) "${field.title} *" else field.title
    when (field.kind) {
        // A yes/no is a switch, the same way everywhere in the app; the word beside it says which
        // of the two answers will be sent, since "off" alone does not read as "no".
        FieldKind.BOOLEAN -> Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Kit.spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val checked = value.equals("true", ignoreCase = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Kit.spacing.xs)) {
                Text(label, variant = TextVariant.Small)
                FieldHint(field.description)
            }
            Text(if (checked) strings.yes else strings.no, variant = TextVariant.Muted)
            Switch(
                checked = checked,
                onCheckedChange = { onValueChange(it.toString()) },
                enabled = enabled,
                contentDescription = field.title,
                modifier = Modifier.testTag("interaction:field-${field.name}"),
            )
        }

        FieldKind.CHOICE -> Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Kit.spacing.xs)) {
                Text(label, variant = TextVariant.Small)
                FieldHint(field.description)
            }
            // Options are addressed by position, so an option's own value — which may be a number
            // or any other JSON — never has to survive a round trip through the UI as text.
            ItemGroup {
                field.choices.forEachIndexed { index, choice ->
                    if (index > 0) ItemSeparator()
                    ChoiceItem(
                        title = choice.label,
                        selected = value == index.toString(),
                        onClick = { onValueChange(index.toString()) },
                        enabled = enabled,
                        modifier = Modifier.testTag("interaction:choice-${field.name}-$index"),
                    )
                }
                if (field.otherName != null) {
                    if (field.choices.isNotEmpty()) ItemSeparator()
                    ChoiceItem(
                        title = strings.interactionOwnOption,
                        selected = value == OTHER_SELECTION,
                        onClick = { onValueChange(OTHER_SELECTION) },
                        enabled = enabled,
                        modifier = Modifier.testTag("interaction:choice-${field.name}-other"),
                    )
                }
            }
            // Only what the picked option says about itself; the descriptions of the others would
            // turn a question into a wall of text on a phone.
            FieldHint(field.choices.getOrNull(value.toIntOrNull() ?: -1)?.description)
            if (field.otherName != null && value == OTHER_SELECTION) {
                Field(label = strings.interactionOwnOptionLabel) {
                    Input(
                        value = otherValue,
                        onValueChange = onOtherChange,
                        placeholder = strings.interactionAnswerPlaceholder,
                        label = strings.interactionOwnOptionLabel,
                        enabled = enabled,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        modifier = Modifier.testTag("interaction:other-${field.name}"),
                    )
                }
            }
        }

        else -> Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Kit.spacing.xs)) {
            val raw = field.kind == FieldKind.RAW
            Field(label = label) {
                Input(
                    value = value,
                    onValueChange = onValueChange,
                    placeholder = when (field.kind) {
                        FieldKind.NUMBER -> strings.interactionNumberPlaceholder
                        FieldKind.RAW -> "JSON"
                        else -> strings.interactionAnswerPlaceholder
                    },
                    label = label,
                    enabled = enabled,
                    // A raw field holds a JSON object or array, which never fits on one line.
                    singleLine = !raw,
                    minLines = if (raw) 3 else 1,
                    keyboardOptions = KeyboardOptions(
                        imeAction = ImeAction.Done,
                        keyboardType = if (field.kind == FieldKind.NUMBER) KeyboardType.Number else KeyboardType.Text,
                    ),
                    textStyle = if (raw) Kit.typography.mono else null,
                    modifier = Modifier.testTag("interaction:field-${field.name}"),
                )
            }
            FieldHint(field.description)
        }
    }
}

@Composable
private fun FieldHint(description: String?) {
    val text = description?.takeIf { it.isNotBlank() } ?: return
    // Written by the same agent that wrote the question, in the same Markdown.
    MarkdownText(text = text, style = Kit.typography.muted, color = Kit.colors.mutedForeground)
}

/**
 * A question that is no longer open, as it appears in a run's record: what was asked, what was
 * decided and by whom. Read-only by construction — the server refuses a second answer.
 *
 * Test tags: `interaction:answered`, `interaction:answered-state`.
 */
@Composable
fun AnsweredInteractionRow(interaction: InteractionDto) {
    Card(modifier = Modifier.testTag("interaction:answered")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = interactionStatusLabel(interaction),
                variant = TextVariant.Muted,
                modifier = Modifier.weight(1f).testTag("interaction:answered-state"),
            )
            formatTimestamp(interaction.answeredAt ?: interaction.createdAt)?.let { Text(it, variant = TextVariant.Muted) }
        }
        MarkdownText(text = interaction.message, style = Kit.typography.p, color = Kit.colors.foreground)
    }
}

/**
 * The question a notification pointed at, after somebody else has already dealt with it.
 *
 * Shown instead of nothing: a push that opens an empty inbox looks like the app lost the question,
 * when in fact the run has moved on — and which way it moved is the one thing worth reporting.
 *
 * Test tag: `interaction:closed`.
 */
@Composable
fun ClosedInteractionNote(interaction: InteractionDto) {
    Column(verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm)) {
        Text(
            text = strings.interactionClosed(interactionStatusLabel(interaction)),
            variant = TextVariant.Muted,
            modifier = Modifier.testTag("interaction:closed"),
        )
        AnsweredInteractionRow(interaction)
    }
}

/** How a question ended, in the same vocabulary the dashboard uses. */
fun interactionStatusLabel(interaction: InteractionDto): String {
    val who = interaction.answeredByName?.takeIf { it.isNotBlank() }
    // `delivered` is spelled out here rather than in the table: to a reader it is the same state
    // as `answered`, and a table that had to know both would be the place the two drift apart.
    val status = if (interaction.status == "delivered") "answered" else interaction.status
    return strings.interactionState(status, interaction.responseAction, who)
}
