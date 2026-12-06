package com.example.data.remote

import com.example.data.security.CredentialVault
import okhttp3.ConnectionSpec
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Thrown whenever the desktop backend's TLS certificate does not match any currently pinned
 * SPKI SHA-256 hash. Never silently bypassed.
 */
class CertificatePinMismatchException(
    val expectedPins: Set<String>,
    val actualPin: String,
    val actualVisualFingerprint: String,
    message: String = "Desktop security certificate does not match pinned fingerprint."
) : SSLHandshakeException(message)

/**
 * Thrown when an endpoint URL violates local-only HTTPS transport constraints
 * (e.g., cleartext HTTP or a public non-LAN IP address).
 */
class UnsafeTransportException(message: String) : IOException(message)

data class ProbedServerCertificate(
    val host: String,
    val port: Int,
    val spkiPinSha256: String,
    val visualFingerprintHex: String,
    val subjectDn: String,
    val notBeforeMs: Long,
    val notAfterMs: Long
)

object PinEncoding {
    private const val B64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    /** Computes standard OkHttp-compatible `sha256/<base64>` SPKI pin for an X.509 certificate. */
    fun computeSpkiPinSha256(cert: X509Certificate): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(cert.publicKey.encoded)
        return "sha256/${encodeBase64(digest)}"
    }

    /** Formats an X.509 certificate's SPKI SHA-256 as 8 readable 4-char uppercase hex groups. */
    fun computeVisualFingerprint(cert: X509Certificate): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(cert.publicKey.encoded)
        return formatDigestAsVisualHex(digest)
    }

    /** Converts a `sha256/<base64>` pin into 8 readable 4-char uppercase hex groups. */
    fun formatPinAsVisualHex(pin: String): String {
        val raw = decodeBase64(pin.removePrefix("sha256/").trim()) ?: return pin
        return formatDigestAsVisualHex(raw)
    }

    fun formatDigestAsVisualHex(digest: ByteArray): String {
        val hex = digest.joinToString("") { "%02X".format(it) }
        return hex.chunked(4).joinToString(" ")
    }

    fun isValidPinFormat(pin: String): Boolean {
        if (!pin.startsWith("sha256/")) return false
        val decoded = decodeBase64(pin.removePrefix("sha256/")) ?: return false
        return decoded.size == 32
    }

    fun pinsMatchConstantTime(pinA: String, pinB: String): Boolean {
        val a = pinA.trim().toByteArray(Charsets.UTF_8)
        val b = pinB.trim().toByteArray(Charsets.UTF_8)
        return MessageDigest.isEqual(a, b)
    }

    /** Pure-Kotlin RFC-4648 Base64 encoder (API 24+ & pure JVM test safe). */
    fun encodeBase64(input: ByteArray): String {
        val out = StringBuilder(((input.size + 2) / 3) * 4)
        var i = 0
        while (i < input.size) {
            val b0 = input[i].toInt() and 0xFF
            val has1 = i + 1 < input.size
            val has2 = i + 2 < input.size
            val b1 = if (has1) input[i + 1].toInt() and 0xFF else 0
            val b2 = if (has2) input[i + 2].toInt() and 0xFF else 0

            val triple = (b0 shl 16) or (b1 shl 8) or b2
            out.append(B64_ALPHABET[(triple shr 18) and 0x3F])
            out.append(B64_ALPHABET[(triple shr 12) and 0x3F])
            out.append(if (has1) B64_ALPHABET[(triple shr 6) and 0x3F] else '=')
            out.append(if (has2) B64_ALPHABET[triple and 0x3F] else '=')
            i += 3
        }
        return out.toString()
    }

    fun decodeBase64(encoded: String): ByteArray? {
        val clean = encoded.trim()
        if (clean.isEmpty() || clean.length % 4 != 0) return null
        val out = ArrayList<Byte>((clean.length / 4) * 3)
        var i = 0
        while (i < clean.length) {
            val c0 = B64_ALPHABET.indexOf(clean[i])
            val c1 = B64_ALPHABET.indexOf(clean[i + 1])
            val c2 = if (clean[i + 2] == '=') -2 else B64_ALPHABET.indexOf(clean[i + 2])
            val c3 = if (clean[i + 3] == '=') -2 else B64_ALPHABET.indexOf(clean[i + 3])
            if (c0 < 0 || c1 < 0 || c2 == -1 || c3 == -1) return null

            val v2 = if (c2 == -2) 0 else c2
            val v3 = if (c3 == -2) 0 else c3
            val triple = (c0 shl 18) or (c1 shl 12) or (v2 shl 6) or v3
            out.add(((triple shr 16) and 0xFF).toByte())
            if (c2 != -2) out.add(((triple shr 8) and 0xFF).toByte())
            if (c3 != -2) out.add((triple and 0xFF).toByte())
            i += 4
        }
        return out.toByteArray()
    }
}

