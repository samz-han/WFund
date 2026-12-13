package com.example.ui.members

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import android.widget.Toast
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.MemberEntity
import com.example.data.model.PaymentMethod
import com.example.data.repository.ConfirmLevel
import com.example.data.repository.DestructivePreview
import com.example.ui.components.DatePickerOutlinedField
import com.example.ui.components.DestructiveConfirmDialog
import com.example.ui.theme.AmanahThemeColors
import com.example.ui.viewmodel.AmanahViewModel
import com.example.util.CurrencyFormatter
import com.example.util.DateUtils
import com.example.util.DocumentStorageHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddEditMemberDialog(
    initialMember: MemberEntity? = null,
    viewModel: AmanahViewModel,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        phone: String,
        cnic: String?,
        contribution: Long,
        joiningDate: Long,
        dueFromMonth: String,
        scanPath: String?,
        remarks: String?
    ) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentRate by viewModel.currentRate.collectAsState()
    val allRates by viewModel.allRates.collectAsState()
    var name by rememberSaveable(initialMember?.id) { mutableStateOf(initialMember?.fullName ?: "") }
    var phone by rememberSaveable(initialMember?.id) { mutableStateOf(initialMember?.phoneNumber ?: "") }
    var cnic by rememberSaveable(initialMember?.id) { mutableStateOf(initialMember?.cnic ?: "") }
    var contributionText by rememberSaveable(initialMember?.id) {
        mutableStateOf((initialMember?.monthlyContribution ?: currentRate).toString())
    }
    var contributionEdited by rememberSaveable(initialMember?.id) { mutableStateOf(false) }
    LaunchedEffect(currentRate, initialMember) {
        if (initialMember == null && !contributionEdited) {
            contributionText = currentRate.toString()
        }
    }
    var joiningDate by rememberSaveable(initialMember?.id) {
        mutableLongStateOf(initialMember?.joiningDate ?: System.currentTimeMillis())
    }
    val joiningYm = remember(joiningDate) { DateUtils.toYearMonth(joiningDate) }
    var startContributionMonth by rememberSaveable(initialMember?.id) {
        mutableStateOf(
            initialMember?.dueFromMonth?.takeIf { it.isNotBlank() }
                ?: DateUtils.getNextMonth(DateUtils.toYearMonth(initialMember?.joiningDate ?: System.currentTimeMillis()))
        )
    }
    var startMonthCustomized by rememberSaveable(initialMember?.id) {
        mutableStateOf(initialMember?.dueFromMonth != null)
    }
    var remarks by rememberSaveable(initialMember?.id) { mutableStateOf(initialMember?.remarks ?: "") }
    var docPath by rememberSaveable(initialMember?.id) { mutableStateOf(initialMember?.documentScanUri) }
    var stagedReplacePath by rememberSaveable(initialMember?.id) { mutableStateOf<String?>(null) }

    var nameError by rememberSaveable { mutableStateOf(false) }
    var phoneError by rememberSaveable { mutableStateOf(false) }
    var dialogError by rememberSaveable { mutableStateOf("") }

    // Late joiner state
    var isLateJoiner by rememberSaveable(initialMember?.id) { mutableStateOf(false) }
    val currentYm = DateUtils.getCurrentYearMonth()
    var startMonth by rememberSaveable(initialMember?.id) { mutableStateOf(DateUtils.getPreviousMonth(currentYm)) }
    val missedMonths = remember(startMonth, currentYm) {
        DateUtils.getMonthsBetween(startMonth, currentYm)
    }
    val monthAmountsSaver = remember {
        listSaver<SnapshotStateMap<String, String>, String>(
            save = { map -> map.entries.map { "${it.key}\u0000${it.value}" } },
            restore = { savedList ->
                mutableStateMapOf<String, String>().apply {
                    savedList.forEach { item ->
                        val parts = item.split("\u0000", limit = 2)
                        if (parts.size == 2) put(parts[0], parts[1])
                    }
                }
            }
        )
    }
    val monthAmounts = rememberSaveable(initialMember?.id, saver = monthAmountsSaver) {
        mutableStateMapOf()
    }

    var paymentDate by rememberSaveable(initialMember?.id) { mutableLongStateOf(System.currentTimeMillis()) }
    var selectedMethodName by rememberSaveable(initialMember?.id) { mutableStateOf(PaymentMethod.CASH.name) }
    val selectedMethod = runCatching { PaymentMethod.valueOf(selectedMethodName) }.getOrDefault(PaymentMethod.CASH)
    var methodExpanded by remember { mutableStateOf(false) }

    val cal = java.util.Calendar.getInstance().apply { timeInMillis = paymentDate }
    val datePickerDialog = android.app.DatePickerDialog(
        context,
        { _, year, month, dayOfMonth ->
            val newCal = java.util.Calendar.getInstance().apply {
                set(year, month, dayOfMonth, 12, 0, 0)
            }
            paymentDate = newCal.timeInMillis
        },
        cal.get(java.util.Calendar.YEAR),
        cal.get(java.util.Calendar.MONTH),
        cal.get(java.util.Calendar.DAY_OF_MONTH)
    )

    val joiningCal = java.util.Calendar.getInstance().apply { timeInMillis = joiningDate }
    val joiningDatePickerDialog = android.app.DatePickerDialog(
        context,
        { _, year, month, dayOfMonth ->
            val newCal = java.util.Calendar.getInstance().apply {
                set(year, month, dayOfMonth, 12, 0, 0)
            }
            joiningDate = newCal.timeInMillis
            if (!startMonthCustomized && initialMember == null) {
                startContributionMonth = DateUtils.getNextMonth(DateUtils.toYearMonth(newCal.timeInMillis))
            }
        },
        joiningCal.get(java.util.Calendar.YEAR),
        joiningCal.get(java.util.Calendar.MONTH),
        joiningCal.get(java.util.Calendar.DAY_OF_MONTH)
    )

    // Photo picker launcher (zero-permission)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                if (initialMember != null && docPath != null) {
                    val staged = withContext(Dispatchers.IO) {
                        DocumentStorageHelper.stageDocumentFromUri(context, uri, initialMember.id)
                    }
                    if (staged != null) {
                        stagedReplacePath = staged
                    } else {
                        dialogError = "Could not load selected image."
                    }
                } else {
                    val savedPath = withContext(Dispatchers.IO) {
                        DocumentStorageHelper.saveDocumentFromUri(context, uri, initialMember?.id ?: 0L)
                    }
                    if (savedPath != null) {
                        docPath = savedPath
                    } else {
                        dialogError = "Could not load selected image."
                    }
                }
            }
        }
    }

    var pendingCameraPath by rememberSaveable(initialMember?.id) { mutableStateOf<String?>(null) }

    // Camera launcher (full-resolution capture via FileProvider)
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val capturedPath = pendingCameraPath
        pendingCameraPath = null
        val capturedFile = capturedPath?.let { java.io.File(it) }
        if (success && capturedFile != null && capturedFile.exists()) {
            scope.launch {
                if (initialMember != null && docPath != null) {
                    val staged = withContext(Dispatchers.IO) {
                        DocumentStorageHelper.stageDocumentFromFile(context, capturedFile, initialMember.id)
                            .also { DocumentStorageHelper.deleteDocument(capturedPath) }
                    }
                    if (staged != null) {
                        stagedReplacePath = staged
                    } else {
                        dialogError = "Could not save captured photo."
                    }
                } else {
                    val savedPath = withContext(Dispatchers.IO) {
                        DocumentStorageHelper.saveDocumentFromFile(context, capturedFile, initialMember?.id ?: 0L)
                            .also { DocumentStorageHelper.deleteDocument(capturedPath) }
                    }
                    if (savedPath != null) {
                        docPath = savedPath
                    } else {
                        dialogError = "Could not save captured photo."
                    }
                }
            }
        } else {
            DocumentStorageHelper.deleteDocument(capturedPath)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initialMember == null) "Add New Member" else "Edit Member Information",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (dialogError.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.errorContainer
                    ) {
                        Text(
                            text = dialogError,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; nameError = false; dialogError = "" },
                    label = { Text("Full Name *") },
                    leadingIcon = { Icon(Icons.Default.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    isError = nameError,
                    supportingText = if (nameError) { { Text("Full name is required") } } else null,
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("member_name_input"),
                    shape = RoundedCornerShape(12.dp)
                )

                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it; phoneError = false; dialogError = "" },
                    label = { Text("Phone Number *") },
                    leadingIcon = { Icon(Icons.Default.Phone, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    isError = phoneError,
                    supportingText = if (phoneError) { { Text("Phone number is required") } } else null,
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("member_phone_input"),
                    shape = RoundedCornerShape(12.dp)
                )

                OutlinedTextField(
                    value = cnic,
                    onValueChange = { cnic = it },
                    label = { Text("CNIC (Optional)") },
                    leadingIcon = { Icon(Icons.Default.Badge, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    placeholder = { Text("e.g. 35201-1234567-1") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("member_cnic_input"),
                    shape = RoundedCornerShape(12.dp)
                )

                OutlinedTextField(
                    value = contributionText,
                    onValueChange = { contributionText = it; contributionEdited = true },
                    label = { Text("Standard Monthly Contribution (PKR) *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("member_contribution_input"),
                    shape = RoundedCornerShape(12.dp)
                )

                DatePickerOutlinedField(
                    value = DateUtils.formatDate(joiningDate),
                    label = "Joining Date *",
                    onPickDate = { joiningDatePickerDialog.show() },
                    modifier = Modifier.testTag("member_joining_date_field"),
                    shape = RoundedCornerShape(12.dp)
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "First Contribution Month",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    startContributionMonth = DateUtils.getPreviousMonth(startContributionMonth)
                                    startMonthCustomized = true
                                },
                                modifier = Modifier.size(48.dp).testTag("member_start_month_prev_btn")
                            ) {
                                Icon(Icons.Default.ChevronLeft, contentDescription = "Previous start month")
                            }
                            Text(
                                text = DateUtils.formatYearMonth(startContributionMonth),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("member_start_month_text")
                            )
                            IconButton(
                                onClick = {
                                    startContributionMonth = DateUtils.getNextMonth(startContributionMonth)
                                    startMonthCustomized = true
                                },
                                modifier = Modifier.size(48.dp).testTag("member_start_month_next_btn")
                            ) {
                                Icon(Icons.Default.ChevronRight, contentDescription = "Next start month")
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    startContributionMonth = joiningYm
                                    startMonthCustomized = true
                                },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("member_start_same_month_btn"),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("Same Month", fontSize = 12.sp, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = {
                                    startContributionMonth = DateUtils.getNextMonth(joiningYm)
                                    startMonthCustomized = true
                                },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("member_start_next_month_btn"),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("Next Month", fontSize = 12.sp, maxLines = 1)
                            }
                        }
                        val startInfoText = when {
                            isLateJoiner && initialMember == null ->
                                "Joined Late is checked: past months collected below."
                            startContributionMonth == joiningYm && startContributionMonth <= currentYm ->
                                "Starts same month as joining. Unpaid rows from ${DateUtils.formatYearMonth(startContributionMonth)} to ${DateUtils.formatYearMonth(currentYm)} will be created automatically."
                            startContributionMonth == joiningYm ->
                                "Starts same month as joining (${DateUtils.formatYearMonth(joiningYm)})."
                            startContributionMonth <= currentYm ->
                                "Unpaid rows from ${DateUtils.formatYearMonth(startContributionMonth)} to ${DateUtils.formatYearMonth(currentYm)} will be created automatically."
                            else ->
                                "Contributions will start from ${DateUtils.formatYearMonth(startContributionMonth)}."
                        }
                        Text(
                            text = startInfoText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Late joiner option (only when adding a new member)
                if (initialMember == null) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        val nextVal = !isLateJoiner
                                        if (nextVal && startContributionMonth <= currentYm) {
                                            startMonth = startContributionMonth
                                        }
                                        isLateJoiner = nextVal
                                    },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = isLateJoiner,
                                    onCheckedChange = { checked ->
                                        if (checked && startContributionMonth <= currentYm) {
                                            startMonth = startContributionMonth
                                        }
                                        isLateJoiner = checked
                                    },
                                    colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Joined Late (Lump Payment)", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text(
                                        "Collect missed months' contributions upfront",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            if (isLateJoiner) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Text("Starting Month Joined From:", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(
                                        onClick = { startMonth = DateUtils.getPreviousMonth(startMonth) },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(Icons.Default.ChevronLeft, contentDescription = "Previous Month")
                                    }
                                    Text(
                                        text = DateUtils.formatYearMonth(startMonth),
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    IconButton(
                                        onClick = {
                                            if (startMonth < currentYm) {
                                                startMonth = DateUtils.getNextMonth(startMonth)
                                            }
                                        },
                                        enabled = startMonth < currentYm,
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(Icons.Default.ChevronRight, contentDescription = "Next Month")
                                    }
                                }

                                Spacer(modifier = Modifier.height(8.dp))
                                Text("Missed Months Breakdown:", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)

                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    missedMonths.forEach { month ->
                                        val historicalRate = viewModel.resolveRateForMonth(allRates, month)
                                        val defaultAmount = if (contributionEdited) {
                                            contributionText.ifBlank { historicalRate.toString() }
                                        } else {
                                            historicalRate.toString()
                                        }
                                        val amountVal = monthAmounts[month] ?: defaultAmount
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                DateUtils.formatYearMonth(month),
                                                fontSize = 12.sp,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            OutlinedTextField(
                                                value = amountVal,
                                                onValueChange = { monthAmounts[month] = it },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                singleLine = true,
                                                modifier = Modifier
                                                    .width(120.dp)
                                                    .testTag("late_joiner_amount_$month"),
                                                shape = RoundedCornerShape(8.dp)
                                            )
                                        }
                                    }
                                }

                                val totalLumpSum = missedMonths.sumOf { month ->
                                    val historicalRate = viewModel.resolveRateForMonth(allRates, month)
                                    val defaultAmount = if (contributionEdited) {
                                        contributionText.ifBlank { historicalRate.toString() }
                                    } else {
                                        historicalRate.toString()
                                    }
                                    CurrencyFormatter.parsePkr(monthAmounts[month] ?: defaultAmount)
                                }

                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Total Lump Sum:", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                    Text(
                                        text = CurrencyFormatter.formatPkr(totalLumpSum),
                                        fontWeight = FontWeight.Bold,
                                        color = AmanahThemeColors.current.paid,
                                        fontSize = 15.sp
                                    )
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                // Payment Date
                                DatePickerOutlinedField(
                                    value = DateUtils.formatDate(paymentDate),
                                    label = "Payment Date",
                                    onPickDate = { datePickerDialog.show() },
                                    shape = RoundedCornerShape(10.dp)
                                )

                                Spacer(modifier = Modifier.height(6.dp))

                                // Payment Method
                                ExposedDropdownMenuBox(
                                    expanded = methodExpanded,
                                    onExpandedChange = { methodExpanded = !methodExpanded }
                                ) {
                                    OutlinedTextField(
                                        value = selectedMethod.displayName,
                                        onValueChange = {},
                                        readOnly = true,
                                        label = { Text("Payment Account") },
                                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = methodExpanded) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .menuAnchor(MenuAnchorType.PrimaryNotEditable, true),
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    ExposedDropdownMenu(
                                        expanded = methodExpanded,
                                        onDismissRequest = { methodExpanded = false }
                                    ) {
                                        PaymentMethod.entries.forEach { method ->
                                            DropdownMenuItem(
                                                text = { Text(method.displayName) },
                                                onClick = {
                                                    selectedMethodName = method.name
                                                    methodExpanded = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = {
                        val amount = CurrencyFormatter.parsePkr(contributionText)
                        val methodEnum = PaymentMethod.entries.find { it.name == selectedMethodName }
                        viewModel.downloadJoiningFormPdf(
                            context = context,
                            name = name.trim(),
                            phone = phone.trim(),
                            cnic = cnic.trim().ifBlank { null },
                            joiningDate = joiningDate,
                            monthlyContribution = amount,
                            memberId = initialMember?.id,
                            preferredPaymentMethod = methodEnum
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("download_joining_form_btn"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Download Joining Form (PDF)", fontSize = 12.sp)
                }

                // Joining Form Scan Section
                Text(
                    text = "Signed Form Scan / Documents (Optional)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = if (docPath != null) "Scanned document attached" else "Attach a photo or scan of signed form",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (docPath != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                androidx.activity.result.PickVisualMediaRequest(
                                    ActivityResultContracts.PickVisualMedia.ImageOnly
                                )
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("member_pick_doc_btn"),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.Image, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Gallery", fontSize = 12.sp)
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    OutlinedButton(
                        onClick = {
                            val pair = DocumentStorageHelper.createTempCameraCaptureUri(context)
                            if (pair != null) {
                                pendingCameraPath = pair.second.absolutePath
                                cameraLauncher.launch(pair.first)
                            } else {
                                dialogError = "Could not open camera capture file."
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("member_camera_doc_btn"),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Camera", fontSize = 12.sp)
                    }
                }

                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it },
                    label = { Text("Remarks (Optional)") },
                    maxLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("member_remarks_input"),
                    shape = RoundedCornerShape(12.dp)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isBlank()) {
                        nameError = true
                        return@Button
                    }
                    if (phone.isBlank()) {
                        phoneError = true
                        return@Button
                    }
                    val amount = CurrencyFormatter.parsePkr(contributionText).coerceAtLeast(100)

                    if (isLateJoiner && initialMember == null) {
                        val missedMap = missedMonths.associateWith { month ->
                            val historicalRate = viewModel.resolveRateForMonth(allRates, month)
                            val defaultAmount = if (contributionEdited) {
                                contributionText.ifBlank { historicalRate.toString() }
                            } else {
                                historicalRate.toString()
                            }
                            CurrencyFormatter.parsePkr(monthAmounts[month] ?: defaultAmount)
                        }
                        viewModel.addLateJoinerMember(
                            name = name.trim(),
                            phone = phone.trim(),
                            cnic = cnic.trim().ifBlank { null },
                            monthlyContribution = amount,
                            joiningDate = joiningDate,
                            dueFromMonth = minOf(startContributionMonth, startMonth),
                            documentScanUri = docPath,
                            remarks = remarks.trim().ifBlank { null },
                            missedMonthAmounts = missedMap,
                            paymentDate = paymentDate,
                            paymentMethod = selectedMethod,
                            onSuccess = {
                                onDismiss()
                            },
                            onError = { err ->
                                dialogError = err
                            }
                        )
                    } else {
                        onSave(
                            name.trim(),
                            phone.trim(),
                            cnic.trim().ifBlank { null },
                            amount,
                            joiningDate,
                            startContributionMonth,
                            docPath,
                            remarks.trim().ifBlank { null }
                        )
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("save_member_btn")
            ) {
                Text(if (isLateJoiner && initialMember == null) "Collect & Add Member" else "Save Member")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Cancel")
            }
        },
        shape = RoundedCornerShape(16.dp)
    )

    stagedReplacePath?.let { stagedPath ->
        val memberLabel = initialMember?.fullName?.ifBlank { "this member" } ?: "this member"
        DestructiveConfirmDialog(
            preview = DestructivePreview(
                level = ConfirmLevel.LEVEL_1,
                title = "Replace Scanned Joining Form",
                confirmLabel = "Replace document",
                targetSummary = "Joining Form Scan • $memberLabel",
                effects = listOf(
                    "The previous scanned joining form will be deleted from this phone",
                    "The newly selected image will replace it when you save"
                )
            ),
            onDismiss = {
                DocumentStorageHelper.deleteDocument(stagedPath)
                stagedReplacePath = null
            },
            onConfirm = {
                val previousPath = docPath
                scope.launch {
                    val promoted = withContext(Dispatchers.IO) {
                        DocumentStorageHelper.promoteStagedDocument(context, stagedPath, initialMember?.id ?: 0L)
                    }
                    if (promoted != null) {
                        if (previousPath != null && previousPath != promoted) {
                            withContext(Dispatchers.IO) {
                                DocumentStorageHelper.deleteDocument(previousPath)
                            }
                        }
                        docPath = promoted
                        Toast.makeText(context, "Joining form scan replaced.", Toast.LENGTH_SHORT).show()
                    } else {
                        dialogError = "Failed to replace scanned document."
                    }
                    stagedReplacePath = null
                }
            },
            confirmButtonTag = "confirm_replace_member_doc_btn"
        )
    }
}
