package com.example.core

import com.example.data.CustomerAckPinEntity
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Cryptographic per-customer Transaction ACK PIN helper.
 *
 * Security guarantees:
 * - Never stores plaintext PINs; stores only 16-byte SecureRandom salt + PBKDF2-HMAC-SHA256 hash.
 * - Uses constant-time MessageDigest.isEqual verification.
 * - Enforces retry lockout (5 failed attempts -> 15-minute cooldown).
 * - Never logs PIN values, salts, or hashes.
 * - Distinct from UPI PIN or device lock; recovery/reset is gated behind authenticated shopkeeper session.
 */
object CustomerAckPinEngine {
    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val PBKDF2_ITERATIONS = 12_000
    private const val HASH_BITS = 256
    private const val SALT_BYTES = 16
    const val MAX_FAILED_ATTEMPTS = 5
    const val LOCKOUT_DURATION_MS = 15L * 60_000L

    private val random = SecureRandom()

    fun validatePinFormat(rawPin: String): String? {
        val clean = rawPin.trim()
        if (clean.length !in 4..6) return "PIN must be 4 to 6 digits."
        if (!clean.all(Char::isDigit)) return "PIN must contain digits only."
        if (clean.toSet().size == 1) return "Avoid repeating the exact same digit (e.g., 0000)."
        if (clean in setOf("1234", "12345", "123456", "654321", "4321")) {
            return "Choose a less predictable PIN (not 1234)."
        }
        return null
    }

    fun createPinRecord(
        customerId: String,
        userId: String,
        rawPin: String,
        nowMs: Long = System.currentTimeMillis()
    ): Result<CustomerAckPinEntity> {
        if (customerId.isBlank()) {
            return Result.failure(IllegalArgumentException("Select a valid customer first."))
        }
        if (userId.isBlank()) {
            return Result.failure(IllegalStateException("Authenticated shopkeeper session required."))
        }
        val formatErr = validatePinFormat(rawPin)
        if (formatErr != null) {
            return Result.failure(IllegalArgumentException(formatErr))
        }
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val hash = deriveHash(rawPin.trim(), salt)
        return Result.success(
            CustomerAckPinEntity(
                customerId = customerId,
                userId = userId,
                pinSaltBase64 = toHex(salt),
                pinHashBase64 = toHex(hash),
                failedAttempts = 0,
                lockedUntilMillis = 0L,
                createdAtMillis = nowMs,
                updatedAtMillis = nowMs
            )
        )
    }

    fun verifyPin(
        stored: CustomerAckPinEntity?,
        candidatePin: String,
        nowMs: Long = System.currentTimeMillis()
    ): PinVerifyOutcome {
        if (stored == null || stored.pinSaltBase64.isBlank() || stored.pinHashBase64.isBlank()) {
            return PinVerifyOutcome.NotConfigured
        }
        if (stored.lockedUntilMillis > nowMs) {
            return PinVerifyOutcome.Locked(remainingMillis = stored.lockedUntilMillis - nowMs)
        }
        val clean = candidatePin.trim()
        val effectiveBase = if (stored.lockedUntilMillis in 1..nowMs) {
            stored.copy(failedAttempts = 0, lockedUntilMillis = 0L)
        } else stored

        val salt = fromHex(effectiveBase.pinSaltBase64)
        val expectedHash = fromHex(effectiveBase.pinHashBase64)
        if (salt == null || expectedHash == null || clean.isEmpty()) {
            return recordMismatch(effectiveBase, nowMs)
        }
        val actualHash = deriveHash(clean, salt)
        return if (MessageDigest.isEqual(expectedHash, actualHash)) {
            PinVerifyOutcome.Verified(
                effectiveBase.copy(
                    failedAttempts = 0,
                    lockedUntilMillis = 0L,
                    updatedAtMillis = nowMs
                )
            )
        } else {
            recordMismatch(effectiveBase, nowMs)
        }
    }

    private fun recordMismatch(entity: CustomerAckPinEntity, nowMs: Long): PinVerifyOutcome.Mismatch {
        val nextAttempts = entity.failedAttempts + 1
        val lockedNow = nextAttempts >= MAX_FAILED_ATTEMPTS
        val lockUntil = if (lockedNow) nowMs + LOCKOUT_DURATION_MS else 0L
        val updated = entity.copy(
            failedAttempts = nextAttempts,
            lockedUntilMillis = lockUntil,
            updatedAtMillis = nowMs
        )
        return PinVerifyOutcome.Mismatch(
            updatedEntity = updated,
            attemptsRemaining = (MAX_FAILED_ATTEMPTS - nextAttempts).coerceAtLeast(0),
            isNowLocked = lockedNow
        )
    }

    private fun deriveHash(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, PBKDF2_ITERATIONS, HASH_BITS)
        return try {
            SecretKeyFactory.getInstance(PBKDF2_ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun toHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    private fun fromHex(hex: String): ByteArray? {
        if (hex.length % 2 != 0 || hex.isEmpty()) return null
        return runCatching {
            ByteArray(hex.length / 2) { idx ->
                hex.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
            }
        }.getOrNull()
    }
}
