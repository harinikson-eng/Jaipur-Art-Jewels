package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.friendlyFirestoreMessage
import com.example.data.model.AttendancePhoto
import com.example.data.model.AttendanceRecord
import com.example.data.model.CompanySettings
import com.example.data.model.Employee
import com.example.data.model.EmployeeSchedule
import com.example.data.model.UiState
import com.example.data.repository.AttendanceRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class StaffViewModel(
    staffEmail: String,
    private val repository: AttendanceRepository
) : ViewModel() {

    val profileState: StateFlow<UiState<Employee?>> = repository.observeStaffProfileByEmail(staffEmail)
        .map<Employee?, UiState<Employee?>> { UiState.Success(it) }
        .catch { error ->
            val fs = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
            if (fs == null && error is CancellationException) throw error
            emit(UiState.Error(friendlyFirestoreMessage(fs ?: error, "Failed to load profile.")))
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, UiState.Loading)

    val attendanceState: StateFlow<UiState<List<AttendanceRecord>>> =
        repository.observeStaffAttendance(staffEmail)
            .map<List<AttendanceRecord>, UiState<List<AttendanceRecord>>> { UiState.Success(it) }
            .catch { error ->
                val fs = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                if (fs == null && error is CancellationException) throw error
                emit(UiState.Error(friendlyFirestoreMessage(fs ?: error, "Failed to load attendance.")))
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, UiState.Loading)

    val scheduleState: StateFlow<EmployeeSchedule?> =
        repository.observeStaffSchedule(staffEmail)
            .catch { error ->
                val fs = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                if (fs == null && error is CancellationException) throw error
                emit(null)
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val settingsState: StateFlow<CompanySettings> = repository.observeCompanySettings()
        .catch { error ->
            val fs = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
            if (fs == null && error is CancellationException) throw error
            emit(CompanySettings())
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, CompanySettings())

    val isOnline: StateFlow<Boolean> = repository.observeOnline()
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    suspend fun loadOwnEvidencePhoto(photoId: String): AttendancePhoto? {
        return repository.getAttendancePhoto(photoId).getOrNull()
    }
}
