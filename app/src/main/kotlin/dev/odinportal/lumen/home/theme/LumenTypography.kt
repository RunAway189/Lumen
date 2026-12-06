package dev.odinportal.lumen.home.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.home.R

val NotoSans = FontFamily(
    Font(R.font.noto_sans_regular, FontWeight.Normal),
    Font(R.font.noto_sans_medium, FontWeight.Medium),
    Font(R.font.noto_sans_semibold, FontWeight.SemiBold),
    Font(R.font.noto_sans_bold, FontWeight.Bold),
)

/**
 * The retro display face for a ROM's name where it stands in for a missing logo (user, 2026-12-06): Pixelify Sans
 * (OFL-1.1). Chosen over Press Start 2P and Silkscreen (all caps or near it, 30-60% wider, so long names lose their
 * second line), VT323 and Micro 5 (thin and short, weak at a distance) and Jersey 10 (condensed, a small x-height): it is
 * mixed case with full Latin accents, its cap height (0.70 em) and widths (within about 5%) match Noto Sans, so the
 * two-line name slot holds the same names. Loaded once, like [NotoSans].
 */
val PixelifySans = FontFamily(
    Font(R.font.pixelify_sans_regular, FontWeight.Normal),
    Font(R.font.pixelify_sans_semibold, FontWeight.SemiBold),
)

/** The name in a logo's place: [PixelifySans] for an emulator game, the style as it is for everything else. */
fun TextStyle.forLogoFallback(source: GameSource): TextStyle =
    if (source == GameSource.EMULATION) copy(fontFamily = PixelifySans) else this

/**
 * The battery's level (user, 2026-12-06): Nunito Bold, cut down to the digits (about 3 KB), with tabular figures:
 * its rounded ends are the nearest open match to iOS's SF Pro Rounded battery figures (Inter's were too sharp),
 * the nearest open match to the compact, heavy figures of iOS's SF Pro battery. Loaded once.
 */
val BatteryDigits = FontFamily(Font(R.font.nunito_bold_digits, FontWeight.Bold))

@Immutable
class LumenTypography(private val scale: LumenScale, private val colors: LumenColors, private val family: FontFamily = NotoSans) {
    private fun role(su: Float, weight: FontWeight, color: Color = colors.ink) = TextStyle(
        color = color,
        fontFamily = family,
        fontWeight = weight,
        fontSize = scale.sp(su),
        lineHeight = 1.33.em,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )

    val displayLarge = role(64f, FontWeight.SemiBold)
    val display = role(60f, FontWeight.SemiBold)
    val detailsTitle = role(62f, FontWeight.SemiBold)
    val heroName = role(56f, FontWeight.Normal)
    val title = role(44f, FontWeight.Normal)
    val screenTitle = role(40f, FontWeight.Normal)
    val headline = role(34f, FontWeight.SemiBold)
    val headlineQuiet = role(34f, FontWeight.Normal)
    val sectionTitle = role(30f, FontWeight.SemiBold)
    val panelTitle = role(28f, FontWeight.SemiBold)
    val figure = role(26f, FontWeight.SemiBold)
    val bodyLarge = role(22f, FontWeight.Normal)
    val body = role(21f, FontWeight.Normal)
    val bodyStrong = role(21f, FontWeight.SemiBold)
    val label = role(19f, FontWeight.Normal)
    val labelStrong = role(19f, FontWeight.SemiBold)
    val bodySmall = role(17f, FontWeight.Normal)
    val chip = role(17f, FontWeight.SemiBold)
    val meta = role(16f, FontWeight.Normal, colors.ink60)
    val caption = role(15f, FontWeight.Normal, colors.ink60)
    val captionStrong = role(15f, FontWeight.SemiBold, colors.ink55)
    val badge = role(14f, FontWeight.Bold, colors.success)
    val keyLetter = role(13f, FontWeight.Bold, colors.scrim)
    val microCaps = role(12f, FontWeight.SemiBold, colors.ink60)
    val microCapsBold = role(12f, FontWeight.Bold, colors.scrim)
}

val LocalLumenTypography = staticCompositionLocalOf<LumenTypography> { error("LumenTheme missing") }
