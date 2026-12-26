package com.example.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.TrafficStats
import android.os.Process
import com.example.data.model.NetworkStatus
import com.example.data.model.PingResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import kotlin.math.max

class NetworkDiagnostics(context: Context) {
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val appUid = Process.myUid()
    private val monitorScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _networkStatus = MutableStateFlow(readCurrentStatus())
    val networkStatus: StateFlow<NetworkStatus> = _networkStatus.asStateFlow()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            _networkStatus.value = readCurrentStatus()
        }

        override fun onLost(network: Network) {
            _networkStatus.value = readCurrentStatus()
        }

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities
        ) {
            val prev = _networkStatus.value
            _networkStatus.value = buildStatus(networkCapabilities, prev.liveRxBps, prev.liveTxBps)
        }
    }

    init {
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager.registerNetworkCallback(request, callback)
        }
        startTrafficStatsSampler()
    }

    private fun startTrafficStatsSampler() {
        monitorScope.launch {
            var lastRx = readUidRxBytes()
            var lastTx = readUidTxBytes()
            var lastTimeNs = System.nanoTime()

            while (isActive) {
                delay(1000L)
                val nowRx = readUidRxBytes()
                val nowTx = readUidTxBytes()
                val nowNs = System.nanoTime()
                val deltaSec = ((nowNs - lastTimeNs) / 1_000_000_000.0).coerceAtLeast(0.2)

                val rxBps = if (lastRx >= 0L && nowRx >= 0L) {
                    (max(0L, nowRx - lastRx) / deltaSec).toLong()
                } else 0L
                val txBps = if (lastTx >= 0L && nowTx >= 0L) {
                    (max(0L, nowTx - lastTx) / deltaSec).toLong()
                } else 0L

                lastRx = nowRx
                lastTx = nowTx
                lastTimeNs = nowNs

                val current = _networkStatus.value
                _networkStatus.value = current.copy(liveRxBps = rxBps, liveTxBps = txBps)
            }
        }
    }

    private fun readUidRxBytes(): Long = runCatching {
        TrafficStats.getUidRxBytes(appUid).takeIf { it != TrafficStats.UNSUPPORTED.toLong() } ?: -1L
    }.getOrDefault(-1L)

    private fun readUidTxBytes(): Long = runCatching {
        TrafficStats.getUidTxBytes(appUid).takeIf { it != TrafficStats.UNSUPPORTED.toLong() } ?: -1L
    }.getOrDefault(-1L)

    fun refresh() {
        val prev = _networkStatus.value
        _networkStatus.value = readCurrentStatus().copy(
            liveRxBps = prev.liveRxBps,
            liveTxBps = prev.liveTxBps
        )
    }

    fun isWifiConnected(): Boolean {
        val network = connectivityManager.activeNetwork ?: return false
        val caps = connectivityManager.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private fun readCurrentStatus(): NetworkStatus {
        val network = connectivityManager.activeNetwork ?: return NetworkStatus()
        val caps = connectivityManager.getNetworkCapabilities(network) ?: return NetworkStatus()
        return buildStatus(caps, 0L, 0L)
    }

    private fun buildStatus(
        caps: NetworkCapabilities,
        liveRxBps: Long,
        liveTxBps: Long
    ): NetworkStatus {
        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val transport = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> if (hasInternet) "Connected" else "Offline"
        }
        return NetworkStatus(
            isConnected = hasInternet,
            transportLabel = transport,
            downstreamKbps = caps.linkDownstreamBandwidthKbps.coerceAtLeast(0),
            upstreamKbps = caps.linkUpstreamBandwidthKbps.coerceAtLeast(0),
            isUnmetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
            isVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN),
            liveRxBps = liveRxBps,
            liveTxBps = liveTxBps
        )
    }

    suspend fun pingUrl(label: String, url: String): PingResult = withContext(Dispatchers.IO) {
        val startNs = System.nanoTime()
        return@withContext try {
            val request = Request.Builder()
                .url(url)
                .head()
                .header("User-Agent", NetworkClientProvider.DEFAULT_MOBILE_UA)
                .header("Cache-Control", "no-cache")
                .build()
            NetworkClientProvider.probeClient.newCall(request).execute().use { response ->
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                PingResult(
                    label = label,
                    url = url,
                    latencyMs = elapsedMs,
                    reachable = response.code in 200..499,
                    statusCode = response.code
                )
            }
        } catch (_: Exception) {
            PingResult(
                label = label,
                url = url,
                latencyMs = null,
                reachable = false,
                statusCode = null
            )
        }
    }

    fun release() {
        runCatching { connectivityManager.unregisterNetworkCallback(callback) }
    }
}
