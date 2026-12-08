package com.example.core

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

data class HashedKioskPassword(
    val hashBase64: String,
    val saltBase64: String,
    val iterations: Int
)

data class PasswordStrengthResult(
    val valid: Boolean,
    val label: String,
    val feedback: String
)

/**
 * Cryptographic PBKDF2-HMAC-SHA256 password hashing & verification for Kiosk Exit Security.
 * Uses Kotlin stdlib Base64 for full compatibility across Android API 24+ and JVM unit tests.
 * Never stores plain-text passwords and uses constant-time comparison to prevent timing leaks.
 */
@OptIn(ExperimentalEncodingApi::class)
object KioskPasswordHasher {

    const val DEFAULT_ITERATIONS = 120_000
    private const val SALT_BYTES = 16
    private const val KEY_LENGTH_BITS = 256

    fun evaluateStrength(password: String): PasswordStrengthResult {
        val trimmed = password.trim()
        val hasLetter = trimmed.any { it.isLetter() }
        val hasDigit = trimmed.any { it.isDigit() }
        val hasUpper = trimmed.any { it.isUpperCase() }
        val hasSpecial = trimmed.any { !it.isLetterOrDigit() }

        if (trimmed.length < 6) {
            return PasswordStrengthResult(
                valid = false,
                label = "Too Short",
                feedback = "Password must be at least 6 characters long."
            )
        }
        if (trimmed.length > 64) {
            return PasswordStrengthResult(
                valid = false,
                label = "Too Long",
                feedback = "Password must be 64 characters or fewer."
            )
        }
        if (!hasLetter || !hasDigit) {
            return PasswordStrengthResult(
                valid = false,
                label = "Weak",
                feedback = "Include at least one letter and one number."
            )
        }
        val score = listOf(trimmed.length >= 8, hasUpper, hasSpecial, trimmed.length >= 12).count { it }
        return when {
            score >= 2 -> PasswordStrengthResult(true, "Strong", "Strong Kiosk password.")
            else -> PasswordStrengthResult(true, "Good", "Valid password. Add uppercase or symbols for extra strength.")
        }
    }

    fun hashPassword(plainPassword: String, iterations: Int = DEFAULT_ITERATIONS): HashedKioskPassword {
        val salt = ByteArray(SALT_BYTES)
        SecureRandom().nextBytes(salt)
        val derived = deriveKey(plainPassword.toCharArray(), salt, iterations)
        return HashedKioskPassword(
            hashBase64 = Base64.encode(derived),
            saltBase64 = Base64.encode(salt),
            iterations = iterations
        )
    }

    fun verifyPassword(
        plainPassword: String,
        expectedHashBase64: String,
        saltBase64: String,
        iterations: Int = DEFAULT_ITERATIONS
    ): Boolean {
        if (plainPassword.isBlank() || expectedHashBase64.isBlank() || saltBase64.isBlank()) return false
        return try {
            val salt = Base64.decode(saltBase64)
            val expectedBytes = Base64.decode(expectedHashBase64)
            val actualBytes = deriveKey(plainPassword.toCharArray(), salt, iterations.coerceIn(10_000, 500_000))
            MessageDigest.isEqual(expectedBytes, actualBytes)
        } catch (_: Exception) {
            false
        }
    }

    private fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, KEY_LENGTH_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
