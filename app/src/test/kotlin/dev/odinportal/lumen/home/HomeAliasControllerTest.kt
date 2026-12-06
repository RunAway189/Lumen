package dev.odinportal.lumen.home

import android.app.Application
import android.app.role.RoleManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Use Lumen as home reads On only while Android's Home really goes to Lumen (device 2026-12-05). */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class HomeAliasControllerTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val roles get() = shadowOf(app.getSystemService(RoleManager::class.java))

    @Test
    fun listedButAnotherAppHoldsHomeIsNotHome() {
        val alias = HomeAliasController(app)
        // no role added: another app holds HOME
        assertTrue(alias.isEnabled())
        assertFalse(alias.isHome())
    }

    @Test
    fun listedAndHoldingHomeIsHome() {
        val alias = HomeAliasController(app)
        roles.addHeldRole(RoleManager.ROLE_HOME)
        assertTrue(alias.isHome())
    }

    @Test
    fun takenOffTheListIsNotHomeEvenWithTheRole() {
        val alias = HomeAliasController(app)
        roles.addHeldRole(RoleManager.ROLE_HOME)
        alias.setEnabled(false)
        assertFalse(alias.isHome())
    }
}
