package com.example.engine

import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

/**
 * Thread-safe in-memory DNS cache with TTL to eliminate blocking system DNS lookups
 * across parallel download segments, speed tests, and repeated browser navigations.
 */
object CachedDns : Dns {
    private const val TTL_MS = 5 * 60 * 1000L

    private data class CacheEntry(
        val addresses: List<InetAddress>,
        val cachedAtMs: Long,
        val lookupDurationMs: Long
    )

    private val cache = ConcurrentHashMap<String, CacheEntry>()

    @Volatile
    var lastLookupMs: Long = -1L
        private set

    override fun lookup(hostname: String): List<InetAddress> {
        val now = System.currentTimeMillis()
        val cached = cache[hostname]
        if (cached != null && (now - cached.cachedAtMs) < TTL_MS) {
            lastLookupMs = 0L
            return cached.addresses
        }
        return try {
            val startNs = System.nanoTime()
            val resolved = Dns.SYSTEM.lookup(hostname)
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            lastLookupMs = elapsedMs
            if (resolved.isNotEmpty()) {
                cache[hostname] = CacheEntry(resolved, now, elapsedMs)
            }
            resolved
        } catch (e: Exception) {
            // Stale-while-error fallback improves resilience during brief radio handoffs
            cached?.addresses ?: throw e
        }
    }

    fun warmHost(hostname: String): Long {
        if (hostname.isBlank()) return -1L
        return runCatching {
            val startNs = System.nanoTime()
            val resolved = Dns.SYSTEM.lookup(hostname)
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            if (resolved.isNotEmpty()) {
                cache[hostname] = CacheEntry(resolved, System.currentTimeMillis(), elapsedMs)
            }
            lastLookupMs = elapsedMs
            elapsedMs
        }.getOrDefault(-1L)
    }

    fun cachedHostCount(): Int = cache.size

    fun clear() {
        cache.clear()
    }
}

/**
 * Socket factory that disables Nagle's algorithm (TCP_NODELAY) for crisper ACKs/TTFB
 * and requests larger OS receive/send buffers for high-bandwidth Wi-Fi/5G links.
 */
private class TunedSocketFactory(
    private val delegate: SocketFactory = getDefault(),
    private val receiveBufferBytes: Int = 512 * 1024,
    private val sendBufferBytes: Int = 512 * 1024
) : SocketFactory() {

    private fun tune(socket: Socket): Socket {
        runCatching { socket.tcpNoDelay = true }
        runCatching { socket.receiveBufferSize = receiveBufferBytes }
        runCatching { socket.sendBufferSize = sendBufferBytes }
        return socket
    }

    override fun createSocket(): Socket = tune(delegate.createSocket())

    override fun createSocket(host: String?, port: Int): Socket =
        tune(delegate.createSocket(host, port))

    override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket =
        tune(delegate.createSocket(host, port, localHost, localPort))

    override fun createSocket(host: InetAddress?, port: Int): Socket =
        tune(delegate.createSocket(host, port))

    override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
        tune(delegate.createSocket(address, port, localAddress, localPort))
}

object NetworkClientProvider {
    const val DEFAULT_MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    const val DEFAULT_DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    val connectionPool = ConnectionPool(48, 5, TimeUnit.MINUTES)

    val dispatcher = Dispatcher().apply {
        maxRequests = 96
        maxRequestsPerHost = 48
    }

    private val parallelPool = ConnectionPool(64, 5, TimeUnit.MINUTES)

    private val parallelDispatcher = Dispatcher().apply {
        maxRequests = 128
        maxRequestsPerHost = 64
    }

    private val tunedSocketFactory: SocketFactory = TunedSocketFactory(
        receiveBufferBytes = 1024 * 1024,
        sendBufferBytes = 512 * 1024
    )

    /**
     * Low-latency HTTP/2 + HTTP/1.1 client for probing, metadata, single-stream transfers,
     * and API calls. Keeps multiplexed sockets warm via pingInterval.
     */
    val downloadClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(connectionPool)
            .dispatcher(dispatcher)
            .dns(CachedDns)
            .socketFactory(tunedSocketFactory)
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .pingInterval(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .connectTimeout(18, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Dedicated HTTP/1.1 client for multi-thread byte-range segments.
     * Prevents OkHttp from multiplexing all 8–16 threads onto a single HTTP/2 TCP socket,
     * unlocking true parallel TCP streams to bypass per-connection server/CDN throttling.
     */
    val parallelHttp1Client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(parallelPool)
            .dispatcher(parallelDispatcher)
            .dns(CachedDns)
            .socketFactory(tunedSocketFactory)
            .protocols(listOf(Protocol.HTTP_1_1))
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .connectTimeout(18, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    val probeClient: OkHttpClient by lazy {
        downloadClient.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Uncached raw throughput client used exclusively by SpeedBenchmarkEngine.
     * Allows HTTP/2 negotiation while disabling disk cache and retries for accurate Mbps reads.
     */
    val speedTestClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(ConnectionPool(16, 2, TimeUnit.MINUTES))
            .dispatcher(Dispatcher().apply {
                maxRequests = 32
                maxRequestsPerHost = 16
            })
            .dns(CachedDns)
            .socketFactory(tunedSocketFactory)
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .cache(null)
            .retryOnConnectionFailure(false)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Dedicated multi-socket HTTP/1.1 speed-test client for measuring max parallel CDN throughput.
     */
    val speedTestParallelClient: OkHttpClient by lazy {
        speedTestClient.newBuilder()
            .connectionPool(ConnectionPool(24, 2, TimeUnit.MINUTES))
            .protocols(listOf(Protocol.HTTP_1_1))
            .build()
    }

    fun activeIdleConnections(): Int =
        connectionPool.idleConnectionCount() + parallelPool.idleConnectionCount()

    fun totalConnections(): Int =
        connectionPool.connectionCount() + parallelPool.connectionCount()

    fun cachedDnsCount(): Int = CachedDns.cachedHostCount()

    fun preWarmHost(url: String) {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return
        runCatching {
            val host = java.net.URI(url).host
            if (!host.isNullOrBlank()) {
                CachedDns.warmHost(host)
            }
            val req = Request.Builder()
                .url(url)
                .head()
                .header("User-Agent", DEFAULT_MOBILE_UA)
                .build()
            probeClient.newCall(req).execute().close()
        }
    }

    fun evictIdleConnections() {
        connectionPool.evictAll()
        parallelPool.evictAll()
    }
}
