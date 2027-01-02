package com.example.core

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
private const val KEY_ALIAS_LOCAL = "dukan_smart_local_aes_key_v1"
private const val AES_GCM = "AES/GCM/NoPadding"
private const val GCM_TAG_BITS = 128
private const val GCM_IV_LEN = 12
private const val SALT_LEN = 16
private const val PBKDF2_ITERATIONS = 120_000
private val PORTABLE_MAGIC = byteArrayOf('D'.code.toByte(), 'K'.code.toByte(), 'B'.code.toByte(), '1'.code.toByte())
private val LOCAL_MAGIC = byteArrayOf('D'.code.toByte(), 'K'.code.toByte(), 'L'.code.toByte(), '1'.code.toByte())

/**
 * Encryption engine providing:
 * 1) Android Keystore-backed AES-256-GCM for device-bound local encrypted files.
 * 2) Portable PBKDF2-HMAC-SHA256 + AES-256-GCM for cross-device encrypted `.dukanbak` exports
 *    (Android Keystore keys cannot leave the originating phone's hardware).
 */
object BackupCryptoEngine {

    private fun getOrCreateKeystoreKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS_LOCAL, null) as? SecretKey
        if (existing != null) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS_LOCAL,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    fun encryptWithKeystore(plainBytes: ByteArray): Result<ByteArray> = runCatching {
        val key = getOrCreateKeystoreKey()
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plainBytes)
        ByteArrayOutputStream().use { out ->
            out.write(LOCAL_MAGIC)
            out.write(iv.size)
            out.write(iv)
            out.write(ciphertext)
            out.toByteArray()
        }
    }

    fun decryptWithKeystore(encryptedBytes: ByteArray): Result<ByteArray> = runCatching {
        require(encryptedBytes.size > LOCAL_MAGIC.size + 1) { "Corrupt encrypted local file." }
        val magic = encryptedBytes.copyOfRange(0, LOCAL_MAGIC.size)
        require(magic.contentEquals(LOCAL_MAGIC)) { "Unexpected local encrypted file header." }
        val ivLen = encryptedBytes[LOCAL_MAGIC.size].toInt() and 0xFF
        require(ivLen in 12..16) { "Corrupt encrypted local file IV length." }
        val ivStart = LOCAL_MAGIC.size + 1
        require(ivStart + ivLen < encryptedBytes.size) { "Truncated encrypted local file." }
        val iv = encryptedBytes.copyOfRange(ivStart, ivStart + ivLen)
        val cipherData = encryptedBytes.copyOfRange(ivStart + ivLen, encryptedBytes.size)
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKeystoreKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.doFinal(cipherData)
    }

    fun encryptWithPassphrase(plainBytes: ByteArray, passphrase: String): Result<ByteArray> = runCatching {
        require(passphrase.length >= 6) { "Backup passphrase must be at least 6 characters." }
        val random = SecureRandom()
        val salt = ByteArray(SALT_LEN).also { random.nextBytes(it) }
        val iv = ByteArray(GCM_IV_LEN).also { random.nextBytes(it) }
        val header = ByteBuffer.allocate(PORTABLE_MAGIC.size + 4 + 1 + SALT_LEN + 1 + GCM_IV_LEN).apply {
            put(PORTABLE_MAGIC)
            putInt(PBKDF2_ITERATIONS)
            put(SALT_LEN.toByte())
            put(salt)
            put(GCM_IV_LEN.toByte())
            put(iv)
        }.array()
        val key = deriveAesKey(passphrase, salt)
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(header)
        val ciphertext = cipher.doFinal(plainBytes)
        ByteArrayOutputStream().use { out ->
            out.write(header)
            out.write(ciphertext)
            out.toByteArray()
        }
    }

    fun decryptWithPassphrase(encryptedBytes: ByteArray, passphrase: String): Result<ByteArray> = runCatching {
        require(passphrase.isNotEmpty()) { "Enter the backup passphrase to decrypt this file." }
        require(encryptedBytes.size > PORTABLE_MAGIC.size + 6) { "File is not a valid encrypted Dukan backup." }
        val buf = ByteBuffer.wrap(encryptedBytes)
        val magic = ByteArray(PORTABLE_MAGIC.size).also { buf.get(it) }
        require(magic.contentEquals(PORTABLE_MAGIC)) { "Unsupported encrypted backup format." }
        val iterations = buf.int
        require(iterations in 10_000..1_000_000) { "Invalid key derivation parameters." }
        require(buf.remaining() >= 2) { "Truncated encrypted backup header." }
        val saltLen = buf.get().toInt() and 0xFF
        require(saltLen in 8..64 && buf.remaining() > saltLen) { "Invalid or truncated salt in backup." }
        val salt = ByteArray(saltLen).also { buf.get(it) }
        require(buf.remaining() >= 2) { "Truncated encrypted backup IV header." }
        val ivLen = buf.get().toInt() and 0xFF
        require(ivLen in 12..16 && buf.remaining() > ivLen) { "Invalid or truncated IV in backup." }
        val iv = ByteArray(ivLen).also { buf.get(it) }
        require(buf.remaining() >= GCM_TAG_BITS / 8) { "Truncated encrypted backup payload." }
        val headerSize = buf.position()
        val header = encryptedBytes.copyOfRange(0, headerSize)
        val cipherBytes = ByteArray(buf.remaining()).also { buf.get(it) }
        val key = deriveAesKey(passphrase, salt, iterations)
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(header)
        cipher.doFinal(cipherBytes)
    }

    fun isEncryptedPortableBackup(bytes: ByteArray): Boolean =
        bytes.size >= PORTABLE_MAGIC.size && bytes.copyOfRange(0, PORTABLE_MAGIC.size).contentEquals(PORTABLE_MAGIC)

    private fun deriveAesKey(
        passphrase: String,
        salt: ByteArray,
        iterations: Int = PBKDF2_ITERATIONS
    ): SecretKey {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, 256)
        return try {
            val derived = factory.generateSecret(spec).encoded
            SecretKeySpec(derived, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}
