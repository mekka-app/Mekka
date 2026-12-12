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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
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

    @Test
    fun `private store preserves verified package across updates and rejects invalid replacements`() {
        val directory = temporary.resolve("packages").toFile()
        val store = PrivatePackageStore(directory)
        store.load(id, key.public) shouldBe null
        store.install(archive(manifest(version = 2)), id, key.public).version shouldBe 2
        PrivatePackageStore(directory).load(id, key.public)!!.payload.toList() shouldBe payload.toList()
        assertThrows(IllegalArgumentException::class.java) { store.install(archive(manifest(version = 2)), id, key.public) }
        assertThrows(IllegalArgumentException::class.java) { store.install(archive(manifest(version = 1)), id, key.public) }
        assertThrows(IllegalArgumentException::class.java) {
            store.install(archive(manifest(version = 3), contents = "tampered".toByteArray()), id, key.public)
        }
        val other = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        assertThrows(IllegalArgumentException::class.java) {
            store.install(archive(manifest(version = 3), signer = other), id, other.public)
        }
        store.load(id, key.public)!!.manifest.version shouldBe 2
        store.install(archive(manifest(version = 3)), id, key.public).version shouldBe 3
        store.load(id, key.public)!!.manifest.version shouldBe 3
        directory.listFiles()!!.any { it.name.endsWith(".tmp") } shouldBe false
    }

    @Test
    fun `private store rejects invalid identities and corrupted existing state`() {
        val directory = temporary.resolve("packages").toFile()
        val store = PrivatePackageStore(directory)
        assertThrows(IllegalArgumentException::class.java) { store.load("../escape", key.public) }
        assertThrows(IllegalArgumentException::class.java) { store.install(archive(), "../escape", key.public) }
        store.install(archive(), id, key.public)
        directory.resolve("$id.mext").writeText("corrupted")
        assertThrows(IllegalArgumentException::class.java) { store.load(id, key.public) }
        assertThrows(IllegalArgumentException::class.java) { store.install(archive(manifest(version = 3)), id, key.public) }
        directory.resolve("$id.mext").readText() shouldBe "corrupted"
    }

    @Test
    fun `concurrent stores cannot replace a newer version with an older version`() {
        val directory = temporary.resolve("packages").toFile()
        val first = PrivatePackageStore(directory)
        val second = PrivatePackageStore(directory)
        first.install(archive(manifest(version = 1)), id, key.public)
        val version2 = archive(manifest(version = 2)).copyTo(temporary.resolve("v2.zip").toFile())
        val version3 = archive(manifest(version = 3)).copyTo(temporary.resolve("v3.zip").toFile())
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val a = executor.submit {
                start.await()
                try {
                    first.install(version2, id, key.public)
                } catch (_: IllegalArgumentException) {
                    // Version 3 may already have committed.
                }
            }
            val b = executor.submit {
                start.await()
                second.install(version3, id, key.public)
            }
            start.countDown()
            a.get(10, TimeUnit.SECONDS)
            b.get(10, TimeUnit.SECONDS)
            first.load(id, key.public)!!.manifest.version shouldBe 3
        } finally {
            executor.shutdownNow()
        }
    }
}
