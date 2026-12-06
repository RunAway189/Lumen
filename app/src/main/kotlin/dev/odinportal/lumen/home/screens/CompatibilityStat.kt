package dev.odinportal.lumen.home.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.odinportal.lumen.core.library.CompatTone
import dev.odinportal.lumen.core.library.GameNativeCompatList
import dev.odinportal.lumen.core.library.GameNativeCompatibility
import dev.odinportal.lumen.core.library.GameNativeVerdict
import dev.odinportal.lumen.core.library.verdictFor
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenColors
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.Stat

const val COMPAT_STAT_CAPTION = "Compatibility"
const val COMPAT_DOT_TAG = "stat:compat-dot"

/**
 * GameNative's verdict for the game [gameId] names, null for any other game or one its list doesn't know. Showing a
 * GameNative game reads the list when it's due (at most once a day).
 */
@Composable
internal fun rememberGameNativeVerdict(compat: GameNativeCompatibility, gameId: String?): GameNativeVerdict? {
    val listed = gameId != null && GameNativeCompatList.keyFor(gameId) != null
    LaunchedEffect(listed) { if (listed) compat.refresh() }
    val verdicts by compat.verdicts.collectAsStateWithLifecycle()
    return if (listed) verdicts.verdictFor(gameId!!) else null
}

/** The COMPATIBILITY stat: a dot in the verdict's colour before its label (the colour is never the only sign). */
internal fun compatibilityStat(verdict: GameNativeVerdict?): Stat? =
    verdict?.let { Stat(COMPAT_STAT_CAPTION, it.label, leading = { CompatibilityDot(it) }) }

internal fun compatColor(tone: CompatTone, colors: LumenColors): Color = when (tone) {
    CompatTone.GOOD -> colors.success
    CompatTone.FAIR -> colors.fixed.gold
    CompatTone.BAD -> colors.warning
    CompatTone.NEUTRAL -> colors.ink60
}

@Composable
private fun CompatibilityDot(verdict: GameNativeVerdict) {
    Box(Modifier.testTag(COMPAT_DOT_TAG).size(COMPAT_DOT_SU.su).background(compatColor(verdict.tone, Lumen.colors), CircleShape))
    Spacer(Modifier.width(COMPAT_DOT_GAP_SU.su))
}

private const val COMPAT_DOT_SU = 12f
private const val COMPAT_DOT_GAP_SU = 10f
