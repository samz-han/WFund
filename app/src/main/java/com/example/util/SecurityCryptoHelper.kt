package com.example.util

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

object SecurityCryptoHelper {
    private const val PBKDF2_PREFIX = "pbkdf2"
    const val DEFAULT_ITERATIONS = 10_000
    private const val SALT_BYTES = 16
    private const val KEY_LENGTH_BITS = 256
    private const val RECOVERY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private const val RECOVERY_LENGTH = 12

    private val secureRandom = SecureRandom()

    fun isPbkdf2Hash(stored: String?): Boolean {
        if (stored.isNullOrBlank()) return false
        val parts = stored.split("$")
        return parts.size == 4 && parts[0] == PBKDF2_PREFIX
    }

    fun hashPbkdf2(secret: String, iterations: Int = DEFAULT_ITERATIONS): String {
        val salt = ByteArray(SALT_BYTES)
        secureRandom.nextBytes(salt)
        val hash = pbkdf2Bytes(secret.toCharArray(), salt, iterations)
        return "$PBKDF2_PREFIX$$iterations$${salt.toHex()}$${hash.toHex()}"
    }

    fun verifyPbkdf2(secret: String, storedHash: String?): Boolean {
        if (storedHash.isNullOrBlank()) return false
        val parts = storedHash.split("$")
        if (parts.size != 4 || parts[0] != PBKDF2_PREFIX) return false
        val iterations = parts[1].toIntOrNull() ?: return false
        val salt = parts[2].hexToBytes() ?: return false
        val expected = parts[3].hexToBytes() ?: return false
        val actual = pbkdf2Bytes(secret.toCharArray(), salt, iterations)
        return MessageDigest.isEqual(expected, actual)
    }

    fun hashLegacySha256(input: String, salt: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest("$salt:$input".toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun verifySecret(input: String, storedHash: String?, legacySalt: String?): Pair<Boolean, Boolean> {
        if (storedHash.isNullOrBlank()) return Pair(false, false)
        return if (isPbkdf2Hash(storedHash)) {
            Pair(verifyPbkdf2(input, storedHash), false)
        } else if (!legacySalt.isNullOrBlank()) {
            val expectedBytes = storedHash.toByteArray(Charsets.UTF_8)
            val actualBytes = hashLegacySha256(input, legacySalt).toByteArray(Charsets.UTF_8)
            val matched = MessageDigest.isEqual(expectedBytes, actualBytes)
            Pair(matched, matched) // matched, needsUpgradeToPbkdf2
        } else {
            Pair(false, false)
        }
    }

    fun generateRecoveryCode(): String {
        val sb = StringBuilder(RECOVERY_LENGTH)
        repeat(RECOVERY_LENGTH) {
            sb.append(RECOVERY_ALPHABET[secureRandom.nextInt(RECOVERY_ALPHABET.length)])
        }
        return sb.toString()
    }

    fun normalizeRecoveryCode(input: String): String {
        return input.replace("-", "").replace(" ", "").trim().uppercase()
    }

    fun formatRecoveryCodeForDisplay(code: String): String {
        val clean = normalizeRecoveryCode(code)
        return clean.chunked(4).joinToString("-")
    }

    private fun pbkdf2Bytes(chars: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(chars, salt, iterations, KEY_LENGTH_BITS)
        val factory = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        } catch (_: java.security.NoSuchAlgorithmException) {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
        }
        return try {
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun String.hexToBytes(): ByteArray? {
        if (length % 2 != 0) return null
        return try {
            ByteArray(length / 2) { i ->
                substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        } catch (_: NumberFormatException) {
            null
        }
    }
}
