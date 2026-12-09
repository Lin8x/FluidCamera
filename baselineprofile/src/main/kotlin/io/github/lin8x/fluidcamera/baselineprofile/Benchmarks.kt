package io.github.lin8x.fluidcamera.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MemoryUsageMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What ./scripts/bench.sh android measures: cold and warm start to the first frame, frame timing while
 * zooming and switching modes, and memory. Results land in build/outputs/connected_android_test_additional_output.
 */
@OptIn(androidx.benchmark.macro.ExperimentalMetricApi::class)
@RunWith(AndroidJUnit4::class)
class Benchmarks {
    @get:Rule val rule = MacrobenchmarkRule()

    private val profile = CompilationMode.Partial(BaselineProfileMode.Require)

    @Test fun coldStartup() = rule.measureRepeated(PACKAGE, listOf(StartupTimingMetric()), profile, StartupMode.COLD, iterations = 8,
        setupBlock = { grant(); pressHome() }) { startActivityAndWait() }

    @Test fun warmStartup() = rule.measureRepeated(PACKAGE, listOf(StartupTimingMetric()), profile, StartupMode.WARM, iterations = 8,
        setupBlock = { grant(); pressHome() }) { startActivityAndWait() }

    @Test fun everydayFrames() = rule.measureRepeated(PACKAGE, listOf(FrameTimingMetric(), MemoryUsageMetric(MemoryUsageMetric.Mode.Last)), profile,
        StartupMode.WARM, iterations = 5, setupBlock = { grant(); pressHome(); startActivityAndWait() }) { everydayJourney() }
}
