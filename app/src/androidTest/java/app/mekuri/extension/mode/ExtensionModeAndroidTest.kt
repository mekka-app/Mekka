package app.mekuri.extension.mode

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.LoadResult
import eu.kanade.tachiyomi.extension.util.ExtensionLoader
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** These methods run in separate app processes, in the order used by the emulator script. */
@RunWith(AndroidJUnit4::class)
class ExtensionModeAndroidTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun defaultSandboxAndRequestLegacy() {
        assertTrue(ExtensionLoader.sandboxModeActive)
        assertTrue(ExtensionLoader.loadExtensions(context).isEmpty())
        assertEquals(LoadResult.Error, runBlocking { ExtensionLoader.loadExtensionFromPkgName(context, "missing.package") })
        assertLegacyPackageIsPreserved()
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

    private fun assertLegacyPackageIsPreserved() {
        // Ensure the app's installation receiver has registered before sending its private removal event.
        Injekt.get<ExtensionManager>()
        val directory = context.filesDir.resolve("exts").apply { mkdirs() }
        val preserved = directory.resolve("test.preserve.ext")
        check(!preserved.exists())
        preserved.writeText("preserve")
        try {
            val delivered = CountDownLatch(1)
            val intent = Intent("${context.packageName}.ACTION_EXTENSION_REMOVED")
                .setData(Uri.parse("package:test.preserve"))
                .setPackage(context.packageName)
            context.sendOrderedBroadcast(
                intent,
                null,
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context?, intent: Intent?) {
                        delivered.countDown()
                    }
                },
                null,
                Activity.RESULT_OK,
                null,
                null,
            )
            assertTrue("Removal broadcast did not complete", delivered.await(10, TimeUnit.SECONDS))
            assertTrue("Sandbox mode deleted a legacy package", preserved.isFile)
        } finally {
            preserved.delete()
        }
    }

    private fun setMode(sandbox: Boolean) {
        // Commit synchronously so the next instrumentation process observes the change.
        check(PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean("mekuri_sandbox_extensions", sandbox).commit())
    }
}
