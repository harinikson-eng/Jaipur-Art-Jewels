package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.model.Employee
import com.example.data.model.UiState
import com.example.data.model.UserRole
import com.example.data.repository.AttendanceRepository
import com.example.ui.screens.AddEditEmployeeScreen
import com.example.ui.screens.AdminDashboardTab
import com.example.ui.screens.AdminReportsTab
import com.example.ui.screens.AdminSettingsTab
import com.example.ui.screens.EmployeeProfileScreen
import com.example.ui.screens.FaceEnrollmentScreen
import com.example.ui.screens.KioskRootScreen
import com.example.ui.screens.LoginScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.StaffManagementTab
import com.example.ui.screens.StaffRootScreen
import com.example.ui.screens.UnregisteredAccountScreen
import com.example.ui.theme.BabyPink
import com.example.ui.theme.PureWhite
import com.example.ui.theme.RosePink
import com.example.ui.theme.SoftPink
import com.example.ui.viewmodel.AdminViewModel
import com.example.ui.viewmodel.KioskViewModel
import com.example.ui.viewmodel.SessionState
import com.example.ui.viewmodel.SessionViewModel
import com.example.ui.viewmodel.StaffViewModel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private enum class AdminNavTab(val label: String) {
    HOME("Home"),
    EMPLOYEES("Employees"),
    REPORTS("Reports"),
    SETTINGS("Settings")
}

private sealed interface AdminOverlay {
    data object None : AdminOverlay
    data class AddEditEmployee(val existing: Employee?) : AdminOverlay
    data class EmployeeProfile(val employeeId: String) : AdminOverlay
    data class FaceEnrollment(val employee: Employee) : AdminOverlay
    data object KioskMode : AdminOverlay
}

@Composable
fun JaipurArtJewellersApp(
    widthSizeClass: WindowWidthSizeClass
) {
    val context = LocalContext.current
    val repository = remember(context.applicationContext) {
        AttendanceRepository(context.applicationContext)
    }

    val sessionViewModel: SessionViewModel = viewModel(
        key = "session_root",
        factory = viewModelFactory {
            initializer { SessionViewModel(repository) }
        }
    )

    val sessionState by sessionViewModel.sessionState.collectAsStateWithLifecycle()
    val authBusy by sessionViewModel.authBusy.collectAsStateWithLifecycle()
    val useNavRail = widthSizeClass != WindowWidthSizeClass.Compact

    LaunchedEffect(Unit) {
        sessionViewModel.bootstrapSession(context)
    }

    when (val state = sessionState) {
        is SessionState.Splash -> SplashScreen("Loading Jaipur Art Jewels…")
        is SessionState.ResolvingRole -> SplashScreen("Verifying account permissions…")
        is SessionState.Unauthenticated -> LoginScreen(
            isLoading = authBusy,
            errorMessage = state.errorMessage,
            onGoogleSignInClick = { sessionViewModel.signInWithGoogle(context) }
        )
        is SessionState.Authenticated -> {
            // Key strictly by UID so signing out or switching accounts disposes all Firestore listeners & ViewModels cleanly
            key(state.uid) {
                when (state.role) {
                    UserRole.ADMIN -> AdminWorkspace(
                        uid = state.uid,
                        repository = repository,
                        useNavRail = useNavRail,
                        onSignOut = { sessionViewModel.signOut(context) }
                    )
                    UserRole.KIOSK -> {
                        val kioskVm: KioskViewModel = viewModel(
                            key = "kiosk_${state.uid}",
                            factory = viewModelFactory { initializer { KioskViewModel(repository) } }
                        )
                        KioskRootScreen(
                            viewModel = kioskVm,
                            isAdminPreview = false,
                            onSignOut = { sessionViewModel.signOut(context) }
                        )
                    }
                    UserRole.STAFF -> {
                        val staffVm: StaffViewModel = viewModel(
                            key = "staff_${state.uid}",
                            factory = viewModelFactory {
                                initializer { StaffViewModel(state.email, repository) }
                            }
                        )
                        StaffRootScreen(
                            viewModel = staffVm,
                            useNavRail = useNavRail,
                            onSignOut = { sessionViewModel.signOut(context) }
                        )
                    }
                    UserRole.UNREGISTERED -> UnregisteredAccountScreen(
                        email = state.email,
                        isDeactivated = state.staffEmployee != null && !state.staffEmployee.active,
                        onRetry = { sessionViewModel.retryRoleResolution() },
                        onSignOut = { sessionViewModel.signOut(context) }
                    )
                }
            }
        }
    }
}

