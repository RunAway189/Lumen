package dev.odinportal.lumen.core.library

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps

sealed interface MoonlightPinResult {
    data class Added(val gameId: String) : MoonlightPinResult
    data class Rejected(val reason: String) : MoonlightPinResult
}

internal interface PinShortcutRequest {
    val isValid: Boolean

    /** Null when the request pins something other than a shortcut (e.g. a widget). */
    val shortcut: MoonlightSource.ShortcutFields?

    fun accept(): Boolean
}

/**
 * Handles `LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT`, which Android sends to the default HOME when an
 * app asks to pin a shortcut. Accepts Moonlight game shortcuts and adds them to the library.
 */
object MoonlightPinRequests {
    suspend fun accept(context: Context, intent: Intent, library: AndroidLibraryRepository): MoonlightPinResult {
        val launcherApps = context.getSystemService(LauncherApps::class.java)
        val request = launcherApps.getPinItemRequest(intent)
            ?: return MoonlightPinResult.Rejected("The intent carries no pin request")
        return accept(AndroidPinShortcutRequest(request), library)
    }

    internal suspend fun accept(request: PinShortcutRequest, library: AndroidLibraryRepository): MoonlightPinResult {
        if (!request.isValid) return MoonlightPinResult.Rejected("The pin request is no longer valid")
        val shortcut = request.shortcut ?: return MoonlightPinResult.Rejected("Only shortcuts can be pinned")
        if (shortcut.packageName != Integrations.MOONLIGHT_PACKAGE) {
            return MoonlightPinResult.Rejected("Only Moonlight shortcuts can be pinned, not ${shortcut.packageName}")
        }
        val app = MoonlightSource.parseShortcut(shortcut)
            ?: return MoonlightPinResult.Rejected("The Moonlight shortcut is not a game shortcut")
        if (!request.accept()) return MoonlightPinResult.Rejected("Android refused the pin request")
        val game = MoonlightSource.entry(app)
        library.upsertDiscoveredGame(game)
        return MoonlightPinResult.Added(game.id)
    }

    private class AndroidPinShortcutRequest(private val request: LauncherApps.PinItemRequest) : PinShortcutRequest {
        override val isValid: Boolean get() = request.isValid

        override val shortcut: MoonlightSource.ShortcutFields?
            get() = request.shortcutInfo
                ?.takeIf { request.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT }
                ?.let(MoonlightSource::fieldsOf)

        override fun accept(): Boolean = request.accept()
    }
}
