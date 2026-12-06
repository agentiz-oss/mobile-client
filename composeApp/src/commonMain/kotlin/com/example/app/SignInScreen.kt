package com.example.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Bot
import com.composables.icons.lucide.GitPullRequest
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.Server
import com.composables.icons.lucide.TriangleAlert
import com.example.app.data.AGENTIZ_SERVER_URL
import com.example.app.data.AgentizApi
import com.example.app.data.ApiException
import com.example.app.data.Session
import com.example.app.data.platformDefaultBaseUrl
import com.example.app.i18n.strings
import com.example.app.platform.hapticActionComplete
import cx.m42.superizer.kit.Alert
import cx.m42.superizer.kit.AlertVariant
import cx.m42.superizer.kit.Button
import cx.m42.superizer.kit.ButtonSize
import cx.m42.superizer.kit.Field
import cx.m42.superizer.kit.Icon
import cx.m42.superizer.kit.Input
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.LocalWindowClass
import cx.m42.superizer.kit.Text
import cx.m42.superizer.kit.TextVariant
import cx.m42.superizer.kit.WindowClass
import cx.m42.superizer.kit.WindowClassProvider
import cx.m42.superizer.kit.palette
import kotlinx.coroutines.launch

/**
 * Signing in: a focused flow (one job, one primary button, no navigation chrome). Exchanges an
 * Adminizer login for a bearer token via the mobile API and hands a ready [Session] up.
 *
 * The server field is pre-filled with the platform's default so the common case needs only a login
 * and a password. Drawn outside the shell — there is no Superizer without a session — so it brings
 * its own window class, safe-area padding and theme (the caller wraps it in `HostTheme`).
 */
@Composable
internal fun SignInScreen(onSignedIn: (Session) -> Unit) {
    WindowClassProvider {
        val window = LocalWindowClass.current
        Row(
            Modifier.fillMaxSize().background(Kit.colors.background).windowInsetsPadding(WindowInsets.safeDrawing).testTag("sign-in:root"),
        ) {
            if (window == WindowClass.Expanded) BrandPanel(Modifier.weight(0.9f).fillMaxHeight())
            // The scroller is the whole pane, so the last field can be scrolled clear of an open keyboard.
            Box(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
                val card = window != WindowClass.Compact
                val shape = RoundedCornerShape(16.dp)
                Column(
                    Modifier
                        .padding(horizontal = 24.dp, vertical = if (card) 56.dp else 32.dp)
                        .widthIn(max = 440.dp)
                        .fillMaxWidth()
                        .then(if (card) Modifier.clip(shape).background(Kit.colors.card).border(1.dp, Kit.colors.border, shape).padding(28.dp) else Modifier),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    SignInForm(onSignedIn)
                }
            }
        }
    }
}

@Composable
private fun SignInForm(onSignedIn: (Session) -> Unit) {
    var server by remember { mutableStateOf(platformDefaultBaseUrl()) }
    var login by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun submit() {
        if (busy || login.isBlank() || password.isBlank()) return
        error = null
        busy = true
        scope.launch {
            val address = server.trim()
            val api = AgentizApi(address)
            try {
                val result = api.login(login.trim(), password)
                hapticActionComplete()
                onSignedIn(Session(serverUrl = address, token = result.token, user = result.user))
            } catch (e: ApiException) {
                error = e.message
            } catch (e: Throwable) {
                error = strings.loginConnectFailed(e.message)
            } finally {
                api.close()
                busy = false
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(Kit.palette.brandSoft), contentAlignment = Alignment.Center) {
                Icon(Lucide.Bot, contentDescription = null, size = 20.dp, tint = Kit.palette.onBrandSoft)
            }
            Text("Agentiz", variant = TextVariant.H3)
        }
        Text(strings.loginPrompt, variant = TextVariant.Muted)
    }

    Field(label = strings.loginServer) {
        Input(
            value = server,
            onValueChange = { server = it },
            placeholder = AGENTIZ_SERVER_URL,
            enabled = !busy,
            leadingIcon = Lucide.Server,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Next),
            modifier = Modifier.testTag("sign-in:server"),
        )
    }
    Field(label = strings.loginName) {
        Input(
            value = login,
            onValueChange = { login = it },
            placeholder = "admin",
            enabled = !busy,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Next),
            modifier = Modifier.testTag("sign-in:login"),
        )
    }
    Field(label = strings.loginPassword) {
        Input(
            value = password,
            onValueChange = { password = it },
            password = true,
            enabled = !busy,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.testTag("sign-in:password"),
        )
    }

    // The result of the attempt stays on screen until the next one: an alert, not a toast.
    error?.let { Alert(title = it, variant = AlertVariant.Destructive, icon = Lucide.TriangleAlert, modifier = Modifier.testTag("sign-in:error")) }

    Button(
        text = if (busy) strings.loginBusy else strings.loginSubmit,
        onClick = ::submit,
        size = ButtonSize.Lg,
        enabled = !busy && login.isNotBlank() && password.isNotBlank(),
        loading = busy,
        modifier = Modifier.fillMaxWidth().testTag("sign-in:submit"),
    )
}

/**
 * The brand's side of a desktop's sign-in: the accent, deepened, with what Agentiz is in three
 * lines. No figures — nothing here pretends to be a server's data.
 */
@Composable
private fun BrandPanel(modifier: Modifier) {
    val white = Color.White
    val brand = Kit.palette.brand
    val hero = Brush.linearGradient(listOf(lerp(brand, Color.Black, 0.15f), lerp(brand, Color.Black, 0.55f)))
    Box(modifier.padding(12.dp).clip(RoundedCornerShape(24.dp)).background(hero).testTag("sign-in:brand")) {
        Box(Modifier.align(Alignment.TopEnd).offset(x = 120.dp, y = (-120).dp).size(420.dp).clip(CircleShape).background(white.copy(alpha = 0.06f)))
        Box(Modifier.align(Alignment.BottomStart).offset(x = (-140).dp, y = 160.dp).size(460.dp).clip(CircleShape).background(white.copy(alpha = 0.05f)))
        Column(Modifier.fillMaxSize().padding(40.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(white.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                    Icon(Lucide.Bot, contentDescription = null, size = 18.dp, tint = white)
                }
                Text("Agentiz", style = Kit.typography.large, color = white)
            }
            Spacer(Modifier.weight(1f))
            Text(words.brandTitle, style = Kit.typography.h1, color = white)
            Spacer(Modifier.height(14.dp))
            Text(words.brandLead, Modifier.widthIn(max = 420.dp), style = Kit.typography.lead, color = white.copy(alpha = 0.82f))
            Spacer(Modifier.weight(1f))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(
                    Lucide.MessageSquare to words.brandQueue,
                    Lucide.GitPullRequest to words.brandReview,
                    Lucide.Server to words.brandFleet,
                ).forEach { (icon, text) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(icon, contentDescription = null, size = 15.dp, tint = white.copy(alpha = 0.85f))
                        Text(text, style = Kit.typography.small, color = white.copy(alpha = 0.85f))
                    }
                }
            }
        }
    }
}
