package com.example

import com.example.data.model.FaceEnrollment
import com.example.domain.IndexedBiometricCandidate
import com.example.domain.LOCAL_EMBEDDING_DIM
import com.example.domain.LOCAL_EMBEDDING_MODEL_VERSION
import com.example.domain.LocalFaceMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class LocalFaceRecognitionUnitTest {

    private fun makeUnitVector(seedAngle: Double): FloatArray {
        val raw = FloatArray(LOCAL_EMBEDDING_DIM) { i ->
            sin(seedAngle * (i + 1) * 0.13 + i * 0.07).toFloat() +
                cos(seedAngle * (i + 3) * 0.09).toFloat()
        }
        return LocalFaceMatcher.l2Normalize(raw)
    }

    private fun perturbVector(base: FloatArray, noiseWeight: Float, seed: Double): FloatArray {
        val noise = makeUnitVector(seed)
        val combined = FloatArray(base.size) { i -> base[i] + noise[i] * noiseWeight }
        return LocalFaceMatcher.l2Normalize(combined)
    }

    @Test
    fun l2NormalizeAndValidation_handlesValidAndDegenerateVectors() {
        val valid = makeUnitVector(1.0)
        assertTrue(LocalFaceMatcher.isValidEmbedding(valid))
        assertEquals(1.0f, LocalFaceMatcher.cosineSimilarity(valid, valid), 0.0001f)
        assertEquals(0.0f, LocalFaceMatcher.euclideanDistance(valid, valid), 0.0001f)

        assertFalse(LocalFaceMatcher.isValidEmbedding(FloatArray(128) { 0.1f }))
        assertFalse(LocalFaceMatcher.isValidEmbedding(FloatArray(LOCAL_EMBEDDING_DIM) { 0f }))
        val nanVec = valid.copyOf().apply { this[10] = Float.NaN }
        assertFalse(LocalFaceMatcher.isValidEmbedding(nanVec))
    }

    @Test
    fun matchAgainstCandidates_identifiesCorrectEnrolledEmployeeLocally() {
        val emp1Vec = makeUnitVector(1.2)
        val emp2Vec = makeUnitVector(4.7)
        val emp3Vec = makeUnitVector(8.3)

        val candidates = listOf(
            IndexedBiometricCandidate("EMP001", "Ramesh Kumar", "ramesh@example.com", 1L, LOCAL_EMBEDDING_MODEL_VERSION, emp1Vec),
            IndexedBiometricCandidate("EMP002", "Suresh Meena", "suresh@example.com", 1L, LOCAL_EMBEDDING_MODEL_VERSION, emp2Vec),
            IndexedBiometricCandidate("EMP003", "Jayant Sharma", "jayant@example.com", 1L, LOCAL_EMBEDDING_MODEL_VERSION, emp3Vec)
        )

        // Slight live camera pose/lighting perturbation of EMP003
        val liveJayant = perturbVector(emp3Vec, noiseWeight = 0.25f, seed = 99.0)
        val result = LocalFaceMatcher.matchAgainstCandidates(liveJayant, candidates)

        assertTrue(result.matched)
        assertEquals("EMP003", result.matchedEmployeeId)
        assertEquals("Jayant Sharma", result.matchedEmployeeName)
        assertTrue(result.bestScore >= LocalFaceMatcher.MATCH_COSINE_THRESHOLD)
    }

    @Test
    fun matchAgainstCandidates_rejectsUnregisteredFace() {
        val candidates = listOf(
            IndexedBiometricCandidate("EMP001", "Ramesh Kumar", "ramesh@example.com", 1L, LOCAL_EMBEDDING_MODEL_VERSION, makeUnitVector(1.2)),
            IndexedBiometricCandidate("EMP002", "Suresh Meena", "suresh@example.com", 1L, LOCAL_EMBEDDING_MODEL_VERSION, makeUnitVector(5.5))
        )

        val stranger = makeUnitVector(21.4)
        val result = LocalFaceMatcher.matchAgainstCandidates(stranger, candidates)

        assertFalse(result.matched)
        assertNull(result.matchedEmployeeId)
    }

    @Test
    fun matchAgainstCandidates_rejectsAmbiguousRunnerUpWithinMargin() {
        val base = makeUnitVector(2.5)
        val twinA = perturbVector(base, noiseWeight = 0.05f, seed = 10.0)
        val twinB = perturbVector(base, noiseWeight = 0.06f, seed = 20.0)
        val candidates = listOf(
            IndexedBiometricCandidate("EMP001", "Person A", "a@example.com", 1L, LOCAL_EMBEDDING_MODEL_VERSION, twinA),
            IndexedBiometricCandidate("EMP002", "Person B", "b@example.com", 1L, LOCAL_EMBEDDING_MODEL_VERSION, twinB)
        )

        val result = LocalFaceMatcher.matchAgainstCandidates(base, candidates)
        assertFalse(result.matched)
        assertNull(result.matchedEmployeeId)
        assertTrue(result.reason.contains("ambiguous", ignoreCase = true))
    }

    @Test
    fun legacyEnrollmentWithoutLocalEmbedding_isFlaggedForSafeReEnrollment() {
        val legacy = FaceEnrollment(
            employeeId = "EMP001",
            employeeName = "Ramesh Kumar",
            referencePortraitBase64 = "A".repeat(120),
            localEmbedding = emptyList(),
            embeddingModelVersion = "",
            consentGiven = true,
            enrollmentStatus = "ENROLLED_ACTIVE"
        )
        assertFalse(legacy.hasCompatibleLocalEmbedding)
        assertFalse(legacy.isReadyForLocalRecognition)
        assertTrue(legacy.needsLocalReEnrollment)

        val migrated = legacy.copy(
            localEmbedding = makeUnitVector(3.1).map { it.toDouble() },
            embeddingModelVersion = LOCAL_EMBEDDING_MODEL_VERSION
        )
        assertTrue(migrated.hasCompatibleLocalEmbedding)
        assertTrue(migrated.isReadyForLocalRecognition)
        assertFalse(migrated.needsLocalReEnrollment)
    }

    @Test
    fun enrollmentTtaAveraging_producesUnitNormalizedEmbedding() {
        val v1 = makeUnitVector(3.0)
        val v2 = perturbVector(v1, noiseWeight = 0.15f, seed = 7.0)
        val avg = LocalFaceMatcher.averageAndNormalize(v1, v2)
        assertTrue(LocalFaceMatcher.isValidEmbedding(avg))
        assertTrue(LocalFaceMatcher.isUnitNormalized(avg))
        assertTrue(LocalFaceMatcher.cosineSimilarity(avg, v1) > 0.95f)
        assertTrue(LocalFaceMatcher.cosineSimilarity(avg, v2) > 0.95f)
    }

    @Test
    fun eyeRollMath_handlesMlKitReversedEyeXOrderWithout180Flip() {
        // In ML Kit, subject's LEFT_EYE has larger screen X than RIGHT_EYE on a frontal portrait
        val mlKitLeftEyeX = 320f
        val mlKitLeftEyeY = 200f
        val mlKitRightEyeX = 200f
        val mlKitRightEyeY = 200f

        val rollLevel = com.example.domain.FacePreprocessingMath.computeEyeRollDegrees(
            eyeAX = mlKitLeftEyeX,
            eyeAY = mlKitLeftEyeY,
            eyeBX = mlKitRightEyeX,
            eyeBY = mlKitRightEyeY,
            fallbackHeadEulerZ = 0f
        )
        // Must be ~0 deg, NEVER 180 deg!
        assertEquals(0f, rollLevel, 0.01f)

        // Slight head tilt (~10 degrees) with ML Kit eye order
        val rollTilted = com.example.domain.FacePreprocessingMath.computeEyeRollDegrees(
            eyeAX = 320f,
            eyeAY = 221.16f,
            eyeBX = 200f,
            eyeBY = 200f,
            fallbackHeadEulerZ = 0f
        )
        assertEquals(10.0f, rollTilted, 0.25f)

        // Missing landmarks fall back cleanly to -headEulerAngleZ
        val fallbackRoll = com.example.domain.FacePreprocessingMath.computeEyeRollDegrees(
            eyeAX = null,
            eyeAY = null,
            eyeBX = null,
            eyeBY = null,
            fallbackHeadEulerZ = 8.5f
        )
        assertEquals(-8.5f, fallbackRoll, 0.01f)
    }

    @Test
    fun cropTransformAndEmbeddingChecksum_areDeterministicAndDetectChanges() {
        val transform = com.example.domain.FacePreprocessingMath.computeCropTransform(
            boxLeft = 100f,
            boxTop = 120f,
            boxRight = 300f,
            boxBottom = 360f,
            rollDegrees = 0f,
            targetSize = 112
        )
        assertEquals(200f, transform.centerX, 0.01f)
        assertEquals(235.2f, transform.centerY, 0.1f)
        assertTrue(transform.cropSide >= 240f)
        assertEquals(112f / transform.cropSide, transform.scale, 0.0001f)

        val v1 = makeUnitVector(1.5)
        val v2 = perturbVector(v1, noiseWeight = 0.08f, seed = 42.0)
        val c1 = com.example.domain.FacePreprocessingMath.computeEmbeddingChecksum(LOCAL_EMBEDDING_MODEL_VERSION, v1.map { it.toDouble() })
        val c1Repeat = com.example.domain.FacePreprocessingMath.computeEmbeddingChecksum(LOCAL_EMBEDDING_MODEL_VERSION, v1.map { it.toDouble() })
        val c2 = com.example.domain.FacePreprocessingMath.computeEmbeddingChecksum(LOCAL_EMBEDDING_MODEL_VERSION, v2.map { it.toDouble() })
        assertEquals(c1, c1Repeat)
        assertTrue(c1 != c2)
    }

    @Test
    fun thresholdCalibration_clampsSafelyAndAppliesCustomThreshold() {
        assertEquals(0.62f, LocalFaceMatcher.MATCH_COSINE_THRESHOLD, 0.0001f)
        assertEquals(0.55f, LocalFaceMatcher.sanitizeThreshold(0.20f), 0.0001f)
        assertEquals(0.80f, LocalFaceMatcher.sanitizeThreshold(0.99f), 0.0001f)
        assertEquals(0.62f, LocalFaceMatcher.sanitizeThreshold(Float.NaN), 0.0001f)

        val empVec = makeUnitVector(5.0)
        val candidates = listOf(
            IndexedBiometricCandidate("EMP001", "Jayant Kumar", "jayant@example.com", 1L, LOCAL_EMBEDDING_MODEL_VERSION, empVec)
        )
        // Moderate perturbation scoring between ~0.64 and ~0.78
        val liveMod = perturbVector(empVec, noiseWeight = 0.85f, seed = 33.0)
        val sim = LocalFaceMatcher.cosineSimilarity(liveMod, empVec)
        assertTrue("Expected moderate similarity ($sim) in [0.60, 0.85]", sim in 0.60f..0.85f)

        val passWithCalibrated = LocalFaceMatcher.matchAgainstCandidates(liveMod, candidates, threshold = 0.58f)
        assertTrue(passWithCalibrated.matched)
        assertEquals("EMP001", passWithCalibrated.matchedEmployeeId)

        val failWithStrict = LocalFaceMatcher.matchAgainstCandidates(liveMod, candidates, threshold = 0.80f)
        assertFalse(failWithStrict.matched)
    }

    @Test
    fun matchBurstAgainstCandidates_denoisesNoisyFramesAndRecoversFromOneBlurredFrame() {
        val emp1Vec = makeUnitVector(1.2)
        val emp2Vec = makeUnitVector(4.7)
        val emp3Vec = makeUnitVector(8.3)
        val candidates = listOf(
            IndexedBiometricCandidate("EMP001", "Ramesh Kumar", "ramesh@example.com", 1L, LOCAL_EMBEDDING_MODEL_VERSION, emp1Vec),
            IndexedBiometricCandidate("EMP002", "Suresh Meena", "suresh@example.com", 1L, LOCAL_EMBEDDING_MODEL_VERSION, emp2Vec),
            IndexedBiometricCandidate("EMP003", "Jayant Sharma", "jayant@example.com", 1L, LOCAL_EMBEDDING_MODEL_VERSION, emp3Vec)
        )

        // 1. Three mildly noisy night-time frames of EMP002 average cleanly to a strong match
        val f1 = perturbVector(emp2Vec, noiseWeight = 0.55f, seed = 101.0)
        val f2 = perturbVector(emp2Vec, noiseWeight = 0.55f, seed = 202.0)
        val f3 = perturbVector(emp2Vec, noiseWeight = 0.55f, seed = 303.0)
        val (avgMatch, avgVec) = LocalFaceMatcher.matchBurstAgainstCandidates(listOf(f1, f2, f3), candidates)
        assertTrue(avgMatch.matched)
        assertEquals("EMP002", avgMatch.matchedEmployeeId)
        assertTrue(avgVec != null && LocalFaceMatcher.isUnitNormalized(avgVec))

        // 2. Two crisp frames of EMP001 + one completely corrupted/blurred frame still matches via >=2 consensus
        val crispA = perturbVector(emp1Vec, noiseWeight = 0.25f, seed = 11.0)
        val crispB = perturbVector(emp1Vec, noiseWeight = 0.28f, seed = 12.0)
        val corruptedBlink = makeUnitVector(77.7)
        val (consensusMatch, _) = LocalFaceMatcher.matchBurstAgainstCandidates(
            listOf(crispA, corruptedBlink, crispB),
            candidates
        )
        assertTrue(consensusMatch.matched)
        assertEquals("EMP001", consensusMatch.matchedEmployeeId)

        // 3. Three frames of an unregistered stranger must STILL be strictly rejected
        val stranger1 = makeUnitVector(51.1)
        val stranger2 = perturbVector(stranger1, noiseWeight = 0.12f, seed = 52.2)
        val stranger3 = perturbVector(stranger1, noiseWeight = 0.12f, seed = 53.3)
        val (strangerMatch, _) = LocalFaceMatcher.matchBurstAgainstCandidates(
            listOf(stranger1, stranger2, stranger3),
            candidates
        )
        assertFalse(strangerMatch.matched)
        assertNull(strangerMatch.matchedEmployeeId)
    }
}


