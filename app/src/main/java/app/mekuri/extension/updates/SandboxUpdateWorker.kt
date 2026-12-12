package app.mekuri.extension.updates

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.mekuri.extension.packageformat.PrivatePackageStore
import app.mekuri.extension.packageformat.RepositoryTrustStore
import app.mekuri.extension.packageformat.TrustedSandboxRepositories
import eu.kanade.tachiyomi.extension.util.ExtensionLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.io.File
import java.util.concurrent.TimeUnit

// KMK -->
/**
 * Experimental periodic updater. Scheduling is intentionally not enabled until the sandbox
 * installer and trust UI are integrated. It never auto-installs new packages or falls back to APKs.
 */
class SandboxUpdateWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        if (!ExtensionLoader.sandboxModeActive) return Result.success()
        return try {
            val result = runInterruptible(Dispatchers.IO) {
                val directory = File(applicationContext.noBackupFilesDir, "sandbox-extensions")
                val trust = RepositoryTrustStore(File(directory, "trust"))
                val packages = PrivatePackageStore(File(directory, "packages"))
                TrustedSandboxRepositories(trust, File(directory, "repositories"), packages).updateAll()
            }
            if (result.failed.isEmpty()) Result.success() else Result.retry()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_NAME = "mekuri-sandbox-extension-updates"

        /** Call only after production trust management and installer integration are ready. */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<SandboxUpdateWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(UNIQUE_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_NAME)
        }
    }
}
// KMK <--
