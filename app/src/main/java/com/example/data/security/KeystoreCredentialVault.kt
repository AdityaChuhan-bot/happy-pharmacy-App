package com.example.data.security

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@JsonClass(generateAdapter = true)
data class PairedCredentials(
    val androidDeviceId: String,
    val desktopDeviceId: String,
    val desktopName: String,
    val baseUrl: String,
    val deviceToken: String,
    val activeCertPinSha256: String,
    val nextCertPinSha256: String? = null,
    val tokenIssuedAtMs: Long = 0L
) {
    /** Explicitly redacts bearer token so credentials can never leak into logs or crash reports. */
    override fun toString(): String {
        return "PairedCredentials(androidDeviceId=$androidDeviceId, desktopDeviceId=$desktopDeviceId, " +
            "desktopName=$desktopName, baseUrl=$baseUrl, deviceToken=***REDACTED***, " +
            "activeCertPinSha256=${activeCertPinSha256.take(18)}..., hasNextPin=${nextCertPinSha256 != null})"
    }

    fun allowedPins(): Set<String> = buildSet {
        if (activeCertPinSha256.isNotBlank()) add(activeCertPinSha256)
        if (!nextCertPinSha256.isNullOrBlank()) add(nextCertPinSha256)
    }
}

@JsonClass(generateAdapter = true)
internal data class VaultEnvelope(
    val androidDeviceId: String,
    val paired: PairedCredentials? = null
)

interface CredentialVault {
    fun getOrCreateAndroidDeviceId(): String
    fun getPairedCredentials(): PairedCredentials?
    fun savePairedCredentials(credentials: PairedCredentials)
    fun updateBaseUrl(newBaseUrl: String)
    fun updateRotatedPins(activePin: String, nextPin: String?)
    fun updateDeviceToken(newToken: String, issuedAtMs: Long)
    fun clearPairedCredentials()
}

/**
 * Hardware-backed Android Keystore AES-256-GCM vault (with graceful fallback to platform
 * software-backed AndroidKeyStore on devices without StrongBox).
 * Credentials are stored encrypted in private app storage; tokens are never logged.
 */
