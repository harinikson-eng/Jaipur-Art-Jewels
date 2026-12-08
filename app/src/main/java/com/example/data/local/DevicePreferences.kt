package com.example.data.local

import android.content.Context
import android.os.Build
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.jajDataStore by preferencesDataStore(name = "jaj_attendance_prefs")

data class KioskRateLimitState(
    val failedAttempts: Int = 0,
    val lockoutUntilMillis: Long = 0L
) {
    fun remainingLockoutSeconds(nowMillis: Long = System.currentTimeMillis()): Long =
        if (lockoutUntilMillis > nowMillis) ((lockoutUntilMillis - nowMillis) + 999L) / 1000L else 0L
}

class DevicePreferences(private val context: Context) {

    private val keyDeviceId = stringPreferencesKey("device_id")
    private val keyKioskLocked = booleanPreferencesKey("kiosk_locked")
    private val keyFailedExitAttempts = intPreferencesKey("kiosk_failed_exit_attempts")
    private val keyExitLockoutUntil = longPreferencesKey("kiosk_exit_lockout_until")

    companion object {
        const val MAX_FAILED_ATTEMPTS = 5
        const val LOCKOUT_DURATION_MS = 60_000L
    }

    val kioskLockedFlow: Flow<Boolean> = context.jajDataStore.data.map { prefs ->
        prefs[keyKioskLocked] ?: false
    }

    val kioskRateLimitFlow: Flow<KioskRateLimitState> = context.jajDataStore.data.map { prefs ->
        KioskRateLimitState(
            failedAttempts = prefs[keyFailedExitAttempts] ?: 0,
            lockoutUntilMillis = prefs[keyExitLockoutUntil] ?: 0L
        )
    }

    suspend fun getOrCreateDeviceId(): String {
        val existing = context.jajDataStore.data.first()[keyDeviceId]
        if (!existing.isNullOrBlank()) return existing
        val modelTag = (Build.MODEL ?: "ANDROID")
            .replace(Regex("[^A-Za-z0-9]"), "")
            .take(10)
            .uppercase()
        val generated = "JAJ-${modelTag}-${UUID.randomUUID().toString().take(6).uppercase()}"
        context.jajDataStore.edit { it[keyDeviceId] = generated }
        return generated
    }

    suspend fun setKioskLocked(locked: Boolean) {
        context.jajDataStore.edit { it[keyKioskLocked] = locked }
    }

    suspend fun recordFailedKioskExitAttempt(nowMillis: Long = System.currentTimeMillis()): KioskRateLimitState {
        var updated = KioskRateLimitState()
        context.jajDataStore.edit { prefs ->
            val currentUntil = prefs[keyExitLockoutUntil] ?: 0L
            val prevAttempts = if (currentUntil > 0L && nowMillis >= currentUntil) 0 else (prefs[keyFailedExitAttempts] ?: 0)
            val nextAttempts = prevAttempts + 1
            val nextUntil = if (nextAttempts >= MAX_FAILED_ATTEMPTS) nowMillis + LOCKOUT_DURATION_MS else 0L
            prefs[keyFailedExitAttempts] = nextAttempts
            prefs[keyExitLockoutUntil] = nextUntil
            updated = KioskRateLimitState(nextAttempts, nextUntil)
        }
        return updated
    }

    suspend fun clearKioskExitRateLimit() {
        context.jajDataStore.edit { prefs ->
            prefs[keyFailedExitAttempts] = 0
            prefs[keyExitLockoutUntil] = 0L
        }
    }
}
