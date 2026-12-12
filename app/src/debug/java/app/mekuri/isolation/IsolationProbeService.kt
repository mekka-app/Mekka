package app.mekuri.isolation

import android.Manifest
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import dalvik.system.InMemoryDexClassLoader
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer

// KMK -->
/** Debug-only process-boundary test. It does not implement an extension runtime. */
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

        override fun executeTestDex(dexFd: ParcelFileDescriptor, path: String, port: Int): String {
            Log.e("IsolationProbe", "Received test dex")
            val dex = ParcelFileDescriptor.AutoCloseInputStream(dexFd).use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(out.size() + count <= 8 * 1024 * 1024) { "Test dex too large" }
                    out.write(buffer, 0, count)
                }
                out.toByteArray()
            }
            Log.e("IsolationProbe", "Read ${dex.size} dex bytes")
            return try {
                val loader = InMemoryDexClassLoader(ByteBuffer.wrap(dex), classLoader)
                val fixture = loader.loadClass("app.mekuri.isolation.UntrustedDexFixture")
                check(fixture.classLoader === loader) { "Fixture was not loaded from test dex" }
                val result = fixture.getMethod("run", String::class.java, Int::class.javaPrimitiveType)
                    .invoke(null, path, port) as String
                Log.e("IsolationProbe", "Fixture result: $result")
                result
            } catch (e: Exception) {
                Log.e("IsolationProbe", "Fixture failed", e)
                "error:${e.javaClass.name}:${e.message}"
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder = probe
}
// KMK <--
