package dev.odinportal.lumen.home

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import dev.odinportal.lumen.privileged.DeviceSnapshot
import dev.odinportal.lumen.privileged.PackageRunState
import dev.odinportal.lumen.privileged.PrivilegedGateway
import dev.odinportal.lumen.privileged.PrivilegedState
import dev.odinportal.lumen.privileged.RunStateResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class AndroidGameProcessesTest {
    private val app: Application = RuntimeEnvironment.getApplication()

    private fun install(packageName: String, stopped: Boolean) {
        val info = PackageInfo().apply {
            this.packageName = packageName
            applicationInfo = ApplicationInfo().apply {
                this.packageName = packageName
                flags = if (stopped) ApplicationInfo.FLAG_STOPPED else 0
            }
        }
        shadowOf(app.packageManager).installPackage(info)
    }

    @Test
    fun aForceStoppedGameIsGoneWhateverTheUsageEventsSay() {
        install("com.game", stopped = true)
        assertEquals(false, AndroidGameProcesses(app).isRunning("com.game", 0L))
        assertEquals(false, GameAlive.decide(forceStopped = true) { true })
    }

    @Test
    fun aGameThatIsNotStoppedIsLeftToTheUsageEvents() {
        install("com.game", stopped = false)
        // no usage access in the test: Lumen can't tell
        assertNull(AndroidGameProcesses(app).isRunning("com.game", 0L))
        assertEquals(true, GameAlive.decide(forceStopped = false) { true })
        assertEquals(false, GameAlive.decide(forceStopped = false) { false })
    }

    @Test
    fun aPackageLumenCannotSeeIsNoEvidenceEitherWay() {
        assertNull(AndroidGameProcesses(app).isRunning("com.unknown", 0L))
        assertEquals(true, GameAlive.decide(forceStopped = null) { true })
    }
    @Test
    fun onlyAPrivilegedReadingSaysWhetherTheGameRuns() = runBlocking {
        val seen = PackageRunState(hasTask = true, hasAppProcess = true, hasChildProcess = false)
        val gateway = RunStateGateway()
        val processes = AndroidGameProcesses(app, gateway)

        gateway.result = RunStateResult.Seen(seen)
        assertEquals(seen, processes.runState("com.game"))
        gateway.result = RunStateResult.Unavailable(PrivilegedState.NotInstalled)
        assertNull(processes.runState("com.game"))
        gateway.result = RunStateResult.Refused
        assertNull(processes.runState("com.game"))
        gateway.result = RunStateResult.Failed("binder died")
        assertNull(processes.runState("com.game"))
        assertEquals(listOf("com.game", "com.game", "com.game", "com.game"), gateway.reads)
        // no backend at all
        assertNull(AndroidGameProcesses(app).runState("com.game"))
    }

    private class RunStateGateway : PrivilegedGateway {
        var result: RunStateResult = RunStateResult.Unavailable(PrivilegedState.NotRunning)
        val reads = mutableListOf<String>()
        override val state: StateFlow<PrivilegedState> = MutableStateFlow(PrivilegedState.NotRunning)
        override fun start() = Unit
        override fun requestPermission() = Unit
        override suspend fun readSnapshot(): DeviceSnapshot? = null
        override fun stop() = Unit
        override suspend fun readRunState(packageName: String): RunStateResult {
            reads += packageName
            return result
        }
    }
}
