package io.github.lin8x.fluidcamera.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Records which code the startup and everyday use run, so Android compiles it ahead of time. ./scripts/bench.sh profile */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule val rule = BaselineProfileRule()

    @Test fun generate() = rule.collect(packageName = PACKAGE, includeInStartupProfile = true) {
        grant()
        pressHome()
        startActivityAndWait()
        everydayJourney()
    }
}
