package app.mekuri.extension.network

import android.os.Binder
import android.os.Process
import java.io.IOException

// KMK -->
/**
 * Per-process callback guard for an isolated extension. Do not share its network client with
 * another session: revocation permanently closes that client. Not yet wired to production IPC.
 */
internal class ScopedExtensionNetwork(
    private val expectedUid: Int,
    private val network: RestrictedExtensionNetwork,
    private val maxRequests: Int = 128,
    private val hostUid: Int = Process.myUid(),
    private val callingUid: () -> Int = Binder::getCallingUid,
) {
    private val lock = Any()
    private var active = true
    private var requests = 0

    init {
        require(expectedUid >= 0 && hostUid >= 0 && expectedUid != hostUid && maxRequests in 1..128)
    }

    fun get(url: String): ByteArray {
        synchronized(lock) {
            if (!active) throw IOException("Extension network permission revoked")
            if (callingUid() != expectedUid) throw SecurityException("Unexpected extension process")
            if (requests >= maxRequests) throw IOException("Extension network quota exceeded")
            requests++
        }
        val result = network.get(url)
        if (result.size > MAX_IPC_RESPONSE_BYTES) throw IOException("Extension response exceeds IPC limit")
        return synchronized(lock) {
            if (!active) throw IOException("Extension network permission revoked")
            result
        }
    }

    fun revoke() {
        synchronized(lock) { active = false }
        network.close()
    }

    private companion object {
        const val MAX_IPC_RESPONSE_BYTES = 512 * 1024
    }
}
// KMK <--
