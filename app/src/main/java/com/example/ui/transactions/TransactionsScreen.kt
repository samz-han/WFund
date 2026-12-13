package com.example.ui.transactions

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import com.example.data.model.PaymentMethod
import com.example.data.model.TransactionEntity
import com.example.data.model.TransactionType
import com.example.data.repository.DestructivePreview
import com.example.ui.components.DatePickerOutlinedField
import com.example.ui.components.DestructiveConfirmDialog
import com.example.ui.components.EmptyStateView
import com.example.ui.theme.AmanahThemeColors
import com.example.ui.viewmodel.AmanahViewModel
import com.example.util.CurrencyFormatter
import com.example.util.DateUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionsScreen(
    viewModel: AmanahViewModel,
    modifier: Modifier = Modifier
) {
    val allTransactions by viewModel.allTransactions.collectAsState()
    val treasury by viewModel.treasury.collectAsState()
    val allMembers by viewModel.allMembers.collectAsState()
    val memberMap = remember(allMembers) { allMembers.associateBy { it.id } }

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var filterTypeIndex by rememberSaveable { mutableIntStateOf(0) } // 0: All, 1: Contributions, 2: Loans, 3: Repayments, 4: Deposits, 5: Withdrawals, 6: Transfers

    var showAdjustmentDialog by rememberSaveable { mutableStateOf(false) }
    var adjustmentTypeName by rememberSaveable { mutableStateOf(TransactionType.CASH_DEPOSIT.name) }
    val adjustmentType = runCatching { TransactionType.valueOf(adjustmentTypeName) }.getOrDefault(TransactionType.CASH_DEPOSIT)

    val context = LocalContext.current
    var deleteTxId by rememberSaveable { mutableStateOf<Long?>(null) }
    var deletePreview by remember { mutableStateOf<DestructivePreview?>(null) }
    var editTxId by rememberSaveable { mutableStateOf<Long?>(null) }
    var deleteError by rememberSaveable { mutableStateOf<String?>(null) }

    val transactionToEdit = remember(editTxId, allTransactions) {
        editTxId?.let { id -> allTransactions.find { it.id == id } }
    }

    val filteredTransactions = remember(allTransactions, searchQuery, filterTypeIndex, memberMap) {
        allTransactions.filter { tx ->
            val matchesSearch = tx.description.contains(searchQuery, ignoreCase = true) ||
                tx.type.contains(searchQuery, ignoreCase = true) ||
                (memberMap[tx.memberId]?.fullName?.contains(searchQuery, ignoreCase = true) == true) ||
                tx.paymentMethod.contains(searchQuery, ignoreCase = true)

            val matchesType = when (filterTypeIndex) {
                1 -> tx.type == TransactionType.CONTRIBUTION.name
                2 -> tx.type == TransactionType.LOAN_DISBURSEMENT.name
                3 -> tx.type == TransactionType.LOAN_REPAYMENT.name
                4 -> tx.type == TransactionType.CASH_DEPOSIT.name || tx.type == TransactionType.BANK_DEPOSIT.name
                5 -> tx.type == TransactionType.CASH_WITHDRAWAL.name || tx.type == TransactionType.BANK_WITHDRAWAL.name
                6 -> tx.type == TransactionType.TRANSFER_CASH_TO_BANK.name || tx.type == TransactionType.TRANSFER_BANK_TO_CASH.name
                else -> true
            }
            matchesSearch && matchesType
        }
    }

    val statusColors = AmanahThemeColors.current

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Financial Ledger",
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        modifier = modifier
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxSize()
            ) {
                // Treasury Balance Summary Card
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "Total Treasury Funds",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = CurrencyFormatter.formatPkr((treasury?.cashBalance ?: 0L) + (treasury?.bankBalance ?: 0L)),
                                fontWeight = FontWeight.Bold,
                                fontSize = 22.sp,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                        ) {
                            Text(
                                text = "Active Treasury",
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Cash: ${CurrencyFormatter.formatPkr(treasury?.cashBalance ?: 0L)}",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "Bank: ${CurrencyFormatter.formatPkr(treasury?.bankBalance ?: 0L)}",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                        // Treasury Quick Adjust Actions
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item(key = "quick_deposit") {
                                FilledTonalButton(
                                    onClick = {
                                        adjustmentTypeName = TransactionType.CASH_DEPOSIT.name
                                        showAdjustmentDialog = true
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Default.ArrowDownward, contentDescription = null, modifier = Modifier.size(16.dp), tint = statusColors.paid)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Deposit", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            item(key = "quick_withdraw") {
                                FilledTonalButton(
                                    onClick = {
                                        adjustmentTypeName = TransactionType.CASH_WITHDRAWAL.name
                                        showAdjustmentDialog = true
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Default.ArrowUpward, contentDescription = null, modifier = Modifier.size(16.dp), tint = statusColors.unpaid)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Withdraw", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            item(key = "quick_transfer") {
                                FilledTonalButton(
                                    onClick = {
                                        adjustmentTypeName = TransactionType.TRANSFER_CASH_TO_BANK.name
                                        showAdjustmentDialog = true
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Transfer", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            item(key = "quick_income") {
                                FilledTonalButton(
                                    onClick = {
                                        adjustmentTypeName = TransactionType.OTHER_INCOME.name
                                        showAdjustmentDialog = true
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Other Income", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }

                // Search Bar & Filter Chips
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search transactions...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Default.Clear, contentDescription = "Clear")
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("transaction_search_input"),
                        shape = RoundedCornerShape(12.dp)
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item(key = "filter_all") { FilterChip(selected = filterTypeIndex == 0, onClick = { filterTypeIndex = 0 }, label = { Text("All (${allTransactions.size})") }) }
                        item(key = "filter_contrib") { FilterChip(selected = filterTypeIndex == 1, onClick = { filterTypeIndex = 1 }, label = { Text("Contributions") }) }
                        item(key = "filter_loans") { FilterChip(selected = filterTypeIndex == 2, onClick = { filterTypeIndex = 2 }, label = { Text("Loans") }) }
                        item(key = "filter_repay") { FilterChip(selected = filterTypeIndex == 3, onClick = { filterTypeIndex = 3 }, label = { Text("Repayments") }) }
                        item(key = "filter_deposits") { FilterChip(selected = filterTypeIndex == 4, onClick = { filterTypeIndex = 4 }, label = { Text("Deposits") }) }
                        item(key = "filter_withdraw") { FilterChip(selected = filterTypeIndex == 5, onClick = { filterTypeIndex = 5 }, label = { Text("Withdrawals") }) }
                        item(key = "filter_transfers") { FilterChip(selected = filterTypeIndex == 6, onClick = { filterTypeIndex = 6 }, label = { Text("Transfers") }) }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Transactions List
                if (filteredTransactions.isEmpty()) {
                    EmptyStateView(
                        icon = Icons.AutoMirrored.Filled.ReceiptLong,
                        title = "No Transactions Found",
                        subtitle = if (searchQuery.isBlank() && filterTypeIndex == 0) {
                            "Record contributions, loans, or treasury adjustments to see ledger entries."
                        } else {
                            "Try clearing your search or choosing another filter."
                        }
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 84.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filteredTransactions, key = { it.id }) { tx ->
                            TransactionDetailCard(
                                tx = tx,
                                onEdit = { editTxId = tx.id },
                                onDelete = {
                                    val targetId = tx.id
                                    deleteTxId = targetId
                                    viewModel.loadDestructivePreview(
                                        loader = { viewModel.repository.previewDeleteTransaction(targetId) },
                                        onResult = { deletePreview = it },
                                        onError = { err ->
                                            deleteTxId = null
                                            deleteError = err
                                        }
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    // Adjustment Dialog
    if (showAdjustmentDialog) {
        RecordAdjustmentDialog(
            initialType = adjustmentType,
            onDismiss = { showAdjustmentDialog = false },
            onConfirm = { type, amount, method, desc, remarks, onError ->
                viewModel.recordTreasuryAdjustment(
                    type = type,
                    amount = amount,
                    paymentMethod = method,
                    description = desc,
                    remarks = remarks,
                    onSuccess = { showAdjustmentDialog = false },
                    onError = onError
                )
            }
        )
    }

    // Edit Transaction Dialog
    transactionToEdit?.let { tx ->
        EditTransactionDialog(
            tx = tx,
            viewModel = viewModel,
            onDismiss = { editTxId = null },
            onSuccess = {
                editTxId = null
                Toast.makeText(context, "Transaction updated.", Toast.LENGTH_SHORT).show()
            }
        )
    }

    // Confirm Delete Dialog (Level 1 or Level 2 with upfront refusal & real effects)
    val activeDeleteTxId = deleteTxId
    val activeDeletePreview = deletePreview
    if (activeDeleteTxId != null && activeDeletePreview != null) {
        DestructiveConfirmDialog(
            preview = activeDeletePreview,
            onDismiss = {
                deleteTxId = null
                deletePreview = null
            },
            onConfirm = {
                viewModel.deleteTransaction(
                    txId = activeDeleteTxId,
                    onSuccess = {
                        deleteTxId = null
                        deletePreview = null
                        Toast.makeText(context, "Ledger entry deleted.", Toast.LENGTH_SHORT).show()
                    },
                    onError = { err ->
                        deleteTxId = null
                        deletePreview = null
                        deleteError = err
                    }
                )
            },
            confirmButtonTag = "confirm_delete_tx_btn"
        )
    }

    deleteError?.let { err ->
        AlertDialog(
            onDismissRequest = { deleteError = null },
            title = { Text("Cannot Delete Transaction", color = MaterialTheme.colorScheme.error) },
            text = { Text(err) },
            confirmButton = {
                TextButton(onClick = { deleteError = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text("OK") }
            }
        )
    }
}

@Composable
fun TransactionDetailCard(
    tx: TransactionEntity,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val statusColors = AmanahThemeColors.current
    val isNonCashSettlement = tx.type == TransactionType.LOAN_SETTLED.name
    val isCredit = when (tx.type) {
        TransactionType.CONTRIBUTION.name,
        TransactionType.LOAN_REPAYMENT.name,
        TransactionType.CASH_DEPOSIT.name,
        TransactionType.BANK_DEPOSIT.name,
        TransactionType.OTHER_INCOME.name -> true
        else -> false
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tx_item_${tx.id}"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                isNonCashSettlement -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                isCredit -> statusColors.paid.copy(alpha = 0.14f)
                                else -> statusColors.unpaid.copy(alpha = 0.14f)
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = when {
                            isNonCashSettlement -> Icons.Default.SwapHoriz
                            isCredit -> Icons.Default.ArrowDownward
                            else -> Icons.Default.ArrowUpward
                        },
                        contentDescription = null,
                        tint = when {
                            isNonCashSettlement -> MaterialTheme.colorScheme.primary
                            isCredit -> statusColors.paid
                            else -> statusColors.unpaid
                        },
                        modifier = Modifier.size(20.dp)
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                    Text(
                        text = tx.description,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${DateUtils.formatDateTime(tx.date)}  •  ${tx.paymentMethod}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!tx.remarks.isNullOrBlank()) {
                        Text(
                            text = "Note: ${tx.remarks}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!tx.createdByEmail.isNullOrBlank()) {
                        Text(
                            text = "Recorded by ${tx.createdByEmail}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("tx_created_by_${tx.id}")
                        )
                    }
                    if (!tx.updatedByEmail.isNullOrBlank()) {
                        val editTime = tx.updatedAtMillis?.let { " • ${DateUtils.formatDate(it)}" } ?: ""
                        Text(
                            text = "Edited by ${tx.updatedByEmail}$editTime",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("tx_updated_by_${tx.id}")
                        )
                    }
                }

                Text(
                    text = if (isNonCashSettlement) {
                        CurrencyFormatter.formatPkr(tx.amount)
                    } else {
                        "${if (isCredit) "+" else "-"} ${CurrencyFormatter.formatPkr(tx.amount)}"
                    },
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = when {
                        isNonCashSettlement -> MaterialTheme.colorScheme.primary
                        isCredit -> statusColors.paid
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.size(48.dp).testTag("tx_edit_btn_${tx.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Edit transaction",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(48.dp).testTag("tx_delete_btn_${tx.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Delete transaction",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditTransactionDialog(
    tx: TransactionEntity,
    viewModel: AmanahViewModel,
    onDismiss: () -> Unit,
    onSuccess: () -> Unit
) {
    val context = LocalContext.current
    var amountText by rememberSaveable(tx.id) { mutableStateOf(tx.amount.toString()) }
    var selectedDate by rememberSaveable(tx.id) { mutableLongStateOf(tx.date) }
    var selectedMethodName by rememberSaveable(tx.id) {
        mutableStateOf(runCatching { PaymentMethod.valueOf(tx.paymentMethod).name }.getOrDefault(PaymentMethod.CASH.name))
    }
    var remarks by rememberSaveable(tx.id) { mutableStateOf(tx.remarks ?: "") }
    var methodExpanded by remember { mutableStateOf(false) }
    var dialogError by rememberSaveable(tx.id) { mutableStateOf("") }
    var destructivePreview by remember { mutableStateOf<DestructivePreview?>(null) }

    val selectedMethod = runCatching { PaymentMethod.valueOf(selectedMethodName) }.getOrDefault(PaymentMethod.CASH)

    val cal = java.util.Calendar.getInstance().apply { timeInMillis = selectedDate }
    val datePickerDialog = android.app.DatePickerDialog(
        context,
        { _, year, month, dayOfMonth ->
            val newCal = java.util.Calendar.getInstance().apply {
                set(year, month, dayOfMonth, 12, 0, 0)
            }
            selectedDate = newCal.timeInMillis
            dialogError = ""
        },
        cal.get(java.util.Calendar.YEAR),
        cal.get(java.util.Calendar.MONTH),
        cal.get(java.util.Calendar.DAY_OF_MONTH)
    )

    destructivePreview?.let { preview ->
        val parsedAmount = CurrencyFormatter.parsePkr(amountText)
        DestructiveConfirmDialog(
            preview = preview,
            onDismiss = { destructivePreview = null },
            onConfirm = {
                viewModel.editTransaction(
                    txId = tx.id,
                    newAmount = parsedAmount,
                    newDate = selectedDate,
                    newMethod = selectedMethod,
                    newRemarks = remarks.trim().ifBlank { null },
                    onSuccess = {
                        destructivePreview = null
                        onSuccess()
                    },
                    onError = { err ->
                        dialogError = err
                        destructivePreview = null
                    }
                )
            },
            confirmButtonTag = "confirm_edit_tx_warning_btn"
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Edit Transaction", fontWeight = FontWeight.Bold)
                Text(
                    text = tx.description,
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

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it; dialogError = "" },
                    label = { Text("Amount (PKR) *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("edit_tx_amount_input"),
                    shape = RoundedCornerShape(12.dp)
                )

                DatePickerOutlinedField(
                    value = DateUtils.formatDate(selectedDate),
                    label = "Date",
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
                        modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable, true),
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
                                    dialogError = ""
                                }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it; dialogError = "" },
                    label = { Text("Remarks (Optional)") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth().testTag("edit_tx_remarks_input"),
                    shape = RoundedCornerShape(12.dp)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amount = CurrencyFormatter.parsePkr(amountText)
                    if (amount <= 0) {
                        dialogError = "Amount must be greater than 0."
                        return@Button
                    }
                    viewModel.loadDestructivePreview(
                        loader = {
                            viewModel.repository.previewEditTransactionAsDestructive(
                                txId = tx.id,
                                newAmount = amount,
                                newDate = selectedDate,
                                newMethod = selectedMethod,
                                newRemarks = remarks.trim().ifBlank { null }
                            )
                        },
                        onResult = { destructivePreview = it },
                        onError = { err -> dialogError = err }
                    )
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier.heightIn(min = 48.dp).testTag("edit_tx_review_btn")
            ) {
                Text("Review Changes")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
        },
        shape = RoundedCornerShape(16.dp)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordAdjustmentDialog(
    initialType: TransactionType,
    onDismiss: () -> Unit,
    onConfirm: (type: TransactionType, amount: Long, method: PaymentMethod, desc: String, remarks: String?, onError: (String) -> Unit) -> Unit
) {
    var selectedTypeName by rememberSaveable(initialType.name) { mutableStateOf(initialType.name) }
    val selectedType = runCatching { TransactionType.valueOf(selectedTypeName) }.getOrDefault(initialType)
    var typeExpanded by remember { mutableStateOf(false) }

    var amountText by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable(initialType.name) { mutableStateOf(initialType.displayName) }
    var remarks by rememberSaveable { mutableStateOf("") }
    var dialogError by rememberSaveable { mutableStateOf("") }

    val adjustmentTypes = listOf(
        TransactionType.CASH_DEPOSIT,
        TransactionType.BANK_DEPOSIT,
        TransactionType.CASH_WITHDRAWAL,
        TransactionType.BANK_WITHDRAWAL,
        TransactionType.TRANSFER_CASH_TO_BANK,
        TransactionType.TRANSFER_BANK_TO_CASH,
        TransactionType.OTHER_INCOME
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Treasury Transaction", fontWeight = FontWeight.Bold) },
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

                ExposedDropdownMenuBox(
                    expanded = typeExpanded,
                    onExpandedChange = { typeExpanded = !typeExpanded }
                ) {
                    OutlinedTextField(
                        value = selectedType.displayName,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Transaction Type") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = typeExpanded) },
                        modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable, true),
                        shape = RoundedCornerShape(12.dp)
                    )
                    ExposedDropdownMenu(
                        expanded = typeExpanded,
                        onDismissRequest = { typeExpanded = false }
                    ) {
                        adjustmentTypes.forEach { type ->
                            DropdownMenuItem(
                                text = { Text(type.displayName) },
                                onClick = {
                                    selectedTypeName = type.name
                                    description = type.displayName
                                    typeExpanded = false
                                    dialogError = ""
                                }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it; dialogError = "" },
                    label = { Text("Amount (PKR) *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("adjustment_amount_input"),
                    shape = RoundedCornerShape(12.dp)
                )

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it },
                    label = { Text("Remarks (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amount = CurrencyFormatter.parsePkr(amountText)
                    if (amount <= 0) {
                        dialogError = "Amount must be greater than 0."
                        return@Button
                    }
                    val method = when (selectedType) {
                        TransactionType.CASH_DEPOSIT, TransactionType.CASH_WITHDRAWAL, TransactionType.TRANSFER_CASH_TO_BANK -> PaymentMethod.CASH
                        else -> PaymentMethod.BANK_TRANSFER
                    }
                    onConfirm(selectedType, amount, method, description.trim(), remarks.trim().ifBlank { null }) { err ->
                        dialogError = err
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier.heightIn(min = 48.dp).testTag("save_adjustment_btn")
            ) {
                Text("Record Entry")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
        },
        shape = RoundedCornerShape(16.dp)
    )
}
