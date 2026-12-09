package com.example.app.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.composables.icons.lucide.Bell
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.LogOut
import com.composables.icons.lucide.Lucide
import com.example.app.BuildInfo
import com.example.app.SignOutQuestion
import com.example.app.host.AgentizHost
import com.example.app.i18n.strings
import com.example.app.words
import cx.m42.superizer.HostScreen
import cx.m42.superizer.HostSection
import cx.m42.superizer.Superizer
import cx.m42.superizer.kit.Avatar
import cx.m42.superizer.kit.Button
import cx.m42.superizer.kit.ButtonVariant
import cx.m42.superizer.kit.FactRow
import cx.m42.superizer.kit.Icon
import cx.m42.superizer.kit.Item
import cx.m42.superizer.kit.ItemSeparator
import cx.m42.superizer.kit.Kit
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import com.composables.icons.lucide.Type
import com.example.app.TextScale
import cx.m42.superizer.kit.Chip
import kotlin.math.roundToInt

/**
 * «Аккаунт» in Settings: who is signed in, against which server, which build this is — and where
 * signing out lives. Off the menu on purpose: a destructive action one slip away from a
 * destination does not belong in a list you flick through; here it takes a considered tap, and
 * asks before it acts.
 */
internal class AccountSection(private val host: AgentizHost, private val signOut: () -> Unit) : HostSection {
    override val id: String = "account"

    override fun title(langTag: String): String = strings.profileTitle

    @Composable
    override fun Content(superizer: Superizer, open: (HostScreen) -> Unit) {
        val session by host.session.collectAsState()
        val fullName = session.user.fullName?.takeIf { it.isNotBlank() }
        var leaving by remember { mutableStateOf(false) }
        Item(
            title = fullName ?: session.user.login,
            // Only when it adds something: with no full name the title is already the login.
            description = if (fullName != null) session.user.login else null,
            leading = { Avatar(fullName ?: session.user.login, size = 36.dp) },
        )
        ItemSeparator()
        // The section's card has no padding of its own — rows bring theirs (an [Item] insets by
        // `lg`/`md`). Facts and the button are not rows, so they get the same inset here, or they
        // stick to the card's edges.
        Column(
            Modifier.padding(horizontal = Kit.spacing.lg, vertical = Kit.spacing.md),
            verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
        ) {
            FactRow(strings.profileServer, session.serverUrl, Modifier.testTag("settings:server"), copyable = true)
            FactRow(words.version, BuildInfo.label, mono = true)
        }
        ItemSeparator()
        Button(
            text = strings.profileLogout,
            onClick = { leaving = true },
            variant = ButtonVariant.Outline,
            leadingIcon = Lucide.LogOut,
            modifier = Modifier.padding(horizontal = Kit.spacing.lg, vertical = Kit.spacing.md).testTag("settings:sign-out"),
        )
        if (leaving) SignOutQuestion(session, onConfirm = { leaving = false; signOut() }, onDismiss = { leaving = false })
    }
}

/** «Уведомления» in Settings: one row that leads to the matrix of what reaches this person, and how. */
internal class NotificationsSection(private val screen: HostScreen) : HostSection {
    override val id: String = "notifications"

    override fun title(langTag: String): String = strings.settingsNotifications

    @Composable
    override fun Content(superizer: Superizer, open: (HostScreen) -> Unit) {
        Item(
            title = strings.settingsNotifications,
            description = strings.settingsNotificationsHint,
            onClick = { open(screen) },
            leading = { Icon(Lucide.Bell, contentDescription = null, tint = Kit.colors.mutedForeground) },
            trailing = { Icon(Lucide.ChevronRight, contentDescription = null, tint = Kit.colors.mutedForeground) },
            modifier = Modifier.testTag("settings:notifications"),
        )
    }
}

/**
 * «Размер текста» in Settings: a row of steps over the platform's own font size. A device
 * preference — two phones of one person may well want different sizes — so it stays in
 * [com.example.app.data.AppSettings] and never goes to the profile.
 */
@OptIn(ExperimentalLayoutApi::class)
internal class TextSizeSection : HostSection {
    override val id: String = "text-size"

    override fun title(langTag: String): String = strings.settingsTextSize

    @Composable
    override fun Content(superizer: Superizer, open: (HostScreen) -> Unit) {
        val scale by TextScale.current.collectAsState()
        Item(
            title = strings.settingsTextSize,
            description = strings.settingsTextSizeHint,
            leading = { Icon(Lucide.Type, contentDescription = null, tint = Kit.colors.mutedForeground) },
        )
        FlowRow(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("settings:text-size"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextScale.steps.forEach { step ->
                Chip("${(step * 100).roundToInt()}%", selected = step == scale, onClick = { TextScale.choose(step) })
            }
        }
    }
}
