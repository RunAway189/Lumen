package dev.odinportal.lumen.home.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.home.screens.SourceLogoGlyph
import dev.odinportal.lumen.home.screens.SourceTab
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenEasing
import dev.odinportal.lumen.home.theme.su
import kotlinx.coroutines.delay

/** The games whose media is on its way ([dev.odinportal.lumen.core.metadata.MetadataRepository.artPending]). */
val LocalArtPending = staticCompositionLocalOf<State<Set<String>>> { mutableStateOf(emptySet()) }

/**
 * The two colours of a game's generated cover, top-left and bottom-right: from the art's dominant colour when Lumen
 * has one, else a hue picked from the title (the same title always gets the same hue). Both are held to a dark,
 * moderately saturated range so white type always reads and no cover shouts next to real art.
 */
object GeneratedCoverPalette {
    /** Hues that sit well with the glass UI; muddy olives and acid greens are left out. */
    private val Hues = floatArrayOf(212f, 232f, 252f, 272f, 292f, 318f, 342f, 6f, 22f, 168f, 188f, 146f)

    fun hueOf(title: String): Float {
        // FNV-1a over the lower-cased title: stable across runs and devices (String.hashCode clusters short titles)
        var hash = 0x811C9DC5.toInt()
        for (c in title.trim().lowercase()) {
            hash = hash xor c.code
            hash *= 0x01000193
        }
        return Hues[Math.floorMod(hash, Hues.size)]
    }

    fun colors(title: String, dominantColor: Int?): Pair<Color, Color> {
        val hsv = FloatArray(3)
        val saturation: Float
        if (dominantColor != null) {
            android.graphics.Color.colorToHSV(dominantColor, hsv)
            // a grey or near-black art keeps a hint of colour rather than turning into flat grey
            saturation = hsv[1].coerceIn(0.18f, 0.62f)
        } else {
            hsv[0] = hueOf(title)
            saturation = 0.56f
        }
        val top = Color(android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], saturation, 0.5f)))
        val bottom = Color(android.graphics.Color.HSVToColor(floatArrayOf((hsv[0] + 14f) % 360f, (saturation + 0.12f).coerceAtMost(0.8f), 0.13f)))
        return top to bottom
    }
}

/**
 * A designed cover for a game without art (Lumen's own, not a blown-up app icon): a dark gradient in the game's colour
 * ([GeneratedCoverPalette]) with a soft diagonal light and a faint line texture, the title set large in balanced lines
 * at the bottom, and the source's monochrome mark in the top corner. It fits any shape: portrait covers, square tiles
 * and 16:9 cards. Everything is drawn once and cached; while the game's media is on its way ([LocalArtPending]) a slow
 * light passes over it a few times, in its own layer, then stops.
 */
@Composable
fun GeneratedCover(game: GameEntry, modifier: Modifier = Modifier, dominantColor: Int? = null) {
    val (top, bottom) = remember(game.title, dominantColor) { GeneratedCoverPalette.colors(game.title, dominantColor) }
    val scale = Lumen.scale
    val textureSpacing = scale.px(9f)
    val textureStroke = scale.px(1.4f)
    BoxWithConstraints(
        modifier.drawWithCache {
            val w = size.width
            val h = size.height
            val base = Brush.linearGradient(listOf(top, bottom), Offset.Zero, Offset(w * 0.55f, h))
            // a wide soft light from the top-left corner, as if lit from above
            val light = Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.16f), Color.Transparent),
                center = Offset(w * 0.18f, -h * 0.08f),
                radius = maxOf(w, h) * 0.85f,
            )
            val ground = Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.45f))
            val texture = Path().apply {
                var x = -h
                while (x < w) {
                    moveTo(x, h)
                    lineTo(x + h, 0f)
                    x += textureSpacing
                }
            }
            onDrawBehind {
                drawRect(base)
                drawPath(texture, Color.White.copy(alpha = 0.025f), style = Stroke(textureStroke))
                drawRect(light)
                drawRect(ground)
            }
        },
    ) {
        val pxPerSu = scale.px(1f)
        val widthSu = constraints.maxWidth / pxPerSu
        val heightSu = constraints.maxHeight / pxPerSu
        val aspect = if (heightSu > 0f) widthSu / heightSu else 1f
        val pad = (minOf(widthSu, heightSu) * 0.085f).coerceIn(10f, 40f)
        val badgeSu = (minOf(widthSu, heightSu) * 0.12f).coerceIn(20f, 34f)
        val notInstalled = game.installState == InstallState.NOT_INSTALLED
        // the not-installed badge sits in the bottom-right corner: the title stays clear of it
        val bottomPad = pad + if (notInstalled) 22f else 0f
        val maxLines = when {
            aspect < 0.85f -> 4
            aspect < 1.4f -> 3
            else -> 2
        }
        val maxType = (if (aspect >= 1.4f) heightSu * 0.2f else widthSu * 0.15f).coerceIn(16f, 72f)
        val minType = (maxType * 0.42f).coerceAtLeast(11f)
        Box(Modifier.align(Alignment.TopStart).padding(start = pad.su, top = pad.su)) {
            SourceLogoGlyph(sourceTab(game.source), game.packageName.ifBlank { null }, Color.White.copy(alpha = 0.72f), badgeSu)
        }
        BasicText(
            text = game.title,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = pad.su, end = pad.su, bottom = bottomPad.su, top = (pad * 2f + badgeSu).su),
            style = Lumen.typography.display.copy(
                color = Color.White.copy(alpha = 0.96f),
                lineHeight = 1.1.em,
                letterSpacing = (-0.01).em,
                lineBreak = LineBreak.Heading,
                // whole words: the size steps down before a name is hyphenated ("Cyber-punk")
                hyphens = Hyphens.None,
                shadow = Shadow(Color.Black.copy(alpha = 0.35f), Offset(0f, scale.px(2f)), scale.px(10f)),
            ),
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(
                minFontSize = scale.sp(minType),
                maxFontSize = scale.sp(maxType),
                stepSize = 1.sp,
            ),
        )
        PendingLight(game.id)
    }
}