@Composable
private fun AdminWorkspace(
    uid: String,
    repository: AttendanceRepository,
    useNavRail: Boolean,
    onSignOut: () -> Unit
) {
    val adminVm: AdminViewModel = viewModel(
        key = "admin_$uid",
        factory = viewModelFactory { initializer { AdminViewModel(repository) } }
    )
    val employeesState by adminVm.employeesState.collectAsStateWithLifecycle()
    val attendanceState by adminVm.attendanceState.collectAsStateWithLifecycle()
    val faceEnrollmentsState by adminVm.faceEnrollmentsState.collectAsStateWithLifecycle()
    val schedulesByEmployeeId by adminVm.schedulesState.collectAsStateWithLifecycle()
    val settings by adminVm.settingsState.collectAsStateWithLifecycle()
    val kioskSecurity by adminVm.kioskSecurityState.collectAsStateWithLifecycle()
    val recognitionMetrics by adminVm.recognitionMetricsState.collectAsStateWithLifecycle()
    val auditLogsState by adminVm.auditLogsState.collectAsStateWithLifecycle()
    val isOnline by adminVm.isOnline.collectAsStateWithLifecycle()
    val pendingSyncCount by adminVm.pendingSyncCount.collectAsStateWithLifecycle()
    val busy by adminVm.busy.collectAsStateWithLifecycle()
    val selfTestRunning by adminVm.selfTestRunning.collectAsStateWithLifecycle()
    val selfTestReport by adminVm.selfTestReport.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(AdminNavTab.HOME) }
    var overlay by remember { mutableStateOf<AdminOverlay>(AdminOverlay.None) }
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(adminVm) {
        adminVm.messages.collectLatest { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    // Full-screen Kiosk Mode launched by Admin
    if (overlay is AdminOverlay.KioskMode) {
        val kioskVm: KioskViewModel = viewModel(
            key = "admin_kiosk_$uid",
            factory = viewModelFactory { initializer { KioskViewModel(repository) } }
        )
        KioskRootScreen(
            viewModel = kioskVm,
            isAdminPreview = true,
            onExitAdminPreview = { overlay = AdminOverlay.None },
            onSignOut = onSignOut
        )
        return
    }

    val allEmployees = (employeesState as? UiState.Success)?.data ?: emptyList()
    val allRecords = (attendanceState as? UiState.Success)?.data ?: emptyList()
    val faceEnrollmentMap = remember(faceEnrollmentsState) {
        ((faceEnrollmentsState as? UiState.Success)?.data ?: emptyList()).associateBy { it.employeeId }
    }

    val bodyContent: @Composable (Modifier) -> Unit = { mod ->
        Box(modifier = mod.fillMaxSize().background(PureWhite)) {
            when (val currentOverlay = overlay) {
                is AdminOverlay.AddEditEmployee -> {
                    AddEditEmployeeScreen(
                        existing = currentOverlay.existing,
                        autoGeneratedId = adminVm.generateNextEmployeeId(),
                        isBusy = busy,
                        onBack = { overlay = AdminOverlay.None },
                        onSave = { empId, name, email, phone, desig, joinDate, salary, photo ->
                            if (currentOverlay.existing == null) {
                                adminVm.createEmployee(empId, name, email, phone, desig, joinDate, salary, photo) { savedId ->
                                    overlay = AdminOverlay.EmployeeProfile(savedId)
                                }
                            } else {
                                adminVm.updateEmployee(empId, name, email, phone, desig, joinDate, salary, photo) {
                                    overlay = AdminOverlay.EmployeeProfile(empId)
                                }
                            }
                        }
                    )
                }
                is AdminOverlay.EmployeeProfile -> {
                    val emp = allEmployees.firstOrNull { it.employeeId == currentOverlay.employeeId }
                    if (emp != null) {
                        EmployeeProfileScreen(
                            employee = emp,
                            employeeSchedule = schedulesByEmployeeId[emp.employeeId],
                            faceEnrollment = faceEnrollmentMap[emp.employeeId],
                            allRecords = allRecords,
                            settings = settings,
                            isBusy = busy,
                            onBack = { overlay = AdminOverlay.None },
                            onEdit = { overlay = AdminOverlay.AddEditEmployee(emp) },
                            onEnrollFace = { overlay = AdminOverlay.FaceEnrollment(emp) },
                            onToggleFaceEnrollment = { enabled -> adminVm.setFaceEnrollmentEnabled(emp, enabled) },
                            onSaveSchedule = { updatedSchedule, prevSummary ->
                                adminVm.saveEmployeeSchedule(emp, updatedSchedule, prevSummary)
                            },
                            onResetLogin = { adminVm.resetStaffLogin(emp) },
                            onToggleActive = { adminVm.toggleEmployeeActive(emp) },
                            onLoadPhoto = { adminVm.loadEvidencePhoto(it) },
                            onManualCorrect = { e, d, inT, inMs, outT, outMs, st, rsn, done ->
                                adminVm.manualCorrectAttendance(e, d, inT, inMs, outT, outMs, st, rsn, done)
                            }
                        )
                    } else {
                        overlay = AdminOverlay.None
                    }
                }
                is AdminOverlay.FaceEnrollment -> {
                    FaceEnrollmentScreen(
                        employee = currentOverlay.employee,
                        isBusy = busy,
                        onBack = { overlay = AdminOverlay.EmployeeProfile(currentOverlay.employee.employeeId) },
                        onSaveEnrollment = { portraitBase64, localEmbedding, modelVersion, consent ->
                            adminVm.saveFaceEnrollment(
                                employee = currentOverlay.employee,
                                referencePortraitBase64 = portraitBase64,
                                localEmbedding = localEmbedding,
                                embeddingModelVersion = modelVersion,
                                consentGiven = consent
                            ) {
                                overlay = AdminOverlay.EmployeeProfile(currentOverlay.employee.employeeId)
                            }
                        }
                    )
                }
                AdminOverlay.None -> {
                    when (currentTab) {
                        AdminNavTab.HOME -> AdminDashboardTab(
                            employeesState = employeesState,
                            attendanceState = attendanceState,
                            settings = settings,
                            isOnline = isOnline,
                            pendingSyncCount = pendingSyncCount,
                            onSyncNow = { adminVm.syncOfflineQueue() },
                            onOpenKiosk = { overlay = AdminOverlay.KioskMode },
                            onOpenEmployee = { empId -> overlay = AdminOverlay.EmployeeProfile(empId) },
                            onManualCorrect = { e, d, inT, inMs, outT, outMs, st, rsn, done ->
                                adminVm.manualCorrectAttendance(e, d, inT, inMs, outT, outMs, st, rsn, done)
                            },
                            onSignOut = onSignOut
                        )
                        AdminNavTab.EMPLOYEES -> StaffManagementTab(
                            employeesState = employeesState,
                            onAddEmployee = { overlay = AdminOverlay.AddEditEmployee(null) },
                            onEditEmployee = { emp -> overlay = AdminOverlay.AddEditEmployee(emp) },
                            onOpenProfile = { empId -> overlay = AdminOverlay.EmployeeProfile(empId) },
                            onEnrollFace = { emp -> overlay = AdminOverlay.FaceEnrollment(emp) },
                            onToggleActive = { emp -> adminVm.toggleEmployeeActive(emp) },
                            onResetLogin = { emp -> adminVm.resetStaffLogin(emp) }
                        )
                        AdminNavTab.REPORTS -> AdminReportsTab(
                            employeesState = employeesState,
                            attendanceState = attendanceState,
                            schedulesByEmployeeId = schedulesByEmployeeId,
                            settings = settings,
                            onExportMessage = { msg ->
                                coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                            }
                        )
                        AdminNavTab.SETTINGS -> AdminSettingsTab(
                            settings = settings,
                            kioskSecurity = kioskSecurity,
                            recognitionMetrics = recognitionMetrics,
                            employeesState = employeesState,
                            faceEnrollmentsState = faceEnrollmentsState,
                            auditLogsState = auditLogsState,
                            isBusy = busy,
                            selfTestRunning = selfTestRunning,
                            selfTestReport = selfTestReport,
                            onSaveSettings = { updated -> adminVm.saveSettings(updated) },
                            onUpdateKioskPassword = { newPwd, isReset, onDone ->
                                adminVm.updateKioskPassword(newPwd, isReset, onDone)
                            },
                            onClearKioskPassword = { onDone -> adminVm.clearKioskPassword(onDone) },
                            onEnrollFace = { emp -> overlay = AdminOverlay.FaceEnrollment(emp) },
                            onOpenEmployee = { empId -> overlay = AdminOverlay.EmployeeProfile(empId) },
                            onRunFaceSelfTest = { adminVm.runFaceRecognitionSelfTest() }
                        )
                    }
                }
                AdminOverlay.KioskMode -> Unit
            }
        }
    }

    if (useNavRail) {
        Scaffold(
            containerColor = PureWhite,
            snackbarHost = { SnackbarHost(snackbarHostState) }
        ) { innerPadding ->
            Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                if (overlay is AdminOverlay.None) {
                    NavigationRail(containerColor = SoftPink) {
                        Spacer(Modifier.height(16.dp))
                        AdminNavTab.entries.forEach { tab ->
                            NavigationRailItem(
                                selected = currentTab == tab,
                                onClick = { currentTab = tab },
                                icon = { AdminTabIcon(tab) },
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }
                bodyContent(Modifier.weight(1f))
            }
        }
    } else {
        Scaffold(
            containerColor = PureWhite,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (overlay is AdminOverlay.None) {
                    NavigationBar(containerColor = PureWhite, tonalElevation = 4.dp) {
                        AdminNavTab.entries.forEach { tab ->
                            NavigationBarItem(
                                selected = currentTab == tab,
                                onClick = { currentTab = tab },
                                icon = { AdminTabIcon(tab) },
                                label = { Text(tab.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = RosePink,
                                    selectedTextColor = RosePink,
                                    indicatorColor = BabyPink
                                ),
                                modifier = Modifier.testTag("admin_nav_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            bodyContent(Modifier.padding(innerPadding))
        }
    }
}

@Composable
private fun AdminTabIcon(tab: AdminNavTab) {
    val icon = when (tab) {
        AdminNavTab.HOME -> Icons.Filled.Home
        AdminNavTab.EMPLOYEES -> Icons.Filled.Groups
        AdminNavTab.REPORTS -> Icons.Filled.Assessment
        AdminNavTab.SETTINGS -> Icons.Filled.Settings
    }
    Icon(imageVector = icon, contentDescription = tab.label)
}
