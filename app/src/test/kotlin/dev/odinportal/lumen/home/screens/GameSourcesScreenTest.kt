package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.FakeSourceApps
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Game sources: one screen for folder access, GameNative, DroidDeck and ROMs, driven with the controller. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class GameSourcesScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private var router: InputRouter? = null

    private val lumen = "content://com.android.externalstorage.documents/tree/primary%3ALumen"
    private val gameNativeFolder = "$lumen/document/primary%3ALumen%2Fgamenative"

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }

    @After
    fun tearDown() {
        router?.reset()
        scope.cancel()
    }

    private fun start(
        installed: Set<GameSource> = setOf(GameSource.GAMENATIVE),
        destination: Destination = Destination.GameSources,
        prepare: FakeShell.() -> Unit = {},
    ) {
        shell = FakeShell(games = listOf(fakeGame(1)), scope = scope, sourceApps = FakeSourceApps(installed))
        shell.prepare()
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false }).also { it.sink = controller }
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.runOnUiThread { controller.navigate(destination) }
        compose.waitForIdle()
    }

    private fun press(keyCode: Int) {
        compose.runOnUiThread {
            val active = checkNotNull(router)
            active.onKeyDown(keyCode)
            active.onKeyUp(keyCode)
        }
        compose.waitForIdle()
    }

    /** A status the focused card's chip and the panel under the cards both show. */
    private fun shown(text: String) = compose.onAllNodesWithText(text).onFirst().assertExists()

    private fun notShown(text: String) = compose.onAllNodesWithText(text).assertCountEquals(0)

    private fun card(key: String) = compose.onNodeWithTag(GameSourcesKeys.card(key))

    /** Leaving Lumen (the picker, GameNative) and coming back. */
    private fun leaveAndComeBack() {
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
    }

    @Test
    fun settingsShowsOneRowThatSummarisesAndOpensTheScreen() {
        start(destination = Destination.Settings)
        compose.showSettingsRow(SettingsKeys.GAME_SOURCES)
        compose.onNodeWithText("Game sources").assertExists()
        compose.onNodeWithText(GameSourcesStatus.SET_UP).assertExists()
        compose.onNodeWithText("Library folder").assertDoesNotExist()
        compose.onNodeWithText("GameNative folder").assertDoesNotExist()

        compose.runOnUiThread {
            shell.library.folder.value = gameNativeFolder
            shell.library.replaceAll((1..3).map { fakeGame(it, GameSource.GAMENATIVE) })
        }
        compose.waitForIdle()
        compose.onNodeWithText("GameNative · 3 games").assertExists()

        compose.onNodeWithTag(SettingsKeys.GAME_SOURCES).performClick()
        compose.waitForIdle()
        assertEquals(Destination.GameSources, controller.navigator.current.destination)
    }

    @Test
    fun aCardPerInstalledSourceAndFocusStartsOnTheFirstThatNeedsSomething() {
        start(installed = setOf(GameSource.GAMENATIVE))
        card(GameSourcesKeys.ACCESS).assertExists()
        card(GameSourcesKeys.GAMENATIVE).assertExists()
        card(GameSourcesKeys.DROIDDECK).assertDoesNotExist()
        card(GameSourcesKeys.ROMS).assertExists()
        card(GameSourcesKeys.ACCESS).assertIsSelected()
        shown("NOT ALLOWED")
        compose.onNodeWithText(FOLDER_ACCESS_STEP).assertExists()

        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        card(GameSourcesKeys.GAMENATIVE).assertIsSelected()
        compose.onNodeWithText("Allow folder access first.").assertExists()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        card(GameSourcesKeys.ROMS).assertIsSelected()
        // PC streaming is the last card
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        card(GameSourcesKeys.PC).assertIsSelected()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        card(GameSourcesKeys.PC).assertIsSelected()
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        card(GameSourcesKeys.ROMS).assertIsSelected()
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        card(GameSourcesKeys.GAMENATIVE).assertIsSelected()
    }

    @Test
    fun allowingFolderAccessThenTurningOnTheExportConnectsGameNative() {
        start(installed = setOf(GameSource.GAMENATIVE, GameSource.DROIDDECK))
        shell.folderPicker.result = lumen
        card(GameSourcesKeys.ACCESS).assertIsSelected()
        press(KeyEvent.KEYCODE_BUTTON_A)
        // the picker opens on the folder Lumen made ready; Lumen gives each source its folder in it
        assertEquals(listOf(shell.library.suggestedLibrary), shell.folderPicker.initialUris)
        assertEquals(lumen, shell.library.library.value)
        compose.onNodeWithText("✓ ALLOWED").assertExists()

        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        card(GameSourcesKeys.GAMENATIVE).assertIsSelected()
        shown("NOT EXPORTING YET")
        // (the fake names the folder it makes "gamenative"; on the device it reads Lumen/gamenative)
        compose.onNodeWithText("In GameNative, open Settings > Interface > Frontend Sync and choose gamenative.").assertExists()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(listOf("test.gamenative"), shell.systemActions.openedApps)

        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithText("In DroidDeck, press Frontend files at the top of the Games page and choose droiddeck.").assertExists()
        press(KeyEvent.KEYCODE_DPAD_LEFT)

        // the player turns Frontend Sync on in GameNative and comes back: Lumen rescans and the card flips
        val refreshes = shell.library.refreshCount
        compose.runOnUiThread { shell.library.replaceAll(listOf(fakeGame(1)) + (2..22).map { fakeGame(it, GameSource.GAMENATIVE) }) }
        leaveAndComeBack()
        assertTrue("coming back rescans", shell.library.refreshCount > refreshes)
        compose.onNodeWithText("✓ CONNECTED · 21 GAMES").assertExists()
    }

    @Test
    fun aFolderLumenLostAccessToAsksForItAgainAndRecoversOnReturn() {
        start(prepare = {
            library.library.value = lumen
            library.folder.value = gameNativeFolder
            library.lostAccess += gameNativeFolder
        })
        card(GameSourcesKeys.GAMENATIVE).assertIsSelected()
        shown("ACCESS LOST")
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(
            "the picker opens on the folder to allow again",
            "content://com.android.externalstorage.documents/document/primary%3ALumen%2Fgamenative",
            shell.folderPicker.initialUris.single(),
        )
        shell.library.lostAccess.clear()
        leaveAndComeBack()
        notShown("ACCESS LOST")
        shown("NOT EXPORTING YET")
    }

    @Test
    fun romsFoundOnTheDeviceAreOfferedAndCountedOnceSet() {
        val found = "content://com.android.externalstorage.documents/document/primary%3AROMs"
        val roms = "content://com.android.externalstorage.documents/tree/primary%3AROMs"
        start(installed = emptySet(), prepare = { library.suggestedRoms = found })
        shell.folderPicker.result = roms
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        card(GameSourcesKeys.ROMS).assertIsSelected()
        shown("FOUND")
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(listOf(found), shell.folderPicker.initialUris)
        assertEquals(roms, shell.library.roms.value)
        shown("NO GAMES YET")

        compose.runOnUiThread {
            shell.library.replaceAll(
                listOf(
                    fakeGame(1, GameSource.EMULATION).copy(launchExtras = mapOf("system" to "nes")),
                    fakeGame(2, GameSource.EMULATION).copy(launchExtras = mapOf("system" to "nes")),
                    fakeGame(3, GameSource.EMULATION).copy(launchExtras = mapOf("system" to "psx")),
                ),
            )
        }
        compose.waitForIdle()
        compose.onNodeWithText("✓ 2 SYSTEMS · 3 GAMES").assertExists()
    }

    @Test
    fun advancedHoldsEachFolderToChooseOrClearByHand() {
        start(prepare = { library.library.value = lumen })
        compose.onNodeWithTag(GameSourcesKeys.folder(GameSourcesKeys.GAMENATIVE)).assertDoesNotExist()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag(GameSourcesKeys.ADVANCED).assertIsSelected()
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithText("Library folder").assertExists()
        compose.onNodeWithText("ROMs folder").assertExists()
        compose.onNodeWithTag(GameSourcesKeys.folder(GameSourcesKeys.DROIDDECK)).assertDoesNotExist()

        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag(GameSourcesKeys.folder(GameSourcesKeys.ACCESS)).assertIsSelected()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        val row = compose.onNodeWithTag(GameSourcesKeys.folder(GameSourcesKeys.GAMENATIVE))
        row.assertIsSelected()

        // cancelling the picker changes nothing
        shell.folderPicker.result = null
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(1, shell.folderPicker.opened)
        assertNull(shell.library.folder.value)

        val picked = "content://com.android.externalstorage.documents/tree/primary%3AGameNative%2FFrontend"
        shell.folderPicker.result = picked
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(picked, shell.library.folder.value)
        compose.onNodeWithText("GameNative/Frontend").assertExists()

        // X clears it; focus stays on the row
        press(KeyEvent.KEYCODE_BUTTON_X)
        assertNull(shell.library.folder.value)
        row.assertIsSelected()

        // Up walks back to Advanced, then to the card focused before
        repeat(2) { press(KeyEvent.KEYCODE_DPAD_UP) }
        compose.onNodeWithTag(GameSourcesKeys.ADVANCED).assertIsSelected()
        press(KeyEvent.KEYCODE_DPAD_UP)
        card(GameSourcesKeys.GAMENATIVE).assertIsSelected()
        compose.onNodeWithTag(GameSourcesKeys.ADVANCED).assertIsNotSelected()
    }

    @Test
    fun noPickerSaysSo() {
        start(prepare = { library.library.value = lumen })
        shell.folderPicker.available = false
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_A)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithText("Couldn't open the folder picker").assertExists()
    }

    @Test
    fun backLeavesTheScreen() {
        start(destination = Destination.Settings)
        compose.runOnUiThread { controller.navigate(Destination.GameSources) }
        compose.waitForIdle()
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(Destination.Settings, controller.navigator.current.destination)
    }
}
