package eu.kanade.tachiyomi.ui.main

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class StartupTimingTest {
    @Test
    fun `ready screens wait only for the short minimum`() {
        shouldKeepSplash(0, ready = true) shouldBe true
        shouldKeepSplash(149, ready = true) shouldBe true
        shouldKeepSplash(150, ready = true) shouldBe false
    }

    @Test
    fun `slow screens get a bounded splash and then show their loading state`() {
        shouldKeepSplash(150, ready = false) shouldBe true
        shouldKeepSplash(1499, ready = false) shouldBe true
        shouldKeepSplash(1500, ready = false) shouldBe false
    }
}
