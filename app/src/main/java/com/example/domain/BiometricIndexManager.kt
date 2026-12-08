package com.example.domain

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import com.example.data.model.Employee
import com.example.data.model.FaceEnrollment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val INDEX_TAG = "BiometricIndex"
private const val KEYSTORE_ALIAS = "jaj_kiosk_biometric_cache_v2"
private const val CACHE_FILENAME = "biometric_embeddings_v2.enc"
private const val LEGACY_CACHE_FILENAME = "biometric_index.enc"

/**
 * In-memory MobileFaceNet 192-d biometric embedding entry for sub-millisecond local matching.
 * Carries zero raw bitmaps — only the compact L2-normalized float vector & non-sensitive roster identity.
 */
data class IndexedBiometricCandidate(
    val employeeId: String,
    val employeeName: String,
    val employeeEmail: String,
    val versionToken: Long,
    val embeddingModelVersion: String,
    val embedding: FloatArray
)

data class BiometricIndexSyncSummary(
    val activeLocalReadyCount: Int,
    val legacyIncompatibleCount: Int,
    val changed: Boolean = false
)

/**
 * Versioned, AES-256-GCM encrypted local biometric embedding index for the Office Kiosk.
 *
 * - Stores ONLY active employees whose `face_enrollments` record contains a valid 192-d MobileFaceNet
 *   embedding (`embeddingModelVersion == "mobilefacenet_v1_192"`).
 * - Never pretends legacy portrait-only enrollments are compatible; tracks `legacyIncompatibleCount`
 *   so Admin and Kiosk can surface clear re-enrollment prompts.
 * - Uses a deterministic 64-bit FNV-1a embedding checksum in `versionToken` so re-enrollments
 *   ALWAYS replace stale cached vectors immediately.
 * - Persists encrypted at rest via Android Keystore AES-256-GCM for instant cold-start and offline
 *   attendance capability, and wipes both memory and disk cache on Kiosk sign-out.
 */
class BiometricIndexManager(private val context: Context) {

    private val cacheMutex = Mutex()
    private val entries = ConcurrentHashMap<String, IndexedBiometricCandidate>()

    @Volatile
    var legacyIncompatibleCount: Int = 0
        private set

    val size: Int get() = entries.size

    fun snapshotCandidates(): List<IndexedBiometricCandidate> = entries.values.toList()

    fun getCandidate(employeeId: String): IndexedBiometricCandidate? = entries[employeeId]

    /**
     * Diff-syncs the local index against live Firestore roster & enrollment snapshots.
     * Evicts inactive, disabled, revoked, or legacy-incompatible entries immediately.
     */
    suspend fun syncFromRoster(
        employees: List<Employee>,
        enrollments: List<FaceEnrollment>
    ): BiometricIndexSyncSummary = withContext(Dispatchers.Default) {
        cacheMutex.withLock {
            val activeEmployeeById = employees.filter { it.active }.associateBy { it.employeeId }
            val readyEnrollments = enrollments.filter { fe ->
                fe.employeeId in activeEmployeeById && fe.isReadyForLocalRecognition
            }
            val legacyCount = enrollments.count { fe ->
                fe.employeeId in activeEmployeeById && fe.needsLocalReEnrollment
            }
            legacyIncompatibleCount = legacyCount

            val validIds = readyEnrollments.map { it.employeeId }.toSet()
            val staleIds = entries.keys.filter { it !in validIds }
            staleIds.forEach { entries.remove(it) }

            var changed = staleIds.isNotEmpty()
            for (fe in readyEnrollments) {
                val emp = activeEmployeeById[fe.employeeId] ?: continue
                val checksum = FacePreprocessingMath.computeEmbeddingChecksum(
                    modelVersion = fe.embeddingModelVersion,
                    embedding = fe.localEmbedding
                )
                val ts = fe.updatedAt?.toDate()?.time ?: fe.enrolledAt?.toDate()?.time ?: 0L
                val version = checksum xor ts
                val existing = entries[fe.employeeId]
                if (existing != null &&
                    existing.versionToken == version &&
                    existing.employeeName == emp.fullName &&
                    existing.employeeEmail == emp.email &&
                    existing.embeddingModelVersion == fe.embeddingModelVersion
                ) {
                    continue
                }
                val rawVec = FloatArray(fe.localEmbedding.size) { idx -> fe.localEmbedding[idx].toFloat() }
                val normalized = LocalFaceMatcher.l2Normalize(rawVec)
                if (!LocalFaceMatcher.isValidEmbedding(normalized)) continue

                entries[fe.employeeId] = IndexedBiometricCandidate(
                    employeeId = fe.employeeId,
                    employeeName = emp.fullName,
                    employeeEmail = emp.email,
                    versionToken = version,
                    embeddingModelVersion = fe.embeddingModelVersion,
                    embedding = normalized
                )
                changed = true
            }

            if (changed) {
                persistEncryptedIndex(entries.values.toList())
            }
            BiometricIndexSyncSummary(
                activeLocalReadyCount = entries.size,
                legacyIncompatibleCount = legacyCount,
                changed = changed
            )
        }
    }