/**
 * Enforces strictly local pharmacy Wi-Fi HTTPS transport:
 * - Blocks all cleartext `http://` schemes.
 * - Blocks public internet IPs; allows only RFC-1918 private LAN & local mDNS addresses
 *   (loopback allowed strictly when `allowLoopback == true` in automated unit tests).
 */
object PrivateLanGuard {
    /**
     * Normalizes user-entered desktop addresses such as `192.168.1.42`, `192.168.1.42:8443`,
     * or `https://192.168.1.42:8443/` into a validated local HTTPS base URL.
     * Explicit `http://` inputs remain strictly rejected.
     */
    fun normalizeManualHttpsUrl(
        rawInput: String,
        defaultPort: Int = 8443,
        allowLoopback: Boolean = false
    ): String {
        val trimmed = rawInput.trim().trimEnd('/')
        if (trimmed.isEmpty()) {
            throw UnsafeTransportException("Desktop server address cannot be empty.")
        }
        val lower = trimmed.lowercase()
        if (lower.startsWith("http://")) {
            throw UnsafeTransportException("Cleartext HTTP is prohibited. Desktop backend must use local HTTPS.")
        }
        val withScheme = if (lower.startsWith("https://")) trimmed else "https://$trimmed"
        val parsed = withScheme.toHttpUrlOrNull()
            ?: throw UnsafeTransportException("Invalid desktop server URL. Use e.g. 192.168.1.42 or https://192.168.1.42:8443.")
        val hadExplicitPort = withScheme.substringAfter("https://")
            .substringBefore("/")
            .let { authority ->
                if (authority.startsWith("[")) authority.contains("]:") else authority.contains(":")
            }
        val normalized = if (!hadExplicitPort && parsed.port == 443) {
            parsed.newBuilder().port(defaultPort).build()
        } else {
            parsed
        }
        val validated = validateLocalHttpsUrl(normalized.toString(), allowLoopback)
        return "https://${validated.host}:${validated.port}"
    }

    fun validateLocalHttpsUrl(urlString: String, allowLoopback: Boolean = false): HttpUrl {
        val parsed = urlString.trim().toHttpUrlOrNull()
            ?: throw UnsafeTransportException("Invalid desktop server URL.")
        if (!parsed.isHttps) {
            throw UnsafeTransportException("Cleartext HTTP is prohibited. Desktop backend must use local HTTPS.")
        }
        validateLocalHost(parsed.host, allowLoopback)
        return parsed
    }

    fun validateLocalHost(host: String, allowLoopback: Boolean = false) {
        val trimmed = host.trim().lowercase()
        if (trimmed.isEmpty()) {
            throw UnsafeTransportException("Desktop host cannot be empty.")
        }
        if (trimmed.endsWith(".local")) {
            return
        }
        val addresses = try {
            InetAddress.getAllByName(trimmed)
        } catch (e: Exception) {
            throw UnsafeTransportException("Unable to resolve local desktop address '$trimmed'.")
        }
        if (addresses.isEmpty() || addresses.any { !isAllowedLocalAddress(it, allowLoopback) }) {
            throw UnsafeTransportException(
                "Host '$trimmed' is outside the local pharmacy Wi-Fi network. Public internet endpoints are blocked."
            )
        }
    }

    fun isAllowedLocalAddress(address: InetAddress, allowLoopback: Boolean = false): Boolean {
        if (address.isLoopbackAddress) return allowLoopback
        if (address.isSiteLocalAddress || address.isLinkLocalAddress) return true
        return when (address) {
            is Inet4Address -> {
                val b = address.address
                val b0 = b[0].toInt() and 0xFF
                val b1 = b[1].toInt() and 0xFF
                b0 == 10 ||
                    (b0 == 172 && b1 in 16..31) ||
                    (b0 == 192 && b1 == 168) ||
                    (b0 == 169 && b1 == 254)
            }
            is Inet6Address -> {
                val first = address.address[0].toInt() and 0xFF
                // fc00::/7 (Unique Local) or fe80::/10 (Link-Local)
                (first and 0xFE) == 0xFC || (first == 0xFE && (address.address[1].toInt() and 0xC0) == 0x80)
            }
            else -> false
        }
    }
}

/**
 * Custom X.509 TrustManager that strictly enforces pinned SPKI SHA-256 verification for local
 * self-signed pharmacy desktop certificates. Zero fallback to trust-all or unverified HTTPS.
 */
