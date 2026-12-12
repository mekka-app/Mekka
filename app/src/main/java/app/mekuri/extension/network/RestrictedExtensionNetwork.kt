package app.mekuri.extension.network

import okhttp3.Call
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

// KMK -->
/**
 * Experimental HTTPS-only network primitive, not connected to extension IPC.
 * A caller must obtain explicit user authorization for each exact hostname first.
 * No application cookies, credentials, redirects, proxies or caller-supplied headers are used.
 */
internal class RestrictedExtensionNetwork(
    allowedHosts: Set<String>,
    resolver: Dns = Dns.SYSTEM,
    private val maxResponseBytes: Int = DEFAULT_MAX_RESPONSE_BYTES,
) {
    init {
        require(maxResponseBytes in 1..MAX_PACKAGE_RESPONSE_BYTES)
    }
    private val policy = ExtensionNetworkPolicy(allowedHosts)
    private val concurrentCalls = Semaphore(4)
    private val callLock = Any()
    private val activeCalls = mutableSetOf<Call>()
    private var closed = false
    private val client = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .dns(Dns { host -> policy.checkedLookup(host, resolver) })
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    /** Only GET is supported. Non-success responses are rejected and bodies are bounded after decompression. */
    fun get(url: String): ByteArray {
        val parsed = policy.checkUrl(url)
        if (!concurrentCalls.tryAcquire()) throw IOException("Extension network request limit reached")
        var call: Call? = null
        try {
            val request = Request.Builder().url(parsed).get().build()
            val current = synchronized(callLock) {
                if (closed) throw IOException("Extension network session closed")
                client.newCall(request).also { activeCalls.add(it) }
            }
            call = current
            return current.execute().use { response ->
                if (!response.isSuccessful) throw IOException("Extension network request failed: ${response.code}")
                val body = response.body
                if (body.contentLength() > maxResponseBytes) throw IOException("Extension response too large")
                body.byteStream().use { input -> readBoundedResponse(input, maxResponseBytes) }
            }
        } finally {
            synchronized(callLock) { call?.let { activeCalls.remove(it) } }
            concurrentCalls.release()
        }
    }

    /** Permanently closes this client and cancels any calls already in flight. */
    fun close() {
        val calls = synchronized(callLock) {
            closed = true
            activeCalls.toList()
        }
        calls.forEach(Call::cancel)
    }

    companion object {
        private const val DEFAULT_MAX_RESPONSE_BYTES = 1024 * 1024
        const val MAX_PACKAGE_RESPONSE_BYTES = 10 * 1024 * 1024

        internal fun readBoundedResponse(input: InputStream, limit: Int = DEFAULT_MAX_RESPONSE_BYTES): ByteArray {
            require(limit in 1..MAX_PACKAGE_RESPONSE_BYTES)
            val result = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (result.size() + count > limit) throw IOException("Extension response too large")
                result.write(buffer, 0, count)
            }
            return result.toByteArray()
        }
    }
}

/** Deny non-public destinations before OkHttp connects to any returned DNS address. */
internal class ExtensionNetworkPolicy(allowedHosts: Set<String>) {
    private val hosts = allowedHosts.map { host ->
        require(host.length <= 253 && isDnsName(host) && host == host.lowercase()) { "Invalid authorized hostname" }
        host
    }.toSet()

    init {
        require(hosts.isNotEmpty() && hosts.size <= 32) { "At least one and at most 32 hostnames are required" }
    }

    fun checkUrl(value: String): HttpUrl {
        require(value.length <= 4096) { "Extension URL too long" }
        val url = requireNotNull(value.toHttpUrlOrNull()) { "Invalid extension URL" }
        require(
            url.scheme == "https" && url.port == 443 && url.host in hosts &&
                url.username.isEmpty() && url.password.isEmpty() && url.fragment == null,
        ) { "Extension URL is not authorized" }
        return url
    }

    fun checkedLookup(host: String, resolver: Dns): List<InetAddress> {
        if (host !in hosts) throw UnknownHostException("Extension hostname is not authorized")
        val addresses = resolver.lookup(host)
        if (addresses.isEmpty() || addresses.any { !isPublicAddress(it) }) {
            throw UnknownHostException("Extension hostname resolved to a non-public address")
        }
        return addresses
    }

    private fun isDnsName(host: String): Boolean {
        val labels = host.split('.')
        return labels.size >= 2 && labels.all { label ->
            label.length in 1..63 && label.first().isLetterOrDigit() && label.last().isLetterOrDigit() &&
                label.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }
        } && labels.last().any { it in 'a'..'z' }
    }

    companion object {
        fun isPublicAddress(address: InetAddress): Boolean {
            val bytes = address.address.map { it.toInt() and 0xff }
            return when (address) {
                is Inet4Address -> {
                    val a = bytes[0]
                    val b = bytes[1]
                    val c = bytes[2]
                    when {
                        a == 0 || a == 10 || a == 127 || a >= 224 -> false
                        a == 100 && b in 64..127 -> false
                        a == 169 && b == 254 -> false
                        a == 172 && b in 16..31 -> false
                        a == 192 && b == 168 -> false
                        a == 192 && b == 0 && c in setOf(0, 2) -> false
                        a == 192 && b == 88 && c == 99 -> false
                        a == 198 && (b in 18..19 || (b == 51 && c == 100)) -> false
                        a == 203 && b == 0 && c == 113 -> false
                        else -> true
                    }
                }
                is Inet6Address -> {
                    // Permit only global unicast, and exclude special-use ranges including 6to4 and documentation.
                    bytes[0] in 0x20..0x3f &&
                        !(bytes[0] == 0x3f && bytes[1] == 0xff && bytes[2] < 0x10) &&
                        !(bytes[0] == 0x20 && bytes[1] == 0x02) &&
                        !(bytes[0] == 0x20 && bytes[1] == 0x01 && bytes[2] < 0x02) &&
                        !(bytes[0] == 0x20 && bytes[1] == 0x01 && bytes[2] == 0x0d && bytes[3] == 0xb8)
                }
                else -> false
            }
        }
    }
}
// KMK <--
