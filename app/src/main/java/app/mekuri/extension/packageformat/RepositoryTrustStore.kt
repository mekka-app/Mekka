package app.mekuri.extension.packageformat

import app.mekuri.extension.network.ExtensionNetworkPolicy
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

// KMK -->
/**
 * Experimental private trust registry; it is not a trust-enrollment UI or a scheduler. The caller
 * must display the repository identity, URLs, host grants and fingerprint and obtain explicit
 * user confirmation before enrollment. Revocation waits for a running [withTrusted] operation;
 * callers must perform the entire install/update while inside that operation.
 */
internal class RepositoryTrustStore(private val directory: File) {
    init {
        require(directory.isDirectory || directory.mkdirs()) { "Cannot create repository trust directory" }
    }

    data class Repository(
        val id: String,
        val indexUrl: String,
        val signatureUrl: String,
        val allowedHosts: Set<String>,
        val key: PublicKey,
    )

    /** Never silently replaces existing trust, including URLs and host grants. */
    fun enroll(repository: Repository, confirmedFingerprint: String) {
        val normalized = validate(repository)
        require(fingerprint(normalized.key) == confirmedFingerprint) { "Repository fingerprint was not confirmed" }
        locked {
            val destination = file(normalized.id)
            check(!destination.exists()) { "Repository is already enrolled" }
            require(idsUnlocked().size < MAX_REPOSITORIES) { "Too many trusted repositories" }
            val stored = Stored(
                format = 1,
                id = normalized.id,
                indexUrl = normalized.indexUrl,
                signatureUrl = normalized.signatureUrl,
                allowedHosts = normalized.allowedHosts.sorted(),
                key = Base64.getEncoder().encodeToString(normalized.key.encoded),
            )
            val bytes = json.encodeToString(stored).toByteArray(Charsets.UTF_8)
            require(bytes.size <= MAX_RECORD_BYTES)
            val temporary = Files.createTempFile(directory.toPath(), ".trust-", ".tmp").toFile()
            try {
                FileOutputStream(temporary).use { output ->
                    output.write(bytes)
                    output.fd.sync()
                }
                Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } finally {
                temporary.delete()
            }
        }
    }

    /** Returning from this method means any in-progress trusted operation has finished. */
    fun revoke(id: String): Boolean = locked {
        val record = file(id)
        if (!record.exists()) {
            false
        } else {
            check(record.delete()) { "Unable to revoke repository" }
            true
        }
    }

    fun ids(): List<String> = locked { idsUnlocked() }

    /** The operation must not retain the granted configuration after it returns. */
    fun <T> withTrusted(id: String, action: (Repository) -> T): T = locked {
        val record = file(id)
        check(record.isFile && record.length() <= MAX_RECORD_BYTES) { "Repository is not trusted or its record is corrupt" }
        val bytes = record.inputStream().use { input ->
            val bytes = ByteArray(MAX_RECORD_BYTES + 1)
            var count = 0
            while (count < bytes.size) {
                val read = input.read(bytes, count, bytes.size - count)
                if (read < 0) break
                count += read
            }
            require(count <= MAX_RECORD_BYTES) { "Repository trust record too large" }
            bytes.copyOf(count)
        }
        val text = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
        val stored = json.decodeFromString<Stored>(text)
        require(stored.format == 1 && stored.id == id && stored.key.length <= MAX_KEY_CHARS) { "Invalid trust record" }
        val encodedKey = Base64.getDecoder().decode(stored.key)
        val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(encodedKey))
        action(validate(Repository(id, stored.indexUrl, stored.signatureUrl, stored.allowedHosts.toSet(), key)))
    }

    private fun validate(repository: Repository): Repository {
        require(SignedExtensionPackage.isValidId(repository.id)) { "Invalid repository ID" }
        require(repository.key is RSAPublicKey && repository.key.modulus.bitLength() in 2048..8192) { "Invalid repository key" }
        require(repository.key.encoded.size <= MAX_KEY_CHARS) { "Repository key too large" }
        val hosts = repository.allowedHosts.toSet()
        val policy = ExtensionNetworkPolicy(hosts)
        policy.checkUrl(repository.indexUrl)
        policy.checkUrl(repository.signatureUrl)
        return repository.copy(allowedHosts = hosts)
    }

    private fun file(id: String): File {
        require(SignedExtensionPackage.isValidId(id)) { "Invalid repository ID" }
        return File(directory, "$id.repo")
    }

    private fun idsUnlocked(): List<String> = directory.listFiles().orEmpty()
        .asSequence()
        .filter { it.name.endsWith(".repo") }
        .map { it.name.removeSuffix(".repo") }
        .onEach { require(SignedExtensionPackage.isValidId(it)) { "Invalid repository record name" } }
        .sorted()
        .toList()
        .also { require(it.size <= MAX_REPOSITORIES) { "Too many repository records" } }

    private fun <T> locked(block: () -> T): T = synchronized(processLock) {
        FileOutputStream(File(directory, ".trust.lock"), true).channel.use { channel ->
            channel.lock().use { block() }
        }
    }

    @Serializable
    private data class Stored(
        val format: Int,
        val id: String,
        val indexUrl: String,
        val signatureUrl: String,
        val allowedHosts: List<String>,
        val key: String,
    )

    companion object {
        private const val MAX_RECORD_BYTES = 16 * 1024
        private const val MAX_KEY_CHARS = 4096
        private const val MAX_REPOSITORIES = 32
        private val processLock = Any()
        private val json = Json { ignoreUnknownKeys = false }

        fun fingerprint(key: PublicKey): String = MessageDigest.getInstance("SHA-256")
            .digest(key.encoded)
            .joinToString("") { "%02x".format(it) }
    }
}
// KMK <--
