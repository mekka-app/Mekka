package app.mekuri.extension.packageformat

import app.mekuri.extension.network.ExtensionNetworkPolicy
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.PublicKey
import java.security.Signature
import java.security.interfaces.RSAPublicKey

// KMK -->
/** Experimental index validation. The caller must independently trust the repository ID and key. */
internal object SignedRepositoryIndex {
    private const val MAX_INDEX_BYTES = 1024 * 1024
    private val hash = Regex("[0-9a-f]{64}")
    private val json = Json { ignoreUnknownKeys = false }

    fun verify(
        bytes: ByteArray,
        signature: ByteArray,
        expectedId: String,
        trustedKey: PublicKey,
        policy: ExtensionNetworkPolicy,
    ): Index {
        require(bytes.size <= MAX_INDEX_BYTES && signature.size <= 2048) { "Repository index too large" }
        require(SignedExtensionPackage.isValidId(expectedId)) { "Invalid repository ID" }
        require(trustedKey is RSAPublicKey && trustedKey.modulus.bitLength() in 2048..8192) { "Invalid repository key" }
        val valid = Signature.getInstance("SHA256withRSA").run {
            initVerify(trustedKey)
            update(bytes)
            verify(signature)
        }
        require(valid) { "Invalid repository index signature" }
        val text = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
        val index = json.decodeFromString<Index>(text)
        require(index.format == 1 && index.id == expectedId && index.sequence > 0) { "Invalid repository identity or version" }
        require(index.packages.size <= 500 && index.packages.map { it.id }.distinct().size == index.packages.size) {
            "Invalid repository packages"
        }
        index.packages.forEach {
            require(SignedExtensionPackage.isValidId(it.id) && it.version > 0 && hash.matches(it.sha256)) {
                "Invalid repository package"
            }
            policy.checkUrl(it.url)
        }
        return index
    }

    @Serializable
    data class Index(val format: Int, val id: String, val sequence: Long, val packages: List<Package>)

    @Serializable
    data class Package(val id: String, val version: Long, val sha256: String, val url: String)
}
// KMK <--
