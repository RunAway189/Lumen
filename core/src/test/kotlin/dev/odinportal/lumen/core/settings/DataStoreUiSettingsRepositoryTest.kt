package dev.odinportal.lumen.core.settings

import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The Spotlight, Notifications and start-up sound settings are kept in the typed settings file and read back as written. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DataStoreUiSettingsRepositoryTest {
    private val repository = DataStoreUiSettingsRepository(RuntimeEnvironment.getApplication())

    /** Emulator choices start empty (first installed), come back as written and can be taken away again. */
    @Test
    fun emulatorChoicesAreKeptAndReadBack() = runBlocking {
        repository.updateEmulatorChoices { dev.odinportal.lumen.core.library.EmulatorChoices() }
        assertEquals(dev.odinportal.lumen.core.library.EmulatorChoices(), repository.currentEmulatorChoices())

        val gameId = "rom:psx:primary:ROMs/psx/A = B.chd"
        repository.updateEmulatorChoices { it.withSystem("psx", "com.retroarch.aarch64").withGame(gameId, "com.github.stenzek.duckstation") }
        val read = DataStoreUiSettingsRepository(RuntimeEnvironment.getApplication()).currentEmulatorChoices()
        assertEquals(mapOf("psx" to "com.retroarch.aarch64"), read.systems)
        assertEquals(mapOf(gameId to "com.github.stenzek.duckstation"), read.games)

        repository.updateEmulatorChoices { it.withSystem("psx", null).withGame(gameId, null) }
        assertEquals(dev.odinportal.lumen.core.library.EmulatorChoices(), repository.currentEmulatorChoices())
    }

    @Test
    fun newSettingsStartAsLumenShipsAndComeBackAsWritten() = runBlocking {
        repository.update { UiSettings() }
        val shipped = repository.settings.first()
        assertEquals(SpotlightSettings(), shipped.spotlight)
        assertEquals(NotificationSettings(), shipped.notifications)
        assertEquals(true, shipped.startUpSound)

        val spotlight = SpotlightSettings(
            capturesCard = false,
            activityCard = false,
            surpriseCard = false,
            newsCard = false,
            storeCard = false,
            cardPictures = false,
            trailerDelay = TrailerDelay.NEVER,
            idleScreen = IdleScreenAfter.MIN_20,
            backgroundShade = 25,
        )
        val notifications = NotificationSettings(
            sessionCard = false,
            progressCards = false,
            sound = false,
            time = NoticeTime.LONG,
            updateChecks = false,
        )
        repository.update { it.copy(startUpSound = false, spotlight = spotlight, notifications = notifications) }

        val read = DataStoreUiSettingsRepository(RuntimeEnvironment.getApplication()).settings.first()
        assertEquals(spotlight, read.spotlight)
        assertEquals(notifications, read.notifications)
        assertEquals(false, read.startUpSound)

        // a shade outside the slider is kept on it
        repository.update { it.copy(spotlight = it.spotlight.copy(backgroundShade = 140)) }
        assertEquals(100, repository.settings.first().spotlight.backgroundShade)
    }

    /** Settings > Library starts with everything shown and keeps each switch as written. */
    @Test
    fun librarySettingsStartShownAndAreKept() = runBlocking {
        repository.update { UiSettings() }
        assertEquals(LibrarySettings(trailers = true, genres = true, achievements = true), repository.settings.first().library)
        val library = LibrarySettings(trailers = false, genres = false, achievements = false)
        repository.update { it.copy(library = library) }
        assertEquals(library, DataStoreUiSettingsRepository(RuntimeEnvironment.getApplication()).settings.first().library)
        repository.update { it.copy(library = it.library.copy(genres = true)) }
        assertEquals(library.copy(genres = true), repository.settings.first().library)
    }

    /** The 24-hour clock follows Android until it is set, then keeps what was chosen, and can go back to Android's. */
    @Test
    fun theClockFormatIsAndroidsUntilChosen() = runBlocking {
        repository.update { UiSettings() }
        assertEquals(null, repository.settings.first().clock24Hour)
        repository.update { it.copy(clock24Hour = true) }
        assertEquals(true, DataStoreUiSettingsRepository(RuntimeEnvironment.getApplication()).settings.first().clock24Hour)
        repository.update { it.copy(clock24Hour = false) }
        assertEquals(false, repository.settings.first().clock24Hour)
        repository.update { it.copy(clock24Hour = null) }
        assertEquals(null, repository.settings.first().clock24Hour)
    }

    /** High contrast is off as Lumen ships and is kept once turned on, and off again. */
    @Test
    fun highContrastIsKept() = runBlocking {
        repository.update { UiSettings() }
        assertEquals(false, repository.settings.first().highContrast)
        repository.update { it.copy(highContrast = true) }
        assertEquals(true, DataStoreUiSettingsRepository(RuntimeEnvironment.getApplication()).settings.first().highContrast)
        repository.update { it.copy(highContrast = false) }
        assertEquals(false, repository.settings.first().highContrast)
    }

    /** A fresh install (no stored choice) downloads art and trailers; a stored Not now is kept as it was. */
    @Test
    fun mediaDownloadsStartAllowedAndAStoredChoiceIsKept() = runBlocking {
        val fresh = repository.mediaDownloads.first()
        assertEquals(MediaConsent.ALLOWED, fresh.consent)
        assertEquals(true, fresh.artAllowed)
        assertEquals(true, fresh.trailersAllowed)

        repository.updateMediaDownloads { it.copy(consent = MediaConsent.NOT_NOW) }
        val read = DataStoreUiSettingsRepository(RuntimeEnvironment.getApplication()).mediaDownloads.first()
        assertEquals(MediaConsent.NOT_NOW, read.consent)
        assertEquals(false, read.allowed)

        repository.updateMediaDownloads { it.copy(consent = MediaConsent.UNASKED) }
        assertEquals(MediaConsent.UNASKED, repository.mediaDownloads.first().consent)
    }

    /** A "Not now" answered to the pre-release question (the old key) doesn't carry over: 1.0 starts with downloads on. */
    @Test
    fun aPreReleaseNotNowIsNotCarriedOver() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        app.lumenPreferences.edit { it[androidx.datastore.preferences.core.stringPreferencesKey("media_consent")] = MediaConsent.NOT_NOW.name }
        assertEquals(MediaConsent.ALLOWED, repository.mediaDownloads.first().consent)
    }
}
