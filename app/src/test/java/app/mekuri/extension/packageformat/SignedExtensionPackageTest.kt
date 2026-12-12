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
    fun `signed repository updates installed packages without installing new ones or accepting replay`() {
        val store = PrivatePackageStore(temporary.resolve("private").toFile())
        store.install(archive(manifest(version = 1)), id, key.public)
        val version2 = archive(manifest(version = 2)).readBytes()
        val otherId = "example.other.source"
        val content = mutableMapOf<String, ByteArray>()
        val downloads = mutableListOf<String>()
        val updater = SandboxRepositoryUpdater(
            temporary.resolve("repositories").toFile(),
            store,
            setOf("example.com"),
        ) { url ->
            downloads += url
            content.getValue(url)
        }
        fun index(sequence: Long, packageUrl: String = "https://example.com/package", signer: KeyPair = key): ByteArray {
            val digest = MessageDigest.getInstance("SHA-256").digest(version2).joinToString("") { "%02x".format(it) }
            val bytes = """{"format":1,"id":"example.repository","sequence":$sequence,"packages":[{"id":"$id","version":2,"sha256":"$digest","url":"$packageUrl"},{"id":"$otherId","version":1,"sha256":"$digest","url":"https://example.com/other"}]}""".toByteArray()
            val signature = Signature.getInstance("SHA256withRSA").run {
                initSign(signer.private)
                update(bytes)
                sign()
            }
            content["https://example.com/index"] = bytes
            content["https://example.com/signature"] = signature
            content["https://example.com/package"] = version2
            return bytes
        }
        fun update(trusted: KeyPair = key) = updater.update(
            "https://example.com/index",
            "https://example.com/signature",
            "example.repository",
            trusted.public,
        )
        index(10)
        update().updated shouldBe listOf(id)
        store.load(id, key.public)!!.manifest.version shouldBe 2
        store.load(otherId, key.public) shouldBe null
        ("https://example.com/other" in downloads) shouldBe false
        update().updated shouldBe emptyList()
        index(9)
        assertThrows(IllegalArgumentException::class.java) { update() }
        index(10, packageUrl = "https://example.com/different")
        assertThrows(IllegalArgumentException::class.java) { update() }
        index(11, packageUrl = "https://evil.example/package")
        assertThrows(IllegalArgumentException::class.java) { update() }
        val signed = index(11)
        content["https://example.com/index"] = signed + byteArrayOf(32)
        assertThrows(IllegalArgumentException::class.java) { update() }
        val otherKey = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        index(11, signer = otherKey)
        assertThrows(IllegalArgumentException::class.java) { update(otherKey) }
        store.load(id, key.public)!!.manifest.version shouldBe 2
    }

    @Test
    fun `repository download failure preserves installed package and permits retry of same index`() {
        val store = PrivatePackageStore(temporary.resolve("private").toFile())
        store.install(archive(manifest(version = 1)), id, key.public)
        val goodArchive = archive(manifest(version = 2)).readBytes()
        val digest = MessageDigest.getInstance("SHA-256").digest(goodArchive).joinToString("") { "%02x".format(it) }
        val index = """{"format":1,"id":"example.repository","sequence":1,"packages":[{"id":"$id","version":2,"sha256":"$digest","url":"https://example.com/package"}]}""".toByteArray()
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(key.private)
            update(index)
            sign()
        }
        var download = "tampered".toByteArray()
        val updater = SandboxRepositoryUpdater(
            temporary.resolve("repositories").toFile(),
            store,
            setOf("example.com"),
        ) { url ->
            when (url) {
                "https://example.com/index" -> index
                "https://example.com/signature" -> signature
                else -> download
            }
        }
        fun update() = updater.update("https://example.com/index", "https://example.com/signature", "example.repository", key.public)
        update().failed.keys shouldBe setOf(id)
        store.load(id, key.public)!!.manifest.version shouldBe 1
        download = goodArchive
        update().updated shouldBe listOf(id)
        store.load(id, key.public)!!.manifest.version shouldBe 2
    }

    @Test
    fun `trusted update batch retries failures and never installs new packages`() {
        val packages = PrivatePackageStore(temporary.resolve("private").toFile())
        packages.install(archive(manifest(version = 1)), id, key.public)
        val version2 = archive(manifest(version = 2)).readBytes()
        val digest = MessageDigest.getInstance("SHA-256").digest(version2).joinToString("") { "%02x".format(it) }
        val index = """{"format":1,"id":"example.repository","sequence":1,"packages":[{"id":"$id","version":2,"sha256":"$digest","url":"https://example.com/package"}]}""".toByteArray()
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(key.private)
            update(index)
            sign()
        }
        val trust = RepositoryTrustStore(temporary.resolve("trust").toFile())
        val repository = RepositoryTrustStore.Repository(
            "example.repository",
            "https://example.com/index",
            "https://example.com/signature",
            setOf("example.com"),
            key.public,
        )
        val badRepository = repository.copy(id = "bad.repository", indexUrl = "https://example.com/missing")
        val fingerprint = RepositoryTrustStore.fingerprint(key.public)
        trust.enroll(repository, fingerprint)
        trust.enroll(badRepository, fingerprint)
        var download = "bad".toByteArray()
        val manager = TrustedSandboxRepositories(trust, temporary.resolve("repositories").toFile(), packages) { url ->
            when (url) {
                repository.indexUrl -> index
                repository.signatureUrl -> signature
                "https://example.com/package" -> download
                else -> throw java.io.IOException("offline")
            }
        }
        manager.updateAll().failed shouldBe setOf(repository.id, badRepository.id)
        packages.load(id, key.public)!!.manifest.version shouldBe 1
        download = version2
        val result = manager.updateAll()
        result.updated shouldBe mapOf(repository.id to listOf(id))
        result.failed shouldBe setOf(badRepository.id)
        packages.load(id, key.public)!!.manifest.version shouldBe 2
        trust.revoke(badRepository.id)
        manager.updateAll().failed shouldBe emptySet()
        try {
            Thread.currentThread().interrupt()
            assertThrows(InterruptedException::class.java) { manager.updateAll() }
        } finally {
            Thread.interrupted()
        }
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
