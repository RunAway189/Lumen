package dev.odinportal.lumen.benchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMacrobenchmarkApi
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Reference cold start of the system launcher. CompilationMode.Ignore leaves Launcher3's compilation
 * state untouched. Lumen is brought to the front first so Launcher3 is not the visible HOME when it
 * is killed and relaunched through its explicit HOME intent.
 */
@RunWith(AndroidJUnit4::class)
class Launcher3StartupBenchmark {
    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @OptIn(ExperimentalMacrobenchmarkApi::class)
    @Test
    fun launcher3ColdStartup() = benchmarkRule.measureRepeated(
        packageName = BenchmarkTargets.LAUNCHER3_PACKAGE,
        metrics = listOf(StartupTimingMetric()),
        compilationMode = CompilationMode.Ignore(),
        startupMode = StartupMode.COLD,
        iterations = BenchmarkTargets.ITERATIONS,
        setupBlock = {
            device.executeShellCommand(
                "am start -W -n ${BenchmarkTargets.LUMEN_PACKAGE}/${BenchmarkTargets.LUMEN_ACTIVITY}",
            )
        },
    ) {
        startActivityAndWait(BenchmarkTargets.launcher3HomeIntent())
    }
}
