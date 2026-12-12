package app.mekuri.extension.packageformat

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.zip.ZipInputStream

// KMK -->
/**
 * Experimental package-validation primitive. This does not install or execute an extension.
 * The public key and expected identity MUST already be trusted by the caller.
 */
internal object SignedExtensionPackage {
    private const val MAX_ARCHIVE_BYTES = 10 * 1024 * 1024
    private const val MAX_PAYLOAD_BYTES = 8 * 1024 * 1024
    private const val MAX_MANIFEST_BYTES = 32 * 1024
    private const val MAX_SIGNATURE_BYTES = 2048
    private val names = setOf("manifest.json", "payload.bin", "manifest.sig")
    private val packageId = Regex("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+")
    private val sha256 = Regex("[0-9a-f]{64}")
    private val json = Json { ignoreUnknownKeys = false }

    fun isValidId(id: String): Boolean = id.length <= 200 && packageId.matches(id)

    fun readArchive(file: File): ByteArray = file.inputStream().use { it.readBounded(MAX_ARCHIVE_BYTES) }

    fun verify(file: File, expectedId: String, trustedKey: PublicKey, currentVersion: Long? = null): Verified =
        verify(readArchive(file), expectedId, trustedKey, currentVersion)

    fun verify(archive: ByteArray, expectedId: String, trustedKey: PublicKey, currentVersion: Long? = null): Verified {
        require(archive.size <= MAX_ARCHIVE_BYTES) { "Package exceeds size limit" }
        require(trustedKey is RSAPublicKey && trustedKey.modulus.bitLength() in 2048..8192) {
            "Trusted signing key must be RSA, between 2048 and 8192 bits"
        }
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(archive)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                require(!entry.isDirectory && entry.name in names && entry.name !in entries) {
                    "Unexpected or duplicate package entry"
                }
                val limit = when (entry.name) {
                    "manifest.json" -> MAX_MANIFEST_BYTES
                    "manifest.sig" -> MAX_SIGNATURE_BYTES
                    else -> MAX_PAYLOAD_BYTES
                }
                entries[entry.name] = zip.readBounded(limit)
                zip.closeEntry()
            }
        }
        require(entries.keys == names) { "Package is missing required entries" }
        val manifestBytes = entries.getValue("manifest.json")
        val validSignature = Signature.getInstance("SHA256withRSA").run {
            initVerify(trustedKey)
            update(manifestBytes)
            verify(entries.getValue("manifest.sig"))
        }
        require(validSignature) { "Package signature is invalid" }
        val manifestText = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(java.nio.ByteBuffer.wrap(manifestBytes)).toString()
        val manifest = json.decodeFromString<Manifest>(manifestText)
        require(manifest.format == 1 && manifest.id == expectedId && isValidId(manifest.id)) {
            "Unsupported package format or identity"
        }
        require(manifest.version > 0 && (currentVersion == null || manifest.version > currentVersion)) {
            "Package version must be newer than the installed version"
        }
        require(sha256.matches(manifest.payloadSha256)) { "Invalid payload digest" }
        val payload = entries.getValue("payload.bin")
        val digest = MessageDigest.getInstance("SHA-256").digest(payload)
        val expectedDigest = manifest.payloadSha256.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        require(MessageDigest.isEqual(digest, expectedDigest)) { "Payload digest mismatch" }
        return Verified(manifest, payload)
    }

    private fun InputStream.readBounded(limit: Int): ByteArray {
        val result = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            require(result.size() + count <= limit) { "Package entry exceeds size limit" }
            result.write(buffer, 0, count)
        }
        return result.toByteArray()
    }

    @Serializable
    internal data class Manifest(val format: Int, val id: String, val version: Long, val payloadSha256: String)

    internal data class Verified(val manifest: Manifest, val payload: ByteArray)
}
// KMK <--
