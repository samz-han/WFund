package com.example.ui.members

import android.app.DatePickerDialog
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RejoinMemberDialog(
    member: MemberEntity,
    viewModel: AmanahViewModel,
    onDismiss: () -> Unit,
    onReactivated: () -> Unit
) {
    val context = LocalContext.current
    val statusColors = AmanahThemeColors.current

    var paymentDate by rememberSaveable(member.id) { mutableLongStateOf(System.currentTimeMillis()) }
    var selectedMethodName by rememberSaveable(member.id) { mutableStateOf(PaymentMethod.CASH.name) }
    val selectedMethod = runCatching { PaymentMethod.valueOf(selectedMethodName) }.getOrDefault(PaymentMethod.CASH)
    var methodExpanded by remember { mutableStateOf(false) }

    var isLoading by remember { mutableStateOf(true) }
    var rejoinMonths by remember { mutableStateOf<List<Pair<String, Long>>>(emptyList()) }
    var dialogError by rememberSaveable(member.id) { mutableStateOf("") }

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
    val monthAmounts = rememberSaveable(member.id, saver = monthAmountsSaver) {
        mutableStateMapOf()
    }

    LaunchedEffect(member.id, paymentDate) {
        isLoading = true
        rejoinMonths = viewModel.loadRejoinBackPaymentMonths(member.id, paymentDate)
        isLoading = false
    }

    val cal = Calendar.getInstance().apply { timeInMillis = paymentDate }
    val datePickerDialog = DatePickerDialog(
        context,
        { _, year, month, dayOfMonth ->
            val newCal = Calendar.getInstance().apply {
                set(year, month, dayOfMonth, 12, 0, 0)
            }
            paymentDate = newCal.timeInMillis
        },
        cal.get(Calendar.YEAR),
        cal.get(Calendar.MONTH),
        cal.get(Calendar.DAY_OF_MONTH)
    )

    val effectiveMonthMap = remember(rejoinMonths, monthAmounts.toMap()) {
        rejoinMonths.associate { (ym, defaultRate) ->
            val textVal = monthAmounts[ym] ?: defaultRate.toString()
            ym to CurrencyFormatter.parsePkr(textVal)
        }
    }
    val totalBackPayment = effectiveMonthMap.values.sum()

    var pendingPreview by remember { mutableStateOf<DestructivePreview?>(null) }
    var showZeroBackPaymentConfirm by rememberSaveable(member.id) { mutableStateOf(false) }

    fun executeRejoin() {
        viewModel.reactivateMemberWithBackPayment(
            memberId = member.id,
            missedMonthAmounts = effectiveMonthMap,
            paymentDate = paymentDate,
            paymentMethod = selectedMethod,
            onSuccess = {
                pendingPreview = null
                showZeroBackPaymentConfirm = false
                val msg = if (totalBackPayment > 0L) {
                    "${member.fullName} reactivated with ${CurrencyFormatter.formatPkr(totalBackPayment)} back-payment."
                } else {
                    "${member.fullName} reactivated."
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                onReactivated()
            },
            onError = { err ->
                pendingPreview = null
                showZeroBackPaymentConfirm = false
                dialogError = err
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Rejoin Member", fontWeight = FontWeight.Bold)
                Text(
                    text = "${member.fullName} • Exited ${DateUtils.formatDate(member.exitDate ?: member.joiningDate)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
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

                if (isLoading) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator()
                    }
                } else if (rejoinMonths.isEmpty()) {
                    Card(
                        modifier = Modifier.fillMaxWidth().testTag("rejoin_no_months_card"),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    ) {
                        Text(
                            text = "No unpaid missed months from exit month before current month. Member will be reactivated with no back-payment.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp)
                        )
                    }

                    DatePickerOutlinedField(
                        value = DateUtils.formatDate(paymentDate),
                        label = "Rejoin Date",
                        onPickDate = { datePickerDialog.show() },
                        shape = RoundedCornerShape(10.dp)
                    )
                } else {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Previous Months Back-Payment (${rejoinMonths.size})",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            Text(
                                text = "Edit any month amount if needed. Paid months are automatically skipped.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            rejoinMonths.forEach { (month, defaultRate) ->
                                val amountVal = monthAmounts[month] ?: defaultRate.toString()
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = DateUtils.formatYearMonth(month),
                                        fontSize = 12.sp,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    OutlinedTextField(
                                        value = amountVal,
                                        onValueChange = { monthAmounts[month] = it; dialogError = "" },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        modifier = Modifier
                                            .width(120.dp)
                                            .testTag("rejoin_amount_$month"),
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Total Back-Payment:", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                Text(
                                    text = CurrencyFormatter.formatPkr(totalBackPayment),
                                    fontWeight = FontWeight.Bold,
                                    color = statusColors.paid,
                                    fontSize = 15.sp,
                                    modifier = Modifier.testTag("rejoin_total_text")
                                )
                            }

                            DatePickerOutlinedField(
                                value = DateUtils.formatDate(paymentDate),
                                label = "Payment Date",
                                onPickDate = { datePickerDialog.show() },
                                shape = RoundedCornerShape(10.dp)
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
                                        .menuAnchor(MenuAnchorType.PrimaryNotEditable, true)
                                        .testTag("rejoin_payment_method_field"),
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
        },
        confirmButton = {
            Button(
                onClick = {
                    viewModel.loadDestructivePreview(
                        loader = {
                            viewModel.repository.previewReactivateMember(
                                memberId = member.id,
                                missedMonthAmounts = effectiveMonthMap,
                                paymentDate = paymentDate,
                                paymentMethod = selectedMethod
                            )
                        },
                        onResult = { preview -> pendingPreview = preview },
                        onError = { err -> dialogError = err }
                    )
                },
                enabled = !isLoading,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier.heightIn(min = 48.dp).testTag("confirm_rejoin_form_btn")
            ) {
                Text(if (totalBackPayment > 0L) "Collect & Reactivate" else "Reactivate")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Cancel")
            }
        },
        shape = RoundedCornerShape(16.dp)
    )

    pendingPreview?.let { preview ->
        DestructiveConfirmDialog(
            preview = preview,
            onDismiss = { pendingPreview = null },
            onConfirm = {
                if (rejoinMonths.isNotEmpty() && totalBackPayment == 0L) {
                    pendingPreview = null
                    showZeroBackPaymentConfirm = true
                } else {
                    executeRejoin()
                }
            },
            confirmButtonTag = "confirm_reactivate_member_btn"
        )
    }

    if (showZeroBackPaymentConfirm) {
        DestructiveConfirmDialog(
            preview = DestructivePreview(
                level = ConfirmLevel.LEVEL_1,
                title = "Confirm Zero Back-Payment",
                confirmLabel = "Reactivate anyway",
                targetSummary = "${member.fullName} • ${rejoinMonths.size} missed month(s)",
                effects = listOf(
                    "No back-payment will be recorded.",
                    "Missed months will be recorded at Rs. 0 with no ledger or treasury entry."
                )
            ),
            onDismiss = { showZeroBackPaymentConfirm = false },
            onConfirm = { executeRejoin() },
            confirmButtonTag = "confirm_zero_backpayment_btn"
        )
    }
}