private fun sourceTab(source: GameSource): SourceTab = SourceTab.entries.first { it.source == source }

/**
 * "Art on its way": a soft band of light crossing the cover [PENDING_SWEEPS] times while the game's media is queued or
 * being fetched, then nothing. Only covers on screen run it (rows compose only what's visible); it never runs with
 * reduced motion, on battery saver or while the screen rests, and it stops as soon as the game leaves the queue (its
 * art landed or failed). The band is read in the draw phase of its own layer: no recomposition, nothing else redrawn.
 */
@Composable
private fun PendingLight(gameId: String) {
    val pendingIds = LocalArtPending.current
    val pending by remember(gameId, pendingIds) { derivedStateOf { gameId in pendingIds.value } }
    val chrome = LocalChrome.current
    val spent = remember(gameId) { mutableStateOf(false) }
    val animate = pending && !spent.value && !Lumen.motion.reduced && chrome.idle.ambientActive && !chrome.batterySaving
    if (!animate) return
    val sweep = remember(gameId) { Animatable(-1f) }
    LaunchedEffect(gameId) {
        repeat(PENDING_SWEEPS) {
            sweep.snapTo(0f)
            sweep.animateTo(1f, tween(PENDING_SWEEP_MS, easing = LumenEasing.SineInOut))
            sweep.snapTo(-1f)
            delay(PENDING_GAP_MS)
        }
        spent.value = true
    }
    Box(
        Modifier
            .fillMaxSize()
            .testTag(pendingLightTag(gameId))
            .graphicsLayer()
            .drawWithCache {
                val band = size.width * 0.7f
                val brush = Brush.linearGradient(
                    0f to Color.Transparent,
                    0.5f to Color.White.copy(alpha = 0.11f),
                    1f to Color.Transparent,
                    start = Offset.Zero,
                    end = Offset(band, band * 0.5f),
                )
                onDrawBehind {
                    val p = sweep.value
                    if (p < 0f) return@onDrawBehind
                    val x = -band + (size.width + band) * p
                    translate(left = x) { drawRect(brush, topLeft = Offset(-x, 0f), size = size) }
                }
            },
    )
}

/** A background for a game with neither hero nor cover art: its cover's colours, dark enough to sit behind the info. */
@Composable
fun GeneratedBackdrop(game: GameEntry, modifier: Modifier = Modifier, dominantColor: Int? = null) {
    val (top, bottom) = remember(game.title, dominantColor) { GeneratedCoverPalette.colors(game.title, dominantColor) }
    Box(
        modifier.drawWithCache {
            val base = Brush.linearGradient(listOf(top.copy(alpha = 0.9f), bottom), Offset(size.width, 0f), Offset(size.width * 0.35f, size.height))
            val shade = Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.55f), 0.6f to Color.Black.copy(alpha = 0.2f), 1f to Color.Transparent)
            onDrawBehind {
                drawRect(Color.Black)
                drawRect(base)
                drawRect(shade)
            }
        },
    )
}

internal fun pendingLightTag(gameId: String) = "pendingLight:$gameId"

internal const val PENDING_SWEEPS = 6
internal const val PENDING_SWEEP_MS = 1_600
internal const val PENDING_GAP_MS = 1_400L

/** How long a game's art fades in over its generated cover when it arrives while the cover is on screen. */
internal const val ART_ARRIVAL_FADE_MS = 250
