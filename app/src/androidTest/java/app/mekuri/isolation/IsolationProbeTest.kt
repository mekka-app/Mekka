package app.mekuri.isolation

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.mekuri.extension.network.RestrictedExtensionNetwork
import app.mekuri.extension.network.ScopedExtensionNetwork
import app.mekuri.extension.packageformat.PrivatePackageStore
import app.mekuri.extension.packageformat.TestPackageFactory
import app.mekuri.extension.protocol.SandboxResponse
import okhttp3.Dns
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyPairGenerator
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipFile
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
class IsolationProbeTest {
    @Test
    fun isolatedProcessCannotReadHostFilesOrOpenSockets() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val secret = context.cacheDir.resolve("isolation-probe-secret.txt")
        val packages = context.cacheDir.resolve("isolation-fixture-${System.nanoTime()}")
        check(packages.mkdirs())
        secret.writeText("host-only-test-data")
        var service: IIsolationProbe? = null
        val connected = CountDownLatch(1)
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                service = IIsolationProbe.Stub.asInterface(binder)
                connected.countDown()
            }

            override fun onServiceDisconnected(name: ComponentName?) = Unit
        }
        val bound = context.bindService(
            Intent(context, IsolationProbeService::class.java),
            connection,
            Context.BIND_AUTO_CREATE,
        )
        try {
            assertTrue("Could not bind to isolation probe", bound)
            assertTrue("Isolation probe did not connect", connected.await(30, TimeUnit.SECONDS))
            val probe = requireNotNull(service)
            assertNotEquals("Probe shares host UID", Process.myUid(), probe.processUid)
            assertTrue("Host cannot read its own test file", secret.readText() == "host-only-test-data")
            assertFalse("Probe could read the host's private file", probe.canReadPath(secret.absolutePath))
            assertFalse("Probe has the INTERNET permission", probe.hasInternetPermission())
            ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
                Socket("127.0.0.1", server.localPort).use { }
                server.accept().close()
                assertFalse("Probe could connect to a host socket", probe.canConnectLoopback(server.localPort))

                // The fixture is compiled into the instrumentation APK, not the app APK.
                // Passing its dex through a pipe avoids binder's transaction-size limit and
                // avoids exposing the host's private filesystem to the isolated process.
                val testApk = InstrumentationRegistry.getInstrumentation().context.applicationInfo.sourceDir
                val dex = ZipFile(testApk).use { zip ->
                    val fixtureMarker = "Lapp/mekuri/isolation/UntrustedDexFixture;".toByteArray()
                    val dexEntries = zip.entries().asSequence().filter { it.name.matches(Regex("classes[0-9]*\\.dex")) }
                    dexEntries.map { entry -> zip.getInputStream(entry).use { it.readBytes() } }
                        .first { bytes -> bytes.toString(Charsets.ISO_8859_1).contains(fixtureMarker.toString(Charsets.ISO_8859_1)) }
                }
                // Install a test-signed package, then pass only its reverified payload.
                // The test key is generated locally and is never a production trust decision.
                val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
                val id = "test.example.fixture"
                val store = PrivatePackageStore(packages.resolve("private"))
                store.install(TestPackageFactory.create(packages, id, 1, dex, keys), id, keys.public)
                val verifiedDex = requireNotNull(store.load(id, keys.public)).payload
                assertArrayEquals(dex, verifiedDex)
                val expectedUid = probe.processUid
                val callerUids = ConcurrentLinkedQueue<Int>()
                val brokerCalls = AtomicInteger()
                val restrictedNetwork = RestrictedExtensionNetwork(
                    setOf("example.com"),
                    Dns { listOf(InetAddress.getByName("127.0.0.1")) },
                )
                val networkSession = ScopedExtensionNetwork(expectedUid, restrictedNetwork, maxRequests = 2)
                val broker = object : INetworkProbe.Stub() {
                    override fun get(url: String): ByteArray {
                        val callingUid = Binder.getCallingUid()
                        callerUids.add(callingUid)
                        check(callingUid == expectedUid) { "Unexpected broker caller" }
                        brokerCalls.incrementAndGet()
                        val answer = try {
                            networkSession.get(url)
                            "allowed"
                        } catch (_: IllegalArgumentException) {
                            "denied"
                        } catch (_: IOException) {
                            "denied"
                        }
                        return answer.toByteArray()
                    }
                }
                val (readFd, writeFd) = ParcelFileDescriptor.createPipe()
                val writer = FutureTask {
                    ParcelFileDescriptor.AutoCloseOutputStream(writeFd).use { it.write(verifiedDex) }
                }
                thread(name = "isolation-test-dex-writer") { writer.run() }
                val result = try {
                    readFd.use { probe.executeTestDex(it, secret.absolutePath, server.localPort, broker) }
                } finally {
                    networkSession.revoke()
                }
                writer.get(10, TimeUnit.SECONDS)
                val validated = SandboxResponse.decode(requireNotNull(result), SandboxResponse.Kind.PAGES) as SandboxResponse.Pages
                assertTrue(
                    "Foreign dex did not run under the isolated UID: $result (dex bytes: ${dex.size})",
                    validated.pages.single() == "fixture:$expectedUid:false:false:denied:denied",
                )
                assertTrue("Expected two broker calls", brokerCalls.get() == 2)
                assertTrue("Broker was not called by the isolated UID", callerUids.all { it == expectedUid })
                assertThrows(IOException::class.java) { networkSession.get("https://example.com/") }
            }
        } finally {
            if (bound) context.unbindService(connection)
            secret.delete()
            packages.deleteRecursively()
        }
    }
}
