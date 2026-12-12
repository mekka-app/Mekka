package app.mekuri.isolation

import android.Manifest
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.Process
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

// KMK -->
/** Debug-only process-boundary test. It cannot load or execute extensions. */
class IsolationProbeService : Service() {
    private val probe = object : IIsolationProbe.Stub() {
        override fun getProcessUid() = Process.myUid()

        override fun hasInternetPermission(): Boolean =
            checkPermission(Manifest.permission.INTERNET, Process.myPid(), Process.myUid()) ==
                PackageManager.PERMISSION_GRANTED

        override fun canReadPath(path: String): Boolean = runCatching {
            File(path).inputStream().use { it.read() }
            true
        }.getOrDefault(false)

        override fun canConnectLoopback(port: Int): Boolean = runCatching {
            Socket().use { it.connect(InetSocketAddress("127.0.0.1", port), 2000) }
            true
        }.getOrDefault(false)
    }

    override fun onBind(intent: Intent?): IBinder = probe
}
// KMK <--