    /**
     * Hydrates the encrypted 192-d embedding index from disk at Kiosk startup for instant offline readiness.
     */
    suspend fun warmupFromEncryptedCache(): Int = withContext(Dispatchers.IO) {
        cacheMutex.withLock {
            if (entries.isNotEmpty()) return@withLock entries.size
            try {
                // Remove old v1 portrait cache file if present from pre-migration builds
                val legacyFile = File(context.filesDir, LEGACY_CACHE_FILENAME)
                if (legacyFile.exists()) {
                    legacyFile.delete()
                }
                val file = File(context.filesDir, CACHE_FILENAME)
                if (!file.exists()) return@withLock 0
                val decrypted = decryptBytes(file.readBytes()) ?: return@withLock 0
                val root = JSONArray(String(decrypted, Charsets.UTF_8))
                for (i in 0 until root.length()) {
                    val obj = root.getJSONObject(i)
                    val empId = obj.optString("employeeId")
                    val empName = obj.optString("employeeName")
                    val empEmail = obj.optString("employeeEmail")
                    val version = obj.optLong("version", 0L)
                    val modelVer = obj.optString("modelVersion")
                    val vecJson = obj.optJSONArray("embedding") ?: continue
                    if (empId.isBlank() || modelVer != LOCAL_EMBEDDING_MODEL_VERSION || vecJson.length() != LOCAL_EMBEDDING_DIM) {
                        continue
                    }
                    val vec = FloatArray(LOCAL_EMBEDDING_DIM) { k -> vecJson.optDouble(k, 0.0).toFloat() }
                    val normalized = LocalFaceMatcher.l2Normalize(vec)
                    if (!LocalFaceMatcher.isValidEmbedding(normalized)) continue
                    entries[empId] = IndexedBiometricCandidate(
                        employeeId = empId,
                        employeeName = empName,
                        employeeEmail = empEmail,
                        versionToken = version,
                        embeddingModelVersion = modelVer,
                        embedding = normalized
                    )
                }
            } catch (e: Exception) {
                Log.w(INDEX_TAG, "Skipping encrypted biometric cache warmup: ${e.message}")
            }
            entries.size
        }
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        cacheMutex.withLock {
            entries.clear()
            legacyIncompatibleCount = 0
            try {
                File(context.filesDir, CACHE_FILENAME).delete()
                File(context.filesDir, LEGACY_CACHE_FILENAME).delete()
            } catch (_: Exception) {
            }
        }
    }

    private fun persistEncryptedIndex(candidates: List<IndexedBiometricCandidate>) {
        try {
            val arr = JSONArray()
            for (c in candidates) {
                val vecArr = JSONArray()
                for (v in c.embedding) vecArr.put(v.toDouble())
                arr.put(
                    JSONObject().apply {
                        put("employeeId", c.employeeId)
                        put("employeeName", c.employeeName)
                        put("employeeEmail", c.employeeEmail)
                        put("version", c.versionToken)
                        put("modelVersion", c.embeddingModelVersion)
                        put("embedding", vecArr)
                    }
                )
            }
            val encrypted = encryptBytes(arr.toString().toByteArray(Charsets.UTF_8)) ?: return
            File(context.filesDir, CACHE_FILENAME).writeBytes(encrypted)
        } catch (e: Exception) {
            Log.w(INDEX_TAG, "Unable to persist encrypted biometric embedding index: ${e.message}")
        }
    }

    private fun getOrCreateKey(): SecretKey? {
        return try {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val existing = ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey
            if (existing != null) return existing
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            val spec = KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            generator.init(spec)
            generator.generateKey()
        } catch (e: Exception) {
            Log.w(INDEX_TAG, "AndroidKeyStore unavailable for cache encryption: ${e.message}")
            null
        }
    }

    private fun encryptBytes(plain: ByteArray): ByteArray? {
        val key = getOrCreateKey() ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val cipherText = cipher.doFinal(plain)
        return ByteArray(1 + iv.size + cipherText.size).apply {
            this[0] = iv.size.toByte()
            System.arraycopy(iv, 0, this, 1, iv.size)
            System.arraycopy(cipherText, 0, this, 1 + iv.size, cipherText.size)
        }
    }

    private fun decryptBytes(blob: ByteArray): ByteArray? {
        if (blob.size < 16) return null
        val key = getOrCreateKey() ?: return null
        val ivLen = blob[0].toInt() and 0xFF
        if (ivLen <= 0 || blob.size <= 1 + ivLen) return null
        val iv = blob.copyOfRange(1, 1 + ivLen)
        val cipherText = blob.copyOfRange(1 + ivLen, blob.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return cipher.doFinal(cipherText)
    }
}

/**
 * Pure cosine/L2 vector helpers retained for backward compatibility with existing unit tests.
 */
object BiometricDescriptorMath {
    fun l2Normalize(raw: FloatArray): FloatArray = LocalFaceMatcher.l2Normalize(raw)
    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float = LocalFaceMatcher.cosineSimilarity(a, b)
}
