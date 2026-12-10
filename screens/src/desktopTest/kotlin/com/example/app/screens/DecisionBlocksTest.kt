package com.example.app.screens

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.example.app.data.ApprovalAnswer
import com.example.app.data.ApprovalDto
import com.example.app.data.ApprovalOptionDto
import com.example.app.data.InboxActionDto
import com.example.app.data.InboxItemDto
import com.example.app.data.InboxNotifyDto
import com.example.app.data.InteractionDto
import com.example.app.data.ProposalDto
import cx.m42.superizer.kit.KitTheme
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The blocks a person decides in: the card a run or a task leads with, and the three forms it
 * expands into. Every word on the card except the age is spelled by the server, so these tests are
 * about the layout choosing to show them and about each button doing the one thing it names — found
 * by tag, never by a translated caption.
 */
@OptIn(ExperimentalTestApi::class)
class DecisionBlocksTest : RussianDecisionTest() {

    private val review = InboxItemDto(
        id = "proposal:p1",
        kind = "review",
        activityType = "proposal.waiting_review",
        badge = "ревью",
        headline = "Обновить зависимости",
        facts = "3 файл(ов) · +48/−12 · ветка main · ревизия 2",
        projectId = "prj",
        projectName = "lyapka-rf",
        taskId = "t1",
        taskTitle = "выполни",
        runId = "r1",
        proposalId = "p1",
        revision = 2,
        actions = listOf(
            InboxActionDto(key = "approve", label = "Одобрить…", style = "primary"),
            InboxActionDto(key = "reject", label = "Отклонить…", style = "danger"),
        ),
    )

    @Test
    fun `the card a run leads with carries the whole explanation and acts on it`() = runComposeUiTest {
        var acted: String? = null
        val failed = review.copy(
            kind = "run_failed",
            badge = "ошибка",
            headline = "Worker job queued",
            facts = null,
            explain = "Задача осталась несделанной, и сама она больше ничего не предпримет.",
            actions = listOf(
                InboxActionDto(key = "rerun", label = "Запустить ещё раз", style = "primary"),
                InboxActionDto(key = "open_run", label = "Открыть лог"),
            ),
        )
        setContent { KitTheme { ActionRequiredCard(item = failed, onAction = { acted = it.key }) } }

        onNodeWithTag("action:card-proposal:p1").assertExists()
        onNodeWithTag("action:badge", useUnmergedTree = true).assertExists()
        onNodeWithTag("action:headline").assertTextEquals("Worker job queued")
        onNodeWithTag("action:explain")
            .assertTextEquals("Задача осталась несделанной, и сама она больше ничего не предпримет.")
        // No facts were sent, so no empty line is drawn for them.
        onNodeWithTag("action:facts").assertDoesNotExist()
        onNodeWithTag("action:do-rerun").assertTextEquals("Запустить ещё раз").performClick()
        assertEquals("rerun", acted)
        onNodeWithTag("action:do-open_run").performClick()
        assertEquals("open_run", acted)
    }

    @Test
    fun `the card says how its event is delivered and opens the rule behind it`() = runComposeUiTest {
        var notifyOpened = false
        val muted = review.copy(
            notify = InboxNotifyDto(
                typeLabel = "Запуск завершился с ошибкой",
                push = "off",
                scope = "project",
                mutedByScope = true,
                label = "пуш выключен правилом проекта",
            ),
        )
        setContent {
            KitTheme { ActionRequiredCard(item = muted, onAction = {}, onOpenNotify = { notifyOpened = true }) }
        }

        onNodeWithTag("action:facts").assertTextEquals("3 файл(ов) · +48/−12 · ветка main · ревизия 2")
        onNodeWithTag("action:notify").performClick()
        assertEquals(true, notifyOpened)
    }

