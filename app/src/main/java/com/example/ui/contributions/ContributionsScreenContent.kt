package com.example.ui.contributions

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import androidx.compose.runtime.rememberCoroutineScope
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentStatus
import com.example.data.repository.DestructivePreview
import com.example.ui.components.DatePickerOutlinedField
import com.example.ui.components.DestructiveConfirmDialog
import com.example.ui.components.EmptyStateView
import com.example.ui.theme.AmanahThemeColors
import com.example.ui.viewmodel.AmanahViewModel
import com.example.ui.viewmodel.MemberMonthlyRow
import com.example.util.CurrencyFormatter
import com.example.util.DateUtils
import kotlinx.coroutines.launch

@Composable
fun ContributionsScreenContent(
    viewModel: AmanahViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val extendedColors = AmanahThemeColors.current
    val selectedMonth by viewModel.selectedMonth.collectAsState()
    val rows by viewModel.monthlyRows.collectAsState()
    val lastPaymentMethod by viewModel.lastPaymentMethod.collectAsState()

    var filterStatus by rememberSaveable { mutableIntStateOf(0) } // 0: All, 1: Paid, 2: Unpaid, 3: Partial
    var selectedMemberIdForPayment by rememberSaveable { mutableStateOf<Long?>(null) }
    var showChangeRateDialog by rememberSaveable { mutableStateOf(false) }
    var actionError by rememberSaveable { mutableStateOf<String?>(null) }

    val selectedRowForPayment = remember(selectedMemberIdForPayment, rows) {
        selectedMemberIdForPayment?.let { mid -> rows.find { it.member.id == mid } }
    }

    val filteredRows = remember(rows, filterStatus) {
        rows.filter {
            when (filterStatus) {
                1 -> it.status == PaymentStatus.PAID
                2 -> it.status == PaymentStatus.UNPAID
                3 -> it.status == PaymentStatus.PARTIAL
                else -> true
            }
        }
    }

    val summaryStats = remember(rows) {
        var collected = 0L
        var expected = 0L
        var paid = 0
        var unpaid = 0
        var partial = 0
        for (r in rows) {
            collected += r.amountPaid
            expected += r.totalPayable
            when (r.status) {
                PaymentStatus.PAID -> paid++
                PaymentStatus.UNPAID -> unpaid++
                PaymentStatus.PARTIAL -> partial++
            }
        }
        arrayOf(collected, expected, paid.toLong(), unpaid.toLong(), partial.toLong())
    }
    val totalCollected = summaryStats[0]
    val totalExpected = summaryStats[1]
    val paidCount = summaryStats[2].toInt()
    val unpaidCount = summaryStats[3].toInt()
    val partialCount = summaryStats[4].toInt()

    Column(modifier = modifier.fillMaxSize()) {
        // Month Selector Bar
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { viewModel.selectPreviousMonth() },
                        modifier = Modifier.size(48.dp).testTag("month_prev_btn")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Previous Month")
                    }

                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.CalendarMonth, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = DateUtils.formatYearMonth(selectedMonth),
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(
                        onClick = { viewModel.selectNextMonth() },
                        modifier = Modifier.size(48.dp).testTag("month_next_btn")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Next Month")
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "Due Date: ${DateUtils.formatDate(DateUtils.getMonthlyDueDateMillis(selectedMonth))} (5th of month)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .testTag("contributions_due_date_label")
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Summary Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(text = "Total Collected", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = CurrencyFormatter.formatPkr(totalCollected),
                            fontWeight = FontWeight.Bold,
                            color = extendedColors.paid,
                            fontSize = 16.sp
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(text = "Total Expected", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = CurrencyFormatter.formatPkr(totalExpected),
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Actions Row: WhatsApp Share & Change Rate
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilledTonalButton(
                        onClick = { viewModel.shareMonthlyUnpaidList(context) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("share_unpaid_whatsapp_btn"),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("Unpaid", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    OutlinedButton(
                        onClick = { viewModel.shareMonthlySummary(context) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("share_summary_whatsapp_btn"),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("Summary", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    OutlinedButton(
                        onClick = { showChangeRateDialog = true },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("change_rate_btn"),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("Rate", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        // Scrollable Filter Chips Row (safe at 360dp width)
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "contrib_all") {
                FilterChip(
                    selected = filterStatus == 0,
                    onClick = { filterStatus = 0 },
                    label = { Text("All (${rows.size})") }
                )
            }
            item(key = "contrib_paid") {
                FilterChip(
                    selected = filterStatus == 1,
                    onClick = { filterStatus = 1 },
                    label = { Text("Paid ($paidCount)") }
                )
            }
            item(key = "contrib_unpaid") {
                FilterChip(
                    selected = filterStatus == 2,
                    onClick = { filterStatus = 2 },
                    label = { Text("Unpaid ($unpaidCount)") }
                )
            }
            item(key = "contrib_partial") {
                FilterChip(
                    selected = filterStatus == 3,
                    onClick = { filterStatus = 3 },
                    label = { Text("Partial ($partialCount)") }
                )
            }
        }

        // Member Monthly List
        if (filteredRows.isEmpty()) {
            EmptyStateView(
                icon = Icons.Default.CalendarMonth,
                title = "No Records in Filter",
                subtitle = "No member records match this filter for ${DateUtils.formatYearMonth(selectedMonth)}."
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 84.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filteredRows, key = { it.member.id }) { row ->
                    MonthlyMemberItemCard(
                        row = row,
                        yearMonth = selectedMonth,
                        lastPaymentMethod = lastPaymentMethod,
                        onRecordPayment = { selectedMemberIdForPayment = row.member.id },
                        onQuickMarkPaid = { pickedMethod ->
                            viewModel.markPaymentPaid(
                                memberId = row.member.id,
                                totalAmount = row.totalPayable,
                                paymentMethod = pickedMethod,
                                paymentDate = System.currentTimeMillis(),
                                onError = { err -> actionError = err }
                            )
                        }
                    )
                }
            }
        }
    }

    // Change Rate Dialog
    if (showChangeRateDialog) {
        com.example.ui.members.ChangeRateDialog(
            currentMonth = selectedMonth,
            viewModel = viewModel,
            onDismiss = { showChangeRateDialog = false },
            onSuccess = {
                showChangeRateDialog = false
                Toast.makeText(context, "Monthly contribution rate updated.", Toast.LENGTH_SHORT).show()
            }
        )
    }

    // Record / Edit / Clear Payment Dialog
    selectedRowForPayment?.let { row ->
        RecordPaymentDialog(
            row = row,
            monthName = DateUtils.formatYearMonth(selectedMonth),
            defaultMethod = lastPaymentMethod,
            onDismiss = { selectedMemberIdForPayment = null },
            onConfirm = { amount, method, date, remarks, onError ->
                val wasEditing = row.amountPaid > 0L
                viewModel.markPaymentPaid(
                    memberId = row.member.id,
                    totalAmount = amount,
                    paymentMethod = method,
                    paymentDate = date,
                    remarks = remarks,
                    onSuccess = {
                        selectedMemberIdForPayment = null
                        if (wasEditing) {
                            Toast.makeText(context, "Monthly payment updated.", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onError = onError
                )
            },
            onClearPayment = { onError ->
                viewModel.clearMonthlyPayment(
                    memberId = row.member.id,
                    onSuccess = {
                        selectedMemberIdForPayment = null
                        Toast.makeText(context, "Monthly payment cleared.", Toast.LENGTH_SHORT).show()
                    },
                    onError = onError
                )
            },
            onLoadClearPreview = {
                viewModel.repository.previewClearMonthlyContribution(row.member.id, selectedMonth)
            },
            onLoadEditPreview = { newTotal, method ->
                viewModel.repository.previewMonthlyPaymentUpdate(row.member.id, selectedMonth, newTotal, method)
            }
        )
    }

    actionError?.let { err ->
        AlertDialog(
            onDismissRequest = { actionError = null },
            title = { Text("Payment Error", color = MaterialTheme.colorScheme.error) },
            text = { Text(err) },
            confirmButton = {
                TextButton(onClick = { actionError = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text("OK") }
            }
        )
    }
}

@Composable
fun MonthlyMemberItemCard(
    row: MemberMonthlyRow,
    lastPaymentMethod: PaymentMethod,
    onRecordPayment: () -> Unit,
    onQuickMarkPaid: (PaymentMethod) -> Unit,
    yearMonth: String = ""
) {
    val extendedColors = AmanahThemeColors.current
    val statusColor = when (row.status) {
        PaymentStatus.PAID -> extendedColors.paid
        PaymentStatus.PARTIAL -> extendedColors.partial
        PaymentStatus.UNPAID -> extendedColors.unpaid
    }
    val isOverduePastFifth = remember(yearMonth, row.status) {
        yearMonth.isNotBlank() && DateUtils.isContributionOverdue(
            yearMonth = yearMonth,
            isPaid = row.status == PaymentStatus.PAID
        )
    }
    var showMarkPaidMethodMenu by remember { mutableStateOf(false) }

    Card(
        onClick = onRecordPayment,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("monthly_row_${row.member.id}"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = row.member.fullName,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (row.activeLoanInstallment > 0)
                            "Contrib: ${CurrencyFormatter.formatPkr(row.contributionDue)} + Loan: ${CurrencyFormatter.formatPkr(row.activeLoanInstallment)}"
                        else
                            "Monthly: ${CurrencyFormatter.formatPkr(row.totalPayable)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = statusColor.copy(alpha = 0.12f)
                    ) {
                        Text(
                            text = row.status.displayName,
                            color = statusColor,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    if (yearMonth.isNotBlank() && row.status != PaymentStatus.PAID) {
                        if (isOverduePastFifth) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.errorContainer
                            ) {
                                Text(
                                    text = "Overdue (Past 5th)",
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 10.sp,
                                    modifier = Modifier
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                        .testTag("contrib_overdue_badge_${row.member.id}")
                                )
                            }
                        } else {
                            Text(
                                text = "Due ${DateUtils.formatDate(DateUtils.getMonthlyDueDateMillis(yearMonth))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("contrib_due_badge_${row.member.id}")
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Paid: ${CurrencyFormatter.formatPkr(row.amountPaid)} / ${CurrencyFormatter.formatPkr(row.totalPayable)}",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (row.amountPaid > 0) extendedColors.paid else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp)
                )
                if (row.remainingAmount > 0) {
                    Text(
                        text = "Due: ${CurrencyFormatter.formatPkr(row.remainingAmount)}",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        color = extendedColors.unpaid,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onRecordPayment,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("edit_payment_btn_${row.member.id}")
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (row.amountPaid > 0) "Edit" else "Custom", fontSize = 12.sp, maxLines = 1)
                }

                if (row.status != PaymentStatus.PAID) {
                    Box {
                        Button(
                            onClick = { showMarkPaidMethodMenu = true },
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("quick_paid_btn_${row.member.id}")
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Mark Paid", fontSize = 12.sp, maxLines = 1)
                            Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(16.dp))
                        }

                        DropdownMenu(
                            expanded = showMarkPaidMethodMenu,
                            onDismissRequest = { showMarkPaidMethodMenu = false }
                        ) {
                            PaymentMethod.entries.forEach { method ->
                                DropdownMenuItem(
                                    text = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = method.displayName,
                                                fontWeight = if (method == lastPaymentMethod) FontWeight.Bold else FontWeight.Normal
                                            )
                                            if (method == lastPaymentMethod) {
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("(Last)", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                                            }
                                        }
                                    },
                                    onClick = {
                                        showMarkPaidMethodMenu = false
                                        onQuickMarkPaid(method)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordPaymentDialog(
    row: MemberMonthlyRow,
    monthName: String,
    defaultMethod: PaymentMethod,
    onDismiss: () -> Unit,
    onConfirm: (amount: Long, method: PaymentMethod, paymentDate: Long, remarks: String?, onError: (String) -> Unit) -> Unit,
    onClearPayment: (onError: (String) -> Unit) -> Unit,
    onLoadClearPreview: suspend () -> DestructivePreview,
    onLoadEditPreview: suspend (newTotalPaid: Long, method: PaymentMethod) -> DestructivePreview
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val extendedColors = AmanahThemeColors.current
    val isEditingExisting = row.amountPaid > 0L

    var amountInput by rememberSaveable(row.member.id, monthName) {
        mutableStateOf(if (isEditingExisting) row.amountPaid.toString() else row.totalPayable.toString())
    }
    var selectedMethodName by rememberSaveable(row.member.id, monthName) {
        mutableStateOf(
            if (row.contribution != null && row.contribution.amountPaid > 0L) {
                runCatching { PaymentMethod.valueOf(row.contribution.paymentMethod).name }.getOrDefault(defaultMethod.name)
            } else {
                defaultMethod.name
            }
        )
    }
    val selectedMethod = runCatching { PaymentMethod.valueOf(selectedMethodName) }.getOrDefault(defaultMethod)
    var methodExpanded by remember { mutableStateOf(false) }

    var paymentDate by rememberSaveable(row.member.id, monthName) {
        mutableLongStateOf(row.contribution?.paymentDate ?: System.currentTimeMillis())
    }
    var remarks by rememberSaveable(row.member.id, monthName) { mutableStateOf(row.contribution?.remarks ?: "") }
    var dialogError by rememberSaveable(row.member.id, monthName) { mutableStateOf("") }

    var clearPreview by remember { mutableStateOf<DestructivePreview?>(null) }
    var editPreview by remember { mutableStateOf<DestructivePreview?>(null) }

    val contributionDue = row.contributionDue
    val alreadyPaidContrib = row.contribution?.amountPaid ?: 0L
    val remainingContribDue = (contributionDue - alreadyPaidContrib).coerceAtLeast(0L)
    val maxPayable = row.amountPaid + remainingContribDue + row.loanOutstanding

    val cal = java.util.Calendar.getInstance().apply { timeInMillis = paymentDate }
    val datePickerDialog = android.app.DatePickerDialog(
        context,
        { _, year, month, dayOfMonth ->
            val newCal = java.util.Calendar.getInstance().apply {
                set(year, month, dayOfMonth, 12, 0, 0)
            }
            paymentDate = newCal.timeInMillis
            dialogError = ""
        },
        cal.get(java.util.Calendar.YEAR),
        cal.get(java.util.Calendar.MONTH),
        cal.get(java.util.Calendar.DAY_OF_MONTH)
    )

    clearPreview?.let { preview ->
        DestructiveConfirmDialog(
            preview = preview,
            onDismiss = { clearPreview = null },
            onConfirm = {
                onClearPayment { err ->
                    clearPreview = null
                    dialogError = err
                }
            },
            confirmButtonTag = "confirm_clear_payment_btn"
        )
        return
    }

    editPreview?.let { preview ->
        val parsedAmount = CurrencyFormatter.parsePkr(amountInput)
        DestructiveConfirmDialog(
            preview = preview,
            onDismiss = { editPreview = null },
            onConfirm = {
                onConfirm(parsedAmount, selectedMethod, paymentDate, remarks.trim().ifBlank { null }) { err ->
                    editPreview = null
                    dialogError = err
                }
            },
            confirmButtonTag = "confirm_edit_payment_warning_btn"
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(
                    text = if (isEditingExisting) "Edit Monthly Payment" else "Record Contribution",
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
                Text(
                    text = "${row.member.fullName}  •  $monthName",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Total Monthly Payable:", style = MaterialTheme.typography.bodyMedium)
                    Text(CurrencyFormatter.formatPkr(row.totalPayable), fontWeight = FontWeight.Bold)
                }

                if (row.amountPaid > 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Already Paid This Month:", style = MaterialTheme.typography.bodySmall, color = extendedColors.paid)
                        Text(CurrencyFormatter.formatPkr(row.amountPaid), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = extendedColors.paid)
                    }
                }

                if (row.loanOutstanding > 0) {
                    Text(
                        text = "Max Month Total (Contribution + Loan Balance): ${CurrencyFormatter.formatPkr(maxPayable)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { amountInput = it; dialogError = "" },
                    label = { Text("Amount Paid (PKR) *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("payment_amount_input"),
                    shape = RoundedCornerShape(12.dp)
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { amountInput = row.totalPayable.toString(); dialogError = "" },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Full (${CurrencyFormatter.formatPkr(row.totalPayable)})", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { amountInput = (row.totalPayable / 2).toString(); dialogError = "" },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("50% Partial", fontSize = 11.sp, maxLines = 1)
                    }
                }

                DatePickerOutlinedField(
                    value = DateUtils.formatDate(paymentDate),
                    label = "Payment Date",
                    onPickDate = { datePickerDialog.show() }
                )

                ExposedDropdownMenuBox(
                    expanded = methodExpanded,
                    onExpandedChange = { methodExpanded = !methodExpanded }
                ) {
                    OutlinedTextField(
                        value = selectedMethod.displayName,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Payment Method") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = methodExpanded) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable, true),
                        shape = RoundedCornerShape(12.dp)
                    )
                    ExposedDropdownMenu(
                        expanded = methodExpanded,
                        onDismissRequest = { methodExpanded = false }
                    ) {
                        PaymentMethod.values().forEach { method ->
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

                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it },
                    label = { Text("Remarks (Optional)") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                if (alreadyPaidContrib > 0L) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                clearPreview = onLoadClearPreview()
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("clear_payment_btn"),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Clear Month Payment", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amount = CurrencyFormatter.parsePkr(amountInput)
                    if (amount <= 0) {
                        dialogError = "Payment amount must be greater than 0."
                        return@Button
                    }
                    if (isEditingExisting) {
                        scope.launch {
                            editPreview = onLoadEditPreview(amount, selectedMethod)
                        }
                    } else {
                        if (amount < row.loanRepaidThisMonth) {
                            dialogError = "Reverse the loan repayment from the ledger first"
                            return@Button
                        }
                        if (amount > maxPayable) {
                            dialogError = "Entered amount (${CurrencyFormatter.formatPkr(amount)}) exceeds total due of ${CurrencyFormatter.formatPkr(maxPayable)} (contribution ${CurrencyFormatter.formatPkr(contributionDue)} + loan balance ${CurrencyFormatter.formatPkr(row.loanOutstanding)})."
                            return@Button
                        }
                        onConfirm(amount, selectedMethod, paymentDate, remarks.trim().ifBlank { null }) { err ->
                            dialogError = err
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier.heightIn(min = 48.dp).testTag("confirm_record_payment_btn")
            ) {
                Text("Save Payment")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Cancel")
            }
        },
        shape = RoundedCornerShape(16.dp)
    )
}
