package com.example.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.TriangleAlert
import com.example.app.data.AgentizApi
import com.example.app.data.ApiException
import com.example.app.data.Session
import com.example.app.i18n.strings
import cx.m42.superizer.kit.Button
import cx.m42.superizer.kit.ButtonVariant
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.Notice
import cx.m42.superizer.kit.Skeleton
import cx.m42.superizer.kit.Text
import cx.m42.superizer.kit.TextVariant
import cx.m42.superizer.kit.Tone

/**
 * The API client of a screen: one per server address, closed when the screen leaves. Every screen
 * that talks to the server starts with this line.
 */
@Composable
fun rememberApi(session: Session): AgentizApi {
    val api = remember(session.serverUrl) { AgentizApi(session.serverUrl) }
    DisposableEffect(api) { onDispose { api.close() } }
    return api
}

/**
 * What a failed request says on screen, and the one place a 401 is acted on: the token is gone for
 * good, so the host is told and shows the sign-in screen instead of every screen repeating the
 * same error forever.
 */
@Composable
fun rememberErrorText(): (Throwable) -> String {
    val host = LocalAgentizHost.current
    return remember(host) {
        { error ->
            if (error is ApiException && error.status == 401) host.unauthorized()
            if (error is ApiException) error.message ?: strings.networkError(null) else strings.networkError(error.message)
        }
    }
}

/**
 * A centred status line. Scrollable because it is also an error surface: a long message from the
 * server must stay readable on a short window rather than being clipped top and bottom.
 */
@Composable
fun CenterMessage(text: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Kit.spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text = text, variant = TextVariant.Muted, textAlign = TextAlign.Center)
    }
}

/** A request failed and nothing is on screen to keep: what went wrong, and the way to ask again. */
@Composable
fun RetryState(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Kit.spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Kit.spacing.lg, Alignment.CenterVertically),
    ) {
        Text(text = message, color = Kit.colors.destructive, textAlign = TextAlign.Center, modifier = Modifier.testTag("state:error"))
        Button(text = strings.retry, onClick = onRetry, variant = ButtonVariant.Outline, leadingIcon = Lucide.RefreshCw, modifier = Modifier.testTag("state:retry"))
    }
}

/**
 * A refresh failed but the data from before is still on screen: one line above it, never an empty
 * list. The list keeps what it had; this only says it is not updating.
 */
@Composable
fun StaleNotice(message: String, onRetry: (() -> Unit)? = null) {
    Notice(
        tone = Tone.Warn,
        icon = Lucide.TriangleAlert,
        title = strings.retry,
        text = message,
        action = onRetry?.let { retry -> { Button(text = strings.retry, onClick = retry, variant = ButtonVariant.Outline) } },
    )
}

/** Loading, in the shape of what is coming: [rows] grey rows where a list will be. */
@Composable
fun SkeletonRows(rows: Int = 4, rowHeight: Dp = 64.dp, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().testTag("state:loading"), verticalArrangement = Arrangement.spacedBy(Kit.spacing.md)) {
        repeat(rows) { Skeleton(Modifier.fillMaxWidth().height(rowHeight)) }
    }
}
