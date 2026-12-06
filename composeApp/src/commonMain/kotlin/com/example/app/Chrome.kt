package com.example.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Bell
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.ChevronsUpDown
import com.composables.icons.lucide.LogOut
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Moon
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.Sun
import com.example.app.data.Session
import com.example.app.i18n.strings
import cx.m42.superizer.ThemeMode
import cx.m42.superizer.app.AppIcon
import cx.m42.superizer.kit.Avatar
import cx.m42.superizer.kit.ConfirmDialog
import cx.m42.superizer.kit.Icon
import cx.m42.superizer.kit.IconTile
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.Menu
import cx.m42.superizer.kit.MenuItem
import cx.m42.superizer.kit.MenuLabel
import cx.m42.superizer.kit.MenuSeparator
import cx.m42.superizer.kit.Panel
import cx.m42.superizer.kit.Text
import cx.m42.superizer.kit.Tone
import cx.m42.superizer.kit.kitClickable
import cx.m42.superizer.kit.palette
import cx.m42.superizer.kit.textStyles
import cx.m42.superizer.ui.shell.ShellChrome
import cx.m42.superizer.ui.shell.ShellScope

/*
 * Agentiz's chrome over Superizer's adaptive shell: a console rather than a launcher. Home is the
 * overview; at the foot of the desktop's sidebar, of the tablet's rail and at the end of the phone's
 * top bar stands the person, with the account's menu; «Ещё» lists what did not fit the phone's bar
 * and the app's own doors. Everything here is the host's: it reads the session, never an app.
 */

/** Material Symbols «dashboard»: Home is «Обзор». */
private const val DASHBOARD_PATH = "M3 13h8V3H3v10zm0 8h8v-6H3v6zm10 0h8V11h-8v10zm0-18v6h8V3h-8z"

/** The chrome of [connection]: built once per Superizer, as the shell is. */
internal fun agentizChrome(host: AgentizAppHost, connection: Connection): ShellChrome = ShellChrome(
    // Home, «Входящие», «Проекты», «Запуски» and «Ещё» on a phone; a rail takes everything.
    barItems = 4,
    home = { HomeOverview(connection, this) },
    navFooter = {
        val shell = this
        Column(Modifier.padding(12.dp)) { AccountRow(host, connection, shell) }
    },
    railFooter = { AccountMark(host, connection, this, 36.dp) },
    barTrailing = { AccountMark(host, connection, this, 32.dp) },
    more = { MoreRows(host, connection, this) },
    moreTitle = { words.more },
    homeTitle = { words.overview },
    homeIcon = AppIcon.Path(DASHBOARD_PATH),
    // Draws nothing: it is the one slot composed on every screen, and so where the host learns the
    // shell's doors — an app asking for the notification settings needs `openScreen`.
    notice = {
        val shell = this
        SideEffect { connection.service.shell = shell }
    },
)

@Composable
private fun sessionOf(connection: Connection): Session = connection.service.session.collectAsState().value

private fun nameOf(session: Session): String = session.user.fullName?.takeIf { it.isNotBlank() } ?: session.user.login

/** "https://agentiz.m42.cx/" → "agentiz.m42.cx": what a server is called where its address does not fit. */
internal fun hostOf(address: String): String = address.substringAfter("://").substringBefore('/').ifEmpty { address }

/** Asking first: signing out stops the notifications of this device, and a way back is a password. */
@Composable
internal fun SignOutQuestion(session: Session, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    ConfirmDialog(
        title = words.signOutQuestion,
        text = words.signOutText(session.user.login, hostOf(session.serverUrl)),
        confirm = strings.profileLogout,
        cancel = words.cancel,
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        destructive = true,
        icon = Lucide.LogOut,
    )
}

@Composable
private fun AccountMenu(host: AgentizAppHost, connection: Connection, scope: ShellScope, open: Boolean, onDismiss: () -> Unit) {
    val session = sessionOf(connection)
    val theme by connection.superizer.settings.theme.collectAsState()
    val dark = theme == ThemeMode.Dark
    var leaving by remember { mutableStateOf(false) }
    Menu(open, onDismiss, alignEnd = false, width = 260.dp) {
        MenuLabel("${nameOf(session)} · ${hostOf(session.serverUrl)}")
        MenuItem(strings.settingsNotifications, { onDismiss(); scope.openScreen(connection.notifications) }, icon = Lucide.Bell)
        MenuItem(words.appSettings, { onDismiss(); scope.openSettings() }, icon = Lucide.Settings)
        MenuItem(
            if (dark) words.lightTheme else words.darkTheme,
            { connection.superizer.settings.chooseTheme(if (dark) ThemeMode.Light else ThemeMode.Dark); onDismiss() },
            icon = if (dark) Lucide.Sun else Lucide.Moon,
        )
        MenuSeparator()
        MenuItem(strings.profileLogout, { onDismiss(); leaving = true }, icon = Lucide.LogOut, destructive = true)
    }
    if (leaving) SignOutQuestion(session, onConfirm = { leaving = false; host.signOut() }, onDismiss = { leaving = false })
}

