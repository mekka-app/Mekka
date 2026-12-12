package app.mekuri.extension.network

import io.kotest.matchers.shouldBe
import okhttp3.Dns
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicInteger

class RestrictedExtensionNetworkTest {
    private val policy = ExtensionNetworkPolicy(setOf("example.com", "cdn.example.com"))

    @Test
    fun `only exact authorized HTTPS hosts on port 443 are accepted`() {
        policy.checkUrl("https://example.com/manga?q=test").host shouldBe "example.com"
        policy.checkUrl("https://cdn.example.com/image").host shouldBe "cdn.example.com"
        listOf(
            "http://example.com/",
            "https://notexample.com/",
            "https://sub.example.com/",
            "https://example.com.evil.test/",
            "https://example.com:444/",
            "https://name@example.com/",
            "https://example.com/#fragment",
            "https://127.0.0.1/",
            "https://example.com/" + "a".repeat(4096),
        ).forEach { url ->
            assertThrows(IllegalArgumentException::class.java) { policy.checkUrl(url) }
        }
    }

    @Test
    fun `invalid host grants are rejected`() {
        listOf("", "LOCALHOST", "localhost", "127.0.0.1", "*.example.com", "example.com.", "ex_ample.com")
            .forEach { host -> assertThrows(IllegalArgumentException::class.java) { ExtensionNetworkPolicy(setOf(host)) } }
        assertThrows(IllegalArgumentException::class.java) { ExtensionNetworkPolicy(emptySet()) }
    }

    @Test
    fun `lookup rejects private and mixed answers and rechecks every lookup`() {
        val publicIp = InetAddress.getByName("1.1.1.1")
        val privateIp = InetAddress.getByName("192.168.1.2")
        var answers = listOf(publicIp)
        val resolver = Dns { answers }
        policy.checkedLookup("example.com", resolver) shouldBe listOf(publicIp)
        answers = listOf(publicIp, privateIp)
        assertThrows(UnknownHostException::class.java) { policy.checkedLookup("example.com", resolver) }
        answers = listOf(privateIp)
        assertThrows(UnknownHostException::class.java) { policy.checkedLookup("example.com", resolver) }
        answers = emptyList()
        assertThrows(UnknownHostException::class.java) { policy.checkedLookup("example.com", resolver) }
        assertThrows(UnknownHostException::class.java) { policy.checkedLookup("evil.test", resolver) }
    }

    @Test
    fun `requests refuse local DNS answers before connecting`() {
        val lookups = AtomicInteger()
        val network = RestrictedExtensionNetwork(
            setOf("example.com"),
            Dns {
                lookups.incrementAndGet()
                listOf(InetAddress.getByName("127.0.0.1"))
            },
        )
        assertThrows(IllegalArgumentException::class.java) { network.get("https://notexample.com/") }
        lookups.get() shouldBe 0
        assertThrows(UnknownHostException::class.java) { network.get("https://example.com/") }
        lookups.get() shouldBe 1
    }

    @Test
    fun `session authenticates the calling UID limits requests and revokes access`() {
        val caller = AtomicInteger(123)
        val lookups = AtomicInteger()
        val network = RestrictedExtensionNetwork(
            setOf("example.com"),
            Dns {
                lookups.incrementAndGet()
                listOf(InetAddress.getByName("127.0.0.1"))
            },
        )
        assertThrows(IllegalArgumentException::class.java) {
            ScopedExtensionNetwork(123, network, maxRequests = 2, hostUid = 123) { caller.get() }
        }
        val session = ScopedExtensionNetwork(123, network, maxRequests = 2, hostUid = 100) { caller.get() }
        caller.set(456)
        assertThrows(SecurityException::class.java) { session.get("https://example.com/") }
        lookups.get() shouldBe 0
        caller.set(123)
        assertThrows(IllegalArgumentException::class.java) { session.get("https://other.example/") }
        assertThrows(UnknownHostException::class.java) { session.get("https://example.com/") }
        assertThrows(IOException::class.java) { session.get("https://example.com/") }
        lookups.get() shouldBe 1
        session.revoke()
        assertThrows(IOException::class.java) { session.get("https://example.com/") }
        assertThrows(IOException::class.java) { network.get("https://example.com/") }
        lookups.get() shouldBe 1
    }

    @Test
    fun `response byte limit is enforced even without a content length`() {
        val maximum = ByteArray(1024 * 1024) { 42 }
        RestrictedExtensionNetwork.readBoundedResponse(ByteArrayInputStream(maximum)).size shouldBe maximum.size
        assertThrows(IOException::class.java) {
            RestrictedExtensionNetwork.readBoundedResponse(ByteArrayInputStream(maximum + byteArrayOf(1)))
        }
    }

    @Test
    fun `private loopback multicast and special-use addresses are forbidden`() {
        listOf(
            "0.0.0.0", "10.1.2.3", "100.64.0.1", "127.0.0.1", "169.254.169.254", "172.16.0.1",
            "192.168.1.1", "192.0.0.8", "192.0.2.1", "198.18.0.1", "198.51.100.1", "203.0.113.1",
            "224.0.0.1", "255.255.255.255", "::1", "::", "fe80::1", "fc00::1", "ff02::1",
            "2001:db8::1", "2002:0a00:0001::1", "3fff::1", "::ffff:127.0.0.1",
        ).forEach { address ->
            ExtensionNetworkPolicy.isPublicAddress(InetAddress.getByName(address)) shouldBe false
        }
        listOf("1.1.1.1", "8.8.8.8", "2606:4700:4700::1111", "2001:4860:4860::8888").forEach { address ->
            ExtensionNetworkPolicy.isPublicAddress(InetAddress.getByName(address)) shouldBe true
        }
    }
}
