package app.mekuri.isolation

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class IsolationProbeTest {
    @Test
    fun isolatedProcessCannotReadHostFilesOrOpenSockets() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val secret = context.cacheDir.resolve("isolation-probe-secret.txt")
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
            }
        } finally {
            if (bound) context.unbindService(connection)
            secret.delete()
        }
    }
}
