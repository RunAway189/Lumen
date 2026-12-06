package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.home.shell.tapToFocus
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import dev.odinportal.lumen.core.store.StoreCurrencies
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.SeleneTile
import dev.odinportal.lumen.home.ui.StoreMark

/** A store app Lumen can open: its name and package. */
data class StoreApp(val name: String, val packageName: String)

/** The store apps Selene's Store screen offers, as they are on Android. */
val STORE_APPS = listOf(
    StoreApp("Google Play", "com.android.vending"),
    StoreApp("Steam", "com.valvesoftware.android.steam.community"),
    StoreApp("Epic Games", "com.epicgames.portal"),
    StoreApp("Xbox", "com.microsoft.xboxone.smartglass"),
)

/**
 * Selene's StoreScreen (Y in the Store): the store apps on this device. A opens one; Lumen is here when you come back.
 * B goes back to the Store.
 */
@Composable
fun StoreAppsScreen(controller: ShellController, entry: BackStackEntry) {
    val context = LocalContext.current
    val apps = remember {
        STORE_APPS.filter { context.packageManager.getLaunchIntentForPackage(it.packageName) != null }
    }
    var index by remember { mutableIntStateOf(0) }
    ScreenInput(controller, entry) { action, _ ->
        when (action) {
            InputAction.LEFT, InputAction.RIGHT -> {
                val next = index + if (action == InputAction.RIGHT) 1 else -1
                if (next in apps.indices) {
                    index = next
                    controller.sounds.play(UiSound.MOVE)
                }
            }
            InputAction.CONFIRM -> apps.getOrNull(index)?.let {
                controller.sounds.play(UiSound.CONFIRM)
                controller.deps.systemActions.openApp(it.packageName)
            }
            else -> return@ScreenInput false
        }
        true
    }
    ScreenHints(
        controller,
        entry,
        HintSet(left = listOf(Hint(InputAction.BACK, "Back")), right = if (apps.isNotEmpty()) listOf(Hint(InputAction.CONFIRM, "Open")) else emptyList()),
    )
    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    val k = scale.seleneFit
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(bottom = (40f * k).su), horizontalAlignment = Alignment.CenterHorizontally) {
            LText("Store", type.title.copy(fontSize = scale.sp(44f * k)))
            if (apps.isEmpty()) {
                LText("No store apps found.", type.bodyLarge.copy(fontSize = scale.sp(21f * k)), Modifier.padding(top = (10f * k).su), color = colors.ink70)
            }
            Row(Modifier.padding(top = (56f * k).su)) {
                apps.forEachIndexed { i, app ->
                    Rising(delayMillis = 120 + i * 50, fromSu = 18f * k, millis = 320) {
                        Box(Modifier.padding(horizontal = (12f * k).su).tapToFocus(i == index, onFocus = { index = i })) {
                            SeleneTile(230f * k, 150f * k, 20f * k, i == index, gapSu = 6f * k, strokeSu = 3f * k) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    if (app.packageName == "com.android.vending") {
                                        Canvas(Modifier.size((34f * k).su)) {
                                            val w = size.width
                                            val h = size.height
                                            drawPath(
                                                Path().apply {
                                                    moveTo(w * 0.2f, h * 0.08f)
                                                    lineTo(w * 0.9f, h * 0.5f)
                                                    lineTo(w * 0.2f, h * 0.92f)
                                                    close()
                                                },
                                                colors.accentInk,
                                            )
                                        }
                                    } else {
                                        StoreMark(app.name, colors.accentInk, Modifier.size((34f * k).su))
                                    }
                                    LText(app.name, type.body.copy(fontSize = scale.sp(21f * k)), Modifier.padding(top = (12f * k).su))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Selene's StoreCurrencyScreen (X in the Store): the currency the stores show their prices in, as a grid of six across.
 * A uses it (the Store loads again in its prices), B goes back.
 */
@Composable
fun StoreCurrencyScreen(controller: ShellController, entry: BackStackEntry) {
    val catalog = controller.deps.store ?: return
    val currencies = StoreCurrencies.ALL
    val columns = 6
    // Selene asks for the currency the first time the Store opens; picked then, the Store opens next (crossfading in)
    val first = remember { catalog.chosenCountry == null }
    var index by remember {
        val byCountry = currencies.indexOfFirst { it.country == catalog.chosenCountry }
        mutableIntStateOf(if (byCountry >= 0) byCountry else currencies.indexOfFirst { it.code == catalog.currencyCode }.coerceAtLeast(0))
    }
    ScreenInput(controller, entry) { action, _ ->
        when (action) {
            InputAction.LEFT, InputAction.RIGHT, InputAction.UP, InputAction.DOWN -> gridMove(index, action, currencies.size, columns)?.let {
                index = it
                controller.sounds.play(UiSound.MOVE)
            }
            InputAction.CONFIRM -> {
                controller.sounds.play(UiSound.CONFIRM)
                catalog.setCountry(currencies[index].country)
                if (first) controller.navigator.replace(Destination.Store) else controller.navigator.back()
            }
            else -> return@ScreenInput false
        }
        true
    }
    ScreenHints(controller, entry, HintSet(left = listOf(Hint(InputAction.BACK, "Back")), right = listOf(Hint(InputAction.CONFIRM, "Use this currency"))))
    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    val k = scale.seleneFit
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(bottom = (30f * k).su), horizontalAlignment = Alignment.CenterHorizontally) {
            LText("Choose your currency", type.title.copy(fontSize = scale.sp(44f * k)))
            Column(Modifier.padding(top = (48f * k).su)) {
                currencies.chunked(columns).forEachIndexed { row, chunk ->
                    Row {
                        chunk.forEachIndexed { col, currency ->
                            val i = row * columns + col
                            Rising(delayMillis = 60 + minOf(10, row + col) * 30, fromSu = 14f * k, millis = 260) {
                                Box(Modifier.padding((9f * k).su).tapToFocus(i == index, onFocus = { index = i })) {
                                    SeleneTile(206f * k, 96f * k, 16f * k, i == index, gapSu = 5f * k, strokeSu = 3f * k) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            LText(currency.code, type.headline.copy(fontSize = scale.sp(26f * k), fontWeight = FontWeight.SemiBold))
                                            LText(
                                                currency.name,
                                                type.label.copy(fontSize = scale.sp(13f * k)),
                                                Modifier.padding(start = (6f * k).su, end = (6f * k).su, top = (3f * k).su),
                                                color = colors.inkAt(0.65f),
                                                textAlign = TextAlign.Center,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
