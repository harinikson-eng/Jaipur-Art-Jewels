package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.GoogleAuthHelper
import com.example.core.friendlyFirestoreMessage
import com.example.data.model.Employee
import com.example.data.model.UserRole
import com.example.data.repository.AttendanceRepository
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface SessionState {
    data object Splash : SessionState
    data class Unauthenticated(val errorMessage: String? = null) : SessionState
    data object ResolvingRole : SessionState
    data class Authenticated(
        val uid: String,
        val email: String,
        val displayName: String,
        val role: UserRole,
        val staffEmployee: Employee? = null
    ) : SessionState
}

class SessionViewModel(
    private val repository: AttendanceRepository
) : ViewModel() {

    private val _sessionState = MutableStateFlow<SessionState>(SessionState.Splash)
    val sessionState: StateFlow<SessionState> = _sessionState.asStateFlow()

    private val _authBusy = MutableStateFlow(false)
    val authBusy: StateFlow<Boolean> = _authBusy.asStateFlow()

    fun bootstrapSession(context: Context) {
        viewModelScope.launch {
            delay(850L) // Crisp brand splash reveal
            val existingUser = Firebase.auth.currentUser
            if (existingUser != null) {
                resolveRoleForCurrentUser()
            } else {
                val signedIn = GoogleAuthHelper.attemptAutoSignIn(context)
                if (signedIn && Firebase.auth.currentUser != null) {
                    resolveRoleForCurrentUser()
                } else {
                    _sessionState.value = SessionState.Unauthenticated()
                }
            }
        }
    }

    fun signInWithGoogle(context: Context) {
        if (_authBusy.value) return
        viewModelScope.launch {
            _authBusy.value = true
            try {
                when (val outcome = GoogleAuthHelper.signInInteractive(context)) {
                    is GoogleAuthHelper.SignInOutcome.Success -> {
                        resolveRoleForCurrentUser()
                    }
                    is GoogleAuthHelper.SignInOutcome.Cancelled -> {
                        _sessionState.value = SessionState.Unauthenticated()
                    }
                    is GoogleAuthHelper.SignInOutcome.Error -> {
                        _sessionState.value = SessionState.Unauthenticated(outcome.message)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _authBusy.value = false
            }
        }
    }

    fun retryRoleResolution() {
        viewModelScope.launch {
            resolveRoleForCurrentUser()
        }
    }

    private suspend fun resolveRoleForCurrentUser() {
        val user = Firebase.auth.currentUser
        val userEmail = user?.email?.trim()?.lowercase()
        if (user == null || userEmail.isNullOrBlank()) {
            _sessionState.value = SessionState.Unauthenticated("Please sign in with a valid Google account.")
            return
        }
        _sessionState.value = SessionState.ResolvingRole
        val result = repository.resolveUserRoleAndProfile()
        result.fold(
            onSuccess = { (role, staffEmp) ->
                _sessionState.value = SessionState.Authenticated(
                    uid = user.uid,
                    email = userEmail,
                    displayName = user.displayName ?: staffEmp?.fullName ?: "User",
                    role = role,
                    staffEmployee = staffEmp
                )
            },
            onFailure = { err ->
                _sessionState.value = SessionState.Unauthenticated(
                    friendlyFirestoreMessage(err, "Unable to verify account role. Check internet and try again.")
                )
            }
        )
    }

    fun signOut(context: Context) {
        viewModelScope.launch {
            _sessionState.value = SessionState.Unauthenticated()
            GoogleAuthHelper.signOutSafely(context)
        }
    }
}