/** The foot of the sidebar: who is signed in and where, and the account's menu behind it. */
@Composable
private fun AccountRow(host: AgentizAppHost, connection: Connection, scope: ShellScope) {
    var open by remember { mutableStateOf(false) }
    val session = sessionOf(connection)
    Box {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).kitClickable { open = true }.padding(8.dp).testTag("shell:account"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Avatar(nameOf(session), size = 30.dp, fill = Kit.palette.brandSoft, contentColor = Kit.palette.onBrandSoft)
            Column(Modifier.weight(1f)) {
                Text(nameOf(session), style = Kit.textStyles.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(hostOf(session.serverUrl), style = Kit.textStyles.caption, color = Kit.colors.mutedForeground, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Lucide.ChevronsUpDown, contentDescription = null, size = 14.dp, tint = Kit.colors.mutedForeground)
        }
        AccountMenu(host, connection, scope, open) { open = false }
    }
}

/** The person as a mark: the rail's foot and the end of the phone's bar. */
@Composable
private fun AccountMark(host: AgentizAppHost, connection: Connection, scope: ShellScope, size: Dp) {
    var open by remember { mutableStateOf(false) }
    val session = sessionOf(connection)
    Box {
        Avatar(
            nameOf(session),
            Modifier.clip(CircleShape).kitClickable(hover = false) { open = true }.testTag("shell:account"),
            size = size,
            fill = Kit.palette.brandSoft,
            contentColor = Kit.palette.onBrandSoft,
        )
        AccountMenu(host, connection, scope, open) { open = false }
    }
}

@Composable
private fun MoreLine(icon: ImageVector, title: String, tag: String, tone: Tone = Tone.Neutral, chevron: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().kitClickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconTile(icon, tone, 34.dp)
        Text(title, Modifier.weight(1f), style = Kit.textStyles.label)
        if (chevron) Icon(Lucide.ChevronRight, contentDescription = null, size = 16.dp, tint = Kit.colors.mutedForeground)
    }
}

@Composable
private fun Line() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Kit.colors.border))
}

/** «Ещё», under the apps that did not fit the bar: who is signed in, then the app's own doors. */
@Composable
private fun MoreRows(host: AgentizAppHost, connection: Connection, scope: ShellScope) {
    val session = sessionOf(connection)
    val theme by connection.superizer.settings.theme.collectAsState()
    val dark = theme == ThemeMode.Dark
    var leaving by remember { mutableStateOf(false) }
    Panel(title = words.account, flush = true) {
        Line()
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).testTag("more:account"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Avatar(nameOf(session), size = 34.dp, fill = Kit.palette.brandSoft, contentColor = Kit.palette.onBrandSoft)
            Column(Modifier.weight(1f)) {
                Text(nameOf(session), style = Kit.textStyles.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(hostOf(session.serverUrl), style = Kit.textStyles.caption, color = Kit.colors.mutedForeground, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Line()
        MoreLine(Lucide.LogOut, strings.profileLogout, "more:sign-out", tone = Tone.Danger, chevron = false) { leaving = true }
    }
    Panel(flush = true) {
        MoreLine(Lucide.Bell, strings.settingsNotifications, "more:notifications") { scope.openScreen(connection.notifications) }
        Line()
        MoreLine(if (dark) Lucide.Sun else Lucide.Moon, if (dark) words.lightTheme else words.darkTheme, "more:theme", chevron = false) {
            connection.superizer.settings.chooseTheme(if (dark) ThemeMode.Light else ThemeMode.Dark)
        }
        Line()
        MoreLine(Lucide.Settings, words.appSettings, "more:app-settings") { scope.openSettings() }
    }
    if (leaving) SignOutQuestion(session, onConfirm = { leaving = false; host.signOut() }, onDismiss = { leaving = false })
}
