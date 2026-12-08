package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.friendlyFirestoreMessage
import com.example.data.model.AttendancePhoto
import com.example.data.model.AttendanceRecord
import com.example.data.model.AttendanceStatus
import com.example.data.model.AuditLog
import com.example.data.model.CompanySettings
import com.example.data.model.Employee
import com.example.data.model.EmployeeSchedule
import com.example.data.model.FaceEnrollment
import com.example.data.model.KioskSecuritySettings
import com.example.data.model.RecognitionPerformanceMetrics
import com.example.data.model.UiState
import com.example.data.repository.AttendanceRepository
import com.example.domain.FaceRecognitionSelfTestReport
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AdminViewModel(
    private val repository: AttendanceRepository
) : ViewModel() {

    private fun <T> Flow<T>.toSafeUiState(errorFallback: String): StateFlow<UiState<T>> =
        this.map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                emit(UiState.Error(friendlyFirestoreMessage(firestoreError ?: error, errorFallback)))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = UiState.Loading
            )

    val employeesState: StateFlow<UiState<List<Employee>>> =
        repository.observeAllEmployees().toSafeUiState("Failed to load employees.")

    val attendanceState: StateFlow<UiState<List<AttendanceRecord>>> =
        repository.observeAllAttendance().toSafeUiState("Failed to load attendance.")

    val faceEnrollmentsState: StateFlow<UiState<List<FaceEnrollment>>> =
        repository.observeFaceEnrollments().toSafeUiState("Failed to load face enrollments.")

    val schedulesState: StateFlow<Map<String, EmployeeSchedule>> =
        repository.observeAllEmployeeSchedules()
            .map { list -> list.associateBy { it.employeeId } }
            .catch { error ->
                val fs = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                if (fs == null && error is CancellationException) throw error
                emit(emptyMap())
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val settingsState: StateFlow<CompanySettings> = repository.observeCompanySettings()
        .catch { error ->
            val fs = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
            if (fs == null && error is CancellationException) throw error
            emit(CompanySettings())
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, CompanySettings())

    val kioskSecurityState: StateFlow<KioskSecuritySettings> = repository.observeKioskSecuritySettings()
        .catch { error ->
            val fs = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
            if (fs == null && error is CancellationException) throw error
            emit(KioskSecuritySettings())
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, KioskSecuritySettings())

    val recognitionMetricsState: StateFlow<RecognitionPerformanceMetrics> = repository.observeRecognitionMetrics()
        .catch { error ->
            val fs = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
            if (fs == null && error is CancellationException) throw error
            emit(RecognitionPerformanceMetrics())
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, RecognitionPerformanceMetrics())

    val auditLogsState: StateFlow<UiState<List<AuditLog>>> =
        repository.observeAuditLogs().toSafeUiState("Failed to load audit logs.")

    val isOnline: StateFlow<Boolean> = repository.observeOnline()
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val pendingSyncCount: StateFlow<Int> = repository.observePendingQueueCount()
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _selfTestRunning = MutableStateFlow(false)
    val selfTestRunning: StateFlow<Boolean> = _selfTestRunning.asStateFlow()

    private val _selfTestReport = MutableStateFlow<FaceRecognitionSelfTestReport?>(null)
    val selfTestReport: StateFlow<FaceRecognitionSelfTestReport?> = _selfTestReport.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    fun generateNextEmployeeId(): String {
        val current = (employeesState.value as? UiState.Success)?.data ?: emptyList()
        return repository.generateNextEmployeeId(current)
    }

    fun createEmployee(
        employeeId: String,
        fullName: String,
        email: String,
        phone: String,
        designation: String,
        joiningDate: String,
        monthlySalary: Double?,
        profilePhotoBase64: String?,
        onSaved: (String) -> Unit
    ) {
        viewModelScope.launch {
            _busy.value = true
            val res = repository.createEmployee(
                employeeId = employeeId,
                fullName = fullName,
                email = email,
                phone = phone,
                designation = designation,
                joiningDate = joiningDate,
                monthlySalary = monthlySalary,
                profilePhotoBase64 = profilePhotoBase64
            )
            _busy.value = false
            res.fold(
                onSuccess = {
                    _messages.tryEmit("Employee $employeeId added successfully.")
                    onSaved(employeeId)
                },
                onFailure = { e ->
                    _messages.tryEmit(friendlyFirestoreMessage(e, e.message ?: "Failed to add employee."))
                }
            )
        }
    }

    fun updateEmployee(
        employeeId: String,
        fullName: String,
        email: String,
        phone: String,
        designation: String,
        joiningDate: String,
        monthlySalary: Double?,
        profilePhotoBase64: String?,
        onSaved: () -> Unit
    ) {
        viewModelScope.launch {
            _busy.value = true
            val res = repository.updateEmployee(
                employeeId = employeeId,
                fullName = fullName,
                email = email,
                phone = phone,
                designation = designation,
                joiningDate = joiningDate,
                monthlySalary = monthlySalary,
                profilePhotoBase64 = profilePhotoBase64
            )
            _busy.value = false
            res.fold(
                onSuccess = {
                    _messages.tryEmit("Employee details updated.")
                    onSaved()
                },
                onFailure = { e ->
                    _messages.tryEmit(friendlyFirestoreMessage(e, e.message ?: "Failed to update employee."))
                }
            )
        }
    }

    fun toggleEmployeeActive(employee: Employee) {
        viewModelScope.launch {
            _busy.value = true
            val targetActive = !employee.active
            val res = repository.setEmployeeStatus(
                employeeId = employee.employeeId,
                active = targetActive,
                reason = if (targetActive) "Admin reactivated ${employee.fullName}" else "Admin deactivated ${employee.fullName}"
            )
            _busy.value = false
            res.fold(
                onSuccess = {
                    _messages.tryEmit(
                        if (targetActive) "${employee.fullName} reactivated." else "${employee.fullName} deactivated."
                    )
                },
                onFailure = { e ->
                    _messages.tryEmit(friendlyFirestoreMessage(e, "Failed to update employee status."))
                }
            )
        }
    }

    fun resetStaffLogin(employee: Employee) {
        viewModelScope.launch {
            _busy.value = true
            val res = repository.resetStaffLoginBinding(employee.employeeId)
            _busy.value = false
            res.fold(
                onSuccess = {
                    _messages.tryEmit("Staff login reset. ${employee.fullName} can sign in again with Google.")
                },
                onFailure = { e ->
                    _messages.tryEmit(friendlyFirestoreMessage(e, "Failed to reset login."))
                }
            )
        }
    }

    fun saveFaceEnrollment(
        employee: Employee,
        referencePortraitBase64: String,
        localEmbedding: List<Double>,
        embeddingModelVersion: String,
        consentGiven: Boolean,
        onComplete: () -> Unit
    ) {
        viewModelScope.launch {
            _busy.value = true
            val res = repository.saveFaceEnrollment(
                employee = employee,
                referencePortraitBase64 = referencePortraitBase64,
                localEmbedding = localEmbedding,
                embeddingModelVersion = embeddingModelVersion,
                consentGiven = consentGiven
            )
            _busy.value = false
            res.fold(
                onSuccess = {
                    _messages.tryEmit("Local MobileFaceNet face enrolled & verified for ${employee.fullName}!")
                    onComplete()
                },
                onFailure = { e ->
                    _messages.tryEmit(friendlyFirestoreMessage(e, e.message ?: "Face enrollment failed."))
                }
            )
        }
    }

    fun setFaceEnrollmentEnabled(employee: Employee, enabled: Boolean) {
        viewModelScope.launch {
            _busy.value = true
            val res = repository.setFaceEnrollmentEnabled(
                employee = employee,
                enabled = enabled,
                reason = if (enabled) "Admin reactivated face enrollment" else "Admin disabled face enrollment"
            )
            _busy.value = false
            res.fold(
                onSuccess = {
                    _messages.tryEmit(
                        if (enabled) "Face enrollment reactivated for ${employee.fullName}."
                        else "Face enrollment disabled for ${employee.fullName}."
                    )
                },
                onFailure = { e ->
                    _messages.tryEmit(friendlyFirestoreMessage(e, e.message ?: "Failed to update face enrollment."))
                }
            )
        }
    }

    fun saveEmployeeSchedule(
        employee: Employee,
        schedule: EmployeeSchedule,
        previousSummary: String? = null
    ) {
        viewModelScope.launch {
            _busy.value = true
            val res = repository.saveEmployeeSchedule(employee, schedule, previousSummary)
            _busy.value = false
            res.fold(
                onSuccess = {
                    _messages.tryEmit("Working schedule saved for ${employee.fullName}.")
                },
                onFailure = { e ->
                    _messages.tryEmit(friendlyFirestoreMessage(e, e.message ?: "Failed to save schedule."))
                }
            )
        }
    }

    fun manualCorrectAttendance(
        employee: Employee,
        dateStr: String,
        checkInTime: String,
        checkInMillis: Long,
        checkOutTime: String?,
        checkOutMillis: Long,
        status: AttendanceStatus,
        reason: String,
        onDone: () -> Unit
    ) {
        viewModelScope.launch {
            _busy.value = true
            val res = repository.manualCorrectAttendance(
                employee = employee,
                dateStr = dateStr,
                checkInTime = checkInTime,
                checkInMillis = checkInMillis,
                checkOutTime = checkOutTime,
                checkOutMillis = checkOutMillis,
                status = status,
                reason = reason,
                settings = settingsState.value,
                employeeSchedule = schedulesState.value[employee.employeeId]
            )
            _busy.value = false
            res.fold(
                onSuccess = {
                    _messages.tryEmit("Attendance saved & audit log recorded.")
                    onDone()
                },
                onFailure = { e ->
                    _messages.tryEmit(friendlyFirestoreMessage(e, e.message ?: "Correction failed."))
                }
            )
        }
    }

    fun saveSettings(settings: CompanySettings) {
        viewModelScope.launch {
            _busy.value = true
            val res = repository.saveCompanySettings(settings, settingsState.value)
            _busy.value = false
            res.fold(
                onSuccess = { _messages.tryEmit("Company settings saved to Firebase.") },
                onFailure = { e ->
                    _messages.tryEmit(friendlyFirestoreMessage(e, e.message ?: "Failed to save settings."))
                }
            )
        }
    }

    fun updateKioskPassword(newPassword: String, isReset: Boolean = false, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _busy.value = true
            val res = repository.updateKioskPassword(newPassword, isReset)
            _busy.value = false
            res.fold(
                onSuccess = {
                    _messages.tryEmit(
                        if (isReset) "Kiosk password reset successfully." else "Kiosk password updated securely."
                    )
                    onSuccess()
                },
                onFailure = { e ->
                    _messages.tryEmit(friendlyFirestoreMessage(e, e.message ?: "Failed to update Kiosk password."))
                }
            )
        }
    }

    fun clearKioskPassword(onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _busy.value = true
            val res = repository.clearKioskPassword()
            _busy.value = false
            res.fold(
                onSuccess = {
                    _messages.tryEmit("Kiosk password cleared. Set a new password below.")
                    onSuccess()
                },
                onFailure = { e ->
                    _messages.tryEmit(friendlyFirestoreMessage(e, e.message ?: "Failed to reset Kiosk password."))
                }
            )
        }
    }

    suspend fun loadEvidencePhoto(photoId: String): AttendancePhoto? {
        return repository.getAttendancePhoto(photoId).getOrNull()
    }

    fun syncOfflineQueue() {
        viewModelScope.launch {
            val count = repository.syncPendingOfflineEvents(settingsState.value, schedulesState.value)
            if (count > 0) {
                _messages.tryEmit("Synced $count pending attendance record(s).")
            }
        }
    }

    /**
     * Admin-only controlled verification self-test against active authorized employees.
     * Never writes attendance records or exposes raw embedding vectors.
     */
    fun runFaceRecognitionSelfTest() {
        if (_selfTestRunning.value) return
        viewModelScope.launch {
            _selfTestRunning.value = true
            try {
                val service = repository.createFaceVerificationService()
                if (service == null) {
                    _messages.tryEmit("Local face verification engine is unavailable on this device.")
                    return@launch
                }
                val employees = (employeesState.value as? UiState.Success)?.data ?: emptyList()
                val enrollments = (faceEnrollmentsState.value as? UiState.Success)?.data ?: emptyList()
                val threshold = settingsState.value.faceMatchThreshold.toFloat()
                val report = service.runControlledSelfDiagnostics(
                    employees = employees,
                    enrollments = enrollments,
                    threshold = threshold
                )
                _selfTestReport.value = report
                _messages.tryEmit(report.summaryMessage)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.tryEmit("Self-test error: ${e.message ?: "Unable to verify local model."}")
            } finally {
                _selfTestRunning.value = false
            }
        }
    }
}