    @Test
    fun `an opened card whose entity is gone says so instead of showing an empty form`() = runComposeUiTest {
        setContent { KitTheme { ActionRequiredCard(item = review, expanded = true, mode = "approve", onAction = {}) } }
        onNodeWithTag("action:decided").assertExists()
    }

    @Test
    fun `a review opened from the card goes straight to the half that was asked for`() = runComposeUiTest {
        var pushed: Triple<Int, String?, String?>? = null
        val proposal = ProposalDto(
            id = "p1",
            revision = 2,
            approvable = true,
            targetMode = "new",
            targetBranch = "agentiz/t1",
            commitMessage = "Обновить зависимости",
        )
        setContent {
            KitTheme {
                ActionRequiredCard(
                    item = review,
                    expanded = true,
                    mode = "approve",
                    proposal = proposal,
                    onAction = {},
                    onApprove = { revision, branch, message -> pushed = Triple(revision, branch, message) },
                )
            }
        }

        // The card already asked "approve or reject": the block does not ask again.
        onNodeWithTag("proposal:approve").assertDoesNotExist()
        onNodeWithTag("proposal:branch").assertExists()
        onNodeWithTag("proposal:submit").performClick()
        // The revision travels with the decision, with the stored message and branch untouched.
        assertEquals(Triple<Int, String?, String?>(2, "agentiz/t1", "Обновить зависимости"), pushed)
    }

    @Test
    fun `a proposal with nothing to approve offers only the reject, confirmed in place`() = runComposeUiTest {
        var rejected: Int? = null
        setContent {
            KitTheme {
                ProposalReviewSection(
                    proposal = ProposalDto(id = "p1", revision = 3, approvable = false),
                    busy = false,
                    onApprove = { _, _, _ -> },
                    onReject = { rejected = it },
                )
            }
        }

        onNodeWithTag("proposal:approve").assertDoesNotExist()
        onNodeWithTag("proposal:reject").performClick()
        assertNull(rejected)
        onNodeWithTag("proposal:confirm").assertExists()
        onNodeWithTag("proposal:submit").performClick()
        assertEquals(3, rejected)
    }

    @Test
    fun `a proposal nobody is reviewing draws no block at all`() = runComposeUiTest {
        setContent {
            KitTheme {
                ProposalReviewSection(
                    proposal = ProposalDto(id = "p1", status = "apply_queued", approvable = true),
                    busy = false,
                    onApprove = { _, _, _ -> },
                    onReject = {},
                )
            }
        }
        onNodeWithTag("proposal:section").assertDoesNotExist()
    }

    @Test
    fun `an approval cannot be rejected without the text the agent will receive`() = runComposeUiTest {
        var rejected: String? = null
        var approved = false
        setContent {
            KitTheme {
                ApprovalDecisionSection(
                    approval = ApprovalDto(id = "a1", title = "Принять работу", runVerdict = "fail", runVerdictReason = "тесты красные"),
                    busy = false,
                    onDecide = { if (it.decision == "approved") approved = true else rejected = it.comment },
                )
            }
        }

        onNodeWithTag("approval:verdict-reason").assertTextEquals("тесты красные")
        onNodeWithTag("approval:reject").performClick()
        onNodeWithTag("approval:submit").assertIsNotEnabled()
        onNodeWithTag("approval:comment").performTextInput("  поправь тесты ")
        onNodeWithTag("approval:submit").assertIsEnabled().performClick()
        assertEquals("поправь тесты", rejected)
        assertEquals(false, approved)
    }

    @Test
    fun `an approval is accepted with or without a comment, and a decided one has no buttons`() = runComposeUiTest {
        var comment: String? = "unset"
        setContent {
            KitTheme {
                ApprovalDecisionSection(
                    approval = ApprovalDto(id = "a1"),
                    busy = false,
                    initialMode = "approve",
                    onDecide = { comment = it.comment },
                )
            }
        }
        onNodeWithTag("approval:submit").performClick()
        assertNull(comment)

        setContent {
            KitTheme {
                ApprovalDecisionSection(
                    approval = ApprovalDto(id = "a2", status = "approved"),
                    busy = false,
                    onDecide = {},
                )
            }
        }
        onNodeWithTag("approval:decided").assertExists()
        onNodeWithTag("approval:approve").assertDoesNotExist()
    }

