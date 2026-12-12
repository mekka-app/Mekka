package app.mekuri.sandbox

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.Process
import app.mekuri.extension.network.RestrictedExtensionNetwork
import app.mekuri.extension.network.ScopedExtensionNetwork
import app.mekuri.extension.packageformat.PrivatePackageStore
import app.mekuri.extension.protocol.SandboxRequest
import app.mekuri.extension.protocol.SandboxResponse
import java.io.IOException
import java.security.PublicKey
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.locks.ReentrantLock

// KMK -->
/**
 * Experimental host-side runner. Call only off the main thread. Each invocation must have
 * its own previously trusted key and user-approved exact host grants. The process is never
 * reused: if death cannot be verified, future invocations fail closed until app restart.
 * This is not connected to the extension manager, installer, or UI.
 */
internal class ExtensionProcessSupervisor(
    context: Context,
    private val store: PrivatePackageStore,
) {
    private val context = context.applicationContext

    fun invoke(
        id: String,
        trustedKey: PublicKey,
        request: SandboxRequest.Request,
        allowedHosts: Set<String>,
        timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
    ): SandboxResponse.Result {
        val encoded = SandboxRequest.encode(request)
        return invokeRaw(id, trustedKey, encoded.payload, encoded.responseKind, allowedHosts, timeoutMillis)
    }

    private fun invokeRaw(
        id: String,
        trustedKey: PublicKey,
        request: String,
        expected: SandboxResponse.Kind,
        allowedHosts: Set<String>,
        timeoutMillis: Long,
    ): SandboxResponse.Result {
        check(Looper.myLooper() != Looper.getMainLooper()) { "Sandbox execution must not block the main thread" }
        require(timeoutMillis in 1..MAX_TIMEOUT_MILLIS)
        require(request.length <= MAX_REQUEST_CHARS)
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
        if (!sessionLock.tryLock(timeoutMillis, TimeUnit.MILLISECONDS)) throw TimeoutException("Sandbox busy")
        try {
            check(!unsafeToReuse) { "Sandbox process cleanup could not be verified" }
            val verified = requireNotNull(store.load(id, trustedKey)) { "Extension package not installed" }
            return runSession(verified.payload, request, expected, allowedHosts, deadline)
        } finally {
            sessionLock.unlock()
        }
    }

    private fun runSession(
        dex: ByteArray,
        request: String,
        expected: SandboxResponse.Kind,
        allowedHosts: Set<String>,
        deadline: Long,
    ): SandboxResponse.Result {
        val connected = CountDownLatch(1)
        val died = CountDownLatch(1)
        var binder: IBinder? = null
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                binder = service
                try {
                    service?.linkToDeath({ died.countDown() }, 0)
                } catch (_: android.os.RemoteException) {
                    died.countDown()
                } finally {
                    connected.countDown()
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) = Unit
        }
        val network = RestrictedExtensionNetwork(allowedHosts, maxResponseBytes = MAX_NETWORK_BYTES)
        val executor = Executors.newCachedThreadPool { task -> Thread(task, "sandbox-ipc").apply { isDaemon = true } }
        var session: ScopedExtensionNetwork? = null
        var bound = false
        var read: ParcelFileDescriptor? = null
        var write: ParcelFileDescriptor? = null
        try {
            bound = context.bindService(Intent(context, ExtensionProcessService::class.java), connection, Context.BIND_AUTO_CREATE)
            check(bound) { "Cannot bind sandbox process" }
            if (!connected.await(remaining(deadline), TimeUnit.NANOSECONDS)) throw TimeoutException("Sandbox connection timed out")
            val remoteBinder = checkNotNull(binder) { "Sandbox returned no binder" }
            val service = IExtensionProcess.Stub.asInterface(remoteBinder)
            val uid = executor.submit(Callable { service.processUid }).await(deadline)
            check(uid >= 0 && uid != Process.myUid()) { "Sandbox UID is not isolated from host" }
            val grant = ScopedExtensionNetwork(uid, network)
            session = grant
            val callback = object : IExtensionNetwork.Stub() {
                override fun get(url: String): ByteArray = try {
                    grant.get(url)
                } catch (_: IOException) {
                    throw SecurityException("Sandbox network request failed")
                } catch (_: IllegalArgumentException) {
                    throw SecurityException("Sandbox network request denied")
                }
            }
            val pipe = ParcelFileDescriptor.createPipe()
            read = pipe[0]
            write = pipe[1]
            val input = read
            val output = write
            val writer = executor.submit(
                Callable {
                    ParcelFileDescriptor.AutoCloseOutputStream(output).use { it.write(dex) }
                },
            )
            val call = executor.submit(Callable { service.invoke(input, request, callback) })
            val response = call.await(deadline)
            writer.await(deadline)
            return SandboxResponse.decode(response, expected)
        } finally {
            session?.revoke() ?: network.close()
            var stopped = !bound
            try {
                if (bound) {
                    try {
                        context.unbindService(connection)
                    } catch (_: RuntimeException) {
                        // Still wait for death; fail closed if unbinding did not stop the process.
                    }
                    // With no observed binder we cannot prove that a launched process died.
                    stopped = try {
                        binder != null && died.await(CLEANUP_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        false
                    }
                }
            } finally {
                try {
                    read?.close()
                } catch (_: IOException) { }
                try {
                    write?.close()
                } catch (_: IOException) { }
                executor.shutdownNow()
            }
            if (!stopped) {
                unsafeToReuse = true
                throw IOException("Sandbox process termination could not be verified")
            }
        }
    }

    private fun <T> Future<T>.await(deadline: Long): T = try {
        get(remaining(deadline), TimeUnit.NANOSECONDS)
    } catch (e: ExecutionException) {
        throw IOException("Sandbox execution failed", e.cause)
    }

    private fun remaining(deadline: Long): Long = (deadline - System.nanoTime()).coerceAtLeast(0)

    private companion object {
        val sessionLock = ReentrantLock()
        var unsafeToReuse = false // Access only while holding sessionLock.
        const val MAX_REQUEST_CHARS = 16 * 1024
        const val MAX_NETWORK_BYTES = 512 * 1024
        const val DEFAULT_TIMEOUT_MILLIS = 30_000L
        const val MAX_TIMEOUT_MILLIS = 60_000L
        const val CLEANUP_TIMEOUT_MILLIS = 5_000L
    }
}
// KMK <--
