@file:Suppress("DEPRECATION")

package dev.odinportal.lumen.core.library

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidNativeSourceTest {
    private val app = RuntimeEnvironment.getApplication()
    private val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    private val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)

    @Test
    fun keepsOnlyGamesAndExcludesProvidersLaunchersAndLumen() = runBlocking {
        val pm = shadowOf(app.packageManager)
        listOf(
            resolve("com.example.game", "Real Game", category = ApplicationInfo.CATEGORY_GAME, icon = 0x7f010001),
            resolve("com.example.legacy", "Legacy Game", legacyGameFlag = true),
            resolve("com.example.notes", "Notes", category = ApplicationInfo.CATEGORY_PRODUCTIVITY),
            resolve("app.gamenative", "GameNative", category = ApplicationInfo.CATEGORY_GAME),
            resolve("com.limelight", "Moonlight", category = ApplicationInfo.CATEGORY_GAME),
            resolve("com.droiddeck.launcher", "DroidDeck", category = ApplicationInfo.CATEGORY_GAME),
            resolve("dev.odinportal.lumen", "Lumen companion", category = ApplicationInfo.CATEGORY_GAME),
            resolve("com.example.gamehome", "Game Home", category = ApplicationInfo.CATEGORY_GAME),
            resolve("dev.nxnative.android.peanuts", "Peanuts Native", category = ApplicationInfo.CATEGORY_GAME),
        ).forEach { pm.addResolveInfoForIntent(launcherIntent, it) }
        pm.addResolveInfoForIntent(homeIntent, resolve("com.example.gamehome", "Game Home"))

        val games = AndroidNativeSource(app).discover().sortedBy { it.title }

        assertEquals(listOf("Legacy Game", "Real Game"), games.map { it.title })
        val real = games.single { it.title == "Real Game" }
        assertEquals("android:com.example.game", real.id)
        assertEquals("com.example.game.Main", real.componentClass)
        assertEquals("android.resource://com.example.game/${0x7f010001}", real.artwork.iconUri)
    }

    @Suppress("DEPRECATION")
    private fun resolve(
        packageName: String,
        label: String,
        category: Int = ApplicationInfo.CATEGORY_UNDEFINED,
        legacyGameFlag: Boolean = false,
        icon: Int = 0,
    ): ResolveInfo {
        val appInfo = ApplicationInfo().apply {
            this.packageName = packageName
            this.category = category
            if (legacyGameFlag) flags = flags or ApplicationInfo.FLAG_IS_GAME
        }
        return ResolveInfo().apply {
            nonLocalizedLabel = label
            activityInfo = ActivityInfo().apply {
                this.packageName = packageName
                name = "$packageName.Main"
                applicationInfo = appInfo
                this.icon = icon
            }
        }
    }
}
