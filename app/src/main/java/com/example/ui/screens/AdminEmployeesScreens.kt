package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.core.ImageCompressionUtils
import com.example.data.model.AttendancePhoto
import com.example.data.model.AttendanceRecord
import com.example.data.model.AttendanceStatus
import com.example.data.model.CompanySettings
import com.example.data.model.Employee
import com.example.data.model.UiState
import com.example.domain.AttendanceRulesEngine
import com.example.ui.components.AttendanceStatusPill
import com.example.ui.components.EmployeeAvatar
import com.example.ui.components.EvidencePhotoDialog
import com.example.ui.components.KpiStatCard
import com.example.ui.theme.AbsentBg
import com.example.ui.theme.AbsentText
import com.example.ui.theme.BabyPink
import com.example.ui.theme.DarkCharcoal
import com.example.ui.theme.IncompleteBg
import com.example.ui.theme.IncompleteText
import com.example.ui.theme.LateBg
import com.example.ui.theme.LateText
import com.example.ui.theme.MintGreen
import com.example.ui.theme.MintGreenText
import com.example.ui.theme.PureWhite
import com.example.ui.theme.RosePink
import com.example.ui.theme.SecondaryGrey
import com.example.ui.theme.SoftPink
import com.example.ui.theme.SoftPinkBorder
import kotlinx.coroutines.launch
import java.text.DateFormatSymbols
import java.util.Calendar
import java.util.Locale

@Composable
fun StaffManagementTab(
    employeesState: UiState<List<Employee>>,
    onAddEmployee: () -> Unit,
    onEditEmployee: (Employee) -> Unit,
    onOpenProfile: (String) -> Unit,
    onEnrollFace: (Employee) -> Unit,
    onToggleActive: (Employee) -> Unit,
    onResetLogin: (Employee) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var showInactive by remember { mutableStateOf(false) }

    val allEmployees = (employeesState as? UiState.Success)?.data ?: emptyList()
    val filtered = remember(allEmployees, query, showInactive) {
        allEmployees.filter { emp ->
            val matchesStatus = if (showInactive) true else emp.active
            val matchesQuery = query.isBlank() ||
                emp.fullName.contains(query, ignoreCase = true) ||
                emp.employeeId.contains(query, ignoreCase = true) ||
                emp.designation.contains(query, ignoreCase = true) ||
                emp.phone.contains(query)
            matchesStatus && matchesQuery
        }
    }

    Scaffold(
        containerColor = PureWhite,
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAddEmployee,
                containerColor = RosePink,
                contentColor = PureWhite,
                shape = CircleShape,
                modifier = Modifier.testTag("add_employee_fab")
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Add new employee")
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Employees (${allEmployees.count { it.active }})",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = DarkCharcoal
                        )
                        Text(
                            text = "Manage staff profiles, Google access & face biometrics",
                            style = MaterialTheme.typography.bodySmall,
                            color = SecondaryGrey
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search employee by name, ID, role…") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = SecondaryGrey) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("employees_search_input")
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !showInactive,
                        onClick = { showInactive = false },
                        label = { Text("Active Only") }
                    )
                    FilterChip(
                        selected = showInactive,
                        onClick = { showInactive = true },
                        label = { Text("All (${allEmployees.size})") }
                    )
                }
            }

            if (employeesState is UiState.Loading) {
                item {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = RosePink)
                    }
                }
            } else if (filtered.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = SoftPink,
                        border = BorderStroke(1.dp, SoftPinkBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("No employees found", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Tap the + button to register your first Jaipur Art Jewels team member.",
                                style = MaterialTheme.typography.bodySmall,
                                color = SecondaryGrey
                            )
                        }
                    }
                }
            } else {
                items(filtered, key = { it.employeeId }) { employee ->
                    EmployeeListCard(
                        employee = employee,
                        onClick = { onOpenProfile(employee.employeeId) },
                        onEdit = { onEditEmployee(employee) },
                        onEnrollFace = { onEnrollFace(employee) },
                        onToggleActive = { onToggleActive(employee) },
                        onResetLogin = { onResetLogin(employee) }
                    )
                }
            }
            item { Spacer(Modifier.height(64.dp)) }
        }
    }
}

@Composable
private fun EmployeeListCard(
    employee: Employee,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onEnrollFace: () -> Unit,
    onToggleActive: () -> Unit,
    onResetLogin: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("employee_card_${employee.employeeId}"),
        shape = RoundedCornerShape(18.dp),
        color = PureWhite,
        border = BorderStroke(1.dp, SoftPinkBorder),
        shadowElevation = 1.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            EmployeeAvatar(
                photoBase64 = employee.profilePhotoBase64,
                name = employee.fullName,
                size = 48.dp
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = employee.fullName,
                    style = MaterialTheme.typography.titleMedium,
                    color = DarkCharcoal,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${employee.employeeId} • ${employee.designation}",
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryGrey
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (employee.active) MintGreen else AbsentBg
                    ) {
                        Text(
                            text = if (employee.active) "Active" else "Inactive",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (employee.active) MintGreenText else AbsentText,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (employee.faceEnrolled) SoftPink else IncompleteBg
                    ) {
                        Text(
                            text = if (employee.faceEnrolled) "Face Enrolled" else "Face Pending",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (employee.faceEnrolled) RosePink else IncompleteText,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Employee options", tint = SecondaryGrey)
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = PureWhite
                ) {
                    DropdownMenuItem(
                        text = { Text("View Profile & History") },
                        onClick = { menuExpanded = false; onClick() }
                    )
                    DropdownMenuItem(
                        text = { Text("Edit Details") },
                        onClick = { menuExpanded = false; onEdit() }
                    )
                    DropdownMenuItem(
                        text = { Text(if (employee.faceEnrolled) "Re-Enroll Face" else "Enroll Face") },
                        onClick = { menuExpanded = false; onEnrollFace() }
                    )
                    DropdownMenuItem(
                        text = { Text("Reset Staff Login") },
                        onClick = { menuExpanded = false; onResetLogin() }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (employee.active) "Deactivate Employee" else "Reactivate Employee",
                                color = if (employee.active) AbsentText else MintGreenText
                            )
                        },
                        onClick = { menuExpanded = false; onToggleActive() }
                    )
                }
            }
        }
    }
}

