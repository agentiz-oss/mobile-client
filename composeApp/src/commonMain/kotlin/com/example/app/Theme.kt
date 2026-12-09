package com.example.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cx.m42.superizer.kit.KitTypography
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Agentiz's type: one step denser than the kit's default (15/13 sp body instead of 16/14), as
 * RestoApp touch settled on — these screens are logs, diffs and lists of runs, read at a desk as
 * often as on a phone. The platform's own font: every target has Cyrillic in it.
 */
internal val AgentizTypography: KitTypography = run {
    val family = FontFamily.Default
    fun s(size: Int, line: Int, weight: FontWeight = FontWeight.Normal, tracking: Double = 0.0) =
        TextStyle(fontFamily = family, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = tracking.em)
    KitTypography(
        h1 = s(34, 40, FontWeight.Bold, -0.025),
        h2 = s(28, 34, FontWeight.SemiBold, -0.022),
        h3 = s(22, 28, FontWeight.SemiBold, -0.018),
        h4 = s(18, 26, FontWeight.SemiBold, -0.012),
        p = s(15, 22),
        lead = s(17, 26),
        large = s(16, 24, FontWeight.SemiBold, -0.006),
        small = s(13, 18, FontWeight.Medium),
        muted = s(13, 18),
        mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.5.sp, lineHeight = 18.sp),
    )
}

/** The accent a fresh install starts with; the person picks another in Settings. */
internal const val AGENTIZ_ACCENT: String = "blue"

/** `agentiz://app/<id>/<path>` — what a notification tap and a desktop `--link=` are turned into. */
const val SCHEME: String = "agentiz"

/**
 * The text size chosen in Settings on this device, as a multiplier of the platform's own font
 * scale. Read once from [com.example.app.data.AppSettings] at start and written back on every
 * choice, so the next launch — and the sign-in screen before it — reads at the same size.
 */
internal object TextScale {
    /** The steps offered in Settings; 1.0 is the system's size untouched. */
    val steps: List<Float> = listOf(0.9f, 1f, 1.15f, 1.3f, 1.5f)

    val current: MutableStateFlow<Float> = MutableStateFlow(com.example.app.data.AppSettings.textScale ?: 1f)

    fun choose(scale: Float) {
        current.value = scale
        com.example.app.data.AppSettings.textScale = scale.takeIf { it != 1f }
    }
}

/** Everything inside reads text [TextScale] times larger than the platform would on its own. */
@Composable
internal fun ScaledText(content: @Composable () -> Unit) {
    val scale by TextScale.current.collectAsState()
    val density = LocalDensity.current
    // Always the provider, 1.0 included: switching between a bare call and a provider would rebuild
    // the whole tree and lose every screen's state the moment someone taps «100%».
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale * scale), content = content)
}
