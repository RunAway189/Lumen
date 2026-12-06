package dev.odinportal.lumen.benchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MemoryUsageMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SpotlightScrollBenchmark {
    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun spotlightDpadFrameTiming() = benchmarkRule.measureRepeated(
        packageName = BenchmarkTargets.LUMEN_PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.DEFAULT,
        startupMode = StartupMode.WARM,
        iterations = BenchmarkTargets.ITERATIONS,
        setupBlock = {
            pressHome()
            startActivityAndWait()
            reachSpotlight()
        },
    ) {
        scrollSpotlightRow()
    }

    @OptIn(ExperimentalMetricApi::class)
    @Test
    fun spotlightMemory() = benchmarkRule.measureRepeated(
        packageName = BenchmarkTargets.LUMEN_PACKAGE,
        metrics = listOf(MemoryUsageMetric(MemoryUsageMetric.Mode.Last), MemoryUsageMetric(MemoryUsageMetric.Mode.Max)),
        compilationMode = CompilationMode.DEFAULT,
        startupMode = StartupMode.COLD,
        iterations = BenchmarkTargets.ITERATIONS,
        setupBlock = { pressHome() },
    ) {
        startActivityAndWait()
        reachSpotlight()
        scrollSpotlightRow()
    }
}