@Composable
fun AddEditEmployeeScreen(
    existing: Employee?,
    autoGeneratedId: String,
    isBusy: Boolean,
    onBack: () -> Unit,
    onSave: (
        employeeId: String,
        fullName: String,
        email: String,
        phone: String,
        designation: String,
        joiningDate: String,
        monthlySalary: Double?,
        profilePhotoBase64: String?
    ) -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val employeeId = remember(existing, autoGeneratedId) { existing?.employeeId ?: autoGeneratedId }
    var fullName by remember { mutableStateOf(existing?.fullName ?: "") }
    var phone by remember { mutableStateOf(existing?.phone ?: "") }
    var email by remember { mutableStateOf(existing?.email ?: "") }
    var designation by remember { mutableStateOf(existing?.designation ?: "Karigar") }
    var joiningDate by remember {
        mutableStateOf(existing?.joiningDate?.ifBlank { AttendanceRulesEngine.todayDateString() } ?: AttendanceRulesEngine.todayDateString())
    }
    var monthlySalaryStr by remember {
        mutableStateOf(existing?.monthlySalary?.let { it.toLong().toString() } ?: "")
    }
    var photoBase64 by remember { mutableStateOf(existing?.profilePhotoBase64) }
    var validationError by remember { mutableStateOf<String?>(null) }

    // Zero-permission Android Photo Picker (Google Play compliant)
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            photoBase64 = ImageCompressionUtils.uriToCompressedBase64(context, uri)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PureWhite)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(
                text = if (existing == null) "Add New Employee" else "Edit Employee",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Profile photo selector
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                EmployeeAvatar(
                    photoBase64 = photoBase64,
                    name = fullName.ifBlank { employeeId },
                    size = 72.dp
                )
                Column {
                    Text("Employee ID: $employeeId", style = MaterialTheme.typography.titleMedium, color = RosePink)
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = {
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, RosePink),
                        modifier = Modifier.testTag("pick_employee_photo_button")
                    ) {
                        Icon(Icons.Filled.PhotoCamera, contentDescription = null, tint = RosePink, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Choose Profile Photo", color = RosePink)
                    }
                }
            }

            OutlinedTextField(
                value = fullName,
                onValueChange = { fullName = it; validationError = null },
                label = { Text("Full Name *") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("employee_name_input")
            )
            OutlinedTextField(
                value = phone,
                onValueChange = { phone = it; validationError = null },
                label = { Text("Mobile Number *") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("employee_phone_input")
            )
            OutlinedTextField(
                value = email,
                onValueChange = { email = it; validationError = null },
                label = { Text("Google Email (for Staff App Login)") },
                placeholder = { Text("staff.member@gmail.com") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("employee_email_input")
            )
            OutlinedTextField(
                value = designation,
                onValueChange = { designation = it; validationError = null },
                label = { Text("Designation *") },
                placeholder = { Text("Karigar, Polisher, Casting, Designer, Sales") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("employee_designation_input")
            )
            OutlinedTextField(
                value = joiningDate,
                onValueChange = { joiningDate = it; validationError = null },
                label = { Text("Joining Date (YYYY-MM-DD) *") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("employee_joining_date_input")
            )
            OutlinedTextField(
                value = monthlySalaryStr,
                onValueChange = { monthlySalaryStr = it.filter { ch -> ch.isDigit() || ch == '.' } },
                label = { Text("Monthly Salary in ₹ (Optional)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("employee_salary_input")
            )

            validationError?.let { err ->
                Text(err, color = AbsentText, style = MaterialTheme.typography.bodySmall)
            }

            Spacer(Modifier.height(8.dp))

            Button(
                onClick = {
                    val cleanName = fullName.trim()
                    val cleanPhone = phone.trim()
                    val cleanDesig = designation.trim()
                    val cleanJoin = joiningDate.trim()
                    when {
                        cleanName.length < 2 -> validationError = "Enter full name (min 2 characters)."
                        cleanPhone.length < 6 -> validationError = "Enter a valid mobile number."
                        cleanDesig.length < 2 -> validationError = "Enter employee designation."
                        !cleanJoin.matches(Regex("^\\d{4}-\\d{2}-\\d{2}$")) ->
                            validationError = "Joining date must be in YYYY-MM-DD format."
                        else -> onSave(
                            employeeId,
                            cleanName,
                            email.trim().lowercase(Locale.US),
                            cleanPhone,
                            cleanDesig,
                            cleanJoin,
                            monthlySalaryStr.toDoubleOrNull(),
                            photoBase64
                        )
                    }
                },
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("save_employee_button"),
                colors = ButtonDefaults.buttonColors(containerColor = RosePink),
                shape = RoundedCornerShape(16.dp)
            ) {
                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), color = PureWhite, strokeWidth = 2.dp)
                } else {
                    Text(if (existing == null) "Save Employee & Continue" else "Update Employee")
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}
