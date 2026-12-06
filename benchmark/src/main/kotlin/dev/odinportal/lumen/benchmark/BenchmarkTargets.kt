package dev.odinportal.lumen.benchmark

import android.content.Intent
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By

internal object BenchmarkTargets {
    const val LUMEN_PACKAGE = "dev.odinportal.lumen.home.bench"
    const val LUMEN_ACTIVITY = "dev.odinportal.lumen.home.MainActivity"
    const val LAUNCHER3_PACKAGE = "com.android.launcher3"
    const val ITERATIONS = 10
    const val SPOTLIGHT_STEPS = 20
    const val KEY_IDLE_TIMEOUT_MILLIS = 250L

    fun launcher3HomeIntent(): Intent = Intent(Intent.ACTION_MAIN)
        .addCategory(Intent.CATEGORY_HOME)
        .setPackage(LAUNCHER3_PACKAGE)
}

/**
 * Gets a fresh install to Spotlight: skips the first-run setup (B) and answers the media question with Not now, so the
 * frames measured are the home's, not the setup screen's.
 */
internal fun MacrobenchmarkScope.reachSpotlight() {
    repeat(3) {
        when {
            device.hasObject(By.text("Let's get Lumen ready")) -> device.pressBack()
            device.hasObject(By.text("Not now")) -> device.findObject(By.text("Not now"))?.click()
            else -> return
        }
        device.waitForIdle(1_000)
    }
}

/** Right through the row, then back left, so a small library keeps scrolling instead of resting at its end. */
internal fun MacrobenchmarkScope.scrollSpotlightRow() {
    repeat(BenchmarkTargets.SPOTLIGHT_STEPS) { step ->
        if ((step / 10) % 2 == 0) device.pressDPadRight() else device.pressDPadLeft()
        device.waitForIdle(BenchmarkTargets.KEY_IDLE_TIMEOUT_MILLIS)
    }
}
