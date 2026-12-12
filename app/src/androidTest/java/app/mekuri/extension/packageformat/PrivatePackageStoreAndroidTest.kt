package app.mekuri.extension.packageformat

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class PrivatePackageStoreAndroidTest {
    @Test
    fun confirmedRepositoryCanInstallOneVerifiedPrivatePackage() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = context.cacheDir.resolve("trusted-repository-${System.nanoTime()}")
        check(directory.mkdirs())
        try {
            val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val id = "test.example.source"
            val repositoryId = "test.example.repository"
            val archive = TestPackageFactory.create(directory, id, 1, "payload".toByteArray(), keys).readBytes()
            val digest = MessageDigest.getInstance("SHA-256").digest(archive).joinToString("") { "%02x".format(it) }
            val index = """{"format":1,"id":"$repositoryId","sequence":1,"packages":[{"id":"$id","version":1,"sha256":"$digest","url":"https://example.com/package"}]}""".toByteArray()
            val signature = Signature.getInstance("SHA256withRSA").run {
                initSign(keys.private)
                update(index)
                sign()
            }
            var download = "corrupted".toByteArray()
            val trust = RepositoryTrustStore(directory.resolve("trust"))
            val packages = PrivatePackageStore(directory.resolve("private"))
            val manager = TrustedSandboxRepositories(trust, directory.resolve("state"), packages) { url ->
                when (url) {
                    "https://example.com/index" -> index
                    "https://example.com/signature" -> signature
                    else -> download
                }
            }
            assertThrows(IllegalStateException::class.java) { manager.install(repositoryId, id) }
            val repo = RepositoryTrustStore.Repository(
                repositoryId,
                "https://example.com/index",
                "https://example.com/signature",
                setOf("example.com"),
                keys.public,
            )
            trust.enroll(repo, RepositoryTrustStore.fingerprint(keys.public))
            assertThrows(IllegalArgumentException::class.java) { manager.install(repositoryId, id) }
            assertEquals(null, packages.load(id, keys.public))
            download = archive
            assertThrows(IllegalArgumentException::class.java) { manager.install(repositoryId, "test.example.notlisted") }
            assertEquals(1L, manager.install(repositoryId, id).version)
            assertArrayEquals("payload".toByteArray(), packages.load(id, keys.public)!!.payload)
            assertThrows(IllegalStateException::class.java) { manager.install(repositoryId, id) }
            assertEquals(emptySet<String>(), manager.updateAll().failed)
            assertEquals(true, trust.revoke(repositoryId))
            assertThrows(IllegalStateException::class.java) { manager.update(repositoryId) }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun signedRepositoryUpdateCanRetryAfterFailedDownload() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = context.cacheDir.resolve("repository-test-${System.nanoTime()}")
        check(directory.mkdirs())
        try {
            val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val id = "test.example.source"
            val store = PrivatePackageStore(directory.resolve("private"))
            store.install(TestPackageFactory.create(directory, id, 1, "one".toByteArray(), keys), id, keys.public)
            val archive = TestPackageFactory.create(directory, id, 2, "two".toByteArray(), keys).readBytes()
            val digest = MessageDigest.getInstance("SHA-256").digest(archive).joinToString("") { "%02x".format(it) }
            val index = """{"format":1,"id":"test.example.repository","sequence":7,"packages":[{"id":"$id","version":2,"sha256":"$digest","url":"https://example.com/package"}]}""".toByteArray()
            val signature = Signature.getInstance("SHA256withRSA").run {
                initSign(keys.private)
                update(index)
                sign()
            }
            var download = "corrupt".toByteArray()
            val updater = SandboxRepositoryUpdater(directory.resolve("repo"), store, setOf("example.com")) { url ->
                when (url) {
                    "https://example.com/index" -> index
                    "https://example.com/signature" -> signature
                    else -> download
                }
            }
            fun update() = updater.update("https://example.com/index", "https://example.com/signature", "test.example.repository", keys.public)
            assertEquals(setOf(id), update().failed.keys)
            assertEquals(1L, store.load(id, keys.public)!!.manifest.version)
            download = archive
            assertEquals(listOf(id), update().updated)
            assertEquals(2L, store.load(id, keys.public)!!.manifest.version)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun verifiedUpdatesAreAtomicAndRejectDowngradeOrSignerChange() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = context.cacheDir.resolve("package-store-test-${System.nanoTime()}")
        check(directory.mkdirs())
        try {
            val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val otherKeys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val id = "test.example.source"
            val store = PrivatePackageStore(directory.resolve("private"))
            val payload = "first version".toByteArray()
            store.install(TestPackageFactory.create(directory, id, 1, payload, keys), id, keys.public)
            assertArrayEquals(payload, store.load(id, keys.public)!!.payload)

            val replacement = "second version".toByteArray()
            store.install(TestPackageFactory.create(directory, id, 2, replacement, keys), id, keys.public)
            assertThrows(IllegalArgumentException::class.java) {
                store.install(TestPackageFactory.create(directory, id, 1, payload, keys), id, keys.public)
            }
            assertThrows(IllegalArgumentException::class.java) {
                store.install(TestPackageFactory.create(directory, id, 3, payload, otherKeys), id, otherKeys.public)
            }
            val reopened = PrivatePackageStore(directory.resolve("private")).load(id, keys.public)!!
            assertEquals(2L, reopened.manifest.version)
            assertArrayEquals(replacement, reopened.payload)
        } finally {
            directory.deleteRecursively()
        }
    }
}

/** Creates a controlled signed package for instrumentation tests only. */
internal object TestPackageFactory {
    fun create(directory: File, id: String, version: Long, payload: ByteArray, keys: KeyPair): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) }
        val manifest = """{"format":1,"id":"$id","version":$version,"payloadSha256":"$digest"}""".toByteArray()
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(keys.private)
            update(manifest)
            sign()
        }
        return directory.resolve("candidate.zip").also { file ->
            ZipOutputStream(file.outputStream()).use { zip ->
                listOf("manifest.json" to manifest, "payload.bin" to payload, "manifest.sig" to signature)
                    .forEach { (name, bytes) ->
                        zip.putNextEntry(ZipEntry(name))
                        zip.write(bytes)
                        zip.closeEntry()
                    }
            }
        }
    }
}
