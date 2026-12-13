package com.example.ui.members

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import com.example.data.model.PaymentMethod
import com.example.data.repository.DestructivePreview
import com.example.data.repository.SettlementPreview
import com.example.ui.components.DatePickerOutlinedField
import com.example.ui.components.DestructiveConfirmDialog
import com.example.ui.theme.AmanahThemeColors
import com.example.ui.viewmodel.AmanahViewModel
import com.example.util.CurrencyFormatter
import com.example.util.DateUtils
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemberSettlementDialog(
    memberId: Long,
    viewModel: AmanahViewModel,
    onDismiss: () -> Unit,
    onSettlementComplete: () -> Unit
) {
    val context = LocalContext.current
    val extendedColors = AmanahThemeColors.current
    var preview by remember { mutableStateOf<SettlementPreview?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var dialogError by rememberSaveable(memberId) { mutableStateOf("") }
    var confirmPreview by remember { mutableStateOf<DestructivePreview?>(null) }

    var settlementDate by rememberSaveable(memberId) { mutableLongStateOf(System.currentTimeMillis()) }
    var selectedMethodName by rememberSaveable(memberId) { mutableStateOf(PaymentMethod.CASH.name) }
    val selectedMethod = runCatching { PaymentMethod.valueOf(selectedMethodName) }.getOrDefault(PaymentMethod.CASH)
    var methodExpanded by remember { mutableStateOf(false) }

    val cal = java.util.Calendar.getInstance().apply { timeInMillis = settlementDate }
    val datePickerDialog = android.app.DatePickerDialog(
        context,
        { _, year, month, dayOfMonth ->
            val newCal = java.util.Calendar.getInstance().apply {
                set(year, month, dayOfMonth, 12, 0, 0)
            }
            settlementDate = newCal.timeInMillis
        },
        cal.get(java.util.Calendar.YEAR),
        cal.get(java.util.Calendar.MONTH),
        cal.get(java.util.Calendar.DAY_OF_MONTH)
    )

    LaunchedEffect(memberId) {
        viewModel.getMemberSettlementPreview(
            memberId = memberId,
            onResult = {
                preview = it
                isLoading = false
            },
            onError = {
                dialogError = it
                isLoading = false
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(
                    text = "Member Exit & Settlement",
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
                preview?.let {
                    Text(
                        text = "${it.member.fullName} (${it.member.phoneNumber})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        text = {
            if (isLoading) {
                Column(
                    modifier = Modifier.fillMaxWidth().height(160.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            } else if (preview != null) {
                val data = preview!!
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

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Unsettled Contributions Paid:", style = MaterialTheme.typography.bodySmall)
                                Text(CurrencyFormatter.formatPkr(data.totalUnsettledContributionsPaid), fontWeight = FontWeight.Bold, color = extendedColors.paid)
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Outstanding Loan Balance:", style = MaterialTheme.typography.bodySmall)
                                Text(CurrencyFormatter.formatPkr(data.outstandingLoan), fontWeight = FontWeight.Bold, color = extendedColors.gold)
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Net Settlement Amount:", fontWeight = FontWeight.Bold)
                                val netColor = if (data.net >= 0) extendedColors.paid else extendedColors.unpaid
                                Text(
                                    text = "${if (data.net >= 0) "+" else "-"}${CurrencyFormatter.formatPkr(abs(data.net))}",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp,
                                    color = netColor
                                )
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surface
                    ) {
                        Text(
                            text = if (data.net >= 0) {
                                if (data.outstandingLoan > 0) {
                                    "The outstanding loan of ${CurrencyFormatter.formatPkr(data.outstandingLoan)} will be marked COMPLETED (settled against contributions, no cash movement). The remaining net contribution refund of ${CurrencyFormatter.formatPkr(data.net)} will be paid to the member."
                                } else {
                                    "A net contribution refund of ${CurrencyFormatter.formatPkr(data.net)} will be paid to the member from committee funds."
                                }
                            } else {
                                "Contributions settle part of the loan. The member must pay the remaining shortfall of ${CurrencyFormatter.formatPkr(abs(data.net))} now to complete loan settlement."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(10.dp)
                        )
                    }

                    DatePickerOutlinedField(
                        value = DateUtils.formatDate(settlementDate),
                        label = "Settlement Date",
                        onPickDate = { datePickerDialog.show() }
                    )

                    if (data.net != 0L) {
                        ExposedDropdownMenuBox(
                            expanded = methodExpanded,
                            onExpandedChange = { methodExpanded = !methodExpanded }
                        ) {
                            OutlinedTextField(
                                value = selectedMethod.displayName,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text(if (data.net > 0) "Refund Account" else "Payment Method") },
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
                    }

                    Text(
                        text = "• Settled contribution rows will be marked settled.\n• Any future unpaid monthly dues will be cleared.\n• Member status will be marked Inactive with the exit date.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Text(text = dialogError.ifBlank { "Failed to load settlement details." }, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            if (preview != null) {
                Button(
                    onClick = {
                        viewModel.loadDestructivePreview(
                            loader = { viewModel.repository.previewSettleMemberExit(memberId, selectedMethod) },
                            onResult = { confirmPreview = it },
                            onError = { dialogError = it }
                        )
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if ((preview?.net ?: 0) >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        contentColor = if ((preview?.net ?: 0) >= 0) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("review_settlement_btn")
                ) {
                    Text(if ((preview?.net ?: 0) >= 0) "Process Exit Refund" else "Record Shortfall & Exit")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Cancel")
            }
        },
        shape = RoundedCornerShape(16.dp)
    )

    confirmPreview?.let { destructive ->
        DestructiveConfirmDialog(
            preview = destructive,
            onDismiss = { confirmPreview = null },
            onConfirm = {
                viewModel.settleMemberExit(
                    memberId = memberId,
                    settlementDate = settlementDate,
                    paymentMethod = selectedMethod,
                    onSuccess = {
                        confirmPreview = null
                        Toast.makeText(context, "Member exit and settlement completed.", Toast.LENGTH_SHORT).show()
                        onSettlementComplete()
                    },
                    onError = { err ->
                        confirmPreview = null
                        dialogError = err
                    }
                )
            },
            confirmButtonTag = "confirm_settlement_btn"
        )
    }
}
