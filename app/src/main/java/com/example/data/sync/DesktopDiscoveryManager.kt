package com.example.data.sync

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.example.data.remote.DesktopApiClientFactory
import com.example.data.remote.PinEncoding
import com.example.data.remote.PrivateLanGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

data class DiscoveredDesktop(
    val serviceName: String,
    val host: String,
    val port: Int,
    val desktopId: String? = null,
    val certPinPrefix: String? = null
) {
    val baseUrl: String get() = "https://$host:$port"
}

/**
 * Abstraction for automatic desktop LAN IP rediscovery (mDNS/NSD) so SyncCoordinator
 * can recover seamlessly when DHCP reassigns the desktop computer's Wi-Fi IP address.
 */
interface DesktopRediscoveryProvider {
    suspend fun discoverDesktops(timeoutMs: Long = 4_000L): List<DiscoveredDesktop>
    suspend fun rediscoverVerifiedBaseUrl(
        desktopDeviceId: String,
        allowedPins: Set<String>
    ): String?
}

class AndroidNsdDiscoveryManager(
    context: Context,
    private val allowLoopbackForTests: Boolean = false
) : DesktopRediscoveryProvider {

    private val nsdManager: NsdManager? =
        context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager

    override suspend fun discoverDesktops(timeoutMs: Long): List<DiscoveredDesktop> =
        withContext(Dispatchers.IO) {
            val manager = nsdManager ?: return@withContext emptyList()
            val found = ConcurrentHashMap<String, DiscoveredDesktop>()

            val discoveryListener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String?) = Unit
                override fun onDiscoveryStopped(serviceType: String?) = Unit
                override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) = Unit
                override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) = Unit
                override fun onServiceLost(serviceInfo: NsdServiceInfo?) {
                    serviceInfo?.serviceName?.let { found.remove(it) }
                }

                @Suppress("DEPRECATION")
                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    if (!serviceInfo.serviceType.contains("happypharmacy", ignoreCase = true)) return
                    runCatching {
                        manager.resolveService(
                            serviceInfo,
                            object : NsdManager.ResolveListener {
                                override fun onResolveFailed(info: NsdServiceInfo?, errorCode: Int) = Unit
                                override fun onServiceResolved(resolved: NsdServiceInfo) {
                                    val hostAddress = resolved.host?.hostAddress ?: return
                                    val port = resolved.port
                                    if (port !in 1..65535) return
                                    val attrs = resolved.attributes.orEmpty()
                                    val desktopId = attrs["desktopId"]?.toString(Charsets.UTF_8)?.trim()
                                    val pinPrefix = attrs["certPinPrefix"]?.toString(Charsets.UTF_8)?.trim()
                                    val allowed = runCatching {
                                        PrivateLanGuard.validateLocalHost(hostAddress, allowLoopbackForTests)
                                        true
                                    }.getOrDefault(false)
                                    if (allowed) {
                                        found[resolved.serviceName] = DiscoveredDesktop(
                                            serviceName = resolved.serviceName,
                                            host = hostAddress,
                                            port = port,
                                            desktopId = desktopId,
                                            certPinPrefix = pinPrefix
                                        )
                                    }
                                }
                            }
                        )
                    }
                }
            }

            try {
                manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
                delay(timeoutMs.coerceIn(1_000L, 10_000L))
            } catch (_: Exception) {
                // Gracefully return any already-resolved desktops
            } finally {
                runCatching { manager.stopServiceDiscovery(discoveryListener) }
            }
            found.values.toList()
        }

    override suspend fun rediscoverVerifiedBaseUrl(
        desktopDeviceId: String,
        allowedPins: Set<String>
    ): String? = withContext(Dispatchers.IO) {
        val candidates = discoverDesktops(timeoutMs = 3_500L)
        val prioritized = candidates.sortedByDescending { it.desktopId == desktopDeviceId }
        for (candidate in prioritized) {
            for (pin in allowedPins) {
                if (!PinEncoding.isValidPinFormat(pin)) continue
                val verified = verifyCandidateHealth(candidate.baseUrl, desktopDeviceId, pin)
                if (verified) return@withContext candidate.baseUrl
            }
        }
        null
    }

    private suspend fun verifyCandidateHealth(
        baseUrl: String,
        expectedDesktopId: String,
        pin: String
    ): Boolean {
        return withTimeoutOrNull(5_000L) {
            runCatching {
                val api = DesktopApiClientFactory.createEphemeralPinnedApiService(
                    baseUrl = baseUrl,
                    pinnedSpkiSha256 = pin,
                    allowLoopbackForTests = allowLoopbackForTests
                )
                val response = api.getHealth()
                val body = response.body()
                response.isSuccessful &&
                    body != null &&
                    body.service == EXPECTED_SERVICE_ID &&
                    body.desktopId == expectedDesktopId
            }.getOrDefault(false)
        } ?: false
    }

    companion object {
        const val SERVICE_TYPE = "_happypharmacy._tcp."
        const val EXPECTED_SERVICE_ID = "happy-pharmacy-khata"
    }
}
