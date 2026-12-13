package com.aaryo.selfattendance.ui.employer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.aaryo.selfattendance.data.model.Employee
import com.aaryo.selfattendance.data.model.StaffAttendance
import com.aaryo.selfattendance.utils.StaffMonthlyAttendancePdfGenerator
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StaffAttendanceScreen(
    navController: NavController,
    viewModel: EmployerViewModel = viewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val selectedDate by viewModel.selectedDate.collectAsState()
    val employees by viewModel.activeEmployees.collectAsState()
    val allEmployees by viewModel.allEmployees.collectAsState()
    val attendanceList by viewModel.dateAttendance.collectAsState()
    val businessName by viewModel.businessName.collectAsState()
    val isBusinessPro by viewModel.isBusinessPro.collectAsState()
    val isWriteAllowed = remember(isBusinessPro) { viewModel.isWriteAllowed() }
    val snackbarHostState = remember { SnackbarHostState() }

    val attendanceMap = remember(attendanceList) {
        attendanceList.associateBy { it.employeeId }
    }

    val parsedDate = remember(selectedDate) {
        runCatching { LocalDate.parse(selectedDate) }.getOrDefault(LocalDate.now())
    }

    val formattedDate = remember(parsedDate) {
        parsedDate.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))
    }

    var showDatePicker by remember { mutableStateOf(false) }
    var showOtDialogForEmp by remember { mutableStateOf<Employee?>(null) }
    var showMonthlyPdfDialog by remember { mutableStateOf(false) }
    var showWeeklyOffConfirm by remember { mutableStateOf(false) }
    var showBusinessPlansSheet by remember { mutableStateOf(false) }

    if (showBusinessPlansSheet) {
        BusinessPlansBottomSheet(onDismiss = { showBusinessPlansSheet = false })
    }

    LaunchedEffect(viewModel.snackBarMessage) {
        viewModel.snackBarMessage.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(viewModel.showUpgradeSheet) {
        viewModel.showUpgradeSheet.collect {
            showBusinessPlansSheet = true
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Staff Attendance", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = { navController.navigateUp() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showMonthlyPdfDialog = true },
                        modifier = Modifier.testTag("staff_attendance_monthly_pdf_icon")
                    ) {
                        Icon(
                            Icons.Default.PictureAsPdf,
                            contentDescription = "Monthly Attendance PDF",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(onClick = {
                        val todayStr = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))
                        viewModel.setDate(todayStr)
                    }) {
                        Icon(Icons.Default.Today, contentDescription = "Go to Today")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            if (!isWriteAllowed) {
                TrialExpiredReadOnlyBanner(
                    onUpgradeClick = { showBusinessPlansSheet = true },
                    modifier = Modifier.padding(bottom = 10.dp)
                )
            }

            // Date Navigation Row
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = {
                        val prevDay = parsedDate.minusDays(1).format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))
                        viewModel.setDate(prevDay)
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Previous Day")
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clickable { showDatePicker = true }
                    ) {
                        Text(
                            text = formattedDate,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (parsedDate == LocalDate.now()) "TODAY" else "Tap to change date",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    IconButton(onClick = {
                        val nextDay = parsedDate.plusDays(1).format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))
                        viewModel.setDate(nextDay)
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Next Day")
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Bulk Mark Action Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Employees (${employees.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            if (isWriteAllowed) showWeeklyOffConfirm = true
                            else showBusinessPlansSheet = true
                        },
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        modifier = Modifier.testTag("staff_attendance_mark_weekly_offs_button")
                    ) {
                        Icon(
                            Icons.Default.EventBusy,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Weekly Offs", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { showMonthlyPdfDialog = true },
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        modifier = Modifier.testTag("staff_attendance_monthly_pdf_button")
                    ) {
                        Icon(
                            Icons.Default.PictureAsPdf,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Monthly PDF", fontSize = 12.sp)
                    }
                    FilledTonalButton(
                        onClick = { viewModel.markAllPresent() },
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                    ) {
                        Text("All Present", fontSize = 12.sp)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            if (employees.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("No staff added yet. Add staff from Staff List first.")
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(employees, key = { it.id }) { emp ->
                        val attendance = attendanceMap[emp.id]
                        ModernStaffAttendanceCard(
                            employee = emp,
                            attendance = attendance,
                            onMarkPresent = { viewModel.markAttendance(emp.id, StaffAttendance.STATUS_PRESENT) },
                            onMarkHalfDay = { viewModel.markAttendance(emp.id, StaffAttendance.STATUS_HALF_DAY) },
                            onMarkAbsent = { viewModel.markAttendance(emp.id, StaffAttendance.STATUS_ABSENT) },
                            onMarkWeeklyOff = { viewModel.markAttendance(emp.id, StaffAttendance.STATUS_WEEKLY_OFF) },
                            onMarkHoliday = { viewModel.markAttendance(emp.id, StaffAttendance.STATUS_HOLIDAY) },
                            onOvertimeClick = {
                                if (isWriteAllowed) showOtDialogForEmp = emp
                                else showBusinessPlansSheet = true
                            },
                            onAdvanceClick = { navController.navigate("staff_detail/${emp.id}") },
                            onCardClick = { navController.navigate("staff_detail/${emp.id}") }
                        )
                    }
                    item {
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
    }

    // Overtime Dialog
    showOtDialogForEmp?.let { emp ->
        var otHours by remember { mutableStateOf("2") }
        AlertDialog(
            onDismissRequest = { showOtDialogForEmp = null },
            title = { Text("Overtime: ${emp.name}") },
            text = {
                Column {
                    Text("Enter overtime hours worked on $selectedDate:")
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = otHours,
                        onValueChange = { otHours = it },
                        label = { Text("Hours") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val hours = otHours.toDoubleOrNull() ?: 0.0
                    viewModel.markAttendance(emp.id, StaffAttendance.STATUS_OVERTIME, overtimeHours = hours)
                    showOtDialogForEmp = null
                }) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showOtDialogForEmp = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = parsedDate.toEpochDay() * 86400000L
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    datePickerState.selectedDateMillis?.let { millis ->
                        val localDate = LocalDate.ofEpochDay(millis / 86400000L)
                        viewModel.setDate(localDate.format(DateTimeFormatter.ofPattern("yyyy-MM-dd")))
                    }
                    showDatePicker = false
                }) {
                    Text("OK")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Cancel")
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showMonthlyPdfDialog) {
        val reportEmployees = remember(allEmployees, employees) {
            if (allEmployees.isNotEmpty()) allEmployees else employees
        }
        MonthlyAttendancePdfDialog(
            initialMonth = YearMonth.from(parsedDate),
            employees = reportEmployees,
            onDismiss = { showMonthlyPdfDialog = false },
            onExport = { targetMonth, selectedEmployee, exportAction ->
                val monthStr = targetMonth.format(DateTimeFormatter.ofPattern("yyyy-MM"))
                scope.launch {
                    if (selectedEmployee == null) {
                        val monthAtt = viewModel.getAllMonthAttendance(monthStr)
                        StaffMonthlyAttendancePdfGenerator.exportAllStaffMonthlyAttendancePdf(
                            context = context,
                            businessName = businessName,
                            monthYear = monthStr,
                            employees = reportEmployees,
                            monthAttendance = monthAtt,
                            action = exportAction
                        )
                    } else {
                        val empAtt = viewModel.getEmployeeMonthAttendance(selectedEmployee.id, monthStr)
                        StaffMonthlyAttendancePdfGenerator.exportSingleStaffMonthlyAttendancePdf(
                            context = context,
                            businessName = businessName,
                            monthYear = monthStr,
                            employee = selectedEmployee,
                            attendanceList = empAtt,
                            action = exportAction
                        )
                    }
                }
            }
        )
    }

    if (showWeeklyOffConfirm) {
        val currentMonth = YearMonth.from(parsedDate)
        val monthStr = currentMonth.format(DateTimeFormatter.ofPattern("yyyy-MM"))
        val monthTitle = "${currentMonth.month.getDisplayName(TextStyle.FULL, Locale.getDefault())} ${currentMonth.year}"
        AlertDialog(
            onDismissRequest = { showWeeklyOffConfirm = false },
            icon = { Icon(Icons.Default.EventBusy, contentDescription = null, tint = Color(0xFF0D9488)) },
            title = { Text("Mark Monthly Weekly Offs", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "$monthTitle ke saare active staff ke configured weekly off din (default Sunday) automatically 'Weekly Off' mark ho jayenge. Pehle se marked attendance change nahi hogi."
                )
            },
            confirmButton = {
                Button(onClick = {
                    showWeeklyOffConfirm = false
                    viewModel.markWeeklyOffForMonth(monthStr, overwriteExisting = false)
                }) {
                    Text("Mark Weekly Offs")
                }
            },
            dismissButton = {
                TextButton(onClick = { showWeeklyOffConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun MonthlyAttendancePdfDialog(
    initialMonth: YearMonth,
    employees: List<Employee>,
    onDismiss: () -> Unit,
    onExport: (YearMonth, Employee?, StaffMonthlyAttendancePdfGenerator.ExportAction) -> Unit
) {
    var selectedMonth by remember { mutableStateOf(initialMonth) }
    // null = All Staff Monthly Register; non-null = Individual Staff Sheet
    var selectedEmployee by remember { mutableStateOf<Employee?>(null) }

    val monthLabel = remember(selectedMonth) {
        "${selectedMonth.month.getDisplayName(TextStyle.FULL, Locale.getDefault())} ${selectedMonth.year}"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                Icons.Default.PictureAsPdf,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = "Monthly Attendance PDF",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Select month aur staff choose karke monthly attendance PDF download ya share karein.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Month Selector
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { selectedMonth = selectedMonth.minusMonths(1) }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Previous Month")
                        }
                        Text(
                            text = monthLabel,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        IconButton(onClick = { selectedMonth = selectedMonth.plusMonths(1) }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Next Month")
                        }
                    }
                }

                // Staff Filter Chips (All Staff vs Single Staff)
                Text(
                    text = "Report Type",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedEmployee == null,
                        onClick = { selectedEmployee = null },
                        label = { Text("All Staff (${employees.size})") },
                        leadingIcon = if (selectedEmployee == null) {
                            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        } else null
                    )
                    employees.forEach { emp ->
                        val isSel = selectedEmployee?.id == emp.id
                        FilterChip(
                            selected = isSel,
                            onClick = { selectedEmployee = emp },
                            label = { Text(emp.name) },
                            leadingIcon = if (isSel) {
                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else null
                        )
                    }
                }

                if (employees.isEmpty()) {
                    Text(
                        text = "Abhi koi staff added nahi hai. Pehle Staff add karein.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = employees.isNotEmpty(),
                    onClick = {
                        onExport(selectedMonth, selectedEmployee, StaffMonthlyAttendancePdfGenerator.ExportAction.VIEW)
                        onDismiss()
                    },
                    modifier = Modifier.testTag("monthly_pdf_view_button")
                ) {
                    Text("Open PDF")
                }
                Button(
                    enabled = employees.isNotEmpty(),
                    onClick = {
                        onExport(selectedMonth, selectedEmployee, StaffMonthlyAttendancePdfGenerator.ExportAction.SHARE)
                        onDismiss()
                    },
                    modifier = Modifier.testTag("monthly_pdf_share_button")
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Share PDF")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