class AndroidKeystoreCredentialVault(
    private val context: Context,
    moshi: Moshi = Moshi.Builder().build()
) : CredentialVault {

    private val adapter = moshi.adapter(VaultEnvelope::class.java)
    private val vaultFile: File get() = File(context.filesDir, VAULT_FILE_NAME)
    private val lock = Any()

    @Volatile
    private var cachedEnvelope: VaultEnvelope? = null

    override fun getOrCreateAndroidDeviceId(): String = synchronized(lock) {
        val current = loadEnvelopeLocked()
        if (current != null && current.androidDeviceId.isNotBlank()) {
            return current.androidDeviceId
        }
        val created = VaultEnvelope(
            androidDeviceId = UUID.randomUUID().toString(),
            paired = current?.paired
        )
        saveEnvelopeLocked(created)
        created.androidDeviceId
    }

    override fun getPairedCredentials(): PairedCredentials? = synchronized(lock) {
        loadEnvelopeLocked()?.paired
    }

    override fun savePairedCredentials(credentials: PairedCredentials) = synchronized(lock) {
        val existingId = loadEnvelopeLocked()?.androidDeviceId?.takeIf { it.isNotBlank() }
            ?: credentials.androidDeviceId.ifBlank { UUID.randomUUID().toString() }
        val normalized = credentials.copy(androidDeviceId = existingId)
        saveEnvelopeLocked(VaultEnvelope(androidDeviceId = existingId, paired = normalized))
    }

    override fun updateBaseUrl(newBaseUrl: String) {
        synchronized(lock) {
            val current = loadEnvelopeLocked() ?: return
            val paired = current.paired ?: return
            saveEnvelopeLocked(current.copy(paired = paired.copy(baseUrl = newBaseUrl)))
        }
    }

    override fun updateRotatedPins(activePin: String, nextPin: String?) {
        synchronized(lock) {
            val current = loadEnvelopeLocked() ?: return
            val paired = current.paired ?: return
            saveEnvelopeLocked(
                current.copy(
                    paired = paired.copy(
                        activeCertPinSha256 = activePin,
                        nextCertPinSha256 = nextPin
                    )
                )
            )
        }
    }

    override fun updateDeviceToken(newToken: String, issuedAtMs: Long) {
        synchronized(lock) {
            val current = loadEnvelopeLocked() ?: return
            val paired = current.paired ?: return
            saveEnvelopeLocked(
                current.copy(
                    paired = paired.copy(
                        deviceToken = newToken,
                        tokenIssuedAtMs = issuedAtMs
                    )
                )
            )
        }
    }

    override fun clearPairedCredentials() {
        synchronized(lock) {
            val deviceId = loadEnvelopeLocked()?.androidDeviceId ?: UUID.randomUUID().toString()
            saveEnvelopeLocked(VaultEnvelope(androidDeviceId = deviceId, paired = null))
        }
    }

    private fun loadEnvelopeLocked(): VaultEnvelope? {
        cachedEnvelope?.let { return it }
        if (!vaultFile.exists()) return null
        return runCatching {
            val raw = vaultFile.readBytes()
            val dis = DataInputStream(ByteArrayInputStream(raw))
            val magic = ByteArray(MAGIC.size)
            dis.readFully(magic)
            if (!magic.contentEquals(MAGIC)) return@runCatching null
            val ivLen = dis.readInt()
            if (ivLen !in 12..32) return@runCatching null
            val iv = ByteArray(ivLen).also { dis.readFully(it) }
            val ctLen = dis.readInt()
            if (ctLen <= 16 || ctLen > 1_000_000) return@runCatching null
            val cipherText = ByteArray(ctLen).also { dis.readFully(it) }

            val key = getOrCreateMasterKey()
            val cipher = Cipher.getInstance(CIPHER_TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(MAGIC)
            val plain = cipher.doFinal(cipherText)
            adapter.fromJson(String(plain, Charsets.UTF_8))?.also { cachedEnvelope = it }
        }.getOrNull()
    }

    private fun saveEnvelopeLocked(envelope: VaultEnvelope) {
        val jsonBytes = adapter.toJson(envelope).toByteArray(Charsets.UTF_8)
        val key = getOrCreateMasterKey()
        val cipher = Cipher.getInstance(CIPHER_TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(MAGIC)
        val iv = cipher.iv
        val cipherText = cipher.doFinal(jsonBytes)

        val baos = ByteArrayOutputStream()
        DataOutputStream(baos).use { dos ->
            dos.write(MAGIC)
            dos.writeInt(iv.size)
            dos.write(iv)
            dos.writeInt(cipherText.size)
            dos.write(cipherText)
        }
        val tmp = File(context.filesDir, "$VAULT_FILE_NAME.tmp")
        tmp.writeBytes(baos.toByteArray())
        if (!tmp.renameTo(vaultFile)) {
            vaultFile.writeBytes(baos.toByteArray())
            tmp.delete()
        }
        cachedEnvelope = envelope
    }

    private fun getOrCreateMasterKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val hasStrongBox = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)

        if (hasStrongBox) {
            runCatching {
                return generateKey(strongBox = true)
            }
        }
        return generateKey(strongBox = false)
    }

    private fun generateKey(strongBox: Boolean): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val builder = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)

        if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builder.setIsStrongBoxBacked(true)
        }
        generator.init(builder.build())
        return generator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "happy_pharmacy_khata_sync_key_v1"
        private const val VAULT_FILE_NAME = "hpk_sync_vault.bin"
        private const val CIPHER_TRANSFORM = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private val MAGIC = "HPKV1".toByteArray(Charsets.US_ASCII)
    }
}

/** Deterministic in-memory credential vault for JVM tests. */
class InMemoryCredentialVault(
    private val deviceId: String = UUID.randomUUID().toString(),
    initialCredentials: PairedCredentials? = null
) : CredentialVault {
    @Volatile
    private var paired: PairedCredentials? = initialCredentials

    override fun getOrCreateAndroidDeviceId(): String = deviceId
    override fun getPairedCredentials(): PairedCredentials? = paired
    override fun savePairedCredentials(credentials: PairedCredentials) {
        paired = credentials.copy(androidDeviceId = deviceId)
    }
    override fun updateBaseUrl(newBaseUrl: String) {
        paired = paired?.copy(baseUrl = newBaseUrl)
    }
    override fun updateRotatedPins(activePin: String, nextPin: String?) {
        paired = paired?.copy(activeCertPinSha256 = activePin, nextCertPinSha256 = nextPin)
    }
    override fun updateDeviceToken(newToken: String, issuedAtMs: Long) {
        paired = paired?.copy(deviceToken = newToken, tokenIssuedAtMs = issuedAtMs)
    }
    override fun clearPairedCredentials() {
        paired = null
    }
}
