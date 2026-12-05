package com.example.data.backup

import com.example.data.local.AccountEntity
import com.example.data.local.AuditLogEntity
import com.example.data.local.BackupHistoryEntity
import com.example.data.local.BusinessSettingsEntity
import com.example.data.local.InvoiceEntity
import com.example.data.local.InvoiceItemEntity
import com.example.data.local.LedgerTransactionEntity
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@JsonClass(generateAdapter = true)
data class KhataBackupSnapshot(
    val schemaVersion: Int = 2,
    val exportedAtMs: Long,
    val businessSettings: BusinessSettingsEntity,
    val accounts: List<AccountEntity>,
    val ledgerTransactions: List<LedgerTransactionEntity>,
    val invoices: List<InvoiceEntity>,
    val invoiceItems: List<InvoiceItemEntity>,
    val auditLogs: List<AuditLogEntity>,
    val backupHistory: List<BackupHistoryEntity>
) {
    fun totalRecordCount(): Int =
        1 + accounts.size + ledgerTransactions.size +
            invoices.size + invoiceItems.size + auditLogs.size
}

data class EncryptedBackupResult(
    val encryptedBytes: ByteArray,
    val sha256Hex: String,
    val recordCount: Int
)

/**
 * AES-256-GCM encrypted backup serializer/deserializer with PBKDF2-HMAC-SHA256 key derivation
 * and SHA-256 integrity verification. Never embeds hardcoded keys or passwords.
 *
 * Wire format:
 * [5 bytes magic "HPKB1"][4 bytes saltLen][salt][4 bytes ivLen][iv][4 bytes ctLen][ciphertext+GCM tag]
 */
class EncryptedBackupManager(
    private val moshi: Moshi = Moshi.Builder().build()
) {
    private val adapter = moshi.adapter(KhataBackupSnapshot::class.java)

    fun encryptSnapshot(snapshot: KhataBackupSnapshot, passphrase: String): EncryptedBackupResult {
        require(passphrase.length >= 6) { "Backup passphrase must be at least 6 characters" }
        val plaintext = adapter.toJson(snapshot).toByteArray(Charsets.UTF_8)
        val sha256Hex = sha256Hex(plaintext)

        val salt = ByteArray(SALT_LEN).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(GCM_IV_LEN).also { SecureRandom().nextBytes(it) }
        val key = deriveAesKey(passphrase, salt)

        val cipher = Cipher.getInstance(CIPHER_TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(MAGIC)
        val cipherText = cipher.doFinal(plaintext)

        val baos = ByteArrayOutputStream()
        DataOutputStream(baos).use { dos ->
            dos.write(MAGIC)
            dos.writeInt(salt.size)
            dos.write(salt)
            dos.writeInt(iv.size)
            dos.write(iv)
            dos.writeInt(cipherText.size)
            dos.write(cipherText)
        }

        return EncryptedBackupResult(
            encryptedBytes = baos.toByteArray(),
            sha256Hex = sha256Hex,
            recordCount = snapshot.totalRecordCount()
        )
    }

    fun decryptSnapshot(encryptedBytes: ByteArray, passphrase: String): Pair<KhataBackupSnapshot, String> {
        require(passphrase.isNotEmpty()) { "Backup passphrase is required" }
        val dis = DataInputStream(ByteArrayInputStream(encryptedBytes))
        val magic = ByteArray(MAGIC.size)
        dis.readFully(magic)
        if (!magic.contentEquals(MAGIC)) {
            throw IllegalArgumentException("Not a valid Happy Pharmacy Khata backup file.")
        }

        val saltLen = dis.readInt()
        if (saltLen !in 8..64) throw IllegalArgumentException("Corrupted backup header (salt).")
        val salt = ByteArray(saltLen).also { dis.readFully(it) }

        val ivLen = dis.readInt()
        if (ivLen !in 12..32) throw IllegalArgumentException("Corrupted backup header (IV).")
        val iv = ByteArray(ivLen).also { dis.readFully(it) }

        val ctLen = dis.readInt()
        if (ctLen <= 16 || ctLen > 100_000_000) throw IllegalArgumentException("Corrupted backup payload.")
        val cipherText = ByteArray(ctLen).also { dis.readFully(it) }

        val key = deriveAesKey(passphrase, salt)
        val cipher = Cipher.getInstance(CIPHER_TRANSFORM)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(MAGIC)

        val plaintext = try {
            cipher.doFinal(cipherText)
        } catch (e: AEADBadTagException) {
            throw SecurityException("Incorrect backup passphrase or tampered backup file.", e)
        }

        val sha256Hex = sha256Hex(plaintext)
        val json = String(plaintext, Charsets.UTF_8)
        val snapshot = adapter.fromJson(json)
            ?: throw IllegalArgumentException("Backup payload could not be parsed.")

        if (snapshot.schemaVersion > SUPPORTED_SCHEMA_VERSION) {
            throw IllegalArgumentException("Backup schema v${snapshot.schemaVersion} is newer than this app.")
        }

        return snapshot to sha256Hex
    }

    private fun deriveAesKey(passphrase: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, PBKDF2_ITERATIONS, AES_KEY_BITS)
        return try {
            val bytes = SecretKeyFactory.getInstance(KDF_ALGO).generateSecret(spec).encoded
            SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private val MAGIC = "HPKB1".toByteArray(Charsets.US_ASCII)
        private const val CIPHER_TRANSFORM = "AES/GCM/NoPadding"
        private const val KDF_ALGO = "PBKDF2WithHmacSHA256"
        private const val PBKDF2_ITERATIONS = 45_000
        private const val AES_KEY_BITS = 256
        private const val SALT_LEN = 16
        private const val GCM_IV_LEN = 12
        private const val GCM_TAG_BITS = 128
        private const val SUPPORTED_SCHEMA_VERSION = 3
    }
}
