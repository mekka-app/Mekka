package eu.kanade.tachiyomi.util

import android.content.Context
import eu.kanade.domain.base.BasePreferences
import eu.kanade.tachiyomi.util.system.WebViewUtil
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.junit.jupiter.api.Test

class CrashLogUtilTest {
    @Test
    fun `basic debug info does not initialize extensions`() {
        val context = mockk<Context>()
        val preferences = mockk<BasePreferences>(relaxed = true)
        var extensionsRequested = false
        mockkObject(WebViewUtil)
        try {
            every { WebViewUtil.getVersion(context) } returns "Test WebView"
            val util = CrashLogUtil(context, preferences) {
                extensionsRequested = true
                error("Debug info must not initialize extensions")
            }
            util.getDebugInfo().contains("Test WebView") shouldBe true
            extensionsRequested shouldBe false
        } finally {
            unmockkObject(WebViewUtil)
        }
    }
}
