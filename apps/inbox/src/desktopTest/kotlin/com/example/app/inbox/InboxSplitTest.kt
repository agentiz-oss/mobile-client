@file:Suppress("DEPRECATION")
@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package com.example.app.inbox

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.example.app.data.InboxItemDto
import com.example.app.i18n.AppLocale
import com.example.app.i18n.Lang
import cx.m42.superizer.kit.LocalWindowClass
import cx.m42.superizer.kit.Text
import cx.m42.superizer.kit.WindowClass
import kotlin.test.BeforeTest
import kotlin.test.Test

/** The wide inbox: a list of what is asked on the left, the open decision whole on the right. */
class InboxSplitTest {

    @BeforeTest
    fun pinLanguage() = AppLocale.useForTesting(Lang.Ru)

    private val items = listOf(
        InboxItemDto(id = "a", kind = "approval", badge = "решение", headline = "Примите работу A", projectId = "p1"),
        InboxItemDto(id = "b", kind = "question", badge = "вопрос", headline = "Какой тон выбрать?", projectId = "p1"),
    )

    @Test
    fun aWideWindowListsTheDecisionsAndOpensTheSelectedOneBesideThem() = runComposeUiTest {
        val picked = mutableListOf<String>()
        setContent {
            CompositionLocalProvider(LocalWindowClass provides WindowClass.Expanded) {
                var selected by remember { mutableStateOf<String?>("a") }
                InboxList(
                    items = items, error = null, refreshing = false, showDismissed = false, dismissedCount = 0,
                    closedFocus = null, onRefresh = {}, onRetry = {}, onToggleDismissed = {},
                    selectedId = selected, onSelect = { selected = it.id; picked += it.id },
                ) { row -> Box(Modifier.testTag("row-${row.id}")) { Text(row.headline) } }
            }
        }
        onNodeWithTag("inbox:split").assertIsDisplayed()
        onNodeWithTag("inbox:summary-a").assertIsDisplayed()
        onNodeWithTag("inbox:summary-b").assertIsDisplayed()
        // Only the selected decision is drawn whole.
        onNodeWithTag("row-a", useUnmergedTree = true).assertIsDisplayed()
        onAllNodesWithTag("row-b", useUnmergedTree = true).assertCountEquals(0)

        onNodeWithTag("inbox:summary-b").performClick()
        onNodeWithTag("row-b", useUnmergedTree = true).assertIsDisplayed()
        onAllNodesWithTag("row-a", useUnmergedTree = true).assertCountEquals(0)
        kotlin.test.assertEquals(listOf("b"), picked)
    }

    @Test
    fun aPhoneKeepsEveryRowWholeInTheSingleList() = runComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalWindowClass provides WindowClass.Compact) {
                InboxList(
                    items = items, error = null, refreshing = false, showDismissed = false, dismissedCount = 0,
                    closedFocus = null, onRefresh = {}, onRetry = {}, onToggleDismissed = {},
                ) { row -> Box(Modifier.testTag("row-${row.id}")) { Text(row.headline) } }
            }
        }
        onAllNodesWithTag("inbox:split").assertCountEquals(0)
        onNodeWithTag("row-a", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithTag("row-b", useUnmergedTree = true).assertIsDisplayed()
    }
}
