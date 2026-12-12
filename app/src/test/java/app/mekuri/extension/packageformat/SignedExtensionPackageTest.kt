package app.mekuri.extension.packageformat

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SignedExtensionPackageTest {
    @TempDir
    lateinit var temporary: Path
    private val key = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val id = "example.test.source"
    private val payload = "test extension data".toByteArray()

    private fun manifest(version: Long = 2, contents: ByteArray = payload, id: String = this.id): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(contents).joinToString("") { "%02x".format(it) }
        return """{"format":1,"id":"$id","version":$version,"payloadSha256":"$digest"}"""
    }

    private fun archive(
        manifest: String = manifest(),
        contents: ByteArray = payload,
        signer: KeyPair = key,
        extraName: String? = null,
    ): File {
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(signer.private)
            update(manifest.toByteArray())
            sign()
        }
        val file = temporary.resolve("extension.zip").toFile()
        ZipOutputStream(file.outputStream()).use { zip ->
            fun write(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            write("manifest.json", manifest.toByteArray())
            write("payload.bin", contents)
            write("manifest.sig", signature)
            if (extraName != null) write(extraName, byteArrayOf(1))
        }
        return file
    }

    @Test
    fun `accepts a trusted matching package and strictly newer update`() {
        val result = SignedExtensionPackage.verify(archive(), id, key.public, currentVersion = 1)
        result.manifest.version shouldBe 2
        result.payload.toList() shouldBe payload.toList()
    }

    @Test
    fun `rejects another signing key and a tampered payload`() {
        val other = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        assertThrows(IllegalArgumentException::class.java) { SignedExtensionPackage.verify(archive(signer = other), id, key.public) }
        assertThrows(IllegalArgumentException::class.java) {
            SignedExtensionPackage.verify(archive(contents = "modified".toByteArray()), id, key.public)
        }
    }

    @Test
    fun `rejects identity mismatch rollback and extra paths`() {
        assertThrows(IllegalArgumentException::class.java) { SignedExtensionPackage.verify(archive(), "other.source", key.public) }
        assertThrows(IllegalArgumentException::class.java) { SignedExtensionPackage.verify(archive(), id, key.public, currentVersion = 2) }
        assertThrows(IllegalArgumentException::class.java) { SignedExtensionPackage.verify(archive(extraName = "../escape"), id, key.public) }
    }

    @Test
    fun `rejects oversized decompressed payloads`() {
        val tooLarge = ByteArray(8 * 1024 * 1024 + 1)
        val file = archive(manifest(contents = tooLarge), tooLarge)
        assertThrows(IllegalArgumentException::class.java) { SignedExtensionPackage.verify(file, id, key.public) }
    }
}
