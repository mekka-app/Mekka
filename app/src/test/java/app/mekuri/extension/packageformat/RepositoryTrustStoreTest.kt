package app.mekuri.extension.packageformat

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.security.KeyPairGenerator
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class RepositoryTrustStoreTest {
    @TempDir
    lateinit var directory: Path
    private val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val repository = RepositoryTrustStore.Repository(
        "example.repository",
        "https://example.com/index",
        "https://example.com/signature",
        setOf("example.com"),
        keys.public,
    )

    @Test
    fun `requires explicit key confirmation and never silently replaces trust`() {
        val store = RepositoryTrustStore(directory.toFile())
        assertThrows(IllegalArgumentException::class.java) { store.enroll(repository, "0".repeat(64)) }
        store.ids() shouldBe emptyList()
        val fingerprint = RepositoryTrustStore.fingerprint(keys.public)
        store.enroll(repository, fingerprint)
        assertThrows(IllegalStateException::class.java) { store.enroll(repository, fingerprint) }
        val reopened = RepositoryTrustStore(directory.toFile())
        reopened.ids() shouldBe listOf(repository.id)
        reopened.withTrusted(repository.id) { stored ->
            stored.id shouldBe repository.id
            stored.indexUrl shouldBe repository.indexUrl
            stored.signatureUrl shouldBe repository.signatureUrl
            stored.allowedHosts shouldBe repository.allowedHosts
            stored.key.encoded.toList() shouldBe keys.public.encoded.toList()
        }
        reopened.revoke(repository.id) shouldBe true
        reopened.revoke(repository.id) shouldBe false
        assertThrows(IllegalStateException::class.java) { reopened.withTrusted(repository.id) { } }
    }

    @Test
    fun `rejects unapproved URLs invalid identity weak keys and damaged records`() {
        val store = RepositoryTrustStore(directory.toFile())
        val fingerprint = RepositoryTrustStore.fingerprint(keys.public)
        listOf(
            repository.copy(id = "../bad"),
            repository.copy(indexUrl = "http://example.com/index"),
            repository.copy(signatureUrl = "https://other.example/signature"),
            repository.copy(allowedHosts = setOf("127.0.0.1")),
        ).forEach { candidate ->
            assertThrows(IllegalArgumentException::class.java) { store.enroll(candidate, fingerprint) }
        }
        val weak = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
        assertThrows(IllegalArgumentException::class.java) {
            store.enroll(repository.copy(key = weak.public), RepositoryTrustStore.fingerprint(weak.public))
        }
        store.enroll(repository, fingerprint)
        directory.resolve("${repository.id}.repo").toFile().writeText("corrupted")
        assertThrows(IllegalArgumentException::class.java) { store.withTrusted(repository.id) { } }
        store.revoke(repository.id) shouldBe true
    }

    @Test
    fun `revocation waits for an active operation and blocks later operations`() {
        val store = RepositoryTrustStore(directory.toFile())
        store.enroll(repository, RepositoryTrustStore.fingerprint(keys.public))
        val started = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val threads = Executors.newFixedThreadPool(2)
        try {
            val operation = threads.submit {
                store.withTrusted(repository.id) {
                    started.countDown()
                    check(finish.await(10, TimeUnit.SECONDS))
                }
            }
            check(started.await(10, TimeUnit.SECONDS))
            val revocation = threads.submit<Boolean> { store.revoke(repository.id) }
            assertThrows(TimeoutException::class.java) { revocation.get(200, TimeUnit.MILLISECONDS) }
            finish.countDown()
            operation.get(10, TimeUnit.SECONDS)
            revocation.get(10, TimeUnit.SECONDS) shouldBe true
            assertThrows(IllegalStateException::class.java) { store.withTrusted(repository.id) { } }
        } finally {
            finish.countDown()
            threads.shutdownNow()
        }
    }
}
