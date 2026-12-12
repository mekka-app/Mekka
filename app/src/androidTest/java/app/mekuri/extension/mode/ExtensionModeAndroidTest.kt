package app.mekuri.extension.mode

import android.content.Context
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.tachiyomi.extension.model.LoadResult
import eu.kanade.tachiyomi.extension.util.ExtensionLoader
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** These methods run in separate app processes, in the order used by the emulator script. */
@RunWith(AndroidJUnit4::class)
class ExtensionModeAndroidTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun defaultSandboxAndRequestLegacy() {
        assertTrue(ExtensionLoader.sandboxModeActive)
        assertTrue(ExtensionLoader.loadExtensions(context).isEmpty())
        assertEquals(LoadResult.Error, runBlocking { ExtensionLoader.loadExtensionFromPkgName(context, "missing.package") })
        setMode(false)
        assertTrue("A mode change must not take effect until restart", ExtensionLoader.sandboxModeActive)
    }

    @Test
    fun legacyAfterRestartAndRequestSandbox() {
        assertFalse(ExtensionLoader.sandboxModeActive)
        setMode(true)
        assertFalse("A mode change must not take effect until restart", ExtensionLoader.sandboxModeActive)
    }

    @Test
    fun sandboxAfterRestart() {
        assertTrue(ExtensionLoader.sandboxModeActive)
        assertTrue(ExtensionLoader.loadExtensions(context).isEmpty())
    }

    private fun setMode(sandbox: Boolean) {
        // Commit synchronously so the next instrumentation process observes the change.
        check(PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean("mekuri_sandbox_extensions", sandbox).commit())
    }
}
