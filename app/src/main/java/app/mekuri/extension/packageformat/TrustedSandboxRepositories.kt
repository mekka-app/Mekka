package app.mekuri.extension.packageformat

import java.io.File

// KMK -->
/**
 * Experimental coordinator: trust remains locked until the install/update completes, so
 * revocation cannot return while a previous operation still has an active grant. This class
 * is not connected to the UI or a scheduled worker. Call off the main thread.
 */
internal class TrustedSandboxRepositories(
    private val trust: RepositoryTrustStore,
    private val repositoryState: File,
    private val packages: PrivatePackageStore,
    private val fetchOverride: ((String) -> ByteArray)? = null,
) {
    fun install(repositoryId: String, packageId: String): SignedExtensionPackage.Manifest =
        trust.withTrusted(repositoryId) { repository ->
            updater(repository).install(
                repository.indexUrl,
                repository.signatureUrl,
                repository.id,
                repository.key,
                packageId,
            )
        }

    fun update(repositoryId: String): SandboxRepositoryUpdater.Result =
        trust.withTrusted(repositoryId) { repository ->
            updater(repository).update(repository.indexUrl, repository.signatureUrl, repository.id, repository.key)
        }

    /** Refresh every enrolled repository, without installing new packages. */
    fun updateAll(): BatchResult {
        val failed = mutableSetOf<String>()
        val updated = mutableMapOf<String, List<String>>()
        checkInterrupted()
        val ids = try {
            trust.ids()
        } catch (e: java.nio.channels.FileLockInterruptionException) {
            Thread.currentThread().interrupt()
            throw InterruptedException("Repository updates cancelled").apply { initCause(e) }
        }
        ids.forEach { id ->
            checkInterrupted()
            try {
                val result = update(id)
                if (result.failed.isNotEmpty()) failed += id
                if (result.updated.isNotEmpty()) updated[id] = result.updated
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Exception) {
                if (e is java.nio.channels.FileLockInterruptionException) Thread.currentThread().interrupt()
                checkInterrupted()
                failed += id
            }
        }
        return BatchResult(updated, failed)
    }

    private fun checkInterrupted() {
        if (Thread.currentThread().isInterrupted) throw InterruptedException("Repository updates cancelled")
    }

    data class BatchResult(val updated: Map<String, List<String>>, val failed: Set<String>)

    private fun updater(repository: RepositoryTrustStore.Repository) = SandboxRepositoryUpdater(
        repositoryState,
        packages,
        repository.allowedHosts,
        fetchOverride,
    )
}
// KMK <--
