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

    private fun updater(repository: RepositoryTrustStore.Repository) = SandboxRepositoryUpdater(
        repositoryState,
        packages,
        repository.allowedHosts,
        fetchOverride,
    )
}
// KMK <--