class PinnedSpkiTrustManager(
    private val pinsProvider: () -> Set<String>
) : X509TrustManager {

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        throw CertificateException("Client certificates are not accepted by this TrustManager.")
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        if (chain.isNullOrEmpty()) {
            throw CertificateException("Server presented an empty certificate chain.")
        }
        val expectedPins = pinsProvider().filter { PinEncoding.isValidPinFormat(it) }.toSet()
        if (expectedPins.isEmpty()) {
            throw CertificateException("No pinned desktop certificate configured. Pair device first.")
        }
        val leaf = chain[0]
        try {
            leaf.checkValidity()
        } catch (e: java.security.cert.CertificateNotYetValidException) {
            throw CertificateException(
                "Desktop TLS certificate is not yet valid. Check that the date and time match on both phone and PC.",
                e
            )
        } catch (e: java.security.cert.CertificateExpiredException) {
            throw CertificateException(
                "Desktop TLS certificate has expired. Restart Happy Pharmacy Desktop or check device date/time.",
                e
            )
        }
        val actualPin = PinEncoding.computeSpkiPinSha256(leaf)
        val matched = expectedPins.any { PinEncoding.pinsMatchConstantTime(it, actualPin) }
        if (!matched) {
            throw CertificatePinMismatchException(
                expectedPins = expectedPins,
                actualPin = actualPin,
                actualVisualFingerprint = PinEncoding.computeVisualFingerprint(leaf)
            )
        }
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

/**
 * Factory for local-only, strictly pinned HTTPS OkHttpClient instances with dynamic base URL,
 * bearer token injection, RFC-1918 private-LAN guard, and manual pairing fingerprint probing.
 */
object PinnedTlsOkHttpFactory {

    /**
     * Builds an OkHttpClient whose base URL, bearer token, and pinned SPKI certificate hash(es)
     * are resolved dynamically from [vault] on every request (supports automatic IP change & rotation).
     */
    fun createPairedClient(
        vault: CredentialVault,
        allowLoopbackForTests: Boolean = false
    ): OkHttpClient {
        return createClient(
            pinsProvider = { vault.getPairedCredentials()?.allowedPins().orEmpty() },
            baseUrlProvider = { vault.getPairedCredentials()?.baseUrl },
            authProvider = {
                val creds = vault.getPairedCredentials()
                if (creds != null) creds.deviceToken to creds.androidDeviceId else null
            },
            allowLoopbackForTests = allowLoopbackForTests,
            readTimeoutSeconds = 15L,
            defaultAcceptHeader = "application/json",
            retryOnConnectionFailure = false
        )
    }

    /**
     * Builds an OkHttpClient dedicated to the long-lived Server-Sent Events stream
     * (`GET /api/v1/events`) using the exact same SPKI certificate pinning, private-LAN guard,
     * dynamic desktop base URL, and Bearer + X-Device-Id authentication.
     *
     * Uses a 65-second read timeout (~2.5x the desktop's 25-second SSE heartbeat interval)
     * so half-open Wi-Fi sockets are detected promptly and reconnected cleanly.
     */
    fun createPairedSseClient(
        vault: CredentialVault,
        allowLoopbackForTests: Boolean = false,
        readTimeoutSeconds: Long = 65L
    ): OkHttpClient {
        return createClient(
            pinsProvider = { vault.getPairedCredentials()?.allowedPins().orEmpty() },
            baseUrlProvider = { vault.getPairedCredentials()?.baseUrl },
            authProvider = {
                val creds = vault.getPairedCredentials()
                if (creds != null) creds.deviceToken to creds.androidDeviceId else null
            },
            allowLoopbackForTests = allowLoopbackForTests,
            readTimeoutSeconds = readTimeoutSeconds,
            defaultAcceptHeader = "text/event-stream",
            retryOnConnectionFailure = false
        )
    }

    /**
     * Builds a one-shot strictly pinned OkHttpClient used during initial pairing (`/pair/claim`)
     * or health probing (`/health`) before credentials are persisted.
     */
    fun createEphemeralPinnedClient(
        baseUrl: String,
        pinnedSpkiSha256: String,
        allowLoopbackForTests: Boolean = false
    ): OkHttpClient {
        PrivateLanGuard.validateLocalHttpsUrl(baseUrl, allowLoopbackForTests)
        require(PinEncoding.isValidPinFormat(pinnedSpkiSha256)) {
            "Invalid SHA-256 certificate pin format."
        }
        return createClient(
            pinsProvider = { setOf(pinnedSpkiSha256) },
            baseUrlProvider = { baseUrl },
            authProvider = { null },
            allowLoopbackForTests = allowLoopbackForTests,
            readTimeoutSeconds = 15L,
            defaultAcceptHeader = "application/json",
            retryOnConnectionFailure = false
        )
    }

    /**
     * Opens a TLS-only handshake to inspect the desktop server's leaf certificate SPKI SHA-256
     * fingerprint BEFORE any pairing code or HTTP payload is ever transmitted.
     * Used exclusively for the manual pairing visual fingerprint confirmation flow.
     */
    fun probeServerCertificateFingerprint(
        baseUrl: String,
        allowLoopbackForTests: Boolean = false,
        timeoutMs: Int = 8_000
    ): ProbedServerCertificate {
        val parsed = PrivateLanGuard.validateLocalHttpsUrl(baseUrl, allowLoopbackForTests)
        var capturedLeaf: X509Certificate? = null
        val inspectorTrustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                val leaf = chain?.firstOrNull()
                    ?: throw CertificateException("Desktop did not present a TLS certificate.")
                leaf.checkValidity()
                capturedLeaf = leaf
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, arrayOf<TrustManager>(inspectorTrustManager), SecureRandom())
        val socket = sslContext.socketFactory.createSocket() as SSLSocket
        try {
            socket.soTimeout = timeoutMs
            socket.connect(InetSocketAddress(parsed.host, parsed.port), timeoutMs)
            socket.startHandshake()
            val leaf = capturedLeaf
                ?: (socket.session.peerCertificates.firstOrNull() as? X509Certificate)
                ?: throw SSLHandshakeException("No X.509 certificate received from desktop server.")
            return ProbedServerCertificate(
                host = parsed.host,
                port = parsed.port,
                spkiPinSha256 = PinEncoding.computeSpkiPinSha256(leaf),
                visualFingerprintHex = PinEncoding.computeVisualFingerprint(leaf),
                subjectDn = leaf.subjectX500Principal.name,
                notBeforeMs = leaf.notBefore.time,
                notAfterMs = leaf.notAfter.time
            )
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun createClient(
        pinsProvider: () -> Set<String>,
        baseUrlProvider: () -> String?,
        authProvider: () -> Pair<String, String>?,
        allowLoopbackForTests: Boolean,
        readTimeoutSeconds: Long = 15L,
        defaultAcceptHeader: String = "application/json",
        retryOnConnectionFailure: Boolean = true
    ): OkHttpClient {
        val trustManager = PinnedSpkiTrustManager(pinsProvider)
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, arrayOf<TrustManager>(trustManager), SecureRandom())

        // Hostname verification delegates identity authenticity to the exact leaf SPKI SHA-256 pin
        // AND validates that the peer host is a private LAN endpoint (handles DHCP LAN IP changes).
        val pinnedHostnameVerifier = HostnameVerifier { hostname, session ->
            val peerCert = runCatching {
                session.peerCertificates.firstOrNull() as? X509Certificate
            }.getOrNull() ?: return@HostnameVerifier false
            val pins = pinsProvider()
            if (pins.isEmpty()) return@HostnameVerifier false
            val actualPin = PinEncoding.computeSpkiPinSha256(peerCert)
            val pinOk = pins.any { PinEncoding.pinsMatchConstantTime(it, actualPin) }
            val hostOk = runCatching {
                PrivateLanGuard.validateLocalHost(hostname, allowLoopbackForTests)
                true
            }.getOrDefault(false)
            pinOk && hostOk
        }

        val dynamicUrlAndSecurityInterceptor = Interceptor { chain ->
            val original = chain.request()
            val configuredBase = baseUrlProvider()
                ?: throw UnsafeTransportException("Desktop server is not paired.")
            val validatedBase = PrivateLanGuard.validateLocalHttpsUrl(configuredBase, allowLoopbackForTests)

            val rewrittenUrl = original.url.newBuilder()
                .scheme("https")
                .host(validatedBase.host)
                .port(validatedBase.port)
                .build()

            val builder = original.newBuilder().url(rewrittenUrl)
            val path = rewrittenUrl.encodedPath
            val isUnauthenticatedEndpoint = path.endsWith("/api/v1/health") || path.endsWith("/api/v1/pair/claim")
            if (!isUnauthenticatedEndpoint) {
                val (token, deviceId) = authProvider()
                    ?: throw IOException("Device credentials missing. Please pair with desktop.")
                builder.header("Authorization", "Bearer $token")
                builder.header("X-Device-Id", deviceId)
            }
            if (original.header("Accept") == null) {
                builder.header("Accept", defaultAcceptHeader)
            }
            proceedGuarded(chain, builder.build(), allowLoopbackForTests)
        }

        return OkHttpClient.Builder()
            .sslSocketFactory(sslContext.socketFactory, trustManager)
            .hostnameVerifier(pinnedHostnameVerifier)
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(retryOnConnectionFailure)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(readTimeoutSeconds, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .addInterceptor(dynamicUrlAndSecurityInterceptor)
            .build()
    }

    private fun proceedGuarded(
        chain: Interceptor.Chain,
        request: okhttp3.Request,
        allowLoopbackForTests: Boolean
    ): Response {
        if (!request.url.isHttps) {
            throw UnsafeTransportException("Blocked non-HTTPS request.")
        }
        PrivateLanGuard.validateLocalHost(request.url.host, allowLoopbackForTests)
        return chain.proceed(request)
    }
}
