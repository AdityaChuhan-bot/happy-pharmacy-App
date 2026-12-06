package com.example.data.remote

import com.example.data.security.CredentialVault
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference

enum class SseConnectionState {
    DISCONNECTED,
    CONNECTING,
    LIVE,
    REVOKED,
    CERT_ERROR
}

data class SseStreamEvent(
    val eventType: String,
    val id: String?,
    val data: String
)

/**
 * Real-time Server-Sent Events (SSE) client for the paired Windows Happy Pharmacy Khata desktop
 * server (`GET /api/v1/events`).
 *
 * Security & Protocol guarantees:
 * - Uses [PinnedTlsOkHttpFactory.createPairedSseClient] (strict SPKI SHA-256 pinning, HTTPS-only
 *   RFC-1918 LAN guard, dynamic desktop baseUrl, Bearer token + `X-Device-Id` headers).
 * - Resumes from the last committed local cursor via both `Last-Event-ID` header and
 *   `?sinceCursor=` query parameter.
 * - Handles `connected`, `change`, `sync:catchup`, `sync:reset`, `heartbeat`, `device:status`,
 *   and `revoked` events.
 * - Reconnects automatically with exponential backoff on transient Wi-Fi/socket drops, and stops
 *   immediately on `revoked`, HTTP `401`/`403`, or TLS certificate pin mismatch.
 * - Never logs pairing tokens, credentials, or Authorization headers.
 */
