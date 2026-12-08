package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.data.model.AuditLog
import com.example.data.model.CompanySettings
import com.example.data.model.Employee
import com.example.data.model.FaceEnrollment
import com.example.data.model.KioskSecuritySettings
import com.example.data.model.RecognitionPerformanceMetrics
import com.example.data.model.UiState
import com.example.domain.EmployeeSelfTestEntry
import com.example.domain.FaceRecognitionSelfTestReport
import com.example.domain.LOCAL_EMBEDDING_DIM
import com.example.domain.LOCAL_EMBEDDING_MODEL_VERSION
import com.example.ui.screens.AdminSettingsTab
import com.example.ui.screens.EmployeeProfileScreen
import com.example.ui.theme.JaipurArtJewellersTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AdminSettingsAndRegressionRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun adminSettingsTab_rendersAllFiveSectionsAndSelfTestWithoutCrash() {
        val sampleEmployee = Employee(
            employeeId = "EMP001",
            fullName = "Jayant Kumar",
            email = "jayant@example.com",
            phone = "9876543210",
            designation = "Manager",
            joiningDate = "2026-01-01",
            faceEnrolled = true
        )
        val sampleEnrollment = FaceEnrollment(
            employeeId = "EMP001",
            employeeName = "Jayant Kumar",
            referencePortraitBase64 = "a".repeat(120),
            localEmbedding = List(LOCAL_EMBEDDING_DIM) { 0.05 },
            embeddingModelVersion = LOCAL_EMBEDDING_MODEL_VERSION,
            consentGiven = true,
            enrollmentStatus = "ENROLLED_ACTIVE",
            enrolledBy = "jaipurartjewels@gmail.com"
        )
        val sampleAudit = AuditLog(
            adminUid = "uid_admin",
            adminEmail = "jaipurartjewels@gmail.com",
            action = "FACE_ENROLLED",
            employeeId = "EMP001",
            reason = "Enrolled employee"
        )
        val sampleReport = FaceRecognitionSelfTestReport(
            engineLabel = "MobileFaceNet-192 (LiteRT CPU)",
            thresholdUsed = 0.62f,
            totalActiveEnrolled = 1,
            passedCount = 1,
            needsReEnrollCount = 0,
            highestCrossEmployeeSimilarity = null,
            crossSeparationPassed = true,
            totalDurationMs = 188L,
            entries = listOf(
                EmployeeSelfTestEntry(
                    employeeId = "EMP001",
                    employeeName = "Jayant Kumar",
                    embeddingDimensions = 192,
                    embeddingValid = true,
                    embeddingNormalized = true,
                    selfMatchScore = 0.994f,
                    selfMatchPassed = true,
                    detectionMs = 24L,
                    alignmentMs = 5L,
                    preprocessingMs = 6L,
                    inferenceMs = 148L,
                    detail = "PASS — Pipeline self-match 0.994 >= 0.62"
                )
            ),
            summaryMessage = "All 1 active enrolled employee(s) passed local recognition self-test."
        )
        var selfTestClicked = false

        composeRule.setContent {
            JaipurArtJewellersTheme {
                AdminSettingsTab(
                    settings = CompanySettings(),
                    kioskSecurity = KioskSecuritySettings(),
                    recognitionMetrics = RecognitionPerformanceMetrics(
                        faceDetectionMs = 22L,
                        faceAlignmentMs = 5L,
                        facePreprocessingMs = 7L,
                        embeddingInferenceMs = 152L,
                        descriptorGenerationMs = 164L,
                        referenceLookupMs = 1L,
                        faceMatchingMs = 2L,
                        totalVerificationMs = 240L,
                        averageVerificationMs = 240L,
                        totalVerifiedScans = 1L,
                        cachedIndexSize = 1,
                        cacheHit = true,
                        lastModelUsed = "MobileFaceNet-192 (LiteRT CPU)",
                        embeddingDimensions = 192,
                        embeddingValid = true,
                        embeddingNormalized = true,
                        lastSimilarityScore = 0.86,
                        lastMatchingThreshold = 0.62,
                        lastMatchSucceeded = true
                    ),
                    employeesState = UiState.Success(listOf(sampleEmployee)),
                    faceEnrollmentsState = UiState.Success(listOf(sampleEnrollment)),
                    auditLogsState = UiState.Success(listOf(sampleAudit)),
                    isBusy = false,
                    selfTestRunning = false,
                    selfTestReport = sampleReport,
                    onSaveSettings = {},
                    onUpdateKioskPassword = { _, _, _ -> },
                    onClearKioskPassword = {},
                    onEnrollFace = {},
                    onOpenEmployee = {},
                    onRunFaceSelfTest = { selfTestClicked = true }
                )
            }
        }

        // Section 1: Company Rules (previously crashed on FlowRow)
        composeRule.onNodeWithText("Settings & Security").assertIsDisplayed()
        composeRule.onNodeWithText("Default Weekly Holidays").performScrollTo().assertIsDisplayed()

        // Section 2: Voice & Greetings + Voice Quality Diagnostics
        composeRule.onNodeWithTag("settings_section_voice").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Smart Voice Greeting System").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("voice_pitch_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("admin_voice_diagnostics_card").performScrollTo().assertIsDisplayed()

        // Section 3: Security (Kiosk Password Management)
        composeRule.onNodeWithTag("settings_section_security").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Kiosk Password Management").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("update_kiosk_password_button").performScrollTo().assertIsDisplayed()

        // Section 4: Face Diagnostics + Self-Test Tool
        composeRule.onNodeWithTag("settings_section_diagnostics").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("admin_recognition_performance_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("admin_test_face_recognition_button").performScrollTo().performClick()
        assertTrue(selfTestClicked)
        composeRule.onNodeWithText("Local AI Enrollment Diagnostics").performScrollTo().assertIsDisplayed()

        // Section 5: Audit Logs
        composeRule.onNodeWithTag("settings_section_audit").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Immutable Admin Audit Trail (1)").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun adminSettingsTab_handlesLoadingAndErrorStatesGracefully() {
        composeRule.setContent {
            JaipurArtJewellersTheme {
                AdminSettingsTab(
                    settings = CompanySettings(),
                    kioskSecurity = KioskSecuritySettings(),
                    recognitionMetrics = RecognitionPerformanceMetrics(),
                    employeesState = UiState.Error("Offline: employees unavailable"),
                    faceEnrollmentsState = UiState.Loading,
                    auditLogsState = UiState.Error("Audit logs temporarily unreachable"),
                    isBusy = false,
                    onSaveSettings = {},
                    onUpdateKioskPassword = { _, _, _ -> },
                    onClearKioskPassword = {},
                    onEnrollFace = {},
                    onOpenEmployee = {}
                )
            }
        }

        composeRule.onNodeWithTag("settings_section_diagnostics").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Offline: employees unavailable").assertIsDisplayed()

        composeRule.onNodeWithTag("settings_section_audit").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Audit logs temporarily unreachable").assertIsDisplayed()
    }

    @Test
    fun employeeProfileScheduleTab_rendersWeeklyOffChipsWithoutFlowRowCrash() {
        val sampleEmployee = Employee(
            employeeId = "EMP001",
            fullName = "Jayant Kumar",
            email = "jayant@example.com",
            phone = "9876543210",
            designation = "Manager",
            joiningDate = "2026-01-01",
            faceEnrolled = true
        )

        composeRule.setContent {
            JaipurArtJewellersTheme {
                EmployeeProfileScreen(
                    employee = sampleEmployee,
                    employeeSchedule = null,
                    faceEnrollment = null,
                    allRecords = emptyList(),
                    settings = CompanySettings(),
                    isBusy = false,
                    onBack = {},
                    onEdit = {},
                    onEnrollFace = {},
                    onToggleFaceEnrollment = {},
                    onSaveSchedule = { _, _ -> },
                    onResetLogin = {},
                    onToggleActive = {},
                    onLoadPhoto = { null },
                    onManualCorrect = { _, _, _, _, _, _, _, _, _ -> }
                )
            }
        }

        composeRule.onNodeWithText("Working Schedule").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Default Shift Timings (24h HH:mm)").performScrollTo().assertIsDisplayed()
    }
}
