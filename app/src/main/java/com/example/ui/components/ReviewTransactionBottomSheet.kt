package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.Bill
import com.example.data.model.DetectedTransaction
import com.example.data.model.Subscription
import com.example.ui.theme.ObsidianTokens
import com.example.ui.theme.bounceClick
import com.example.ui.theme.specularBorder
import com.example.viewmodel.TrackerViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewTransactionBottomSheet(
    transaction: DetectedTransaction,
    viewModel: TrackerViewModel,
    onDismiss: () -> Unit
) {
    val bills by viewModel.bills.collectAsStateWithLifecycle()
    val subscriptions by viewModel.subscriptions.collectAsStateWithLifecycle()

    var selectedTab by remember {
        mutableStateOf(
            when (transaction.matchedType) {
                "BILL" -> "BILL"
                "SUBSCRIPTION" -> "SUBSCRIPTION"
                else -> "EXPENSE"
            }
        )
    }

    // Common fields
    var amountText by remember { mutableStateOf(String.format(Locale.US, "%.2f", transaction.amount)) }
    var titleText by remember { mutableStateOf(transaction.merchantOrPayee) }
    var notesText by remember { mutableStateOf("Detected from SMS (${transaction.rawSender})") }

    // Bill specific state
    var selectedBillId by remember {
        mutableStateOf(
            if (transaction.matchedType == "BILL" && transaction.matchedTargetId != null) {
                transaction.matchedTargetId
            } else {
                bills.firstOrNull()?.id ?: 0
            }
        )
    }
    var billDropdownExpanded by remember { mutableStateOf(false) }

    // Subscription specific state
    var selectedSubId by remember {
        mutableStateOf(
            if (transaction.matchedType == "SUBSCRIPTION" && transaction.matchedTargetId != null) {
                transaction.matchedTargetId
            } else {
                subscriptions.firstOrNull()?.id ?: 0
            }
        )
    }
    var subDropdownExpanded by remember { mutableStateOf(false) }

    // Expense specific state
    val categories = listOf("Dining", "Groceries", "Transport", "Shopping", "Utilities", "Entertainment", "Health", "Bills", "Other")
    val initialCategory = remember(transaction.inferredCategory) {
        categories.find { it.equals(transaction.inferredCategory, ignoreCase = true) } ?: "Other"
    }
    var selectedCategory by remember(transaction.id) { mutableStateOf(initialCategory) }
    var categoryDropdownExpanded by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ObsidianTokens.GlassCard,
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                color = ObsidianTokens.TextMuted.copy(alpha = 0.4f)
            )
        },
        modifier = Modifier.testTag("review_transaction_bottom_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp)
                .verticalScroll(rememberScrollState())
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Review Detected Payment",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = ObsidianTokens.TextPrimary
                    )
                    Text(
                        text = "Sender: ${transaction.rawSender} • ${if (transaction.accountOrCard.isNotBlank()) "Card ending in ${transaction.accountOrCard}" else "Debit"}",
                        style = ObsidianTokens.MicroLabel.copy(color = ObsidianTokens.TextMuted)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { onDismiss() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = ObsidianTokens.TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Raw SMS quote snippet
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                shape = RoundedCornerShape(12.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Default.Sms,
                        contentDescription = null,
                        tint = ObsidianTokens.AccentMint,
                        modifier = Modifier.size(18.dp).padding(top = 2.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "\"${transaction.rawMessage}\"",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = ObsidianTokens.TextSecondary,
                        lineHeight = 16.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Tab Selector
            Text(
                text = "ASSIGN THIS TRANSACTION TO:",
                style = ObsidianTokens.MicroLabel.copy(letterSpacing = 1.sp, color = ObsidianTokens.TextMuted),
                modifier = Modifier.padding(bottom = 8.dp)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    Triple("BILL", "Bill", Icons.AutoMirrored.Filled.ReceiptLong),
                    Triple("SUBSCRIPTION", "Subscription", Icons.Default.Autorenew),
                    Triple("EXPENSE", "Expense", Icons.Default.ShoppingCart)
                ).forEach { (tabKey, label, icon) ->
                    val isSelected = selectedTab == tabKey
                    FilterChip(
                        selected = isSelected,
                        onClick = { selectedTab = tabKey },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                        leadingIcon = {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ObsidianTokens.AccentMint.copy(alpha = 0.2f),
                            selectedLabelColor = ObsidianTokens.AccentMint,
                            selectedLeadingIconColor = ObsidianTokens.AccentMint,
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            labelColor = ObsidianTokens.TextSecondary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tab_$tabKey")
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Editable Amount
            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = it },
                label = { Text("Amount (${transaction.currency})") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                leadingIcon = {
                    Text(
                        text = transaction.currency,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = ObsidianTokens.AccentMint,
                        modifier = Modifier.padding(start = 12.dp)
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("review_amount_input")
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Dynamic Content based on Tab
            when (selectedTab) {
                "BILL" -> {
                    // Pick target bill
                    Text(
                        text = "Select Bill to Mark Paid:",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = ObsidianTokens.TextPrimary,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )

                    val selectedBill = bills.find { it.id == selectedBillId } ?: bills.firstOrNull()

                    Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedCard(
                            onClick = { billDropdownExpanded = true },
                            colors = CardDefaults.outlinedCardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                            ),
                            modifier = Modifier.fillMaxWidth().testTag("select_bill_dropdown")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ReceiptLong,
                                        contentDescription = null,
                                        tint = ObsidianTokens.AccentMint,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = selectedBill?.name ?: "No active bills found",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = ObsidianTokens.TextPrimary
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Default.ArrowDropDown,
                                    contentDescription = null,
                                    tint = ObsidianTokens.TextMuted
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = billDropdownExpanded,
                            onDismissRequest = { billDropdownExpanded = false }
                        ) {
                            bills.forEach { bill ->
                                DropdownMenuItem(
                                    text = {
                                        Text("${bill.name} (${transaction.currency}${String.format(Locale.US, "%.2f", bill.amount)})")
                                    },
                                    onClick = {
                                        selectedBillId = bill.id
                                        billDropdownExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                "SUBSCRIPTION" -> {
                    // Pick target subscription
                    Text(
                        text = "Select Subscription to Renew:",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = ObsidianTokens.TextPrimary,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )

                    val selectedSub = subscriptions.find { it.id == selectedSubId } ?: subscriptions.firstOrNull()

                    Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedCard(
                            onClick = { subDropdownExpanded = true },
                            colors = CardDefaults.outlinedCardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                            ),
                            modifier = Modifier.fillMaxWidth().testTag("select_sub_dropdown")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Autorenew,
                                        contentDescription = null,
                                        tint = ObsidianTokens.AccentViolet,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = selectedSub?.name ?: "No active subscriptions found",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = ObsidianTokens.TextPrimary
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Default.ArrowDropDown,
                                    contentDescription = null,
                                    tint = ObsidianTokens.TextMuted
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = subDropdownExpanded,
                            onDismissRequest = { subDropdownExpanded = false }
                        ) {
                            subscriptions.forEach { sub ->
                                DropdownMenuItem(
                                    text = {
                                        Text("${sub.name} (${transaction.currency}${String.format(Locale.US, "%.2f", sub.amount)})")
                                    },
                                    onClick = {
                                        selectedSubId = sub.id
                                        subDropdownExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                "EXPENSE" -> {
                    OutlinedTextField(
                        value = titleText,
                        onValueChange = { titleText = it },
                        label = { Text("Merchant / Store Name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("review_merchant_input")
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "Category:",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = ObsidianTokens.TextPrimary,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )

                    Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedCard(
                            onClick = { categoryDropdownExpanded = true },
                            colors = CardDefaults.outlinedCardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = selectedCategory,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = ObsidianTokens.TextPrimary
                                )
                                Icon(
                                    imageVector = Icons.Default.ArrowDropDown,
                                    contentDescription = null,
                                    tint = ObsidianTokens.TextMuted
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = categoryDropdownExpanded,
                            onDismissRequest = { categoryDropdownExpanded = false }
                        ) {
                            categories.forEach { cat ->
                                DropdownMenuItem(
                                    text = { Text(cat) },
                                    onClick = {
                                        selectedCategory = cat
                                        categoryDropdownExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Notes field
            OutlinedTextField(
                value = notesText,
                onValueChange = { notesText = it },
                label = { Text("Notes") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(24.dp))

            // Primary Action Button
            Button(
                onClick = {
                    val finalAmount = amountText.toDoubleOrNull() ?: transaction.amount
                    val currentMonthYear = SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(Date())

                    when (selectedTab) {
                        "BILL" -> {
                            val targetBill = bills.find { it.id == selectedBillId } ?: bills.firstOrNull()
                            if (targetBill != null) {
                                viewModel.markBillPaid(targetBill, currentMonthYear, finalAmount)
                            }
                        }
                        "SUBSCRIPTION" -> {
                            val targetSub = subscriptions.find { it.id == selectedSubId } ?: subscriptions.firstOrNull()
                            if (targetSub != null) {
                                viewModel.renewSubscription(targetSub, currentMonthYear, finalAmount)
                            }
                        }
                        "EXPENSE" -> {
                            viewModel.addExpense(
                                title = titleText.ifBlank { transaction.merchantOrPayee },
                                amount = finalAmount,
                                category = selectedCategory,
                                date = System.currentTimeMillis(),
                                notes = notesText
                            )
                        }
                    }

                    // Mark this transaction as PROCESSED (not DISMISSED)
                    viewModel.confirmDetectedTransaction(transaction)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = ObsidianTokens.AccentMint,
                    contentColor = Color.Black
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("confirm_review_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = when (selectedTab) {
                        "BILL" -> "Confirm Bill Payment"
                        "SUBSCRIPTION" -> "Confirm Subscription Renewal"
                        else -> "Save Expense"
                    },
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Secondary: Ignore / Dismiss SMS
            TextButton(
                onClick = {
                    viewModel.dismissDetectedTransaction(transaction.id)
                    onDismiss()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dismiss_review_button")
            ) {
                Text(
                    text = "Ignore this SMS (Don't save)",
                    style = MaterialTheme.typography.bodyMedium.copy(color = ObsidianTokens.TextMuted)
                )
            }
        }
    }
}