    @Test
    fun `an agent's request is answered with a picked option and a comment`() = runComposeUiTest {
        var answer: ApprovalAnswer? = null
        setContent {
            KitTheme {
                ApprovalDecisionSection(
                    approval = ApprovalDto(
                        id = "r1",
                        title = "Тариф пилота",
                        askedBy = "Директор",
                        question = "Какой тариф ставим в КП?",
                        options = listOf(
                            ApprovalOptionDto(key = "a", label = "29 000 ₽", recommended = true),
                            ApprovalOptionDto(key = "b", label = "49 000 ₽"),
                        ),
                        answerKinds = listOf("text", "voice"),
                    ),
                    busy = false,
                    onDecide = { answer = it },
                )
            }
        }
        onNodeWithTag("request:asked-by").assertExists()
        onNodeWithTag("request:question").assertTextEquals("Какой тариф ставим в КП?")
        onNodeWithTag("request:answer").performClick()
        onNodeWithTag("request:attach").assertExists()
        onNodeWithTag("request:option-b").performClick()
        onNodeWithTag("request:comment").performTextInput("с НДС")
        onNodeWithTag("approval:submit").assertIsEnabled().performClick()
        assertEquals(ApprovalAnswer("approved", "с НДС", "b"), answer)
    }

    @Test
    fun `inside a dock the send is pinned to the bar, names the answer, and the question can be left out`() = runComposeUiTest {
        var answer: ApprovalAnswer? = null
        setContent {
            KitTheme {
                DecisionDockHost {
                    ApprovalDecisionSection(
                        approval = ApprovalDto(
                            id = "r1",
                            title = "Тариф пилота",
                            askedBy = "Директор",
                            question = "Какой тариф ставим в КП?",
                            options = listOf(
                                ApprovalOptionDto(key = "a", label = "29 000 ₽", recommended = true),
                                ApprovalOptionDto(key = "b", label = "49 000 ₽"),
                            ),
                        ),
                        busy = false,
                        initialMode = "approve",
                        showQuestion = false,
                        onDecide = { answer = it },
                    )
                }
            }
        }
        onNodeWithTag("request:asked-by").assertDoesNotExist()
        onNodeWithTag("request:question").assertDoesNotExist()
        onNodeWithTag("decision:dock").assertExists()
        onNode(hasTestTag("approval:submit") and hasAnyAncestor(hasTestTag("decision:dock")))
            .assertTextEquals("Ответить: 29 000 ₽")
        onNodeWithTag("request:option-b").performClick()
        onNodeWithTag("approval:submit").assertTextEquals("Ответить: 49 000 ₽").performClick()
        assertEquals(ApprovalAnswer("approved", null, "b"), answer)
        // Back closes the form, and the bar goes with it.
        onNodeWithTag("approval:back").performClick()
        onNodeWithTag("decision:dock").assertDoesNotExist()
    }

    private fun question(schema: String) = InteractionDto(
        id = "int-1",
        message = "Какую ветку использовать?",
        requestedSchema = Json.parseToJsonElement(schema) as JsonObject,
    )

