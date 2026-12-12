package app.mekuri.extension.packageformat

import app.mekuri.extension.network.ExtensionNetworkPolicy
import app.mekuri.extension.network.RestrictedExtensionNetwork
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.security.PublicKey

// KMK -->
/**
 * Experimental one-shot updater; it is not scheduled or connected to UI or trust management.
 * The trusted repository key must also sign every package. Only already-installed IDs are updated.
 */
internal class SandboxRepositoryUpdater(
    private val directory: File,
    private val packages: PrivatePackageStore,
    allowedHosts: Set<String>,
    // A test seam; a production caller must use the default restricted network client.
    private val fetchOverride: ((String) -> ByteArray)? = null,
) {
    private val policy = ExtensionNetworkPolicy(allowedHosts)
    private val network by lazy {
        RestrictedExtensionNetwork(allowedHosts, maxResponseBytes = RestrictedExtensionNetwork.MAX_PACKAGE_RESPONSE_BYTES)
    }

    init {
        require(directory.isDirectory || directory.mkdirs()) { "Cannot create repository state directory" }
    }

    fun update(indexUrl: String, signatureUrl: String, repositoryId: String, trustedKey: PublicKey): Result =
        withVerifiedIndex(indexUrl, signatureUrl, repositoryId, trustedKey) { index ->
            val updated = mutableListOf<String>()
            val failed = mutableMapOf<String, Exception>()
            index.packages.forEach { entry ->
                checkInterrupted()
                try {
                    val installed = packages.load(entry.id, trustedKey) ?: return@forEach
                    if (entry.version == installed.manifest.version) return@forEach
                    require(entry.version > installed.manifest.version) { "Package downgrade rejected" }
                    installEntry(entry, trustedKey, installed.manifest.version)
                    updated += entry.id
                } catch (e: Exception) {
                    checkInterrupted()
                    failed[entry.id] = e
                }
            }
            Result(updated, failed)
        }

    /** First installation requires an explicit ID from a verified index; it never installs a whole repository. */
    fun install(
        indexUrl: String,
        signatureUrl: String,
        repositoryId: String,
        trustedKey: PublicKey,
        packageId: String,
    ): SignedExtensionPackage.Manifest = withVerifiedIndex(indexUrl, signatureUrl, repositoryId, trustedKey) { index ->
        require(SignedExtensionPackage.isValidId(packageId)) { "Invalid package ID" }
        check(packages.load(packageId, trustedKey) == null) { "Package already installed" }
        val entry = requireNotNull(index.packages.singleOrNull { it.id == packageId }) { "Package is not in the signed index" }
        installEntry(entry, trustedKey, null)
    }

    private fun <T> withVerifiedIndex(
        indexUrl: String,
        signatureUrl: String,
        repositoryId: String,
        trustedKey: PublicKey,
        block: (SignedRepositoryIndex.Index) -> T,
    ): T {
        require(SignedExtensionPackage.isValidId(repositoryId)) { "Invalid repository ID" }
        val indexBytes = fetch(indexUrl)
        val signature = fetch(signatureUrl)
        val index = SignedRepositoryIndex.verify(indexBytes, signature, repositoryId, trustedKey, policy)
        val keyFingerprint = sha256(trustedKey.encoded)
        val indexFingerprint = sha256(indexBytes)
        return synchronized(processLock) {
            FileOutputStream(File(directory, ".$repositoryId.lock"), true).channel.use { channel ->
                channel.lock().use {
                    // Recording before a download prevents replay; the same signed index remains retryable.
                    recordIndex(repositoryId, keyFingerprint, index.sequence, indexFingerprint)
                    block(index)
                }
            }
        }
    }

    private fun installEntry(
        entry: SignedRepositoryIndex.Package,
        trustedKey: PublicKey,
        previousVersion: Long?,
    ): SignedExtensionPackage.Manifest {
        val archive = fetch(entry.url)
        require(sha256(archive) == entry.sha256) { "Package archive digest mismatch" }
        val verified = SignedExtensionPackage.verify(archive, entry.id, trustedKey, previousVersion)
        require(verified.manifest.version == entry.version) { "Package version differs from index" }
        val temporary = Files.createTempFile(directory.toPath(), ".sandbox-download-", ".tmp").toFile()
        try {
            FileOutputStream(temporary).use { it.write(archive) }
            return packages.install(temporary, entry.id, trustedKey)
        } finally {
            temporary.delete()
        }
    }

    private fun fetch(url: String): ByteArray {
        checkInterrupted()
        policy.checkUrl(url)
        val bytes = fetchOverride?.invoke(url) ?: network.get(url)
        checkInterrupted()
        require(bytes.size <= RestrictedExtensionNetwork.MAX_PACKAGE_RESPONSE_BYTES) { "Repository response too large" }
        return bytes
    }

    private fun checkInterrupted() {
        if (Thread.currentThread().isInterrupted) throw InterruptedException("Repository operation cancelled")
    }

    private fun recordIndex(id: String, key: String, sequence: Long, digest: String) {
        val state = File(directory, "$id.index-state")
        if (state.exists()) {
            require(state.length() <= 256) { "Corrupt repository state" }
            val parts = state.readText().split('\n')
            require(parts.size == 3 && parts[0] == key) { "Repository signing key changed or state is corrupt" }
            val previous = requireNotNull(parts[1].toLongOrNull()) { "Corrupt repository sequence" }
            require(previous > 0 && parts[2].matches(Regex("[0-9a-f]{64}"))) { "Corrupt repository state" }
            require(sequence >= previous && (sequence != previous || parts[2] == digest)) { "Repository index replay rejected" }
        }
        val temporary = Files.createTempFile(directory.toPath(), ".$id-", ".tmp").toFile()
        try {
            FileOutputStream(temporary).use { output ->
                output.write("$key\n$sequence\n$digest".toByteArray())
                output.fd.sync()
            }
            Files.move(temporary.toPath(), state.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temporary.delete()
        }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    data class Result(val updated: List<String>, val failed: Map<String, Exception>)

    private companion object {
        val processLock = Any()
    }
}
// KMK <--