class DesktopSseClient(
    private val vault: CredentialVault,
    private val cursorProvider: suspend () -> Long,
    private val isSharedModeEnabled: suspend () -> Boolean,
    private val sseOkHttpClient: OkHttpClient = PinnedTlsOkHttpFactory.createPairedSseClient(vault),
    private val moshi: Moshi = DesktopApiClientFactory.createMoshi(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val initialReconnectDelayMs: Long = 2_000L,
    private val maxReconnectDelayMs: Long = 30_000L,
    private val onSyncRequested: suspend (reason: String) -> Unit = {},
    private val onFullResyncRequested: suspend (reason: String) -> Unit = {},
    private val onRevoked: suspend (reason: String) -> Unit = {},
    private val onCertificateMismatch: suspend (CertificatePinMismatchException) -> Unit = {},
    private val onLastError: suspend (String?) -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )

    private val _connectionState = MutableStateFlow(SseConnectionState.DISCONNECTED)
    val connectionState: StateFlow<SseConnectionState> = _connectionState.asStateFlow()

    private val _lastHeartbeatMs = MutableStateFlow<Long?>(null)
    val lastHeartbeatMs: StateFlow<Long?> = _lastHeartbeatMs.asStateFlow()

    private val _serverLatestCursor = MutableStateFlow<Long?>(null)
    val serverLatestCursor: StateFlow<Long?> = _serverLatestCursor.asStateFlow()

    private val activeCall = AtomicReference<Call?>(null)
    private val wakeSignal = AtomicReference<CompletableDeferred<Unit>?>(null)

    @Volatile
    private var streamJob: Job? = null

    @Volatile
    private var lastReceivedEventId: String? = null

    /**
     * Starts (or keeps running) the background SSE stream loop if the device is paired and
     * Shared Desktop Mode is active.
     */
    fun start() {
        val current = streamJob
        if (current != null && current.isActive) {
            return
        }
        streamJob = scope.launch {
            runLoop()
        }
    }

    /**
     * Immediately interrupts any backoff delay or stale socket so the client reconnects now
     * (e.g., when Wi-Fi becomes available, app returns to foreground, or desktop IP changes).
     */
    fun reconnectNow() {
        val current = streamJob
        if (current == null || !current.isActive) {
            start()
            return
        }
        activeCall.getAndSet(null)?.cancel()
        wakeSignal.getAndSet(null)?.complete(Unit)
    }

    /**
     * Gracefully closes the SSE socket and stops reconnection attempts.
     */
    fun stop() {
        streamJob?.cancel()
        streamJob = null
        activeCall.getAndSet(null)?.cancel()
        wakeSignal.getAndSet(null)?.complete(Unit)
        if (_connectionState.value != SseConnectionState.REVOKED &&
            _connectionState.value != SseConnectionState.CERT_ERROR
        ) {
            _connectionState.value = SseConnectionState.DISCONNECTED
        }
    }

    private suspend fun runLoop() {
        var backoffMs = initialReconnectDelayMs
        while (scope.isActive) {
            val creds = vault.getPairedCredentials()
            if (creds == null || !isSharedModeEnabled()) {
                _connectionState.value = SseConnectionState.DISCONNECTED
                return
            }

            _connectionState.value = SseConnectionState.CONNECTING
            val outcome = connectAndReadOnce(creds.androidDeviceId)

            when (outcome) {
                StreamExit.STOP_REVOKED -> {
                    _connectionState.value = SseConnectionState.REVOKED
                    return
                }
                StreamExit.STOP_CERT_MISMATCH -> {
                    _connectionState.value = SseConnectionState.CERT_ERROR
                    return
                }
                StreamExit.STOP_CANCELLED -> {
                    _connectionState.value = SseConnectionState.DISCONNECTED
                    return
                }
                StreamExit.RECONNECT_IMMEDIATELY -> {
                    backoffMs = initialReconnectDelayMs
                    _connectionState.value = SseConnectionState.DISCONNECTED
                }
                StreamExit.RECONNECT_WITH_BACKOFF -> {
                    _connectionState.value = SseConnectionState.DISCONNECTED
                    val signal = CompletableDeferred<Unit>()
                    wakeSignal.set(signal)
                    withTimeoutOrNull(backoffMs) { signal.await() }
                    wakeSignal.compareAndSet(signal, null)
                    backoffMs = (backoffMs * 2L).coerceAtMost(maxReconnectDelayMs)
                }
                StreamExit.RECONNECT_AFTER_LIVE -> {
                    backoffMs = initialReconnectDelayMs
                    _connectionState.value = SseConnectionState.DISCONNECTED
                    val signal = CompletableDeferred<Unit>()
                    wakeSignal.set(signal)
                    withTimeoutOrNull(backoffMs) { signal.await() }
                    wakeSignal.compareAndSet(signal, null)
                }
            }
        }
    }

    private suspend fun connectAndReadOnce(localDeviceId: String): StreamExit {
        val committedCursor = runCatching { cursorProvider() }.getOrDefault(0L).coerceAtLeast(0L)
        val resumeId = lastReceivedEventId?.toLongOrNull()?.let { maxOf(it, committedCursor) }
            ?: committedCursor

        val requestBuilder = Request.Builder()
            .url("https://127.0.0.1:8443/api/v1/events?sinceCursor=$committedCursor")
            .header("Accept", "text/event-stream")
            .header("Cache-Control", "no-cache")
        if (resumeId > 0L) {
            requestBuilder.header("Last-Event-ID", resumeId.toString())
        }

        val call = sseOkHttpClient.newCall(requestBuilder.build())
        activeCall.set(call)
        var reachedLive = false

        return try {
            val response = call.execute()
            response.use { res ->
                if (res.code == 401 || res.code == 403) {
                    onRevoked("This phone was unlinked or revoked on the desktop.")
                    return StreamExit.STOP_REVOKED
                }
                if (!res.isSuccessful) {
                    onLastError("Live sync stream unavailable (HTTP ${res.code}).")
                    return StreamExit.RECONNECT_WITH_BACKOFF
                }

                val body = res.body ?: return StreamExit.RECONNECT_WITH_BACKOFF
                val source = body.source()

                _connectionState.value = SseConnectionState.LIVE
                onLastError(null)
                reachedLive = true

                var currentEventType: String? = null
                var currentEventId: String? = null
                val dataBuffer = StringBuilder()

                while (scope.isActive) {
                    val line = source.readUtf8Line() ?: break
                    when {
                        line.isEmpty() -> {
                            if (currentEventType != null || dataBuffer.isNotEmpty()) {
                                val payload = dataBuffer.toString().trimEnd('\n')
                                val event = SseStreamEvent(
                                    eventType = currentEventType ?: "message",
                                    id = currentEventId,
                                    data = payload
                                )
                                currentEventType = null
                                currentEventId = null
                                dataBuffer.setLength(0)

                                val stop = handleEvent(event, localDeviceId)
                                if (stop != null) {
                                    return stop
                                }
                            }
                        }
                        line.startsWith(":") -> {
                            // SSE comment keepalive
                            _lastHeartbeatMs.value = System.currentTimeMillis()
                        }
                        line.startsWith("event:") -> {
                            currentEventType = line.substringAfter("event:").trim()
                        }
                        line.startsWith("id:") -> {
                            val parsedId = line.substringAfter("id:").trim()
                            if (parsedId.isNotEmpty()) {
                                currentEventId = parsedId
                                lastReceivedEventId = parsedId
                            }
                        }
                        line.startsWith("data:") -> {
                            val value = line.substringAfter("data:").removePrefix(" ")
                            if (dataBuffer.isNotEmpty()) dataBuffer.append('\n')
                            dataBuffer.append(value)
                        }
                    }
                }
                if (reachedLive) StreamExit.RECONNECT_AFTER_LIVE else StreamExit.RECONNECT_WITH_BACKOFF
            }
        } catch (e: CancellationException) {
            StreamExit.STOP_CANCELLED
        } catch (e: CertificatePinMismatchException) {
            onCertificateMismatch(e)
            StreamExit.STOP_CERT_MISMATCH
        } catch (e: UnsafeTransportException) {
            onLastError(e.message)
            StreamExit.RECONNECT_WITH_BACKOFF
        } catch (e: IOException) {
            if (!scope.isActive) {
                StreamExit.STOP_CANCELLED
            } else if (call.isCanceled()) {
                StreamExit.RECONNECT_IMMEDIATELY
            } else {
                if (reachedLive) StreamExit.RECONNECT_AFTER_LIVE else StreamExit.RECONNECT_WITH_BACKOFF
            }
        } finally {
            activeCall.compareAndSet(call, null)
        }
    }

    private suspend fun handleEvent(event: SseStreamEvent, localDeviceId: String): StreamExit? {
        val jsonMap = parseJsonObject(event.data)
        val latestCursor = extractLong(jsonMap, "latestCursor", "latest_cursor", "serverRevision", "cursor")
        if (latestCursor != null) {
            _serverLatestCursor.value = latestCursor
        }
        val localCursor = runCatching { cursorProvider() }.getOrDefault(0L)

        when (event.eventType) {
            "connected" -> {
                _connectionState.value = SseConnectionState.LIVE
                _lastHeartbeatMs.value = System.currentTimeMillis()
                if (localCursor == 0L || (latestCursor != null && latestCursor > localCursor)) {
                    onSyncRequested("sse_connected")
                }
            }
            "change" -> {
                _lastHeartbeatMs.value = System.currentTimeMillis()
                val sourceDeviceId = extractString(jsonMap, "sourceDeviceId", "source_device_id")
                val changeCursor = extractLong(jsonMap, "cursor", "serverRevision", "latestCursor")
                val isAlreadyAppliedSelfEcho = sourceDeviceId == localDeviceId &&
                    changeCursor != null && changeCursor <= localCursor
                if (!isAlreadyAppliedSelfEcho) {
                    onSyncRequested("sse_change")
                }
            }
            "sync:catchup" -> {
                _lastHeartbeatMs.value = System.currentTimeMillis()
                onSyncRequested("sse_catchup")
            }
            "sync:reset" -> {
                _lastHeartbeatMs.value = System.currentTimeMillis()
                lastReceivedEventId = null
                onFullResyncRequested("sse_reset")
            }
            "heartbeat" -> {
                _lastHeartbeatMs.value = System.currentTimeMillis()
                if (latestCursor != null && latestCursor > localCursor) {
                    onSyncRequested("sse_heartbeat_drift")
                }
            }
            "device:status" -> {
                _lastHeartbeatMs.value = System.currentTimeMillis()
            }
            "revoked" -> {
                val reason = extractString(jsonMap, "reason", "message")
                    ?: "This device was revoked from Happy Pharmacy Desktop."
                onRevoked(reason)
                return StreamExit.STOP_REVOKED
            }
            else -> {
                // Unknown future event: if it carries a newer cursor, pull deltas safely.
                if (latestCursor != null && latestCursor > localCursor) {
                    onSyncRequested("sse_event_${event.eventType}")
                }
            }
        }
        return null
    }

    private fun parseJsonObject(raw: String): Map<String, Any?> {
        if (raw.isBlank()) return emptyMap()
        return runCatching { mapAdapter.fromJson(raw) }.getOrNull().orEmpty()
    }

    private fun extractLong(map: Map<String, Any?>, vararg keys: String): Long? {
        for (key in keys) {
            val value = map[key] ?: continue
            when (value) {
                is Number -> return value.toLong()
                is String -> value.toLongOrNull()?.let { return it }
            }
        }
        return null
    }

    private fun extractString(map: Map<String, Any?>, vararg keys: String): String? {
        for (key in keys) {
            val value = map[key] as? String
            if (!value.isNullOrBlank()) return value
        }
        return null
    }

    private enum class StreamExit {
        STOP_REVOKED,
        STOP_CERT_MISMATCH,
        STOP_CANCELLED,
        RECONNECT_IMMEDIATELY,
        RECONNECT_AFTER_LIVE,
        RECONNECT_WITH_BACKOFF
    }
}