    @Test
    fun `a question is answered through its form and stays closed until required fields are filled`() = runComposeUiTest {
        var sent: Pair<String, JsonObject?>? = null
        val interaction = question(
            """
            {
              "type": "object",
              "required": ["branch"],
              "properties": {
                "branch": { "type": "string" },
                "force":  { "type": "boolean" },
                "mode":   { "type": "string", "enum": ["fast", "safe"] },
                "extras": { "type": "array" }
              }
            }
            """.trimIndent(),
        )
        setContent { KitTheme { InteractionCard(interaction = interaction, busy = false, onAnswer = { a, c -> sent = a to c }) } }

        // Both the required text and the unpicked choice hold the answer back, and say so.
        onNodeWithTag("interaction:missing").assertExists()
        onNodeWithTag("interaction:answer").assertIsNotEnabled()
        // The shape the app cannot render natively is still on the form, as a raw box.
        onNodeWithTag("interaction:field-extras").assertExists()

        onNodeWithTag("interaction:field-branch").performTextInput("main")
        onNodeWithTag("interaction:choice-mode-1").performClick()
        onNodeWithTag("interaction:field-force").performClick()
        onNodeWithTag("interaction:missing").assertDoesNotExist()
        onNodeWithTag("interaction:answer").assertIsEnabled().performClick()

        assertEquals("accept", sent?.first)
        val content = sent?.second
        assertEquals(JsonPrimitive("main"), content?.get("branch"))
        assertEquals(JsonPrimitive("safe"), content?.get("mode"))
        assertEquals(JsonPrimitive(true), content?.get("force"))
        assertEquals(false, content?.containsKey("extras"))
    }

    @Test
    fun `a question can be left without an answer in two ways, neither needing the form`() = runComposeUiTest {
        val sent = mutableListOf<Pair<String, JsonObject?>>()
        val interaction = question("""{ "type": "object", "required": ["branch"], "properties": { "branch": { "type": "string" } } }""")
        setContent { KitTheme { InteractionCard(interaction = interaction, busy = false, onAnswer = { a, c -> sent += a to c }) } }

        onNodeWithTag("interaction:skip").performClick()
        onNodeWithTag("interaction:cancel").performClick()
        assertEquals(listOf<Pair<String, JsonObject?>>("decline" to null, "cancel" to null), sent)
    }

    @Test
    fun `an Other answer gets its own field and nothing is clickable while an answer is in flight`() = runComposeUiTest {
        val interaction = question(
            """
            {
              "type": "object",
              "properties": {
                "next": { "type": "string", "oneOf": [{ "const": "report" }], "_meta": { "codex": { "isOther": true } } },
                "next__other": { "type": "string", "_meta": { "codex": { "questionId": "next", "isOtherAnswer": true } } }
              }
            }
            """.trimIndent(),
        )
        var sent: JsonObject? = null
        setContent { KitTheme { InteractionCard(interaction = interaction, busy = false, onAnswer = { _, c -> sent = c }) } }

        onNodeWithTag("interaction:other-next").assertDoesNotExist()
        onNodeWithTag("interaction:choice-next-other").performClick()
        onNodeWithTag("interaction:other-next").performTextInput("свой вариант")
        onNodeWithTag("interaction:answer").performClick()
        assertEquals(JsonPrimitive("свой вариант"), sent?.get("next__other"))
        assertEquals(false, sent?.containsKey("next"))

        setContent { KitTheme { InteractionCard(interaction = question("""{ "type": "object" }"""), busy = true, onAnswer = { _, _ -> }) } }
        onNodeWithTag("interaction:no-fields").assertExists()
        onNodeWithTag("interaction:answer").assertIsNotEnabled()
        onNodeWithTag("interaction:skip").assertIsNotEnabled()
        onNodeWithTag("interaction:cancel").assertIsNotEnabled()
    }

    @Test
    fun `a closed question says how it ended`() = runComposeUiTest {
        val closed = InteractionDto(id = "int-2", message = "Продолжать?", status = "delivered", responseAction = "accept", answeredByName = "Иван")
        setContent { KitTheme { ClosedInteractionNote(closed) } }

        onNodeWithTag("interaction:closed").assertExists()
        // `delivered` reads as `answered`: to a person they are one state.
        onNodeWithTag("interaction:answered-state")
            .assertTextEquals(interactionStatusLabel(closed.copy(status = "answered")))
    }
}
