package com.example.ui.members

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.repository.DestructivePreview
import com.example.ui.components.DestructiveConfirmDialog
import com.example.ui.viewmodel.AmanahViewModel
import com.example.util.CurrencyFormatter
import com.example.util.DateUtils

@Composable
fun ChangeRateDialog(
    currentMonth: String,
    viewModel: AmanahViewModel,
    onDismiss: () -> Unit,
    onSuccess: () -> Unit
) {
    val context = LocalContext.current
    val currentRate by viewModel.currentRate.collectAsState()
    var amountText by rememberSaveable(currentMonth) { mutableStateOf(currentRate.toString()) }
    var effectiveMonth by rememberSaveable(currentMonth) { mutableStateOf(DateUtils.getNextMonth(currentMonth)) }
    var dialogError by rememberSaveable(currentMonth) { mutableStateOf("") }
    var confirmPreview by remember { mutableStateOf<DestructivePreview?>(null) }
    var pendingAmount by rememberSaveable(currentMonth) { mutableStateOf(0L) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("Change Monthly Contribution", fontWeight = FontWeight.Bold, fontSize = 18.sp)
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

                Text(
                    text = "Update the standard monthly contribution for all members. This applies from the chosen month onward without changing historical paid records.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it; dialogError = "" },
                    label = { Text("New Monthly Amount (PKR) *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("change_rate_input"),
                    shape = RoundedCornerShape(12.dp)
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(text = "Effective From Month", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { effectiveMonth = DateUtils.getPreviousMonth(effectiveMonth) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Default.ChevronLeft, contentDescription = "Previous Month")
                            }
                            Text(
                                text = DateUtils.formatYearMonth(effectiveMonth),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 15.sp
                            )
                            IconButton(
                                onClick = { effectiveMonth = DateUtils.getNextMonth(effectiveMonth) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Default.ChevronRight, contentDescription = "Next Month")
                            }
                        }
                    }
                }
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
                    pendingAmount = amount
                    viewModel.loadDestructivePreview(
                        loader = { viewModel.repository.previewChangeMonthlyAmount(amount, effectiveMonth) },
                        onResult = { confirmPreview = it },
                        onError = { dialogError = it }
                    )
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier.heightIn(min = 48.dp).testTag("review_change_rate_btn")
            ) {
                Text("Apply New Amount")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Cancel")
            }
        },
        shape = RoundedCornerShape(16.dp)
    )

    confirmPreview?.let { preview ->
        DestructiveConfirmDialog(
            preview = preview,
            onDismiss = { confirmPreview = null },
            onConfirm = {
                viewModel.changeMonthlyRate(
                    newAmount = pendingAmount,
                    effectiveFromMonth = effectiveMonth,
                    onSuccess = {
                        confirmPreview = null
                        Toast.makeText(context, "Monthly contribution rate updated.", Toast.LENGTH_SHORT).show()
                        onSuccess()
                    },
                    onError = { err ->
                        confirmPreview = null
                        dialogError = err
                    }
                )
            },
            confirmButtonTag = "confirm_change_rate_btn"
        )
    }
}
